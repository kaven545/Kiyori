package com.kiyori.platform.accounts.bilibili

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal enum class BilibiliLoginMethod { QR, COOKIE }
internal data class BilibiliLoginUiState(
    val method: BilibiliLoginMethod = BilibiliLoginMethod.QR,
    val busy: Boolean = false,
    val qrUrl: String? = null,
    val message: String = "获取二维码后，使用哔哩哔哩客户端扫码",
    val error: Boolean = false,
    val complete: Boolean = false,
) {
    override fun toString() = "BilibiliLoginUiState(method=$method, busy=$busy, error=$error, complete=$complete)"
}

/** 每个可见登录面板持有一个控制器；刷新、切换、退后台与关闭均撤销旧请求发布资格。 */
internal class BilibiliLoginController(
    private val repository: BilibiliAccountRepository,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null
    private var generation = 0L
    private var pendingQr: BilibiliQrChallenge? = null
    private var qrDeadlineNanos = 0L
    private val mutableState = MutableStateFlow(BilibiliLoginUiState())
    val state = mutableState.asStateFlow()

    fun select(method: BilibiliLoginMethod) {
        stop()
        mutableState.value = BilibiliLoginUiState(method = method, message = if (method == BilibiliLoginMethod.QR)
            "获取二维码后，使用哔哩哔哩客户端扫码" else "Cookie 仅在本机加密保存，用于哔哩哔哩账号验证")
    }

    fun stop() {
        generation++
        job?.cancel()
        job = null
        pendingQr = null
        mutableState.value = mutableState.value.copy(busy = false, qrUrl = null)
    }

    fun pause() {
        if (!mutableState.value.busy) return
        val challenge = pendingQr
        stop()
        pendingQr = challenge
        mutableState.value = mutableState.value.copy(message = "操作已暂停，请重新发起登录")
    }

    fun resume() {
        val challenge = pendingQr ?: return
        runOperation("正在检查扫码状态…") { token ->
            pendingQr = challenge
            poll(challenge, token)
        }
    }

    fun generateQr() = runOperation("正在获取二维码…") { token ->
        val challenge = repository.generateQr()
        currentCoroutineContext().ensureActive()
        pendingQr = challenge
        qrDeadlineNanos = System.nanoTime() + 180_000_000_000L
        poll(challenge, token)
    }

    private suspend fun poll(challenge: BilibiliQrChallenge, token: Long) {
        publish(token) { it.copy(qrUrl = challenge.url, message = "等待扫码 · 请使用哔哩哔哩客户端扫描") }
        // 服务通常在 180 秒过期；本地同时有界，网络错误立即停止，由用户重试。
        while (System.nanoTime() < qrDeadlineNanos) {
            delay(3_000)
            val result = repository.pollQr(challenge.key)
            currentCoroutineContext().ensureActive()
            when (result.status) {
                BilibiliQrStatus.WAITING -> Unit
                BilibiliQrStatus.SCANNED -> publish(token) { it.copy(message = "已扫码 · 请在手机上确认登录") }
                BilibiliQrStatus.EXPIRED -> {
                    publish(token) { it.copy(busy = false, qrUrl = null, message = "二维码已过期，请重新获取") }
                    pendingQr = null
                    return
                }
                BilibiliQrStatus.CONFIRMED -> {
                    publish(token) { it.copy(qrUrl = null, message = "正在验证账号并保存…") }
                    repository.login(requireNotNull(result.credential))
                    pendingQr = null
                    success(token)
                    return
                }
            }
        }
        pendingQr = null
        publish(token) { it.copy(busy = false, qrUrl = null, message = "二维码已过期，请重新获取") }
    }

    fun loginCookie(raw: String) = runOperation("正在验证 Cookie…") { token -> repository.login(raw); success(token) }
    fun importBrowser() = runOperation("正在读取浏览器并验证账号…") { token -> repository.importBrowser(); success(token) }

    private fun success(token: Long) = publish(token) { it.copy(busy = false, qrUrl = null, complete = true, message = "登录成功") }

    private fun runOperation(message: String, action: suspend (Long) -> Unit) {
        stop()
        val token = generation
        mutableState.value = mutableState.value.copy(busy = true, message = message, error = false, complete = false)
        job = scope.launch {
            try { action(token) } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) {
                if (generation == token) pendingQr = null
                publish(token) { it.copy(busy = false, qrUrl = null, error = true, message = accountErrorMessage(error)) }
            }
        }
    }

    private inline fun publish(token: Long, update: (BilibiliLoginUiState) -> BilibiliLoginUiState) {
        if (generation == token) mutableState.value = update(mutableState.value)
    }
}

internal fun accountErrorMessage(error: Exception): String = when (error) {
    is BilibiliAccountException, is BilibiliLoggedOutException -> error.message.orEmpty()
    else -> "账号操作失败，请重试"
}
