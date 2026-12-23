package com.kiyori.integration.ai.github

import com.ai.assistance.operit.data.api.GitHubAccessTokenResponse
import com.ai.assistance.operit.data.preferences.GitHubUser
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 仅验证码能投影到 UI；device_code 和候选令牌只存在于当前协程。 */
data class GitHubDeviceChallenge(
    val userCode: String,
    val verificationUri: String,
    val expiresIn: Long,
    val deadlineMs: Long = System.nanoTime() / 1_000_000 + expiresIn * 1000,
) {
    override fun toString() = "GitHubDeviceChallenge([redacted])"
}

internal data class GitHubDeviceAuthorization(
    val deviceCode: String,
    val challenge: GitHubDeviceChallenge,
    val interval: Long,
) {
    override fun toString() = "GitHubDeviceAuthorization([redacted])"
}

internal sealed interface GitHubDevicePoll {
    data object Pending : GitHubDevicePoll
    data class SlowDown(val interval: Long?) : GitHubDevicePoll
    data class Granted(val token: GitHubAccessTokenResponse) : GitHubDevicePoll {
        override fun toString() = "Granted([redacted])"
    }
}

internal interface GitHubDeviceAuthorizationApi {
    suspend fun requestDeviceCode(clientId: String): Result<GitHubDeviceAuthorization>
    suspend fun pollDeviceCode(clientId: String, deviceCode: String): Result<GitHubDevicePoll>
    suspend fun currentUser(token: String): Result<GitHubUser>
}

/** 设备授权沿用同一账号事务；等待不会持有锁，旧轮询和旧清理均不能覆盖新会话。 */
internal class GitHubDeviceLogin(
    private val api: GitHubDeviceAuthorizationApi,
    private val session: GitHubAccountSession,
    private val clientId: String,
    private val elapsed: () -> Long = { System.nanoTime() / 1_000_000 },
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun login(onChallenge: suspend (GitHubDeviceChallenge) -> Unit): GitHubUser {
        val attempt = session.begin(false)
        // 设备授权不接受网页回调；消费 pending 后仅保留本轮代际。
        try {
            session.claim(attempt.state, false)
            // 从请求发出时计算有效期，避免网络耗时让本机等待超过服务端截止时间。
            val started = elapsed()
            val authorization = api.requestDeviceCode(clientId).getOrThrow()
            val deadline = started + authorization.challenge.expiresIn * 1000
            session.requireCurrent(attempt.state)
            val remaining = deadline - elapsed()
            if (remaining <= 0) throw GitHubAccountException(GitHubAccountProblem.DEVICE_EXPIRED)
            return withTimeoutOrNull(remaining) {
                onChallenge(authorization.challenge.copy(deadlineMs = deadline))
                var interval = authorization.interval
                while (true) {
                    val wait = interval * 1000
                    if (elapsed() + wait >= deadline) throw GitHubAccountException(GitHubAccountProblem.DEVICE_EXPIRED)
                    pause(wait)
                    currentCoroutineContext().ensureActive()
                    session.requireCurrent(attempt.state)
                    if (elapsed() >= deadline) throw GitHubAccountException(GitHubAccountProblem.DEVICE_EXPIRED)
                    when (val result = api.pollDeviceCode(clientId, authorization.deviceCode).getOrThrow()) {
                        GitHubDevicePoll.Pending -> Unit
                        is GitHubDevicePoll.SlowDown -> {
                            // slow_down 每次至少再等 5 秒，不能仅替换为更短的服务端 interval。
                            interval = maxOf(interval + 5, result.interval ?: 0)
                        }
                        is GitHubDevicePoll.Granted -> {
                            val token = result.token
                            val expiresAt = token.expires_in?.let {
                                val now = wallClock()
                                if (it <= 0 || it > (Long.MAX_VALUE - now) / 1000) {
                                    throw GitHubAccountException(GitHubAccountProblem.RESPONSE)
                                }
                                now + it * 1000
                            }
                            val user = api.currentUser(token.access_token).getOrThrow()
                            currentCoroutineContext().ensureActive()
                            if (elapsed() >= deadline) throw GitHubAccountException(GitHubAccountProblem.DEVICE_EXPIRED)
                            session.commit(attempt.state, token.access_token, token.token_type, token.scope.orEmpty(), user, expiresAt)
                            return@withTimeoutOrNull user
                        }
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                error("Unreachable")
            } ?: throw GitHubAccountException(GitHubAccountProblem.DEVICE_EXPIRED)
        } finally {
            // 只清理本次代际；成功提交、新登录或退出都已更换代际。取消仍须等待此短事务完成。
            withContext(NonCancellable) { session.cancel(attempt.state) }
        }
    }
}
