package com.ai.assistance.operit.data.preferences

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ai.assistance.operit.BuildConfig
import com.kiyori.integration.ai.github.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.legacyGitHubAuthDataStore by preferencesDataStore(name = "github_auth_preferences")

@Serializable
data class GitHubUser(
    @SerialName("id") val id: Long,
    @SerialName("login") val login: String,
    @SerialName("name") val name: String? = null,
    @SerialName("email") val email: String? = null,
    @SerialName("avatar_url") val avatarUrl: String,
    @SerialName("bio") val bio: String? = null,
    @SerialName("public_repos") val publicRepos: Int? = null,
    @SerialName("followers") val followers: Int? = null,
    @SerialName("following") val following: Int? = null,
)

/** 设置、市场和回调共同使用的唯一账号 owner；稳定包名保留给现有调用方。 */
class GitHubAuthPreferences private constructor(private val context: Context) {
    companion object {
        val GITHUB_CLIENT_ID: String = BuildConfig.GITHUB_CLIENT_ID
        val GITHUB_CLIENT_SECRET: String = BuildConfig.GITHUB_CLIENT_SECRET
        const val GITHUB_SCOPE = GitHubOAuthPolicy.REQUIRED_SCOPE
        const val GITHUB_REDIRECT_URI = GitHubOAuthPolicy.REDIRECT_URI
        val isOAuthConfigured: Boolean get() = listOf(GITHUB_CLIENT_ID, GITHUB_CLIENT_SECRET)
            .all { it.isNotBlank() && it != "null" }
        val isDeviceFlowConfigured: Boolean get() = GITHUB_CLIENT_ID.isNotBlank() && GITHUB_CLIENT_ID != "null"
        @Volatile private var instance: GitHubAuthPreferences? = null
        fun getInstance(context: Context): GitHubAuthPreferences = instance ?: synchronized(this) {
            instance ?: GitHubAuthPreferences(context.applicationContext).also { instance = it }
        }
        fun isOAuthRedirectUri(uri: Uri?): Boolean = uri != null && GitHubOAuthPolicy.isRedirect(uri.toString())
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val session = GitHubAccountSession(
        GitHubAccountStore(context),
        migrate = {
            val legacy = context.legacyGitHubAuthDataStore.data.first()
            val token = legacy[stringPreferencesKey("access_token")]
            val user = legacy[stringPreferencesKey("user_info")]?.let { json.decodeFromString<GitHubUser>(it) }
            GitHubAccountRecord(
                token = token?.takeIf(String::isNotBlank), user = user,
                tokenType = legacy[stringPreferencesKey("token_type")] ?: "bearer",
                scope = legacy[stringPreferencesKey("granted_scope")].orEmpty(),
                expiresAt = legacy[longPreferencesKey("token_expires_at")],
                loginAt = legacy[longPreferencesKey("last_login_time")] ?: 0,
            )
        },
        clearLegacy = { context.legacyGitHubAuthDataStore.edit { it.clear() } },
    )
    private val deviceLogin = GitHubDeviceLoginSession(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    val deviceLoginState = deviceLogin.state

    val accountState: Flow<GitHubAccountState> = session.state.onStart {
        try { load() } catch (_: GitHubAccountException) { emit(session.state.value) }
    }
    val isLoggedInFlow: Flow<Boolean> = accountState.map { it.connected }
    val userInfoFlow: Flow<GitHubUser?> = accountState.map { if (it.connected) it.user else null }
    val lastLoginTimeFlow: Flow<Long> = accountState.map { it.loginAt }
    val accessTokenFlow: Flow<String?> = accountState.map { getCurrentAccessToken() }

    suspend fun load() = withContext(Dispatchers.IO) { session.load() }
    suspend fun getCurrentAccessToken(): String? = withContext(Dispatchers.IO) { session.credential()?.second }
    suspend fun getCurrentUserInfo(): GitHubUser? { load(); return session.state.value.let { if (it.connected) it.user else null } }
    suspend fun isLoggedIn(): Boolean = getCurrentAccessToken() != null
    suspend fun isTokenExpired(): Boolean { load(); return session.state.value.expiresAt?.let { System.currentTimeMillis() >= it } == true }
    suspend fun getAuthorizationHeader(): String? = getCurrentAccessToken()?.let { "Bearer $it" }
    suspend fun logout() = withContext(Dispatchers.IO) {
        deviceLogin.cancel()
        session.logout()
    }

    internal suspend fun beginOAuth(external: Boolean) = withContext(Dispatchers.IO) {
        if (!isOAuthConfigured) throw GitHubAccountException(GitHubAccountProblem.CONFIGURATION)
        deviceLogin.cancel()
        session.begin(external)
    }
    suspend fun cancelPendingOAuth(state: String? = null) = withContext(Dispatchers.IO) {
        // 旧网页弹窗的定向清理不能停止后来发起的设备授权。
        if (state == null) deviceLogin.cancel()
        session.cancel(state)
    }
    internal suspend fun claimOAuth(state: String, external: Boolean) = withContext(Dispatchers.IO) { session.claim(state, external) }
    internal suspend fun beginTokenLogin() = withContext(Dispatchers.IO) {
        deviceLogin.cancel()
        val attempt = session.begin(false)
        session.claim(attempt.state, false)
    }
    internal suspend fun startDeviceLogin(api: GitHubAuthenticationApi) = deviceLogin.start { onChallenge ->
        if (!isDeviceFlowConfigured) throw GitHubAccountException(GitHubAccountProblem.CONFIGURATION)
        // 包含设备休眠时间，回到前台后不能继续使用已过期的设备验证码会话。
        GitHubDeviceLogin(api, session, GITHUB_CLIENT_ID, elapsed = android.os.SystemClock::elapsedRealtime).login(onChallenge)
    }
    internal suspend fun cancelDeviceLogin() = deviceLogin.cancel()
    internal suspend fun commitOAuth(state: String, token: String, tokenType: String, scope: String, user: GitHubUser, expiresAt: Long?, kind: GitHubCredentialKind = GitHubCredentialKind.OAUTH) =
        withContext(Dispatchers.IO) { session.commit(state, token, tokenType, scope, user, expiresAt, kind) }
    internal suspend fun refreshCredential() = withContext(Dispatchers.IO) { session.refreshCredential() }
    internal suspend fun finishRefresh(generation: String, user: GitHubUser?, unauthorized: Boolean = false) =
        withContext(Dispatchers.IO) { session.refresh(generation, user, unauthorized) }

    internal fun getAuthorizationUrl(attempt: GitHubOAuthAttempt): String =
        Uri.parse("https://github.com/login/oauth/authorize").buildUpon()
            .appendQueryParameter("client_id", GITHUB_CLIENT_ID)
            .appendQueryParameter("redirect_uri", GITHUB_REDIRECT_URI)
            .appendQueryParameter("scope", GITHUB_SCOPE.replace(',', ' '))
            .appendQueryParameter("state", attempt.state)
            .appendQueryParameter("code_challenge", GitHubOAuthPolicy.challenge(attempt.verifier))
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("prompt", "select_account")
            .build().toString()
}
