package com.kiyori.integration.ai.github

import android.net.Uri
import com.ai.assistance.operit.data.api.GitHubAccessTokenResponse
import com.ai.assistance.operit.data.api.GitHubApiService
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.ai.assistance.operit.data.preferences.GitHubUser
import com.kiyori.feature.github.GitHubOAuthCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.*

class GitHubOAuthCoordinatorTest {
    private val auth = mock<GitHubAuthPreferences>()
    private val api = mock<GitHubApiService>()
    private val coordinator = GitHubOAuthCoordinator(auth, api)
    private val attempt = GitHubOAuthAttempt("expected", "verifier", 100, true)
    private val user = GitHubUser(9, "candidate-user", avatarUrl = "")
    private val scope = GitHubOAuthPolicy.REQUIRED_SCOPE
    private fun uri(state: List<String> = listOf("expected"), code: List<String> = listOf("code"), error: List<String> = emptyList(), url: String = "kiyori://github-oauth-callback"): Uri {
        val uri = mock<Uri>()
        whenever(uri.toString()).thenReturn(url)
        whenever(uri.getQueryParameters("state")).thenReturn(state)
        whenever(uri.getQueryParameters("code")).thenReturn(code)
        whenever(uri.getQueryParameters("error")).thenReturn(error)
        return uri
    }
    private suspend fun ready() {
        whenever(auth.claimOAuth("expected", true)).thenReturn(attempt)
        whenever(api.getAccessToken("code", "verifier")).thenReturn(Result.success(GitHubAccessTokenResponse("candidate", "bearer", scope)))
        whenever(api.getCurrentUser("candidate")).thenReturn(Result.success(user))
    }

    @Test fun successfulLoginValidatesCandidateBeforeSingleCommit() = runBlocking {
        ready()
        assertEquals(user, coordinator.completeExternalLogin(uri()).getOrThrow())
        inOrder(auth, api) {
            verify(auth).claimOAuth("expected", true)
            verify(api).getAccessToken("code", "verifier")
            verify(api).getCurrentUser("candidate")
            verify(auth).commitOAuth("expected", "candidate", "bearer", scope, user, null, GitHubCredentialKind.OAUTH)
        }
    }

    @Test fun failedIdentityVerificationNeverWritesCandidate() = runBlocking {
        ready()
        whenever(api.getCurrentUser("candidate")).thenReturn(Result.failure(GitHubAccountException(GitHubAccountProblem.NETWORK)))
        assertTrue(coordinator.completeExternalLogin(uri()).isFailure)
        verify(auth, never()).commitOAuth(any(), any(), any(), any(), any(), anyOrNull(), any())
    }

    @Test fun malformedAndDuplicateStateNeverConsumeAttempt() = runBlocking {
        listOf(uri(state = emptyList()), uri(state = listOf("expected", "evil")), uri(url = "kiyori://github-oauth-callback/path")).forEach {
            assertEquals(GitHubAccountProblem.CALLBACK, (coordinator.completeExternalLogin(it).exceptionOrNull() as GitHubAccountException).problem)
        }
        verifyNoInteractions(auth, api)
    }

    @Test fun denialAndDuplicateCodeNeverExchangeToken(): Unit = runBlocking {
        ready()
        assertEquals(GitHubAccountProblem.CANCELLED, (coordinator.completeExternalLogin(uri(error = listOf("access_denied"))).exceptionOrNull() as GitHubAccountException).problem)
        assertEquals(GitHubAccountProblem.CALLBACK, (coordinator.completeExternalLogin(uri(code = listOf("code", "other"))).exceptionOrNull() as GitHubAccountException).problem)
        verify(api, never()).getAccessToken(any(), any())
    }

    @Test fun missingOrExpiredStateCannotReachNetwork() = runBlocking {
        whenever(auth.claimOAuth("expected", true)).thenAnswer { throw GitHubAccountException(GitHubAccountProblem.CALLBACK) }
        assertTrue(coordinator.completeExternalLogin(uri()).isFailure)
        verifyNoInteractions(api)
    }

    @Test fun cancellationPropagatesAndNeverCommits() = runBlocking {
        ready()
        whenever(api.getCurrentUser("candidate")).thenThrow(CancellationException())
        try { coordinator.completeExternalLogin(uri()); fail() } catch (_: CancellationException) { }
        verify(auth, never()).commitOAuth(any(), any(), any(), any(), any(), anyOrNull(), any())
    }

    @Test fun expiredTokenResponseCannotCommit() = runBlocking {
        ready()
        whenever(api.getAccessToken("code", "verifier")).thenReturn(Result.success(GitHubAccessTokenResponse("candidate", "bearer", scope, 0)))
        assertTrue(coordinator.completeExternalLogin(uri()).isFailure)
        verify(auth, never()).commitOAuth(any(), any(), any(), any(), any(), anyOrNull(), any())
    }

    @Test fun personalTokenWorksWithoutOAuthConfigurationButRequiresVerification(): Unit = runBlocking {
        val token = "ghp_" + "a".repeat(36)
        whenever(auth.beginTokenLogin()).thenReturn(attempt)
        whenever(api.verifyPersonalToken(token)).thenReturn(Result.success(user to scope))
        assertEquals(user, coordinator.loginWithPersonalToken(" $token ").getOrThrow())
        verify(auth).commitOAuth("expected", token, "bearer", scope, user, null, GitHubCredentialKind.PERSONAL_TOKEN)
        verify(api, never()).getAccessToken(any(), any())
    }

    @Test fun invalidPersonalTokenAndFailedVerificationNeverCommit() = runBlocking {
        assertTrue(coordinator.loginWithPersonalToken("github_pat_fine_grained").isFailure)
        verifyNoInteractions(auth, api)
        val token = "ghp_" + "a".repeat(36)
        whenever(auth.beginTokenLogin()).thenReturn(attempt)
        whenever(api.verifyPersonalToken(token)).thenReturn(Result.failure(GitHubAccountException(GitHubAccountProblem.SCOPE)))
        assertTrue(coordinator.loginWithPersonalToken(token).isFailure)
        verify(auth, never()).commitOAuth(any(), any(), any(), any(), any(), anyOrNull(), any())
    }
}
