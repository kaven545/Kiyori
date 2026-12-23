package com.kiyori.integration.ai.accounts

import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.engine.ipc.antigravity.Result
import com.kiyori.platform.engines.HostRuntimeProxyRelay
import org.junit.Assert.*
import org.junit.Test

class AntigravityAccountTest {
    @Test fun proxyRequiresOwnSecretGoogleHostAndTlsPort() {
        val auth = "Basic fixture"
        fun parse(host: String, credential: String = auth) = HostRuntimeProxyRelay.parseAndValidateConnectTarget(
            "CONNECT $host HTTP/1.1\r\nHost: $host\r\nProxy-Authorization: $credential\r\n\r\n",
            auth, HostRuntimeProxyRelay.ANTIGRAVITY_TARGETS,
        )
        assertEquals("oauth2.googleapis.com" to 443, parse("oauth2.googleapis.com:443"))
        assertEquals("daily-cloudcode-pa.googleapis.com" to 443, parse("daily-cloudcode-pa.googleapis.com:443"))
        assertNull(parse("oauth2.googleapis.com:443", "Basic wrong"))
        assertNull(parse("oauth2.googleapis.com.evil.test:443"))
        assertNull(parse("oauth2.googleapis.com:80"))
        assertNull(parse("api.openai.com:443"))
        assertFalse("oauth2.googleapis.com:443" in HostRuntimeProxyRelay.DEFAULT_ALLOWED_TARGETS)
    }

    @Test fun diagnosticsExcludeChallengeAndAuthenticationDetails() {
        val url = "https://accounts.google.com/?state=private"
        val state = AntigravityOverview(Report(busy = true, url = url))
        assertEquals("等待授权", state.summary)
        assertFalse(state.diagnostic().contains("private"))
        assertFalse(state.toString().contains("private"))
        assertFalse(state.connected)
    }

    @Test fun connectionFailureInvalidatesPreviousSuccess() {
        val success = Report(mapOf(Step.LOGIN to Check(Result.PASSED)))
        assertTrue(AntigravityOverview(success).connected)
        assertFalse(AntigravityOverview(success, failure = "失去连接").connected)
    }
}
