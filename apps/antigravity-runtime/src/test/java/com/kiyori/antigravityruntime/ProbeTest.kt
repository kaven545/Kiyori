package com.kiyori.antigravityruntime

import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.engine.ipc.antigravity.Result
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
        override suspend fun handshake(requireSession: Boolean) {
            if (requireSession) {
                sessions++
                if (failSession) throw IllegalStateException("private information")
            }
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
}
