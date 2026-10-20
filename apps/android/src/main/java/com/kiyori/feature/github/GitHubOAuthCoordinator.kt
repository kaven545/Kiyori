package com.kiyori.feature.github

import android.content.Context
import android.net.Uri
import com.ai.assistance.operit.data.api.GitHubApiService
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.ai.assistance.operit.data.preferences.GitHubUser
import com.kiyori.integration.ai.github.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class GitHubAuthorization(val url: String, val state: String) {
    override fun toString() = "GitHubAuthorization([redacted])"
}

class GitHubOAuthCoordinator internal constructor(
    private val githubAuth: GitHubAuthPreferences,
    private val api: GitHubApiService,
) {
    constructor(context: Context) : this(GitHubAuthPreferences.getInstance(context.applicationContext), GitHubApiService(context.applicationContext))

    internal suspend fun begin(external: Boolean): GitHubAuthorization {
        val attempt = githubAuth.beginOAuth(external)
        return GitHubAuthorization(githubAuth.getAuthorizationUrl(attempt), attempt.state)
    }

    suspend fun cancel(state: String? = null) = githubAuth.cancelPendingOAuth(state)
    suspend fun loginWithDevice(onChallenge: suspend (GitHubDeviceChallenge) -> Unit): Result<GitHubUser> = safely {
        githubAuth.loginWithDevice(api.authenticationApi, onChallenge)
    }
    suspend fun createExternalAuthorizationUrl(): String = begin(external = true).url
    suspend fun loginWithPersonalToken(raw: String): Result<GitHubUser> = safely {
        val token = GitHubOAuthPolicy.personalToken(raw)
        val attempt = githubAuth.beginTokenLogin()
        val (user, granted) = api.verifyPersonalToken(token).getOrThrow()
        currentCoroutineContext().ensureActive()
        githubAuth.commitOAuth(attempt.state, token, "bearer", granted, user, null, GitHubCredentialKind.PERSONAL_TOKEN)
        user
    }
    suspend fun completeExternalLogin(uri: Uri): Result<GitHubUser> = complete(uri, external = true)
    internal suspend fun completeEmbeddedLogin(uri: Uri, expectedState: String): Result<GitHubUser> =
        complete(uri, external = false, expectedState = expectedState)

    private suspend fun complete(uri: Uri, external: Boolean, expectedState: String? = null): Result<GitHubUser> = safely {
        if (!GitHubAuthPreferences.isOAuthRedirectUri(uri)) throw GitHubAccountException(GitHubAccountProblem.CALLBACK)
        // 拒绝重复参数和空值，不让不同解析器对同一回调产生不同解释。
        val state = uri.getQueryParameters("state").singleOrNull()?.takeIf(String::isNotBlank)
            ?: throw GitHubAccountException(GitHubAccountProblem.CALLBACK)
        if (expectedState != null && state != expectedState) throw GitHubAccountException(GitHubAccountProblem.CALLBACK)
        val attempt = githubAuth.claimOAuth(state, external)
        val error = uri.getQueryParameters("error")
        if (error.isNotEmpty()) throw GitHubAccountException(
            if (error.singleOrNull() == "access_denied") GitHubAccountProblem.CANCELLED else GitHubAccountProblem.CALLBACK)
        val code = uri.getQueryParameters("code").singleOrNull()?.takeIf(String::isNotBlank)
            ?: throw GitHubAccountException(GitHubAccountProblem.CALLBACK)
        val token = api.getAccessToken(code, attempt.verifier).getOrThrow()
        // 新令牌仅作为本次验证参数，不提前发布给市场或覆盖旧账号。
        val user = api.getCurrentUser(token.access_token).getOrThrow()
        currentCoroutineContext().ensureActive()
        val expiresAt = token.expires_in?.let {
            if (it <= 0 || it > (Long.MAX_VALUE - System.currentTimeMillis()) / 1000) {
                throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
            }
            System.currentTimeMillis() + it * 1000
        }
        githubAuth.commitOAuth(state, token.access_token, token.token_type, token.scope.orEmpty(), user, expiresAt)
        user
    }

    suspend fun refreshAccount(): Result<GitHubUser> = safely {
        val (generation, token, id) = githubAuth.refreshCredential()
        val result = api.getCurrentUser(token)
        val error = result.exceptionOrNull()
        if (error is GitHubAccountException && error.problem == GitHubAccountProblem.UNAUTHORIZED) {
            githubAuth.finishRefresh(generation, null, unauthorized = true)
        }
        val user = result.getOrThrow()
        if (user.id != id) throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
        currentCoroutineContext().ensureActive()
        githubAuth.finishRefresh(generation, user)
        user
    }

    private suspend fun <T> safely(block: suspend () -> T): Result<T> = try { Result.success(block()) }
    catch (cancelled: CancellationException) { throw cancelled }
    catch (error: GitHubAccountException) { Result.failure(error) }
    catch (_: Exception) { Result.failure(GitHubAccountException(GitHubAccountProblem.RESPONSE)) }
}
