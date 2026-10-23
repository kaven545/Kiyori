package com.kiyori.runtime.anima

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.kiyori.data.anima.AnimaModelLibraryState
import com.kiyori.data.anima.AnimaModelRepository
import com.kiyori.data.anima.AnimaModelTransferSession
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 主进程的模型传输生命周期；下载、校验、安装及串行状态仍归 AnimaModelRepository。 */
class AnimaModelTransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var current: AnimaModelTransferSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var latestStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val repository = AnimaModelRepository.get(this)
        if (intent?.action == CANCEL) {
            intent.getStringExtra(ID)?.let { repository.foregroundTransfer(it)?.cancel() }
            finishIdle()
            return START_NOT_STICKY
        }
        val id = intent?.getStringExtra(ID)
        val session = id?.let(repository::foregroundTransfer)
        // 不恢复 Intent 中的地址或自动重新下载；进程死亡由仓库事务恢复清理，下次由用户重新发起。
        if (intent?.action != START || session == null) {
            finishIdle()
            return START_NOT_STICKY
        }
        if (current === session) return START_NOT_STICKY
        if (current?.finished?.isCompleted == false) {
            session.abort("ANIMA_TRANSFER_SERVICE_BUSY")
            return START_NOT_STICKY
        }
        current = session
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Anima 模型传输", NotificationManager.IMPORTANCE_LOW))
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, notification(repository.state.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(NOTIFICATION, notification(repository.state.value))
            releaseWakeLock()
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Kiyori:AnimaModelTransfer").apply {
                    setReferenceCounted(false)
                    acquire(6 * 60 * 60 * 1000L)
                }
            session.foregroundReady.complete(Unit)
            scope.launch {
                val observer = launch {
                    var last = 0L
                    var phase: String? = null
                    repository.state.collect { state ->
                        val now = SystemClock.elapsedRealtime()
                        if (current === session && (phase != state.operation || now - last >= 1000)) {
                            last = now
                            phase = state.operation
                            try { manager.notify(NOTIFICATION, notification(state)) }
                            catch (failure: Exception) {
                                KiyoriLogger.w("AnimaModelTransfer", "Notification update failed (${failure.javaClass.simpleName})")
                                session.abort("ANIMA_TRANSFER_FOREGROUND_FAILED")
                                current = null
                                releaseWakeLock()
                                finishIdle()
                            }
                        }
                    }
                }
                try { session.finished.await() }
                finally {
                    observer.cancel()
                    // 旧操作完成回调不能移除后续操作的通知或取消其唤醒锁。
                    if (current === session) {
                        current = null
                        releaseWakeLock()
                        finishIdle()
                    }
                }
            }
        } catch (failure: Exception) {
            KiyoriLogger.w("AnimaModelTransfer", "Foreground setup failed (${failure.javaClass.simpleName})")
            session.abort("ANIMA_TRANSFER_FOREGROUND_FAILED")
            current = null
            releaseWakeLock()
            finishIdle()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        current?.abort("ANIMA_TRANSFER_TIMEOUT")
        // 系统超时后仅有几秒退出服务；同步读取在下一取消边界结束，不阻塞主线程等待清理。
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        current?.takeUnless { it.finished.isCompleted }?.abort("ANIMA_TRANSFER_SERVICE_STOPPED")
        current = null
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
        wakeLock = null
    }

    private fun finishIdle() {
        // 系统可能已有尚未投递的新 start；使用最近收到的 id，让系统拒绝旧任务的停止请求。
        // 取消 Intent 同样产生新的 startId，不能只使用最初启动传输时的 id。
        if (current == null && stopSelfResult(latestStartId)) stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun notification(state: AnimaModelLibraryState): Notification {
        val cancel = PendingIntent.getService(this, 7411,
            Intent(this, AnimaModelTransferService::class.java).setAction(CANCEL)
                .setData(Uri.parse("kiyori-anima-transfer:${current?.id}")).putExtra(ID, current?.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, CHANNEL).setContentTitle("Anima 模型库")
            .setContentText(state.operation ?: "正在结束模型操作")
            .setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "取消", cancel).build())
        if (state.totalBytes > 0) builder.setProgress(1000,
            ((state.completedBytes.toDouble() / state.totalBytes) * 1000).toInt().coerceIn(0, 1000), false)
        else builder.setProgress(0, 0, true)
        return builder.build()
    }

    companion object {
        internal const val START = "com.kiyori.anima.MODEL_TRANSFER"
        internal const val ID = "transfer_id"
        internal const val CANCEL = "com.kiyori.anima.CANCEL_MODEL_TRANSFER"
        private const val CHANNEL = "anima_model_transfer"
        private const val NOTIFICATION = 7410
    }
}
