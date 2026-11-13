package com.kiyori.integration.ai.github

import com.ai.assistance.operit.data.api.GitHubAccessTokenResponse
import com.ai.assistance.operit.data.preferences.GitHubUser
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GitHubDeviceLoginSessionTest {
    private class Fixture(scope: CoroutineScope, private val elapsed: () -> Long) {
        val oldUser = GitHubUser(1, "old", avatarUrl = "")
        val newUser = GitHubUser(2, "new", avatarUrl = "")
        var record = GitHubAccountRecord(token = "old-token", scope = "user,repo", user = oldUser)
        val account = GitHubAccountSession(object : GitHubAccountStorage {
            override fun read() = record
            override fun write(record: GitHubAccountRecord) { this@Fixture.record = record }
        })
        val login = GitHubDeviceLoginSession(scope)
        val responses = Channel<Result<GitHubDevicePoll>>(Channel.UNLIMITED)
        var requests = 0
        var polls = 0
        var cancelledRequests = 0
        var lifetime = 900L
        var identity: suspend () -> GitHubUser = { newUser }
        val api = object : GitHubDeviceAuthorizationApi {
            override suspend fun requestDeviceCode(clientId: String): Result<GitHubDeviceAuthorization> {
                requests++
                return Result.success(GitHubDeviceAuthorization("private-device-code",
                    GitHubDeviceChallenge("ABCD-1234", "https://github.com/login/device", lifetime), 5))
            }
            override suspend fun pollDeviceCode(clientId: String, deviceCode: String): Result<GitHubDevicePoll> {
                polls++
                return try { responses.receive() }
                catch (cancelled: CancellationException) { cancelledRequests++; throw cancelled }
            }
            override suspend fun currentUser(token: String) = Result.success(identity())
        }
        suspend fun start() = login.start { GitHubDeviceLogin(api, account, "public-app", elapsed = elapsed).login(it) }
        suspend fun grant() = responses.send(Result.success(GitHubDevicePoll.Granted(
            GitHubAccessTokenResponse("new-token", "bearer", "user,repo"))))
    }

    @Test fun uiDisposalAndReentryKeepSameChallengeAndCommitAfterWebsiteApproval() = runTest {
        val f = Fixture(backgroundScope) { testScheduler.currentTime }
        val uiScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        uiScope.launch { f.start(); f.login.state.collect() }
        runCurrent()
        val challenge = f.login.state.value.challenge
        assertNotNull(challenge)

        // 模拟默认浏览器切走设置：取消整个 UI scope，账号任务必须继续。
        uiScope.cancel()
        advanceTimeBy(5000)
        runCurrent()
        assertEquals(1, f.polls)
        assertTrue(f.login.state.value.running)
        val snapshots = mutableListOf<GitHubDeviceLoginState>()
        backgroundScope.launch { f.login.state.collect { snapshots += it } }
        f.start()
        runCurrent()
        assertEquals(challenge, snapshots.last().challenge)
        assertEquals(1, f.requests)

        f.grant()
        runCurrent()
        assertEquals("new-token", f.account.credential()!!.second)
        assertEquals(f.newUser, f.account.state.value.user)
        assertTrue(snapshots.last().completed)
        assertFalse(snapshots.last().running)
        assertNull(snapshots.last().challenge)
    }

    @Test fun repeatedStartWhileRequestingCodeDoesNotLaunchSecondLogin() = runTest {
        val f = Fixture(backgroundScope) { testScheduler.currentTime }
        f.start()
        f.start()
        runCurrent()
        f.start()
        runCurrent()
        assertEquals(1, f.requests)
        assertEquals(0, f.polls)
    }

    @Test fun explicitCancelStopsInFlightPollingAndPreservesOriginalAccount() = runTest {
        val f = Fixture(backgroundScope) { testScheduler.currentTime }
        f.start(); runCurrent()
        advanceTimeBy(5000); runCurrent()
        f.login.cancel()
        f.grant()
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, f.polls)
        assertEquals(1, f.cancelledRequests)
        assertEquals("old-token", f.account.credential()!!.second)
        assertEquals(GitHubDeviceLoginState(), f.login.state.value)
    }

    @Test fun cancelDuringIdentityVerificationCannotCommitLateCandidate() = runTest {
        val f = Fixture(backgroundScope) { testScheduler.currentTime }
        val identity = CompletableDeferred<GitHubUser>()
        var verifying = false
        f.identity = { verifying = true; identity.await() }
        f.start(); runCurrent(); f.grant()
        advanceTimeBy(5000); runCurrent()
        assertTrue(verifying)
        f.login.cancel()
        identity.complete(f.newUser)
        runCurrent()
        assertEquals("old-token", f.account.credential()!!.second)
        assertFalse(f.login.state.value.completed)
    }

    @Test fun failureClearsChallengeAndRequiresExplicitRestart() = runTest {
        val f = Fixture(backgroundScope) { testScheduler.currentTime }
        f.start(); runCurrent()
        f.responses.send(Result.failure(GitHubAccountException(GitHubAccountProblem.NETWORK)))
        advanceTimeBy(5000); runCurrent()
        assertEquals(GitHubAccountProblem.NETWORK, f.login.state.value.problem)
        assertFalse(f.login.state.value.running)
        assertNull(f.login.state.value.challenge)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, f.requests)
        assertEquals("old-token", f.account.credential()!!.second)
        f.start(); runCurrent()
        assertEquals(2, f.requests)
        assertNull(f.login.state.value.problem)
        assertNotNull(f.login.state.value.challenge)
    }

    @Test fun expirationStillStopsDetachedSessionAndClearsCode() = runTest {
        val f = Fixture(backgroundScope) { testScheduler.currentTime }
        f.lifetime = 6
        f.start(); runCurrent()
        f.responses.send(Result.success(GitHubDevicePoll.Pending))
        advanceTimeBy(6000); runCurrent()
        assertEquals(GitHubAccountProblem.DEVICE_EXPIRED, f.login.state.value.problem)
        assertNull(f.login.state.value.challenge)
        assertEquals(1, f.polls)
        assertEquals("old-token", f.account.credential()!!.second)
    }

    @Test fun cancelWaitsForOldCleanupBeforeStartingReplacement() = runTest {
        val login = GitHubDeviceLoginSession(backgroundScope)
        val first = GitHubDeviceChallenge("ABCD-1234", "https://github.com/login/device", 900)
        val replacement = first.copy(userCode = "EFGH-5678")
        var cleaned = false
        login.start { onChallenge ->
            try { onChallenge(first); awaitCancellation() }
            finally { withContext(NonCancellable) { delay(1000); cleaned = true } }
        }
        runCurrent()
        val cancel = launch { login.cancel() }
        runCurrent()
        val restart = launch {
            login.start { onChallenge ->
                assertTrue(cleaned)
                onChallenge(replacement)
                awaitCancellation()
            }
        }
        runCurrent()
        assertFalse(restart.isCompleted)
        advanceTimeBy(1000); runCurrent()
        cancel.join(); restart.join()
        assertTrue(login.state.value.running)
        assertEquals(replacement, login.state.value.challenge)
    }

    @Test fun supersededLoginCannotOverwriteNewExternalAttempt() = runTest {
        val f = Fixture(backgroundScope) { testScheduler.currentTime }
        f.start(); runCurrent()
        val external = f.account.begin(true)
        advanceTimeBy(5000); runCurrent()
        assertEquals(GitHubAccountProblem.SUPERSEDED, f.login.state.value.problem)
        assertEquals(external, f.account.claim(external.state, true))
        assertEquals(0, f.polls)
        assertEquals("old-token", f.account.credential()!!.second)
    }
}
