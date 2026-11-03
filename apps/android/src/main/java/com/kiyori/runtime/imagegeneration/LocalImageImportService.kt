package com.kiyori.runtime.imagegeneration

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import com.kiyori.data.imagegeneration.LocalImageLibrary
import com.kiyori.data.imagegeneration.LocalImageFormat
import com.kiyori.data.imagegeneration.LocalImageDownloadSource
import com.kiyori.data.imagegeneration.LocalImageLibraryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** 用户显式导入的前台传输；退出页面不取消，通知和模型页共用同一取消入口。 */
class LocalImageImportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ownsTransfer = false
    private var transferRevision = 0L
    private var wakeLock: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "cancel") { LocalImageLibrary.get(this).cancel(); if (!ownsTransfer) stopSelf(); return START_NOT_STICKY }
        val library = LocalImageLibrary.get(this)
        if (ownsTransfer && library.state.value.busy) return START_NOT_STICKY
        val revision = ++transferRevision
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("local_image_import", "图片模型传输", NotificationManager.IMPORTANCE_LOW))
            val serviceTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            ServiceCompat.startForeground(this, 7403, notification(library.state.value), serviceTypes)
            releaseWakeLock()
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Kiyori:LocalImageTransfer").apply {
                setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L)
            }
            ownsTransfer = if (intent?.action in setOf(DOWNLOAD_ANIMA, DOWNLOAD_MODEL)) library.download(intent?.getStringExtra("model_id") ?: com.kiyori.data.imagegeneration.LocalImageDownloadCatalog.anima.modelId,
                LocalImageDownloadSource.valueOf(requireNotNull(intent?.getStringExtra("source"))))
            else library.import(requireNotNull(intent?.data), requireNotNull(intent.getStringExtra("name")),
                LocalImageFormat.valueOf(requireNotNull(intent.getStringExtra("format"))), intent.getStringExtra("soc").orEmpty())
            if (!ownsTransfer) { releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
            scope.launch {
                try {
                    var last = 0L; var phase: String? = null
                    library.state.onEach { state ->
                        val now = SystemClock.elapsedRealtime()
                        if (revision == transferRevision && state.busy && (phase != state.message || now - last >= 1000)) {
                            manager.notify(7403, notification(state)); last = now; phase = state.message
                        }
                    }.first { !it.busy }
                } catch (failure: CancellationException) { throw failure }
                catch (failure: Exception) { if (revision == transferRevision) { library.reportImportFailure(failure); library.cancel() } }
                finally {
                    // 已完成传输的旧回调不能停止随后用户显式发起的新传输。
                    if (revision == transferRevision) { ownsTransfer = false; releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(startId) }
                }
            }
        } catch (failure: Exception) {
            com.kiyori.platform.logging.KiyoriLogger.e("LocalImageImport", "Import service failed (${failure.javaClass.simpleName})")
            LocalImageLibrary.get(this).reportImportFailure(failure)
            if (ownsTransfer) LocalImageLibrary.get(this).cancel()
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
        return START_NOT_STICKY
    }
    private fun releaseWakeLock() { if (wakeLock?.isHeld == true) wakeLock?.release(); wakeLock = null }
    private fun notification(state: LocalImageLibraryState): Notification {
        val cancel = PendingIntent.getService(this, 7403, Intent(this, javaClass).setAction("cancel"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(this, "local_image_import").setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setContentTitle("图片生成").setContentText(state.message ?: "准备传输并校验模型")
            .addAction(Notification.Action.Builder(null, "取消传输", cancel).build()).setOngoing(true).setOnlyAlertOnce(true)
        if (state.totalBytes > 0) builder.setProgress(1000, (state.bytes.toDouble() / state.totalBytes * 1000).toInt().coerceIn(0, 1000), false)
        else builder.setProgress(0, 0, true)
        return builder.build()
    }
    override fun onTimeout(startId: Int, fgsType: Int) { if (ownsTransfer) LocalImageLibrary.get(this).cancel(); releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onDestroy() { if (ownsTransfer) LocalImageLibrary.get(this).cancel(); releaseWakeLock(); scope.cancel(); super.onDestroy() }
    companion object {
        const val DOWNLOAD_ANIMA = "download_anima_sm8850"
        const val DOWNLOAD_MODEL = "download_model"
    }
}
