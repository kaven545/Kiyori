package com.kiyori.runtime.api.voice.relay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.R
import com.kiyori.platform.lifecycle.MainApplicationInitialization

/**
 * 保持本地 HTTP TTS 中转服务在后台稳定运行的前台服务，带常驻状态通知与一键停止按钮。
 */
class KiyoriTtsRelayForegroundService : Service() {
    companion object {
        private const val CHANNEL_ID = "kiyori_tts_relay_channel"
        private const val NOTIFICATION_ID = 28765
        const val ACTION_START = "com.kiyori.action.TTS_RELAY_START"
        const val ACTION_STOP = "com.kiyori.action.TTS_RELAY_STOP"
        const val EXTRA_PORT = "port"
        const val EXTRA_TOKEN = "token"

        fun start(context: Context, port: Int, token: String) {
            val intent = Intent(context, KiyoriTtsRelayForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_TOKEN, token)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, KiyoriTtsRelayForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
                .onFailure { KiyoriHttpTtsRelayServer.stop() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        (application as? MainApplicationInitialization)?.initializeMainApplication()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            KiyoriHttpTtsRelayServer.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val port = intent?.getIntExtra(EXTRA_PORT, KiyoriTtsRelayConfig.DEFAULT_HTTP_PORT)
            ?: KiyoriTtsRelayConfig.DEFAULT_HTTP_PORT
        val token = intent?.getStringExtra(EXTRA_TOKEN).orEmpty()
        startForeground(NOTIFICATION_ID, buildNotification(port))
        val started = KiyoriHttpTtsRelayServer.start(applicationContext, port, token)
        if (started.isFailure) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        KiyoriHttpTtsRelayServer.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Kiyori TTS 中转服务",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "保持本地 HTTP 文本转语音中转服务在后台运行，供其他软件调用"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(port: Int): Notification {
        val stopIntent = Intent(this, KiyoriTtsRelayForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kiyori_notification)
            .setContentTitle("Kiyori TTS 中转服务运行中")
            .setContentText("监听地址：http://127.0.0.1:$port/tts")
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "停止服务", stopPending)
            .build()
    }
}
