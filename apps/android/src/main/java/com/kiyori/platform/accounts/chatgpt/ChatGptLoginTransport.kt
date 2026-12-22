package com.kiyori.platform.accounts.chatgpt

import android.content.Context
import com.kiyori.capability.accounts.ChatGptEligibilityMode
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class ChatGptAuthRequestParams(
    val authorizeUrl: String,
    val state: String,
    val nonce: String,
    val codeVerifier: String,
    val redirectUri: String,
    val isRelogin: Boolean,
    val expectedIssuedClientId: String?,
)

data class ChatGptTokenExchangeResponse(
    val accessToken: String,
    val refreshToken: String?,
    val idToken: String?,
    val expiresInSeconds: Long?,
    val grantedScopes: Set<String>,
)

interface ChatGptOAuthHttpClient {
    suspend fun exchangeAuthorizationCode(
        tokenEndpoint: String,
        clientId: String,
        code: String,
        redirectUri: String,
        codeVerifier: String,
        resource: String,
    ): Result<ChatGptTokenExchangeResponse>

    suspend fun refreshToken(
        tokenEndpoint: String,
        clientId: String,
        refreshToken: String,
        resource: String,
    ): Result<ChatGptTokenExchangeResponse>

    suspend fun revokeRefreshToken(
        revocationEndpoint: String,
        clientId: String,
        refreshToken: String,
    ): Boolean
}

class OkHttpChatGptOAuthClient(
    private val client: OkHttpClient = defaultOAuthOkHttpClient(),
) : ChatGptOAuthHttpClient {
    override suspend fun exchangeAuthorizationCode(
        tokenEndpoint: String,
        clientId: String,
        code: String,
        redirectUri: String,
        codeVerifier: String,
        resource: String,
    ): Result<ChatGptTokenExchangeResponse> {
        requireOfficialAuthUrl(tokenEndpoint)
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", clientId)
            .add("code", code)
            .add("redirect_uri", redirectUri)
            .add("code_verifier", codeVerifier)
            .add("resource", resource)
            .build()
        return executeTokenPost(tokenEndpoint, form)
    }

    override suspend fun refreshToken(
        tokenEndpoint: String,
        clientId: String,
        refreshToken: String,
        resource: String,
    ): Result<ChatGptTokenExchangeResponse> {
        requireOfficialAuthUrl(tokenEndpoint)
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", clientId)
            .add("refresh_token", refreshToken)
            .add("resource", resource)
            .build()
        return executeTokenPost(tokenEndpoint, form)
    }

    override suspend fun revokeRefreshToken(
        revocationEndpoint: String,
        clientId: String,
        refreshToken: String,
    ): Boolean {
        requireOfficialAuthUrl(revocationEndpoint)
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("token", refreshToken)
            .add("token_type_hint", "refresh_token")
            .build()
        val request = Request.Builder().url(revocationEndpoint).post(form).build()
        return runCatching {
            client.newCall(request).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    private fun executeTokenPost(url: String, form: FormBody): Result<ChatGptTokenExchangeResponse> {
        val request = Request.Builder()
            .url(url)
            .post(form)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errorCode = runCatching { JSONObject(body).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: "HTTP_${response.code}"
                    throw ChatGptOAuthError(errorCode, response.code)
                }
                val json = JSONObject(body)
                val access = json.getString("access_token")
                val refresh = json.optString("refresh_token").takeIf { it.isNotBlank() }
                val idToken = json.optString("id_token").takeIf { it.isNotBlank() }
                val expiresIn = if (json.has("expires_in")) json.optLong("expires_in") else null
                val scopes = json.optString("scope")
                    .split(Regex("\\s+"))
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                    .toSet()
                ChatGptTokenExchangeResponse(
                    accessToken = access,
                    refreshToken = refresh,
                    idToken = idToken,
                    expiresInSeconds = expiresIn,
                    grantedScopes = scopes,
                )
            }
        }
    }

    companion object {
        fun defaultOAuthOkHttpClient(): OkHttpClient =
            OkHttpClient.Builder()
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

        fun createWithProxy(context: Context): OkHttpChatGptOAuthClient {
            val builder = OkHttpClient.Builder()
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
            val routed = runCatching {
                KiyoriNetworkProxyManager.getInstance(context.applicationContext)
                    .applyDynamicRoute(builder, KiyoriNetworkModule.AI_SERVICES)
            }.getOrDefault(builder).build()
            return OkHttpChatGptOAuthClient(routed)
        }

        internal fun requireOfficialAuthUrl(url: String) {
            val uri = java.net.URI(url)
            require(
                uri.scheme.equals("https", ignoreCase = true) &&
                    uri.host.equals("auth.openai.com", ignoreCase = true) &&
                    (uri.port == -1 || uri.port == 443) &&
                    uri.userInfo == null,
            ) { "UNTRUSTED_OAUTH_ENDPOINT" }
        }
    }
}

