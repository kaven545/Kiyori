package com.kiyori.antigravityruntime

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.RemoteException
import com.kiyori.engine.ipc.IAntigravityEvents
import com.kiyori.engine.ipc.IAntigravityRuntime
import com.kiyori.engine.ipc.antigravity.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

private val processNonce = UUID.randomUUID().toString()

/** 仅暴露固定的账号操作。调用方不能下发命令、工作目录或登录地址。 */
class AntigravityService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var active: Attempt? = null

    private class Attempt(val client: IBinder, val lease: AntigravityCoordinator.ActiveLease) : IBinder.DeathRecipient {
        lateinit var task: Job
        val answer = CompletableDeferred<String>()
        var waiting = false
        var finalReport: Report? = null
        override fun binderDied() { task.cancel() }
    }

    private fun verifyHost() {
        val host = if (packageName == "$COMPONENT.clone") "com.kiyori.clone" else "com.kiyori"
        val uid = Binder.getCallingUid()
        if (packageManager.getPackagesForUid(uid)?.singleOrNull() != host ||
            packageManager.checkSignatures(packageName, host) != PackageManager.SIGNATURE_MATCH
        ) throw SecurityException("UNTRUSTED_HOST")
    }

    private val binder = object : IAntigravityRuntime.Stub() {
        override fun start(action: String, port: Int, secret: String, events: IAntigravityEvents): Boolean {
            verifyHost()
            val operation = Operation.entries.firstOrNull { it.name == action } ?: return false
            if (port !in 1..65535 || !secret.matches(Regex("[a-f0-9]{48}"))) return false
            val lease = AntigravityCoordinator.tryAcquire(
                id = "account_${UUID.randomUUID().toString().take(8)}",
                kind = AntigravityCoordinator.LeaseKind.ACCOUNT_OPERATION,
            ) ?: return false
            val attempt = Attempt(events.asBinder(), lease)
            val identityStore = AntigravityIdentityStore(File(noBackupFilesDir, "antigravity_identity.json"))
            // 先构造子任务并绑定死亡通知，再允许进程启动。取消与服务销毁共用同一任务。
            attempt.task = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val cli = NativeCli(
                        File(applicationInfo.nativeLibraryDir, "libantigravity_cli.so"),
                        File(noBackupFilesDir, "official"), File(cacheDir, "tmp"),
                        BuildConfig.AGY_VERSION, port, secret,
                    )
                    val probe = Probe(
                        cli = cli,
                        version = BuildConfig.AGY_VERSION,
                        processId = processNonce,
                        marker = File(noBackupFilesDir, "last-verified-process"),
                        identityStore = identityStore,
                    )
                    probe.check(
                        publish = { report ->
                            synchronized(lock) { attempt.waiting = report.url != null }
                            if (report.busy) events.onReport(report.encode()) else attempt.finalReport = report
                        },
                        logout = operation == Operation.LOGOUT,
                        login = if (operation == Operation.LOGIN) ({ attempt.answer.await() }) else null,
                    )
                } catch (_: RemoteException) {
                    // 连接断开会取消待处理授权；旧结果不得送到下次绑定。
                }
            }
            synchronized(lock) {
                if (active != null) {
                    attempt.task.cancel()
                    AntigravityCoordinator.release(lease)
                    return false
                }
                try {
                    attempt.client.linkToDeath(attempt, 0)
                } catch (_: RemoteException) {
                    attempt.task.cancel()
                    AntigravityCoordinator.release(lease)
                    return false
                }
                active = attempt
            }
            // 取消可能早于 IO 调度，清理不能只依赖协程体内的 finally。
            attempt.task.invokeOnCompletion {
                synchronized(lock) { if (active === attempt) active = null }
                AntigravityCoordinator.release(attempt.lease)
                attempt.answer.cancel()
                runCatching { attempt.client.unlinkToDeath(attempt, 0) }
                attempt.finalReport?.let { report -> runCatching { events.onReport(report.encode()) } }
            }
            attempt.task.start()
            return true
        }

        override fun submit(events: IAntigravityEvents, code: String): Boolean {
            verifyHost()
            if (!LoginInput.validCode(code)) return false
            return synchronized(lock) {
                val attempt = active ?: return false
                if (attempt.client != events.asBinder() || !attempt.waiting) return false
                attempt.waiting = false
                attempt.answer.complete(code)
            }
        }

        override fun cancel(events: IAntigravityEvents) {
            verifyHost()
            synchronized(lock) { active?.takeIf { it.client == events.asBinder() }?.task?.cancel() }
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        synchronized(lock) { active?.task?.cancel() }
        return false
    }

    override fun onDestroy() {
        synchronized(lock) { active?.task?.cancel() }
        scope.cancel()
        super.onDestroy()
    }
}
