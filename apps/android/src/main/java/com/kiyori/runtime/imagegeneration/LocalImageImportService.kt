package com.kiyori.runtime.imagegeneration

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.kiyori.data.imagegeneration.LocalImageLibrary
import com.kiyori.data.imagegeneration.LocalImageFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 用户显式导入的前台传输；退出页面不取消，通知和模型页共用同一取消入口。 */
class LocalImageImportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ownsTransfer = false
    private var transferRevision = 0L
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "cancel") { LocalImageLibrary.get(this).cancel(); if (!ownsTransfer) stopSelf(); return START_NOT_STICKY }
        val library = LocalImageLibrary.get(this)
        if (ownsTransfer && library.state.value.busy) return START_NOT_STICKY
        val revision = ++transferRevision
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("local_image_import", "图片模型导入", NotificationManager.IMPORTANCE_LOW))
            val cancel = PendingIntent.getService(this, 7403, Intent(this, javaClass).setAction("cancel"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startForeground(7403, Notification.Builder(this, "local_image_import").setSmallIcon(android.R.drawable.ic_menu_gallery)
                .setContentTitle("本地图片生成").setContentText("正在导入并校验模型，已安装文件保持可用")
                .addAction(Notification.Action.Builder(null, "取消导入", cancel).build()).setOngoing(true).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            ownsTransfer = library.import(requireNotNull(intent?.data), requireNotNull(intent.getStringExtra("name")),
                LocalImageFormat.valueOf(requireNotNull(intent.getStringExtra("format"))), intent.getStringExtra("soc").orEmpty())
            if (!ownsTransfer) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
            scope.launch {
                library.state.first { !it.busy }
                // 已完成传输的旧回调不能停止随后用户显式发起的新传输。
                if (revision == transferRevision) { ownsTransfer = false; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(startId) }
            }
        } catch (failure: Exception) {
            com.kiyori.platform.logging.KiyoriLogger.e("LocalImageImport", "Import service failed (${failure.javaClass.simpleName})")
            LocalImageLibrary.get(this).reportImportFailure(failure)
            if (ownsTransfer) LocalImageLibrary.get(this).cancel()
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) { if (ownsTransfer) LocalImageLibrary.get(this).cancel(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onDestroy() { if (ownsTransfer) LocalImageLibrary.get(this).cancel(); scope.cancel(); super.onDestroy() }
}
