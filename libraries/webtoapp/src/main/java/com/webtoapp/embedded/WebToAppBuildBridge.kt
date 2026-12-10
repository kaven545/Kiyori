package com.webtoapp.embedded

import android.content.*
import android.os.*
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.core.apkbuilder.BuildResult
import com.webtoapp.data.model.*
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlin.coroutines.resume

/** 工作区直接导出和上游工作台使用同一个 ApkBuilder，IPC 仅交接不可变输入与终态。 */
object WebToAppBuildClient {
    suspend fun build(context: Context, source: File, packageName: String, name: String,
        versionName: String, versionCode: Int, icon: android.net.Uri?, progress: (Int, String) -> Unit): File {
        val root = File(context.cacheDir, "webtoapp-handoff/${UUID.randomUUID()}")
        val handedOff = AtomicBoolean()
        val terminal = AtomicBoolean()
        try {
            withContext(Dispatchers.IO) {
                val target = root
                check(target.mkdirs())
                try {
                    val directory = File(target, "source").apply { check(mkdirs()) }
                    source.walkTopDown().forEach { file ->
                        currentCoroutineContext().ensureActive()
                        require(!java.nio.file.Files.isSymbolicLink(file.toPath())) { "Symbolic links are not export inputs" }
                        val dest = File(directory, file.relativeTo(source).path)
                        if (file.isDirectory) check(dest.isDirectory || dest.mkdirs())
                        else file.inputStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
                    }
                    if (icon != null) context.contentResolver.openInputStream(icon).use { input ->
                        requireNotNull(input) { "Cannot read export icon" }
                        File(target, "icon").outputStream().use { input.copyTo(it) }
                    }
                } catch (error: Throwable) {
                    target.deleteRecursively()
                    throw error
                }
            }
            return withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    val finished = AtomicBoolean()
                    var channel: Messenger? = null
                    var bound = false
                    lateinit var connection: ServiceConnection
                    fun release() { if (bound) { bound = false; context.unbindService(connection) } }
                    fun complete(result: Result<File>) {
                        if (!finished.compareAndSet(false, true)) return
                        terminal.set(true)
                        release()
                        continuation.resumeWith(result)
                    }
                    val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                        override fun onReceiveResult(code: Int, resultData: Bundle?) {
                            val data = resultData ?: Bundle.EMPTY
                            if (code == 0) { if (continuation.isActive) progress(data.getInt("progress"), data.getString("status").orEmpty()); return }
                            if (code == 1) complete(runCatching {
                                File(requireNotNull(data.getString("file"))).also { check(it.isFile && it.length() > 0) }
                            }) else complete(Result.failure(IllegalStateException(data.getString("error") ?: "WebToApp build failed")))
                        }
                    }
                    connection = object : ServiceConnection {
                        override fun onServiceConnected(component: ComponentName, binder: IBinder) {
                            if (!continuation.isActive) { release(); return }
                            channel = Messenger(binder)
                            try {
                                channel!!.send(Message.obtain(null, 1).apply { data = Bundle().apply {
                                    putString("root", root.path); putString("id", root.name)
                                    putString("package", packageName); putString("name", name)
                                    putString("versionName", versionName); putInt("versionCode", versionCode)
                                    putParcelable("receiver", receiver)
                                } })
                                handedOff.set(true)
                            } catch (error: Exception) { complete(Result.failure(error)) }
                        }
                        override fun onServiceDisconnected(component: ComponentName) {
                            complete(Result.failure(IllegalStateException("WebToApp build process disconnected")))
                        }
                        override fun onBindingDied(component: ComponentName) { onServiceDisconnected(component) }
                        override fun onNullBinding(component: ComponentName) { onServiceDisconnected(component) }
                    }
                    try {
                        bound = context.bindService(Intent(context, WebToAppBuildService::class.java), connection, Context.BIND_AUTO_CREATE)
                        if (!bound) complete(Result.failure(IllegalStateException("Cannot bind WebToApp build service")))
                    } catch (error: Exception) { complete(Result.failure(error)) }
                    continuation.invokeOnCancellation {
                        Handler(Looper.getMainLooper()).post {
                            runCatching { channel?.send(Message.obtain(null, 2).apply { data = Bundle().apply { putString("id", root.name) } }) }
                            release()
                        }
                    }
                }
            }
        } finally {
            // 取消后的构建仍可能在退出同步 I/O；移交成功后由服务在真正终态清理。
            // 与 ServiceConnection 串行决定所有权，避免后台取消恰好撞上 Binder 移交。
            val shouldClean = withContext(NonCancellable + Dispatchers.Main.immediate) { !handedOff.get() || terminal.get() }
            if (shouldClean) withContext(NonCancellable + Dispatchers.IO) { root.deleteRecursively() }
        }
    }
}

class WebToAppBuildService : WebToAppService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<String, Job>()
    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            val data = message.data.apply { classLoader = ResultReceiver::class.java.classLoader }
            val id = data.getString("id") ?: return
            if (message.what == 2) { jobs[id]?.cancel(); return }
            if (message.what != 1 || jobs.containsKey(id)) return
            @Suppress("DEPRECATION") val receiver = data.getParcelable<ResultReceiver>("receiver") ?: return
            val job = scope.launch(start = CoroutineStart.LAZY) {
                var root: File? = null
                try {
                    val candidate = File(requireNotNull(data.getString("root"))).canonicalFile
                    val allowed = File(applicationInfo.dataDir, "cache/webtoapp-handoff").canonicalFile
                    require(candidate.parentFile == allowed && candidate.name == id && candidate.isDirectory)
                    root = candidate
                    val project = WebApp(name = requireNotNull(data.getString("name")), url = "",
                        appType = AppType.HTML, packageName = requireNotNull(data.getString("package")),
                        iconPath = File(candidate, "icon").takeIf(File::isFile)?.path,
                        htmlConfig = WebToAppHtmlInput.fromDirectory(id, File(candidate, "source")),
                        apkExportConfig = ApkExportConfig(customPackageName = data.getString("package"),
                            customVersionName = data.getString("versionName"), customVersionCode = data.getInt("versionCode"),
                            autoVersionBump = false))
                    val operation = currentCoroutineContext()
                    when (val result = ApkBuilder(this@WebToAppBuildService).buildApk(project) { percent, status ->
                        operation.ensureActive()
                        receiver.send(0, Bundle().apply { putInt("progress", percent); putString("status", status) })
                    }) {
                        is BuildResult.Success -> receiver.send(1, Bundle().apply { putString("file", result.apkFile.path) })
                        is BuildResult.Error -> error(result.message)
                    }
                } catch (error: Exception) {
                    receiver.send(-1, Bundle().apply { putString("error", error.message ?: error.javaClass.simpleName) })
                    if (error is CancellationException) throw error
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) { root?.deleteRecursively() }
                    jobs.remove(id)
                }
            }
            jobs[id] = job
            job.start()
        }
    })
    override fun onBind(intent: Intent): IBinder = messenger.binder
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
