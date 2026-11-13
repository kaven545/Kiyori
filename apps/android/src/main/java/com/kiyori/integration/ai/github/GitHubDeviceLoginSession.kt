package com.kiyori.integration.ai.github

import com.ai.assistance.operit.data.preferences.GitHubUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 仅保留进程内的展示状态，不包含 device_code、令牌或可恢复的持久化数据。 */
data class GitHubDeviceLoginState(
    val running: Boolean = false,
    val challenge: GitHubDeviceChallenge? = null,
    val completed: Boolean = false,
    val problem: GitHubAccountProblem? = null,
)

/** 由唯一账号 owner 持有；弹窗和设置页销毁只取消订阅，不能取消仍在网站确认的授权。 */
internal class GitHubDeviceLoginSession(private val scope: CoroutineScope) {
    private val mutex = Mutex()
    private var job: Job? = null
    private val mutableState = MutableStateFlow(GitHubDeviceLoginState())
    val state = mutableState.asStateFlow()

    suspend fun start(login: suspend (suspend (GitHubDeviceChallenge) -> Unit) -> GitHubUser) = mutex.withLock {
        if (mutableState.value.running) return@withLock
        // 取消后旧任务仍可能在清理代际；等其结束再启动，避免两次请求/清理交错。
        job?.join()
        mutableState.value = GitHubDeviceLoginState(running = true)
        job = scope.launch {
            try {
                login { mutableState.value = GitHubDeviceLoginState(running = true, challenge = it) }
                mutableState.value = GitHubDeviceLoginState(completed = true)
            } catch (cancelled: CancellationException) {
                mutableState.value = GitHubDeviceLoginState()
                throw cancelled
            } catch (failure: Exception) {
                mutableState.value = GitHubDeviceLoginState(
                    problem = (failure as? GitHubAccountException)?.problem ?: GitHubAccountProblem.RESPONSE,
                )
            }
        }
    }

    suspend fun cancel() = mutex.withLock {
        job?.cancelAndJoin()
        job = null
        mutableState.value = GitHubDeviceLoginState()
    }
}
