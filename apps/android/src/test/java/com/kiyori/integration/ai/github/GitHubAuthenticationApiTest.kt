package com.kiyori.integration.ai.github

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class GitHubAuthenticationApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: GitHubAuthenticationApi
    @Before fun setup() {
        server = MockWebServer(); server.start()
        api = GitHubAuthenticationApi(OkHttpClient(), server.url("/oauth").toString().trimEnd('/'), server.url("/").toString().trimEnd('/'))
    }
    @After fun close() { server.shutdown() }
    private suspend fun exchange() = api.exchangeCode("one-use-code", "private-verifier", "app-id", "private-secret", GitHubOAuthPolicy.REDIRECT_URI)
    private fun problem(result: Result<*>): GitHubAccountProblem = (result.exceptionOrNull() as GitHubAccountException).problem

    @Test fun deviceRequestUsesPublicIdAndSpaceSeparatedScopesWithoutSecret() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"device_code":"0123456789012345678901234567890123456789","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device","expires_in":900,"interval":5}"""))
        val authorization = api.requestDeviceCode("public-app").getOrThrow()
        assertEquals(900L, authorization.challenge.expiresIn)
        val request = server.takeRequest()
        assertEquals("/device/code", request.path)
        assertEquals("POST", request.method)
        val body = request.body.readUtf8()
        assertTrue(body.contains("client_id=public-app"))
        assertTrue(body.contains("scope=notifications%20public_repo%20user%3Aemail%20read%3Auser") || body.contains("scope=notifications+public_repo+user%3Aemail+read%3Auser"))
        assertFalse(body.contains("client_secret"))
        assertNull(request.getHeader("Authorization"))
        assertFalse(authorization.toString().contains("0123456789"))
    }

    @Test fun devicePollRecognizesPendingSlowDownAndGrantedIncludingHttp400() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"authorization_pending"}"""))
        server.enqueue(MockResponse().setBody("""{"error":"slow_down","interval":10}"""))
        server.enqueue(MockResponse().setBody("""{"access_token":"candidate","token_type":"bearer","scope":"repo,user"}"""))
        assertEquals(GitHubDevicePoll.Pending, api.pollDeviceCode("app", "private-code").getOrThrow())
        assertEquals(GitHubDevicePoll.SlowDown(10), api.pollDeviceCode("app", "private-code").getOrThrow())
        assertTrue(api.pollDeviceCode("app", "private-code").getOrThrow() is GitHubDevicePoll.Granted)
        repeat(3) {
            val request = server.takeRequest()
            assertEquals("/oauth/access_token", request.path)
            val body = request.body.readUtf8()
            assertTrue(body.contains("device_code=private-code"))
            assertTrue(body.contains("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code"))
            assertFalse(body.contains("client_secret"))
        }
    }

    @Test fun deviceErrorsAreTerminalAndDoNotLeakServerDescriptions() = runBlocking {
        for ((error, expected) in mapOf("access_denied" to GitHubAccountProblem.CANCELLED,
            "expired_token" to GitHubAccountProblem.DEVICE_EXPIRED, "device_flow_disabled" to GitHubAccountProblem.DEVICE_DISABLED,
            "incorrect_client_credentials" to GitHubAccountProblem.CONFIGURATION, "incorrect_device_code" to GitHubAccountProblem.CALLBACK)) {
            server.enqueue(MockResponse().setBody("""{"error":"$error","error_description":"private-code"}"""))
            val result = api.pollDeviceCode("app", "private-code")
            assertEquals(expected, problem(result))
            assertFalse(result.exceptionOrNull()!!.message!!.contains("private-code"))
            server.takeRequest()
        }
    }

    @Test fun deviceRejectsUntrustedVerificationAddressAndMalformedLifetimes() = runBlocking {
        for ((uri, expiry, interval) in listOf(Triple("https://evil.example/login/device", "900", "5"),
            Triple("https://github.com/login/device", "0", "5"), Triple("https://github.com/login/device", "900", "-1"))) {
            server.enqueue(MockResponse().setBody("""{"device_code":"0123456789012345678901234567890123456789","user_code":"ABCD-1234","verification_uri":"$uri","expires_in":$expiry,"interval":$interval}"""))
            assertEquals(GitHubAccountProblem.RESPONSE, problem(api.requestDeviceCode("app")))
            server.takeRequest()
        }
    }

    @Test fun deviceSuccessStillRequiresBearerAndServerGrantedScope() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"access_token":"candidate","token_type":"bearer","scope":"read:user"}"""))
        assertEquals(GitHubAccountProblem.SCOPE, problem(api.pollDeviceCode("app", "code")))
        server.enqueue(MockResponse().setBody("""{"access_token":"candidate","token_type":"mac","scope":"repo,user"}"""))
        assertEquals(GitHubAccountProblem.RESPONSE, problem(api.pollDeviceCode("app", "code")))
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"access_token":"candidate","token_type":"bearer","scope":"repo,user"}"""))
        assertEquals(GitHubAccountProblem.RESPONSE, problem(api.pollDeviceCode("app", "code")))
    }

    @Test fun exchangeUsesPkceRedirectAndFormWithoutAuthorizationHeader() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"access_token":"candidate","token_type":"bearer","scope":"user,repo","expires_in":28800}"""))
        val result = exchange().getOrThrow()
        assertEquals(28800L, result.expires_in)
        val request = server.takeRequest()
        assertEquals("POST", request.method); assertEquals("/oauth/access_token", request.path)
        assertNull(request.getHeader("Authorization")); assertEquals("application/json", request.getHeader("Accept"))
        val form = request.body.readUtf8()
        assertTrue(form.contains("code_verifier=private-verifier")); assertTrue(form.contains("code=one-use-code"))
        assertTrue(form.contains("redirect_uri=kiyori%3A%2F%2Fgithub-oauth-callback"))
        assertFalse(result.toString().contains("candidate"))
    }

    @Test fun currentUserUsesCandidateTokenExplicitly() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"id":2,"login":"new-user","avatar_url":"https://avatars.githubusercontent.com/u/2"}"""))
        assertEquals("new-user", api.currentUser("candidate").getOrThrow().login)
        assertEquals("Bearer candidate", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun oauthHttp200ErrorIsClassifiedWithoutRawDescription() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"error":"bad_verification_code","error_description":"private-secret one-use-code"}"""))
        val result = exchange(); assertEquals(GitHubAccountProblem.CALLBACK, problem(result))
        assertFalse(result.exceptionOrNull().toString().contains("private-secret"))
    }

    @Test fun missingScopesAndBlankTokenCannotBecomeCredentials() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"access_token":"candidate","token_type":"bearer","scope":"read:user"}"""))
        assertEquals(GitHubAccountProblem.SCOPE, problem(exchange()))
        server.enqueue(MockResponse().setBody("""{"access_token":"","token_type":"bearer","scope":"user,repo"}"""))
        assertEquals(GitHubAccountProblem.RESPONSE, problem(exchange()))
    }

    @Test fun malformedSensitiveResponseIsSanitized() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"access_token":"private-secret","token_type": {}}"""))
        val error = exchange().exceptionOrNull()!!
        assertEquals(GitHubAccountProblem.RESPONSE, (error as GitHubAccountException).problem)
        assertFalse(error.stackTraceToString().contains("private-secret")); assertNull(error.cause)
    }

    @Test fun unauthorizedRateLimitAndPermissionFailureRemainDistinct() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("private-secret"))
        assertEquals(GitHubAccountProblem.UNAUTHORIZED, problem(api.currentUser("candidate")))
        server.enqueue(MockResponse().setResponseCode(403).setHeader("X-RateLimit-Remaining", "0"))
        assertEquals(GitHubAccountProblem.RATE_LIMIT, problem(api.currentUser("candidate")))
        server.enqueue(MockResponse().setResponseCode(403))
        assertEquals(GitHubAccountProblem.SCOPE, problem(api.currentUser("candidate")))
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(GitHubAccountProblem.RATE_LIMIT, problem(api.currentUser("candidate")))
    }

    @Test fun serverFailureAndRedirectDoNotReplayCode() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(GitHubAccountProblem.SERVER, problem(exchange()))
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", server.url("/unexpected")))
        assertEquals(GitHubAccountProblem.RESPONSE, problem(exchange()))
        assertEquals(2, server.requestCount)
    }

    @Test fun emptyInvalidAndOversizedProfilesFailExplicitly() = runBlocking {
        server.enqueue(MockResponse().setBody(""))
        assertEquals(GitHubAccountProblem.RESPONSE, problem(api.currentUser("candidate")))
        server.enqueue(MockResponse().setBody("""{"id":0,"login":"invalid","avatar_url":""}"""))
        assertEquals(GitHubAccountProblem.RESPONSE, problem(api.currentUser("candidate")))
        server.enqueue(MockResponse().setBody("x".repeat(131_073)))
        assertEquals(GitHubAccountProblem.RESPONSE, problem(api.currentUser("candidate")))
    }

    @Test fun cancellationCancelsRequestWithoutSuccessOrRetry() = runBlocking {
        // 固定响应延迟会与 MockWebServer 的关闭等待竞争；无响应连接应由真实取消释放。
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val job = async { exchange() }
        withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)) }
        withTimeout(3000) { job.cancelAndJoin() }
        assertTrue(job.isCancelled); assertEquals(1, server.requestCount)
    }

    @Test fun personalTokenScopesComeOnlyFromGitHubResponseHeaders() = runBlocking {
        val body = """{"id":3,"login":"classic-user","avatar_url":""}"""
        server.enqueue(MockResponse().setBody(body).setHeader("X-OAuth-Scopes", "notifications,public_repo,user:email,read:user"))
        assertEquals("classic-user", api.verifyPersonalToken("candidate").getOrThrow().first.login)
        assertEquals("Bearer candidate", server.takeRequest().getHeader("Authorization"))
        server.enqueue(MockResponse().setBody(body))
        assertEquals(GitHubAccountProblem.SCOPE, problem(api.verifyPersonalToken("candidate")))
        server.enqueue(MockResponse().setBody(body).setHeader("X-OAuth-Scopes", "read:user"))
        assertEquals(GitHubAccountProblem.SCOPE, problem(api.verifyPersonalToken("candidate")))
    }
}
