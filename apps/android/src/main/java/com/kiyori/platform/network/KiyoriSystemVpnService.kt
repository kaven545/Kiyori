package com.kiyori.platform.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.LocalServerSocket
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.R
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal const val MIHOMO_TUN_FD = 198
internal const val KIYORI_TUN_MTU = 1500
internal const val KIYORI_TUN_IPV6 = "fdfe:dcba:9876::1"
internal const val KIYORI_TUN_SOCKET_ENV = "KIYORI_MIHOMO_TUN_SOCKET"

enum class KiyoriSystemVpnPhase { IDLE, STARTING, CONNECTED, STOPPING, PERMISSION_REQUIRED, ERROR }

internal class MihomoTunSession(
    val service: KiyoriSystemVpnService,
    private val descriptor: ParcelFileDescriptor,
) : AutoCloseable {
    private val closed = AtomicBoolean()
    val available: Boolean get() = !closed.get() && !service.isEnding

    fun startCore(builder: ProcessBuilder, stop: (Process) -> Int): Process {
        check(available)
        val socketName = "kiyori-mihomo-" + UUID.randomUUID().toString().replace("-", "")
        val server = LocalServerSocket(socketName)
        // API 26/27 的 LocalServerSocket 尚未实现 Closeable，使用显式关闭句柄托管生命周期。
        return java.io.Closeable { server.close() }.use {
            builder.environment()[KIYORI_TUN_SOCKET_ENV] = socketName
            val process = startMihomoParentBoundProcess(builder::start)
            try {
                val deadline = SystemClock.elapsedRealtime() + 5_000L
                val poll = StructPollfd().apply {
                    fd = server.fileDescriptor
                    events = OsConstants.POLLIN.toShort()
                }
                while (SystemClock.elapsedRealtime() < deadline && process.isAlive && available) {
                    if (Os.poll(arrayOf(poll), 100) == 0) continue
                    val sent = server.accept().use { channel ->
                        if (channel.peerCredentials.uid == android.os.Process.myUid()) {
                            // sendmsg runs on the first write. The service keeps its own copy so
                            // serialized core reconfiguration can reuse the same Android interface.
                            channel.setFileDescriptorsForSend(arrayOf(descriptor.fileDescriptor))
                            channel.outputStream.write('K'.code)
                            true
                        } else {
                            false
                        }
                    }
                    if (sent) return process
                }
                throw IOException("Mihomo did not accept the VPN descriptor.")
            } catch (error: Exception) {
                stop(process)
                throw error
            }
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) descriptor.close()
    }
}

class KiyoriSystemVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ending = AtomicBoolean()
    internal val isEnding: Boolean get() = ending.get()
    private val manager by lazy { KiyoriNetworkProxyManager.getInstance(this) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (ending.get()) return START_NOT_STICKY
                if (prepare(this) != null) {
                    manager.systemVpnPermissionRequired()
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                try {
                    startForeground(NOTIFICATION_ID, notification(connected = false))
                } catch (error: SecurityException) {
                    manager.systemVpnStartRejected(error)
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                scope.launch { manager.startSystemVpn(this@KiyoriSystemVpnService) }
            }
            ACTION_STOP -> {
                ending.set(true)
                scope.launch { manager.stopSystemVpn(this@KiyoriSystemVpnService, revoked = false) }
            }
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    internal fun establish(config: KiyoriNetworkProxyConfig): MihomoTunSession {
        check(!ending.get() && prepare(this) == null)
        val builder = Builder()
            .setSession(getString(R.string.kiyori_system_vpn_title))
            .setMtu(KIYORI_TUN_MTU)
            .addAddress("198.18.0.1", 30)
            .addAddress(KIYORI_TUN_IPV6, 126)
            .addRoute("0.0.0.0", 0)
            .addRoute("::", 0)
            .addDnsServer("198.18.0.2")
        configureAppRouting(builder, config)
        val descriptor = builder.establish() ?: throw IOException("Android did not establish the VPN interface.")
        return MihomoTunSession(this, descriptor).also {
            if (ending.get()) {
                it.close()
                throw IOException("Android revoked the VPN while it was being established.")
            }
        }
    }

    private fun configureAppRouting(builder: Builder, config: KiyoriNetworkProxyConfig) {
        val selected = config.vpnPackages - packageName
        if (config.vpnAppMode != KiyoriVpnAppMode.INCLUDE) {
            // The native process, bridge processes and the main app share this UID.
            builder.addDisallowedApplication(packageName)
        }
        var added = 0
        for (name in selected) {
            try {
                // Reject aliases behind a shared UID as well as the canonical package name.
                @Suppress("DEPRECATION")
                if (packageManager.getApplicationInfo(name, 0).uid == applicationInfo.uid) continue
                when (config.vpnAppMode) {
                    KiyoriVpnAppMode.ALL -> break
                    KiyoriVpnAppMode.INCLUDE -> builder.addAllowedApplication(name)
                    KiyoriVpnAppMode.EXCLUDE -> builder.addDisallowedApplication(name)
                }
                added++
            } catch (_: PackageManager.NameNotFoundException) {
                // Visibility and installed packages can change while the VPN settings are open.
                KiyoriNetworkProxyLogStore.warning("VPN", "An app in the local VPN selection is unavailable.")
            }
        }
        if (config.vpnAppMode == KiyoriVpnAppMode.INCLUDE && added == 0) {
            throw IOException("The VPN include list contains no installed, visible application.")
        }
    }

    internal fun updateNotification(connected: Boolean) {
        if (!ending.get()) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(connected))
    }

    private fun notification(connected: Boolean): Notification {
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.kiyori_system_vpn_title), NotificationManager.IMPORTANCE_LOW),
        )
        val stop = PendingIntent.getService(
            this, NOTIFICATION_ID, Intent(this, javaClass).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(getString(R.string.kiyori_system_vpn_title))
            .setContentText(getString(if (connected) R.string.kiyori_system_vpn_connected else R.string.kiyori_system_vpn_starting))
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, getString(R.string.kiyori_system_vpn_disconnect), stop).build())
            .build()
    }

    override fun onRevoke() {
        ending.set(true)
        manager.systemVpnRevoked(this)
    }

    internal fun finish() {
        ending.set(true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        ending.set(true)
        manager.systemVpnRevoked(this)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "kiyori_system_vpn"
        private const val NOTIFICATION_ID = 0x4B11
        private const val ACTION_START = "com.kiyori.system_vpn.START"
        private const val ACTION_STOP = "com.kiyori.system_vpn.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, KiyoriSystemVpnService::class.java).setAction(ACTION_START))
        }
    }
}