class ChatGptOAuthError(
    val errorCode: String,
    val httpStatus: Int,
) : Exception("ChatGPT OAuth failed: $errorCode ($httpStatus)")

/**
 * Constructs PKCE S256 authorization requests strictly separated by [ChatGptEligibilityMode].
 */
object ChatGptLoginTransport {
    const val AUTHORIZE_ENDPOINT = "https://auth.openai.com/api/accounts/authorize"
    const val TOKEN_ENDPOINT = "https://auth.openai.com/api/accounts/oauth/token"
    const val REVOCATION_ENDPOINT = "https://auth.openai.com/api/accounts/oauth/revoke"
    const val DYNAMIC_CLIENT_ID = "dynamic_agent_client"
    const val RESOURCE_OPENAI_V1 = "https://api.openai.com/v1"
    const val SCOPE_DIRECT_TOKENS = "chatgpt.tokens.use.direct"
    const val SCOPE_RESOURCE_INVOKE = "resource.invoke"
    const val DEFAULT_SCOPES = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"

    private val random = SecureRandom()

    fun buildAuthorizationRequest(
        mode: ChatGptEligibilityMode,
        installHostId: String,
        redirectUri: String,
        existingIssuedClientId: String?,
        approvedPrivateClientId: String?,
        requestPlanScope: Boolean = true,
    ): Result<ChatGptAuthRequestParams> {
        if (mode == ChatGptEligibilityMode.DISABLED) {
            return Result.failure(IllegalStateException("CHATGPT_ELIGIBILITY_DISABLED"))
        }
        val state = randomUrlSafe(24)
        val nonce = randomUrlSafe(24)
        val verifier = randomUrlSafe(48)
        val challenge = sha256Base64Url(verifier)
        val scope = if (requestPlanScope) DEFAULT_SCOPES else "openid profile email"
        val isRelogin = !existingIssuedClientId.isNullOrBlank()

        val clientId = when (mode) {
            ChatGptEligibilityMode.LOCAL_PERSONAL_OR_OSS -> existingIssuedClientId ?: DYNAMIC_CLIENT_ID
            ChatGptEligibilityMode.APPROVED_PRIVATE_MOBILE -> {
                approvedPrivateClientId?.takeIf { it.isNotBlank() }
                    ?: return Result.failure(IllegalStateException("PRIVATE_CLIENT_ID_NOT_CONFIGURED"))
            }
            ChatGptEligibilityMode.DISABLED -> error("Unreachable")
        }

        val params = LinkedHashMap<String, String>()
        params["response_type"] = "code"
        params["client_id"] = clientId
        params["redirect_uri"] = redirectUri
        params["scope"] = scope
        params["resource"] = RESOURCE_OPENAI_V1
        params["state"] = state
        params["nonce"] = nonce
        params["code_challenge"] = challenge
        params["code_challenge_method"] = "S256"
        if (mode == ChatGptEligibilityMode.LOCAL_PERSONAL_OR_OSS) {
            params["ext_agent_host_id"] = installHostId
            if (!isRelogin) {
                params["agent_name_hint"] = "Kiyori"
            }
        }
        val query = params.entries.joinToString("&") { (k, v) ->
            "${encode(k)}=${encode(v)}"
        }
        return Result.success(
            ChatGptAuthRequestParams(
                authorizeUrl = "$AUTHORIZE_ENDPOINT?$query",
                state = state,
                nonce = nonce,
                codeVerifier = verifier,
                redirectUri = redirectUri,
                isRelogin = isRelogin,
                expectedIssuedClientId = existingIssuedClientId,
            ),
        )
    }

    fun validateCallbackClientId(
        request: ChatGptAuthRequestParams,
        returnedClientId: String?,
    ): Result<String> {
        return if (!request.isRelogin) {
            val issued = returnedClientId?.trim().orEmpty()
            if (issued.isEmpty() || issued == DYNAMIC_CLIENT_ID) {
                Result.failure(SecurityException("MISSING_ISSUED_CLIENT_ID"))
            } else {
                Result.success(issued)
            }
        } else {
            val expected = requireNotNull(request.expectedIssuedClientId)
            val returned = returnedClientId?.trim().takeIf { !it.isNullOrEmpty() }
            if (returned != null && returned != expected) {
                Result.failure(SecurityException("RELOGIN_CLIENT_ID_MISMATCH"))
            } else {
                Result.success(expected)
            }
        }
    }

    private fun randomUrlSafe(byteCount: Int): String {
        val bytes = ByteArray(byteCount).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    internal fun sha256Base64Url(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(StandardCharsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())
}
