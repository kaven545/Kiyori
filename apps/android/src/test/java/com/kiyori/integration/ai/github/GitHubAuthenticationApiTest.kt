package com.kiyori.integration.ai.github

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
        server.enqueue(MockResponse().setHeadersDelay(5, TimeUnit.SECONDS).setBody("{}"))
        val job = async { exchange() }
        withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)) }
        job.cancelAndJoin()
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
