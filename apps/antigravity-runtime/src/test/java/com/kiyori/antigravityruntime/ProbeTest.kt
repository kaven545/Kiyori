package com.kiyori.antigravityruntime

import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.engine.ipc.antigravity.Result
import com.kiyori.platform.engines.acp.AcpAgentCapabilities
import com.kiyori.platform.engines.acp.AcpSessionInfo
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProbeTest {
    @get:Rule val dir = TemporaryFolder()
    private val marker get() = File(dir.root, "marker")
    private val cli = object : Cli {
        var loggedIn = false
        var failSession = false
        var sessions = 0
        var interrupted = false
        var submissions = 0
        override suspend fun logout() { loggedIn = false }
        override suspend fun version() {}
        override suspend fun signedIn() = loggedIn
        override suspend fun handshake(requireSession: Boolean): AcpHandshakeEvidence {
            val caps = AcpAgentCapabilities(
                protocolVersion = 1,
                loadSession = true,
                resumeSession = false,
                promptImage = false,
                promptAudio = false,
                promptEmbeddedContext = false,
                agentName = "antigravity",
                agentVersion = "test",
            )
            if (requireSession) {
                sessions++
                if (failSession) throw IllegalStateException("private information")
                return AcpHandshakeEvidence(caps, AcpSessionInfo(sessionId = "s-$sessions"))
            }
            return AcpHandshakeEvidence(caps, null)
        }
        override suspend fun login(answer: suspend (String) -> String) {
            submissions++
            loggedIn = answer("https://accounts.google.com/?test") == "accepted"
            if (interrupted) throw java.io.InterruptedIOException()
        }
    }

    private fun check(process: String, code: String? = null): Report = runBlocking {
        var result = Report()
        Probe(cli, "test", process, marker).check({ result = it }, login = if (code == null) null else ({ code }))
        assertFalse(result.busy)
        assertNull(result.url)
        result
    }

    @Test fun persistenceRequiresFreshProcessAndSession() {
        assertTrue(check("a").canLogin)
        assertEquals(Result.ACTION, check("a", "accepted")[Step.PERSISTENCE].result)
        assertEquals("a", marker.readText())
        assertEquals(Result.ACTION, check("a")[Step.PERSISTENCE].result)
        assertEquals(Result.PASSED, check("b")[Step.PERSISTENCE].result)
        assertEquals(3, cli.sessions)
    }

    @Test fun staleMarkerDoesNotAuthenticate() {
        marker.writeText("old")
        val report = check("new")
        assertTrue(report.canLogin)
        assertEquals(Result.FAILED, report[Step.PERSISTENCE].result)
        assertFalse(marker.exists())
        assertEquals(0, cli.sessions)
    }

    @Test fun successfulLoginExitDoesNotReplaceStatusCheck() {
        val report = check("a", "invalid")
        assertEquals(Result.FAILED, report[Step.LOGIN].result)
        assertFalse(marker.exists())
    }

    @Test fun rejectedSessionCannotPassOrExposeRawError() {
        cli.loggedIn = true
        cli.failSession = true
        val report = check("a")
        assertEquals(Result.FAILED, report[Step.LOGIN].result)
        assertFalse(report.toString().contains("private information"))
        assertFalse(marker.exists())
    }

    @Test fun interruptAfterSubmissionChecksStatusButNeverResendsCode() {
        cli.interrupted = true
        assertEquals(Result.PASSED, check("a", "accepted")[Step.LOGIN].result)
        assertEquals(1, cli.submissions)
        assertEquals(1, cli.sessions)
    }

    @Test fun interruptedExchangeWithoutCredentialsStaysFailed() {
        cli.interrupted = true
        val error = check("a", "rejected")[Step.LOGIN]
        assertEquals(Result.FAILED, error.result)
        assertTrue(error.detail.contains("InterruptedIOException"))
        assertEquals(1, cli.submissions)
        assertEquals(0, cli.sessions)
    }

    @Test fun logoutClearsMarkerAndRechecksOfficialStatus() = runBlocking {
        cli.loggedIn = true
        marker.writeText("old")
        var report = Report()
        Probe(cli, "test", "new", marker).check({ report = it }, logout = true)
        assertTrue(report.canLogin)
        assertFalse(marker.exists())
        assertFalse(cli.loggedIn)
    }

    @Test fun failedMarkerCleanupCannotKeepAnOldGrantAlive() = runBlocking {
        val store = AntigravityIdentityStore(File(dir.root, "identity.json"))
        assertTrue(marker.mkdir())
        val child = File(marker, "keep").apply { writeText("fixture") }
        for (logout in listOf(true, false)) {
            cli.loggedIn = logout
            val previous = store.recordVerifiedSignIn(freshLogin = true)
            var report = Report()
            Probe(cli, "test", "new", marker, store).check({ report = it }, logout = logout)
            assertEquals(Result.FAILED, report[Step.LOGIN].result)
            assertEquals("fixture", child.readText())
            val after = store.read()
            assertFalse(after.signedInVerified)
            assertEquals(previous.grantEpoch + 1L, after.grantEpoch)
            assertNotEquals(previous.registrationId, after.registrationId)
        }
    }

    @Test fun googleUrlAndSingleLineCodeOnly() {
        val allowed = "https://accounts.google.com/o/oauth2/v2/auth?client_id=sample"
        assertEquals(allowed, LoginInput.challenge("Open: $allowed"))
        for (url in listOf("https://accounts.google.com.attacker.invalid/?x", "http://accounts.google.com/?x",
            "https://accounts.google.com@invalid.invalid/?x", "https://accounts.google.com:9999/?x")) {
            assertThrows(ProbeFailure::class.java) { LoginInput.challenge(url) }
        }
        assertTrue(LoginInput.validCode("4/abc-123_456"))
        for (invalid in listOf("", "a\nb", "a\rb", "x".repeat(4096), allowed)) {
            assertFalse(LoginInput.validCode(invalid))
        }
    }

    @Test fun identityStorePreservesEpochOnPlainCheckAndRotatesOnLoginOrLogout() {
        val store = AntigravityIdentityStore(File(dir.root, "identity.json"))
        val initial = store.read()
        assertFalse(initial.signedInVerified)
        assertEquals(0L, initial.grantEpoch)

        val firstVerified = store.recordVerifiedSignIn(freshLogin = false, nowMillis = 1000L)
        assertTrue(firstVerified.signedInVerified)
        assertEquals(1L, firstVerified.grantEpoch)
        assertEquals(initial.installationId, firstVerified.installationId)

        // Plain re-check keeps exact registrationId & grantEpoch
        val rechecked = store.recordVerifiedSignIn(freshLogin = false, nowMillis = 2000L)
        assertEquals(firstVerified.registrationId, rechecked.registrationId)
        assertEquals(1L, rechecked.grantEpoch)

        // Logout invalidates and increments epoch
        val loggedOut = store.recordSignedOut(nowMillis = 3000L)
        assertFalse(loggedOut.signedInVerified)
        assertEquals(2L, loggedOut.grantEpoch)
        assertNotEquals(firstVerified.registrationId, loggedOut.registrationId)

        // Fresh login rotates registrationId & increments epoch
        val freshLogin = store.recordVerifiedSignIn(freshLogin = true, nowMillis = 4000L)
        assertTrue(freshLogin.signedInVerified)
        assertEquals(3L, freshLogin.grantEpoch)
        assertNotEquals(loggedOut.registrationId, freshLogin.registrationId)
    }

    @Test fun quotaCanOverlapOnlyOneTurnAndNeverAnAccountChange() {
        val owner = AntigravityCoordinator
        val turn = owner.tryAcquire("turn", AntigravityCoordinator.LeaseKind.TURN_SESSION)!!
        val quota = owner.tryAcquire("usage", AntigravityCoordinator.LeaseKind.QUOTA_READ)!!
        try {
            assertNull(owner.tryAcquire("another", AntigravityCoordinator.LeaseKind.QUOTA_READ))
            assertNull(owner.tryAcquire("login", AntigravityCoordinator.LeaseKind.ACCOUNT_OPERATION))
            assertFalse(owner.release(quota.copy()))
            assertTrue(owner.release(turn))
            assertNull(owner.tryAcquire("catalog", AntigravityCoordinator.LeaseKind.CATALOG_PROBE))
            val next = owner.tryAcquire("next", AntigravityCoordinator.LeaseKind.TURN_SESSION)!!
            assertTrue(owner.release(next))
        } finally {
            owner.release(turn)
            assertTrue(owner.release(quota))
        }
    }

    @Test fun coordinatorEnforcesSingleExclusiveLeaseAcrossServices() {
        val lease1 = AntigravityCoordinator.tryAcquire("op1", AntigravityCoordinator.LeaseKind.ACCOUNT_OPERATION)
        assertNotNull(lease1)
        try {
            assertNull(AntigravityCoordinator.tryAcquire("op2", AntigravityCoordinator.LeaseKind.CATALOG_PROBE))
            assertNull(AntigravityCoordinator.tryAcquire("op3", AntigravityCoordinator.LeaseKind.TURN_SESSION))
        } finally {
            assertTrue(AntigravityCoordinator.release(lease1!!))
        }
        val lease2 = AntigravityCoordinator.tryAcquire("op4", AntigravityCoordinator.LeaseKind.TURN_SESSION)
        assertNotNull(lease2)
        assertTrue(AntigravityCoordinator.release(lease2!!))
    }
}
