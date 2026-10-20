package com.kiyori.integration.ai.github

import com.ai.assistance.operit.data.preferences.GitHubUser
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

enum class GitHubAccountProblem(val publicMessage: String) {
    CONFIGURATION("此构建未配置 GitHub OAuth，请使用个人访问令牌登录，或使用配置了 OAuth 的构建"),
    DEVICE_DISABLED("此 GitHub 应用尚未开启设备授权，请联系应用维护者开启 Enable Device Flow"),
    DEVICE_EXPIRED("验证码已过期，请重新获取后授权"),
    TOKEN_FORMAT("请粘贴完整的 GitHub 个人访问令牌（classic），不要粘贴密码、Cookie 或细粒度令牌"),
    STORAGE("无法读取或保存本机加密账号，请重试；仍失败时移除本地账号后重新登录"),
    CALLBACK("授权回调无效或已过期，请重新发起登录"),
    CANCELLED("已取消 GitHub 授权"),
    SUPERSEDED("账号或登录会话已变化，请重新操作"),
    UNAUTHORIZED("GitHub 登录已失效，请重新授权"),
    SCOPE("GitHub 授权不完整，请重新登录并确认所需权限"),
    RATE_LIMIT("GitHub 暂时限制访问，请稍后重试"),
    NETWORK("无法连接 GitHub，请检查网络或应用代理后重试"),
    RESPONSE("GitHub 返回了无效结果，请重新登录"),
    SERVER("GitHub 服务暂不可用，请稍后重试"),
}

class GitHubAccountException(val problem: GitHubAccountProblem) : Exception(problem.publicMessage)

fun githubAccountError(error: Throwable): String =
    (error as? GitHubAccountException)?.problem?.publicMessage ?: "GitHub 账号操作失败，请重试"

object GitHubOAuthPolicy {
    const val REDIRECT_URI = "kiyori://github-oauth-callback"
    const val REQUIRED_SCOPE = "notifications,public_repo,user:email,read:user"
    const val ATTEMPT_LIFETIME_MS = 10 * 60 * 1000L
    private val random = SecureRandom()

    fun randomValue(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(32).also(random::nextBytes))

    fun challenge(verifier: String): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun isRedirect(value: String): Boolean = try {
        val uri = URI(value)
        uri.scheme == "kiyori" && uri.rawAuthority == "github-oauth-callback" &&
            uri.rawPath.orEmpty().isEmpty() && uri.rawFragment == null
    } catch (_: Exception) { false }

    fun scopes(value: String?): Set<String> = value.orEmpty().split(Regex("[,\\s]+"))
        .filter(String::isNotBlank).toSet()

    fun personalToken(raw: String): String {
        val token = raw.trim()
        if (token.length !in 20..512 || token.any { !it.isLetterOrDigit() && it != '_' } ||
            !(token.startsWith("ghp_") || token.matches(Regex("[A-Fa-f0-9]{40}")))) {
            throw GitHubAccountException(GitHubAccountProblem.TOKEN_FORMAT)
        }
        return token
    }

    // GitHub 会将子权限归一化：user 包含 read:user/user:email，repo 包含 public_repo/notifications。
    fun hasRequiredScopes(value: String?): Boolean {
        val granted = scopes(value)
        return ("notifications" in granted || "repo" in granted) &&
            ("public_repo" in granted || "repo" in granted) &&
            ("user:email" in granted || "user" in granted) &&
            ("read:user" in granted || "user" in granted)
    }
}

@Serializable
internal data class GitHubOAuthAttempt(
    val state: String,
    val verifier: String,
    val createdAt: Long,
    val external: Boolean,
) {
    override fun toString() = "GitHubOAuthAttempt([redacted])"
}

@Serializable
enum class GitHubCredentialKind { OAUTH, PERSONAL_TOKEN }

@Serializable
internal data class GitHubAccountRecord(
    val version: Int = 1,
    val generation: String = UUID.randomUUID().toString(),
    val token: String? = null,
    val tokenType: String = "bearer",
    val scope: String = "",
    val expiresAt: Long? = null,
    val user: GitHubUser? = null,
    val loginAt: Long = 0,
    val verifiedAt: Long = 0,
    val invalid: Boolean = false,
    val pending: GitHubOAuthAttempt? = null,
    val kind: GitHubCredentialKind = GitHubCredentialKind.OAUTH,
) {
    override fun toString() = "GitHubAccountRecord([redacted])"
}

data class GitHubAccountState(
    val loaded: Boolean = false,
    val user: GitHubUser? = null,
    val connected: Boolean = false,
    val problem: GitHubAccountProblem? = null,
    val loginAt: Long = 0,
    val verifiedAt: Long = 0,
    val expiresAt: Long? = null,
    val scopes: Set<String> = emptySet(),
    val pendingExternal: Boolean = false,
    val kind: GitHubCredentialKind = GitHubCredentialKind.OAUTH,
)

internal interface GitHubAccountStorage {
    fun read(): GitHubAccountRecord?
    fun write(record: GitHubAccountRecord)
}

