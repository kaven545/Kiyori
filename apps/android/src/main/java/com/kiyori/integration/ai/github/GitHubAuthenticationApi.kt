package com.kiyori.integration.ai.github

import com.ai.assistance.operit.data.api.GitHubAccessTokenResponse
import com.ai.assistance.operit.data.preferences.GitHubUser
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resumeWithException

/** 认证请求单次执行，不自动重放换码 POST，不跟随可能转发凭据的重定向。 */
internal class GitHubAuthenticationApi(
    client: OkHttpClient,
    private val oauthBase: String = "https://github.com/login/oauth",
    private val apiBase: String = "https://api.github.com",
) {
    private val client = client.newBuilder().retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false).callTimeout(45, java.util.concurrent.TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun exchangeCode(code: String, verifier: String, clientId: String, secret: String, redirect: String): Result<GitHubAccessTokenResponse> = request {
        val form = FormBody.Builder().add("client_id", clientId).add("client_secret", secret)
            .add("code", code).add("redirect_uri", redirect).add("code_verifier", verifier).build()
        val body = execute(Request.Builder().url("$oauthBase/access_token").post(form)
            .header("Accept", "application/json").build())
        val error = json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content
        if (error != null) throw GitHubAccountException(when (error) {
            "access_denied" -> GitHubAccountProblem.CANCELLED
            "incorrect_client_credentials", "redirect_uri_mismatch" -> GitHubAccountProblem.CONFIGURATION
            "bad_verification_code" -> GitHubAccountProblem.CALLBACK
            else -> GitHubAccountProblem.RESPONSE
        })
        json.decodeFromString<GitHubAccessTokenResponse>(body).also {
            if (it.access_token.isBlank() || it.access_token.any(Char::isWhitespace) || it.token_type.lowercase() != "bearer") {
                throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
            }
            if (!GitHubOAuthPolicy.hasRequiredScopes(it.scope)) throw GitHubAccountException(GitHubAccountProblem.SCOPE)
        }
    }

    suspend fun currentUser(token: String): Result<GitHubUser> = request {
        val body = execute(Request.Builder().url("$apiBase/user").header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json").build())
        json.decodeFromString<GitHubUser>(body).also {
            if (it.id <= 0 || it.login.isBlank()) throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
        }
    }

    suspend fun verifyPersonalToken(token: String): Result<Pair<GitHubUser, String>> = request {
        var granted = ""
        val body = execute(Request.Builder().url("$apiBase/user").header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json").build()) { response ->
            granted = response.header("X-OAuth-Scopes").orEmpty()
        }
        if (!GitHubOAuthPolicy.hasRequiredScopes(granted)) throw GitHubAccountException(GitHubAccountProblem.SCOPE)
        val user = json.decodeFromString<GitHubUser>(body)
        if (user.id <= 0 || user.login.isBlank()) throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
        user to granted
    }

    private suspend fun execute(request: Request, onHeaders: (Response) -> Unit = {}): String {
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(GitHubAccountException(GitHubAccountProblem.NETWORK))
                }
                override fun onResponse(call: Call, response: Response) {
                    // 在回调内读取并关闭正文，取消处理器保持生效直到读取结束。
                    val result = runCatching { readResponse(response, onHeaders) }
                    if (continuation.isActive) continuation.resumeWith(result)
                }
            })
        }
    }

    private fun readResponse(response: Response, onHeaders: (Response) -> Unit): String = response.use {
            if (!it.isSuccessful) throw GitHubAccountException(when {
                it.code == 401 -> GitHubAccountProblem.UNAUTHORIZED
                it.code == 429 || it.code == 403 && (it.header("X-RateLimit-Remaining") == "0" || it.header("Retry-After") != null) -> GitHubAccountProblem.RATE_LIMIT
                it.code == 403 -> GitHubAccountProblem.SCOPE
                it.code >= 500 -> GitHubAccountProblem.SERVER
                else -> GitHubAccountProblem.RESPONSE
            })
            onHeaders(it)
            val source = it.body?.source() ?: throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
            // 限制认证响应大小，错误正文、URL、令牌和反序列化异常从不进入日志或 UI。
            if (source.request(131_073)) throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
            source.readUtf8()
    }

    private suspend fun <T> request(block: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
        try { Result.success(block()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: GitHubAccountException) { Result.failure(error) }
        catch (_: IOException) { Result.failure(GitHubAccountException(GitHubAccountProblem.NETWORK)) }
        catch (_: Exception) { Result.failure(GitHubAccountException(GitHubAccountProblem.RESPONSE)) }
    }
}
