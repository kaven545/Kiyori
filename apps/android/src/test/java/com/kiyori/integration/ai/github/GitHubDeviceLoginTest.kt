package com.kiyori.integration.ai.github

import com.ai.assistance.operit.data.api.GitHubAccessTokenResponse
import com.ai.assistance.operit.data.preferences.GitHubUser
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class GitHubDeviceLoginTest {
    private class Storage : GitHubAccountStorage {
        var value: GitHubAccountRecord? = GitHubAccountRecord(token = "old-token", scope = "user,repo", user = GitHubUser(1, "old", avatarUrl = ""))
        override fun read() = value
        override fun write(record: GitHubAccountRecord) { value = record }
    }
    private val storage = Storage()
    private val session = GitHubAccountSession(storage, now = { 100_000 })
    private val user = GitHubUser(2, "new", avatarUrl = "")
    private var time = 0L
    private val waits = mutableListOf<Long>()
    private val polls = ArrayDeque<GitHubDevicePoll>()
    private var pollCount = 0
    private var currentUserCount = 0
    private var lifetime = 900L
    private var beforeIdentity: suspend () -> Unit = {}
    private var identityResult = Result.success(user)
    private val token = GitHubAccessTokenResponse("new-token", "bearer", "user,repo", 28800)
    private val api = object : GitHubDeviceAuthorizationApi {
        override suspend fun requestDeviceCode(clientId: String) = Result.success(
            GitHubDeviceAuthorization("private-device-code", GitHubDeviceChallenge("ABCD-1234", "https://github.com/login/device", lifetime), 5))
        override suspend fun pollDeviceCode(clientId: String, deviceCode: String): Result<GitHubDevicePoll> {
            pollCount++
            return Result.success(polls.removeFirst())
        }
        override suspend fun currentUser(token: String): Result<GitHubUser> {
            currentUserCount++
            beforeIdentity()
            return identityResult
        }
    }
    private fun engine(pause: suspend (Long) -> Unit = { waits += it; time += it }) =
        GitHubDeviceLogin(api, session, "public-app", elapsed = { time }, wallClock = { 100_000 }, pause = pause)
    private suspend fun expect(problem: GitHubAccountProblem, block: suspend () -> Unit) {
        try { block(); fail("Expected $problem") } catch (error: GitHubAccountException) { assertEquals(problem, error.problem) }
    }

    @Test fun pendingAndSlowDownRespectIntervalsBeforeIdentityAndCommit() = runBlocking {
        polls += GitHubDevicePoll.Pending
        polls += GitHubDevicePoll.SlowDown(10)
        polls += GitHubDevicePoll.SlowDown(2)
        polls += GitHubDevicePoll.Granted(token)
        assertEquals(user, engine().login {
            assertEquals("ABCD-1234", it.userCode)
            assertEquals("old-token", session.credential()!!.second)
            assertEquals(0, pollCount)
        })
        assertEquals(listOf(5000L, 5000L, 10000L, 15000L), waits)
        assertEquals(1, currentUserCount)
        assertEquals("new-token", session.credential()!!.second)
        assertEquals(28_900_000L, storage.value!!.expiresAt)
        assertNull(storage.value!!.pending)
    }

    @Test fun failedIdentityKeepsOriginalAccountAndStopsPolling() = runBlocking {
        polls += GitHubDevicePoll.Granted(token)
        identityResult = Result.failure(GitHubAccountException(GitHubAccountProblem.NETWORK))
        expect(GitHubAccountProblem.NETWORK) { engine().login {} }
        assertEquals("old-token", session.credential()!!.second)
        assertEquals(1, pollCount)
    }

    @Test fun expirationDuringWaitNeverMakesAnotherRequest() = runBlocking {
        lifetime = 11
        polls += GitHubDevicePoll.Pending
        polls += GitHubDevicePoll.Pending
        expect(GitHubAccountProblem.DEVICE_EXPIRED) { engine().login {} }
        assertEquals(2, pollCount)
        assertEquals("old-token", session.credential()!!.second)
    }

    @Test fun deniedOrDisabledOrNetworkErrorsKeepOriginalAccount() = runBlocking {
        for (problem in listOf(GitHubAccountProblem.CANCELLED, GitHubAccountProblem.DEVICE_DISABLED, GitHubAccountProblem.NETWORK)) {
            val failedApi = object : GitHubDeviceAuthorizationApi by api {
                override suspend fun pollDeviceCode(clientId: String, deviceCode: String) = Result.failure<GitHubDevicePoll>(GitHubAccountException(problem))
            }
            expect(problem) { GitHubDeviceLogin(failedApi, session, "app", pause = {}).login {} }
            assertEquals("old-token", session.credential()!!.second)
        }
    }

    @Test fun logoutDuringIdentityCannotBeReversedByLateToken() = runBlocking {
        polls += GitHubDevicePoll.Granted(token)
        beforeIdentity = { session.logout() }
        expect(GitHubAccountProblem.SUPERSEDED) { engine().login {} }
        assertNull(session.credential())
    }

    @Test fun newLoginStopsOldPollingAndOldCleanupPreservesNewAttempt() = runBlocking {
        var newer: GitHubOAuthAttempt? = null
        expect(GitHubAccountProblem.SUPERSEDED) {
            engine { newer = session.begin(true) }.login {}
        }
        assertEquals(0, pollCount)
        assertEquals(newer, session.claim(newer!!.state, true))
    }

    @Test fun coroutineCancellationCleansOnlyOwnGenerationAndKeepsAccount(): Unit = runBlocking {
        val waiting = CompletableDeferred<Unit>()
        val job = launch {
            engine { waiting.complete(Unit); awaitCancellation() }.login {}
        }
        waiting.await()
        val oldGeneration = storage.value!!.generation
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertNotEquals(oldGeneration, storage.value!!.generation)
        assertNull(storage.value!!.pending)
        assertEquals("old-token", session.credential()!!.second)
        assertEquals(0, pollCount)
    }

    @Test fun expirationDuringIdentityNeverPublishesCandidate() = runBlocking {
        polls += GitHubDevicePoll.Granted(token)
        beforeIdentity = { time = 901_000 }
        expect(GitHubAccountProblem.DEVICE_EXPIRED) { engine().login {} }
        assertEquals("old-token", session.credential()!!.second)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun deadlineCancelsSuspendedIdentityRequestAndKeepsOldAccount() = runTest {
        lifetime = 10
        polls += GitHubDevicePoll.Granted(token)
        var cancelled = false
        beforeIdentity = { try { awaitCancellation() } finally { cancelled = true } }
        val timed = GitHubDeviceLogin(api, session, "app", elapsed = { testScheduler.currentTime }, pause = { delay(it) })
        expect(GitHubAccountProblem.DEVICE_EXPIRED) { timed.login {} }
        assertTrue(cancelled)
        assertEquals(10_000L, testScheduler.currentTime)
        assertEquals("old-token", session.credential()!!.second)
    }

    @Test fun missingScopeAndExpiredAccessTokenCannotCommit() = runBlocking {
        for (candidate in listOf(token.copy(scope = "read:user"), token.copy(expires_in = 0))) {
            polls += GitHubDevicePoll.Granted(candidate)
            expect(if (candidate.expires_in == 0L) GitHubAccountProblem.RESPONSE else GitHubAccountProblem.SCOPE) { engine().login {} }
            assertEquals("old-token", session.credential()!!.second)
        }
    }
}