/** GitHubAuthPreferences 的内部事务引擎；只有提交后的脱敏投影能到达 UI。 */
internal class GitHubAccountSession(
    private val storage: GitHubAccountStorage,
    private val migrate: suspend () -> GitHubAccountRecord = { GitHubAccountRecord() },
    private val clearLegacy: suspend () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private var record = GitHubAccountRecord()
    private var loaded = false
    private val mutableState = MutableStateFlow(GitHubAccountState())
    val state = mutableState.asStateFlow()

    suspend fun load() = mutex.withLock { loadLocked(); publish() }

    private suspend fun loadLocked() {
        if (loaded) return
        try {
            val stored = storage.read()
            val value = stored ?: migrate()
            check(value.version == 1)
            withContext(NonCancellable) {
                // 先确保持久化成功再清理旧凭据；空记录也作为迁移标记，退出后不能复活旧账号。
                if (stored == null) storage.write(value)
                clearLegacy()
                record = value
                loaded = true
                publish()
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) {
            mutableState.value = GitHubAccountState(loaded = true, problem = GitHubAccountProblem.STORAGE)
            throw GitHubAccountException(GitHubAccountProblem.STORAGE)
        }
    }

    private fun problem(): GitHubAccountProblem? = when {
        record.token == null -> null
        record.invalid || record.expiresAt?.let { now() >= it } == true -> GitHubAccountProblem.UNAUTHORIZED
        !GitHubOAuthPolicy.hasRequiredScopes(record.scope) -> GitHubAccountProblem.SCOPE
        record.user == null || record.user!!.id <= 0 || record.user!!.login.isBlank() || record.tokenType.lowercase() != "bearer" -> GitHubAccountProblem.RESPONSE
        else -> null
    }

    private fun publish() {
        val problem = problem()
        mutableState.value = GitHubAccountState(
            loaded = true, user = record.user, connected = record.token != null && problem == null,
            problem = problem, loginAt = record.loginAt, verifiedAt = record.verifiedAt,
            expiresAt = record.expiresAt, scopes = GitHubOAuthPolicy.scopes(record.scope),
            kind = record.kind,
            pendingExternal = record.pending?.let {
                it.external && now() - it.createdAt in 0 until GitHubOAuthPolicy.ATTEMPT_LIFETIME_MS
            } == true,
        )
    }

    private suspend fun saveLocked(value: GitHubAccountRecord) {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            try { storage.write(value) } catch (_: Exception) {
                throw GitHubAccountException(GitHubAccountProblem.STORAGE)
            }
            record = value
            loaded = true
            publish()
        }
    }

    suspend fun begin(external: Boolean): GitHubOAuthAttempt = mutex.withLock {
        loadLocked()
        val pending = GitHubOAuthAttempt(GitHubOAuthPolicy.randomValue(), GitHubOAuthPolicy.randomValue(), now(), external)
        saveLocked(record.copy(generation = pending.state, pending = pending))
        pending
    }

    suspend fun cancel(state: String? = null) = mutex.withLock {
        loadLocked()
        if (state == null || record.generation == state) {
            saveLocked(record.copy(generation = UUID.randomUUID().toString(), pending = null))
        }
    }

    suspend fun requireCurrent(generation: String) = mutex.withLock {
        loadLocked()
        if (record.generation != generation) throw GitHubAccountException(GitHubAccountProblem.SUPERSEDED)
    }

    suspend fun claim(state: String, external: Boolean): GitHubOAuthAttempt = mutex.withLock {
        loadLocked()
        publish()
        val pending = record.pending
        if (pending == null || pending.state != state || pending.external != external ||
            now() - pending.createdAt !in 0 until GitHubOAuthPolicy.ATTEMPT_LIFETIME_MS) {
            throw GitHubAccountException(GitHubAccountProblem.CALLBACK)
        }
        // 比较、消费和写盘是同一临界区；伪造 state 不会清掉真正的登录，重复回调不能再次换码。
        saveLocked(record.copy(pending = null))
        pending
    }

    suspend fun commit(state: String, token: String, tokenType: String, scope: String, user: GitHubUser, expiresAt: Long?, kind: GitHubCredentialKind = GitHubCredentialKind.OAUTH) = mutex.withLock {
        loadLocked()
        if (record.generation != state) throw GitHubAccountException(GitHubAccountProblem.SUPERSEDED)
        if (!GitHubOAuthPolicy.hasRequiredScopes(scope)) throw GitHubAccountException(GitHubAccountProblem.SCOPE)
        if (token.isBlank() || token.any(Char::isWhitespace) || tokenType.lowercase() != "bearer" || user.id <= 0 || user.login.isBlank() ||
            expiresAt?.let { it <= now() } == true) throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
        saveLocked(GitHubAccountRecord(token = token, tokenType = tokenType, scope = scope,
            user = user, loginAt = now(), verifiedAt = now(), expiresAt = expiresAt, kind = kind))
    }

    suspend fun credential(): Pair<String, String>? = mutex.withLock {
        loadLocked(); publish()
        if (record.token == null || problem() != null) null else record.generation to record.token!!
    }

    suspend fun refreshCredential(): Triple<String, String, Long> = mutex.withLock {
        loadLocked(); publish()
        if (record.token == null || record.user == null || problem() != null) {
            throw GitHubAccountException(problem() ?: GitHubAccountProblem.UNAUTHORIZED)
        }
        Triple(record.generation, record.token!!, record.user!!.id)
    }

    suspend fun refresh(generation: String, user: GitHubUser?, unauthorized: Boolean = false) = mutex.withLock {
        loadLocked()
        if (record.generation != generation) throw GitHubAccountException(GitHubAccountProblem.SUPERSEDED)
        if (unauthorized) saveLocked(record.copy(invalid = true))
        else {
            if (user == null || user.id != record.user?.id) throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
            saveLocked(record.copy(user = user, verifiedAt = now()))
        }
    }

    suspend fun logout() = mutex.withLock {
        // 允许用户显式移除不可解密的旧记录；退出同样使在途换码和验证失效。
        withContext(NonCancellable) {
            try { clearLegacy() } catch (_: Exception) { throw GitHubAccountException(GitHubAccountProblem.STORAGE) }
            saveLocked(GitHubAccountRecord())
        }
    }
}
