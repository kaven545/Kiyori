package com.abrah.nightmare.embedded

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import com.abrah.nightmare.CrashReport
import com.abrah.nightmare.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel

/**
 * 进程级单飞启动准备与退出诊断交接：
 * - 先在 IO 完成全部初始化准备，再在 IO 调用一次 [CrashReport.pending] 生成票据；
 * - [HarnessViewModel] 构造期间仅从内存 [peek] 读取并由宿主工厂立即 [acknowledge] 释放长 trace；
 * - 等待者取消不取消进行中的准备/取证；只有准备异常结束且无票据时才允许 [retryFailed]。
 */
internal object GenerationPreparation {
    private val lock = Any()
    private var ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private var io = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var pendingProvider: (Application) -> CrashReport.Report? = { app -> CrashReport.pending(app) }

    private var attempt = 0L
    private var work: Deferred<Unit>? = null
    private var failedEpoch: Long? = null
    private var published: Ticket? = null
    private var lastDiagnosticFailure: String? = null

    private data class Ticket(val epoch: Long, val report: CrashReport.Report?)

    suspend fun await(app: Application, prepare: suspend (Application) -> Unit) {
        val job = synchronized(lock) {
            work ?: run {
                val epoch = ++attempt
                failedEpoch = null
                val reader = pendingProvider
                io.async {
                    try {
                        prepare(app)
                        val report = try {
                            reader(app)
                        } catch (c: CancellationException) {
                            throw c
                        } catch (e: Exception) {
                            recordDiagnosticFailure(e.javaClass.simpleName)
                            null
                        }
                        synchronized(lock) {
                            if (attempt == epoch) {
                                published = Ticket(epoch, report)
                                failedEpoch = null
                            }
                        }
                    } catch (t: Throwable) {
                        synchronized(lock) {
                            if (attempt == epoch && published == null) {
                                failedEpoch = epoch
                            }
                        }
                        throw t
                    }
                }.also { work = it }
            }
        }
        job.await()
    }

    fun currentEpoch(): Long = synchronized(lock) { attempt }

    fun peek(): CrashReport.Report? = synchronized(lock) { published?.report }

    fun acknowledge(epoch: Long) {
        synchronized(lock) {
            if (published?.epoch == epoch) {
                published = null
            }
        }
    }

    fun retryFailed(epoch: Long): Boolean = synchronized(lock) {
        val current = work
        if (attempt == epoch && published == null && failedEpoch == epoch && current != null && current.isCompleted) {
            work = null
            failedEpoch = null
            true
        } else {
            false
        }
    }

    internal fun lastDiagnosticError(): String? = synchronized(lock) { lastDiagnosticFailure }

    private fun recordDiagnosticFailure(errorType: String) {
        synchronized(lock) { lastDiagnosticFailure = errorType }
        Log.w("ImageGenerationStartup", "Exit diagnostics skipped: type=$errorType")
    }

    internal fun resetForTest(
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        pending: (Application) -> CrashReport.Report? = { app -> CrashReport.pending(app) },
    ) {
        val previous = synchronized(lock) {
            val oldScope = io
            ioDispatcher = dispatcher
            io = CoroutineScope(SupervisorJob() + dispatcher)
            pendingProvider = pending
            attempt = 0L
            work = null
            failedEpoch = null
            published = null
            lastDiagnosticFailure = null
            oldScope
        }
        previous.cancel()
    }
}

/**
 * Activity 保留的轻量脚本操作槽：只保存字符串值与递增 nonce，不持有 Intent 或 Activity，不写 Bundle。
 * 旋转继续未消费项；已经交接给 ViewModel 的 nonce 绝不重放。
 */
internal class PendingOpViewModel : ViewModel() {
    var pending by mutableStateOf<String?>(null)
        private set
    var nonce by mutableIntStateOf(0)
        private set
    private var lastConsumedNonce = 0

    fun enqueue(op: String) {
        pending = op
        nonce++
    }

    fun takeIfCurrent(expectedNonce: Int): String? {
        if (expectedNonce <= 0 || expectedNonce != nonce || expectedNonce <= lastConsumedNonce) {
            return null
        }
        val op = pending ?: return null
        lastConsumedNonce = expectedNonce
        pending = null
        return op
    }
}

@Composable
private fun startupString(@StringRes id: Int, vararg args: Any): String {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val confirmedTags = NightmareLocales.rememberConfirmedTags()
    return remember(context, configuration, confirmedTags, id, args.contentHashCode()) {
        val localized = NightmareContext.wrap(context)
        if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
    }
}

/** 初始化顺序不变，但首帧与错误反馈不能等待模型目录 IO。 */
@Composable
fun ImageGenerationStartup(initialize: suspend () -> Unit, content: @Composable () -> Unit) {
    var ready by remember { mutableStateOf(false) }
    var failedStage by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failedStage = null
        // 先提交 loading 帧，避免 VM/目录初始化占用首帧预算。
        withFrameNanos { }
        withFrameNanos { }
        try {
            initialize()
            ready = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val stage = "PREPARE_FAILED"
            Log.e(
                "ImageGenerationStartup",
                "Image generation initialization failed: stage=$stage type=${error.javaClass.simpleName}",
            )
            failedStage = stage
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (ready) content() else Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Text(startupString(R.string.kiyori_gen_title), style = MaterialTheme.typography.titleLarge)
            val stage = failedStage
            if (stage != null) {
                Icon(
                    Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp),
                )
                Text(
                    startupString(R.string.kiyori_gen_startup_failed_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    startupString(R.string.kiyori_gen_startup_failed_detail, stage),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                FilledTonalButton(onClick = { attempt++ }) {
                    Text(startupString(R.string.kiyori_gen_startup_retry))
                }
            } else {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                Text(
                    startupString(R.string.kiyori_gen_startup_preparing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
