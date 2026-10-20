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
import kotlinx.serialization.json.longOrNull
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
) : GitHubDeviceAuthorizationApi {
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

    override suspend fun currentUser(token: String): Result<GitHubUser> = request {
        val body = execute(Request.Builder().url("$apiBase/user").header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json").build())
        json.decodeFromString<GitHubUser>(body).also {
            if (it.id <= 0 || it.login.isBlank()) throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
        }
    }

    override suspend fun requestDeviceCode(clientId: String): Result<GitHubDeviceAuthorization> = request {
        val form = FormBody.Builder().add("client_id", clientId)
            .add("scope", GitHubOAuthPolicy.REQUIRED_SCOPE.replace(',', ' ')).build()
        val body = execute(Request.Builder().url("${oauthBase.removeSuffix("/oauth")}/device/code").post(form)
            .header("Accept", "application/json").build(), allowOAuthBadRequest = true)
        val value = json.parseToJsonElement(body).jsonObject
        value["error"]?.jsonPrimitive?.content?.let { throw deviceError(it) }
        val code = value.getValue("device_code").jsonPrimitive.content
        val userCode = value.getValue("user_code").jsonPrimitive.content
        val uri = value.getValue("verification_uri").jsonPrimitive.content
        val expires = value.getValue("expires_in").jsonPrimitive.longOrNull ?: 0
        val interval = value["interval"]?.let {
            it.jsonPrimitive.longOrNull ?: throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
        } ?: 5
        if (code.length !in 20..512 || code.any { it.isWhitespace() || it.isISOControl() } ||
            !userCode.matches(Regex("[A-Z0-9]{4}-[A-Z0-9]{4}")) ||
            uri != "https://github.com/login/device" || expires !in 1..3600 || interval !in 1..3600) {
            throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
        }
        GitHubDeviceAuthorization(code, GitHubDeviceChallenge(userCode, uri, expires), interval)
    }

    override suspend fun pollDeviceCode(clientId: String, deviceCode: String): Result<GitHubDevicePoll> = request {
        val form = FormBody.Builder().add("client_id", clientId).add("device_code", deviceCode)
            .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code").build()
        val body = execute(Request.Builder().url("$oauthBase/access_token").post(form)
            .header("Accept", "application/json").build(), allowOAuthBadRequest = true)
        val value = json.parseToJsonElement(body).jsonObject
        when (val error = value["error"]?.jsonPrimitive?.content) {
            "authorization_pending" -> GitHubDevicePoll.Pending
            "slow_down" -> {
                val interval = value["interval"]?.let {
                    it.jsonPrimitive.longOrNull?.takeIf { seconds -> seconds in 1..3600 }
                        ?: throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
                }
                GitHubDevicePoll.SlowDown(interval)
            }
            null -> GitHubDevicePoll.Granted(json.decodeFromString<GitHubAccessTokenResponse>(body).also {
                if (it.access_token.isBlank() || it.access_token.any(Char::isWhitespace) || it.token_type.lowercase() != "bearer") {
                    throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
                }
                if (!GitHubOAuthPolicy.hasRequiredScopes(it.scope)) throw GitHubAccountException(GitHubAccountProblem.SCOPE)
            })
            else -> throw deviceError(error)
        }
    }

    private fun deviceError(error: String) = GitHubAccountException(when (error) {
        "access_denied" -> GitHubAccountProblem.CANCELLED
        "expired_token", "token_expired" -> GitHubAccountProblem.DEVICE_EXPIRED
        "device_flow_disabled" -> GitHubAccountProblem.DEVICE_DISABLED
        "incorrect_client_credentials" -> GitHubAccountProblem.CONFIGURATION
        "incorrect_device_code" -> GitHubAccountProblem.CALLBACK
        else -> GitHubAccountProblem.RESPONSE
    })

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

    private suspend fun execute(request: Request, allowOAuthBadRequest: Boolean = false, onHeaders: (Response) -> Unit = {}): String {
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(GitHubAccountException(GitHubAccountProblem.NETWORK))
                }
                override fun onResponse(call: Call, response: Response) {
                    // 在回调内读取并关闭正文，取消处理器保持生效直到读取结束。
                    val result = runCatching { readResponse(response, allowOAuthBadRequest, onHeaders) }
                    if (continuation.isActive) continuation.resumeWith(result)
                }
            })
        }
    }

    private fun readResponse(response: Response, allowOAuthBadRequest: Boolean, onHeaders: (Response) -> Unit): String = response.use {
            if (!it.isSuccessful && !(allowOAuthBadRequest && it.code == 400)) throw GitHubAccountException(when {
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
            source.readUtf8().also { body ->
                // OAuth 的 400 可以承载协议错误，但不能把失败 HTTP 中的伪造成功体当作令牌。
                if (it.code == 400 && json.parseToJsonElement(body).jsonObject["error"] == null) {
                    throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
                }
            }
    }

    private suspend fun <T> request(block: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
        try { Result.success(block()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: GitHubAccountException) { Result.failure(error) }
        catch (_: IOException) { Result.failure(GitHubAccountException(GitHubAccountProblem.NETWORK)) }
        catch (_: Exception) { Result.failure(GitHubAccountException(GitHubAccountProblem.RESPONSE)) }
    }
}
