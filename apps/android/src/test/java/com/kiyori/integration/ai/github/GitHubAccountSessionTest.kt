package com.kiyori.integration.ai.github

import com.ai.assistance.operit.data.preferences.GitHubUser
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GitHubAccountSessionTest {
    private val user = GitHubUser(1, "first", avatarUrl = "https://avatars.githubusercontent.com/u/1")
    private val scope = GitHubOAuthPolicy.REQUIRED_SCOPE
    private class Storage : GitHubAccountStorage {
        var value: GitHubAccountRecord? = null
        var failWrite = false
        var failRead = false
        override fun read(): GitHubAccountRecord? { if (failRead) throw IOException(); return value }
        override fun write(record: GitHubAccountRecord) { if (failWrite) throw IOException(); value = record }
    }
    private suspend fun login(session: GitHubAccountSession, token: String = "first-token", account: GitHubUser = user) {
        val attempt = session.begin(false)
        session.claim(attempt.state, false)
        session.commit(attempt.state, token, "bearer", scope, account, null)
    }
    private suspend fun expect(problem: GitHubAccountProblem, action: suspend () -> Unit) {
        try { action(); fail("Expected $problem") } catch (error: GitHubAccountException) { assertEquals(problem, error.problem) }
    }

    @Test fun scopesAcceptNormalizedParentsAndWhitespace() {
        assertTrue(GitHubOAuthPolicy.hasRequiredScopes("repo,user"))
        assertTrue(GitHubOAuthPolicy.hasRequiredScopes("notifications public_repo user:email read:user"))
        assertFalse(GitHubOAuthPolicy.hasRequiredScopes("repo read:user"))
        assertFalse(GitHubOAuthPolicy.hasRequiredScopes("public_repo,user"))
        assertFalse(GitHubOAuthPolicy.hasRequiredScopes(null))
    }

    @Test fun redirectRequiresExactAuthorityPathAndNoFragment() {
        assertTrue(GitHubOAuthPolicy.isRedirect("kiyori://github-oauth-callback?code=ok&state=x"))
        listOf("https://github-oauth-callback", "kiyori://github-oauth-callback.evil", "kiyori://user@github-oauth-callback",
            "kiyori://github-oauth-callback:80", "kiyori://github-oauth-callback/path", "kiyori://github-oauth-callback#code=x",
            "kiyori://github-oauth-callback/", "kiyori://github-oauth-callback%2Fevil").forEach { assertFalse(it, GitHubOAuthPolicy.isRedirect(it)) }
    }

    @Test fun pkceMatchesRfc7636VectorAndStateUsesSecureRandom() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", GitHubOAuthPolicy.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val values = (1..100).map { GitHubOAuthPolicy.randomValue() }
        assertEquals(100, values.toSet().size)
        assertTrue(values.all { it.matches(Regex("[A-Za-z0-9_-]{43}")) })
    }

    @Test fun accountPublishedOnlyAfterVerifiedCommit() = runBlocking {
        val storage = Storage(); val session = GitHubAccountSession(storage)
        val attempt = session.begin(false)
        assertNull(session.credential()); assertNull(session.state.value.user)
        session.claim(attempt.state, false)
        assertNull(session.credential())
        session.commit(attempt.state, "verified", "bearer", scope, user, null)
        assertTrue(session.state.value.connected); assertEquals(user, session.state.value.user)
        assertEquals("verified", session.credential()!!.second)
        assertTrue(session.state.value.verifiedAt > 0)
    }

    @Test fun failedScopeAndSavePreservePreviousAccount() = runBlocking {
        val storage = Storage(); val session = GitHubAccountSession(storage); login(session)
        val attempt = session.begin(false); session.claim(attempt.state, false)
        expect(GitHubAccountProblem.SCOPE) { session.commit(attempt.state, "new", "bearer", "read:user", user, null) }
        assertEquals("first-token", session.credential()!!.second)
        storage.failWrite = true
        expect(GitHubAccountProblem.STORAGE) { session.commit(attempt.state, "new", "bearer", scope, user, null) }
        assertEquals("first-token", storage.value!!.token); assertEquals(user, session.state.value.user)
    }

    @Test fun invalidTokenOrIdentityCannotCommit() = runBlocking {
        val session = GitHubAccountSession(Storage()); val attempt = session.begin(false); session.claim(attempt.state, false)
        expect(GitHubAccountProblem.RESPONSE) { session.commit(attempt.state, "", "bearer", scope, user, null) }
        expect(GitHubAccountProblem.RESPONSE) { session.commit(attempt.state, "token", "mac", scope, user, null) }
        expect(GitHubAccountProblem.RESPONSE) { session.commit(attempt.state, "token", "bearer", scope, user.copy(id = 0), null) }
        assertNull(session.credential())
    }

    @Test fun forgedStateAndWrongChannelDoNotConsumeRealAttempt() = runBlocking {
        val session = GitHubAccountSession(Storage()); val attempt = session.begin(true)
        expect(GitHubAccountProblem.CALLBACK) { session.claim("forged", true) }
        expect(GitHubAccountProblem.CALLBACK) { session.claim(attempt.state, false) }
        assertEquals(attempt, session.claim(attempt.state, true))
    }

    @Test fun concurrentCallbacksAreConsumedExactlyOnce() = runBlocking {
        val session = GitHubAccountSession(Storage()); val attempt = session.begin(true)
        val results = (1..8).map { async(kotlinx.coroutines.Dispatchers.Default) { runCatching { session.claim(attempt.state, true) }.isSuccess } }.awaitAll()
        assertEquals(1, results.count { it })
    }

    @Test fun attemptExpiresAndClockRollbackIsRejected() = runBlocking {
        var now = 100L; val session = GitHubAccountSession(Storage(), now = { now })
        val attempt = session.begin(true)
        now += GitHubOAuthPolicy.ATTEMPT_LIFETIME_MS
        expect(GitHubAccountProblem.CALLBACK) { session.claim(attempt.state, true) }
        assertFalse(session.state.value.pendingExternal)
        now = 99
        expect(GitHubAccountProblem.CALLBACK) { session.claim(attempt.state, true) }
    }

    @Test fun externalAttemptSurvivesProcessRecreation() = runBlocking {
        val storage = Storage(); val first = GitHubAccountSession(storage); val attempt = first.begin(true)
        val recreated = GitHubAccountSession(storage)
        assertEquals(attempt, recreated.claim(attempt.state, true))
        expect(GitHubAccountProblem.CALLBACK) { recreated.claim(attempt.state, true) }
    }

    @Test fun logoutAndNewAttemptRejectOldInFlightLogin() = runBlocking {
        val session = GitHubAccountSession(Storage()); login(session)
        val attempt = session.begin(true); session.claim(attempt.state, true)
        session.logout()
        expect(GitHubAccountProblem.SUPERSEDED) { session.commit(attempt.state, "late", "bearer", scope, user, null) }
        assertNull(session.credential())
        val old = session.begin(false); session.claim(old.state, false); session.begin(true)
        expect(GitHubAccountProblem.SUPERSEDED) { session.commit(old.state, "late", "bearer", scope, user, null) }
    }

    @Test fun delayedCleanupDoesNotCancelNewAttemptOrAccount() = runBlocking {
        val session = GitHubAccountSession(Storage()); val first = session.begin(false); val second = session.begin(true)
        session.cancel(first.state)
        session.claim(second.state, true); session.commit(second.state, "new", "bearer", scope, user, null)
        session.cancel(second.state)
        assertTrue(session.state.value.connected)
    }

    @Test fun failedRefreshPreservesAccountAnd401MarksOnlyMatchingGeneration() = runBlocking {
        val session = GitHubAccountSession(Storage()); login(session)
        val credential = session.refreshCredential()
        expect(GitHubAccountProblem.RESPONSE) { session.refresh(credential.first, user.copy(id = 2)) }
        assertTrue(session.state.value.connected)
        session.refresh(credential.first, null, unauthorized = true)
        assertFalse(session.state.value.connected); assertEquals(user, session.state.value.user); assertNull(session.credential())
        login(session, "second", user.copy(id = 2))
        expect(GitHubAccountProblem.SUPERSEDED) { session.refresh(credential.first, null, unauthorized = true) }
        assertEquals("second", session.credential()!!.second)
    }

    @Test fun logoutRejectsLateRefreshAndReadFailureCanBeExplicitlyRemoved() = runBlocking {
        val storage = Storage(); val session = GitHubAccountSession(storage); login(session)
        val credential = session.refreshCredential(); session.logout()
        expect(GitHubAccountProblem.SUPERSEDED) { session.refresh(credential.first, user) }
        storage.failRead = true
        val recreated = GitHubAccountSession(storage)
        expect(GitHubAccountProblem.STORAGE) { recreated.load() }
        assertEquals(GitHubAccountProblem.STORAGE, recreated.state.value.problem)
        recreated.logout(); assertNull(recreated.credential())
    }

    @Test fun migrationWritesBeforeClearingAndDoesNotResurrectAfterLogout() = runBlocking {
        val storage = Storage(); var cleared = false; var migrations = 0
        val session = GitHubAccountSession(storage, migrate = { migrations++; GitHubAccountRecord(token = "legacy", scope = scope, user = user) },
            clearLegacy = { assertNotNull(storage.value); cleared = true })
        storage.failWrite = true
        expect(GitHubAccountProblem.STORAGE) { session.load() }; assertFalse(cleared)
        storage.failWrite = false; session.load(); assertTrue(cleared); assertEquals("legacy", session.credential()!!.second)
        session.logout()
        val recreated = GitHubAccountSession(storage, migrate = { fail("Must not migrate twice"); GitHubAccountRecord() })
        recreated.load(); assertNull(recreated.credential()); assertEquals(2, migrations)
    }

    @Test fun migrationCancellationDoesNotPublishOrClear() = runBlocking {
        val storage = Storage(); var cleared = false
        val session = GitHubAccountSession(storage, migrate = { throw CancellationException() }, clearLegacy = { cleared = true })
        try { session.load(); fail() } catch (_: CancellationException) { }
        assertNull(storage.value); assertFalse(cleared); assertFalse(session.state.value.loaded)
    }

    @Test fun expiryDisablesCredentialsAndReauthorizationClearsPreviousExpiry() = runBlocking {
        var now = 100L; val session = GitHubAccountSession(Storage(), now = { now }); val attempt = session.begin(false)
        session.claim(attempt.state, false); session.commit(attempt.state, "token", "bearer", scope, user, 200)
        now = 200; assertNull(session.credential()); assertFalse(session.state.value.connected)
        assertEquals(GitHubAccountProblem.UNAUTHORIZED, session.state.value.problem)
        login(session); assertNull(session.state.value.expiresAt); assertTrue(session.state.value.connected)
    }

    @Test fun logoutSaveFailureKeepsExistingCredentialsAndErrorMessagesAreSafe() = runBlocking {
        val storage = Storage(); val session = GitHubAccountSession(storage); login(session); storage.failWrite = true
        expect(GitHubAccountProblem.STORAGE) { session.logout() }
        assertEquals("first-token", session.credential()!!.second)
        assertFalse(githubAccountError(IOException("secret-token https://private.example")).contains("secret-token"))
        assertFalse(storage.value.toString().contains("first-token"))
    }
}
