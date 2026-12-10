package com.webtoapp.embedded

import androidx.room.withTransaction
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import com.webtoapp.WebToAppApplication
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.core.apkbuilder.ApkExportPreflight
import com.webtoapp.core.apkbuilder.BuildHistoryReader
import com.webtoapp.core.apkbuilder.BuildResult
import com.webtoapp.core.apkbuilder.ExportRuntimeEnsure
import com.webtoapp.core.app.ProjectDirCleaner
import com.webtoapp.core.appcache.AppCacheCleaner
import com.webtoapp.core.logging.AppLogger
import com.webtoapp.core.script.UserScriptStorage
import com.webtoapp.data.model.ApkExportConfig
import com.webtoapp.data.model.AppCategory
import com.webtoapp.data.model.AppType
import com.webtoapp.data.model.HtmlConfig
import com.webtoapp.data.model.HtmlFile
import com.webtoapp.data.model.MultiWebConfig
import com.webtoapp.data.model.MultiWebSite
import com.webtoapp.data.model.OrientationMode
import com.webtoapp.data.model.UserAgentMode
import com.webtoapp.data.model.WebApp
import com.webtoapp.data.model.WebViewConfig
import com.webtoapp.data.model.withRuntimePermissionsSyncedFromFeatures
import com.webtoapp.util.HtmlProjectHelper
import com.webtoapp.util.HtmlStorage
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/**
 * 跨进程 AI 工具桥：主进程 `StandardWebPackagerTools` 经此窄接口与 `:webtoapp` 中的唯一项目/打包状态所有者通信，
 * 不在主进程打开第二个 Room 数据库实例，也不复制任何构建或签名实现。
 *
 * 传输协议严格使用 `Message.replyTo = Messenger(...)`（纯框架 final Parcelable，彻底规避匿名 `ResultReceiver`
 * 跨进程反序列化在 BootClassLoader 下触发 `BadParcelableException` 导致 `:webtoapp` 崩溃的问题），
 * 并对超过 48 KB 的请求/响应自动落盘文件交接，规避 Binder 1 MB 事务上限。
 */
object WebToAppAgentClient {
    const val HANDOFF_DIR_NAME = "webtoapp-agent-handoff"
    const val REPLY_DIR_NAME = "webtoapp-agent-replies"

    internal const val MSG_REQUEST = 1
    internal const val MSG_CANCEL = 2

    internal const val REPLY_PROGRESS = 10
    internal const val REPLY_SUCCESS = 11
    internal const val REPLY_ERROR = 12

    internal const val INLINE_PAYLOAD_LIMIT_CHARS = 48_000

    private class TransientDisconnectException(message: String) : IllegalStateException(message)

    suspend fun execute(
        context: Context,
        requestJson: String,
        handoffRoot: File? = null,
        timeoutMs: Long = 240_000L,
        onProgress: ((progress: Int, status: String) -> Unit)? = null,
        explicitOperationId: String? = null,
    ): String {
        val appContext = context.applicationContext
        val baseRequestId = explicitOperationId?.trim()?.takeIf { it.isNotEmpty() }
            ?: handoffRoot?.name
            ?: UUID.randomUUID().toString()
        var effectiveHandoffRoot = handoffRoot
        var inlineRequest: String? = requestJson
        var requestFilePath: String? = null

        try {
            if (requestJson.length > INLINE_PAYLOAD_LIMIT_CHARS) {
                val staged = withContext(Dispatchers.IO) {
                    val dir = effectiveHandoffRoot
                        ?: File(File(appContext.cacheDir, HANDOFF_DIR_NAME), UUID.randomUUID().toString()).apply {
                            check(isDirectory || mkdirs()) { "Unable to create agent payload staging dir" }
                        }
                    val reqFile = File(dir, "request.json")
                    reqFile.writeText(requestJson, Charsets.UTF_8)
                    dir to reqFile.absolutePath
                }
                effectiveHandoffRoot = staged.first
                requestFilePath = staged.second
                inlineRequest = null
            }

            // 已发送请求的提交状态可能未知，绝不能自动重放有副作用的动作。
            return executeOnce(
                context = appContext,
                requestId = baseRequestId,
                handoffName = effectiveHandoffRoot?.name,
                inlineRequest = inlineRequest,
                requestFilePath = requestFilePath,
                handoffRoot = effectiveHandoffRoot,
                timeoutMs = timeoutMs,
                onProgress = onProgress,
            )
        } finally {
            if (effectiveHandoffRoot != null) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { effectiveHandoffRoot.deleteRecursively() }
                }
            }
        }
    }

    private suspend fun executeOnce(
        context: Context,
        requestId: String,
        handoffName: String?,
        inlineRequest: String?,
        requestFilePath: String?,
        handoffRoot: File?,
        timeoutMs: Long,
        onProgress: ((progress: Int, status: String) -> Unit)?,
    ): String {
        return withTimeout(timeoutMs) {
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    val finished = AtomicBoolean(false)
                    val requestDispatched = AtomicBoolean(false)
                    var channel: Messenger? = null
                    var bound = false
                    lateinit var connection: ServiceConnection

                    fun release() {
                        if (bound) {
                            bound = false
                            runCatching { context.unbindService(connection) }
                        }
                    }

                    fun complete(result: Result<String>) {
                        if (!finished.compareAndSet(false, true)) return
                        release()
                        continuation.resumeWith(result)
                    }

                    val replyMessenger = Messenger(object : Handler(Looper.getMainLooper()) {
                        override fun handleMessage(msg: Message) {
                            val data = msg.data ?: Bundle.EMPTY
                            when (msg.what) {
                                REPLY_PROGRESS -> {
                                    if (continuation.isActive && onProgress != null) {
                                        onProgress(data.getInt("progress", 0), data.getString("status").orEmpty())
                                    }
                                }
                                REPLY_SUCCESS -> {
                                    val replyFilePath = data.getString("response_file")
                                    if (!replyFilePath.isNullOrBlank()) {
                                        val readResult = runCatching {
                                            val file = File(replyFilePath)
                                            val content = file.readText(Charsets.UTF_8)
                                            runCatching { file.delete() }
                                            content
                                        }
                                        complete(readResult)
                                    } else {
                                        complete(Result.success(data.getString("response").orEmpty()))
                                    }
                                }
                                REPLY_ERROR -> {
                                    complete(
                                        Result.failure(
                                            IllegalStateException(
                                                data.getString("error") ?: "WebToApp agent operation failed",
                                            ),
                                        ),
                                    )
                                }
                            }
                        }
                    })

                    connection = object : ServiceConnection {
                        override fun onServiceConnected(component: ComponentName, binder: IBinder) {
                            if (!continuation.isActive) {
                                release()
                                return
                            }
                            channel = Messenger(binder)
                            try {
                                val msg = Message.obtain(null, MSG_REQUEST).apply {
                                    replyTo = replyMessenger
                                    data = Bundle().apply {
                                        putString("id", requestId)
                                        if (inlineRequest != null) putString("request", inlineRequest)
                                        if (requestFilePath != null) putString("request_file", requestFilePath)
                                        if (handoffRoot != null) putString("handoff_root", handoffRoot.absolutePath)
                                        if (handoffName != null) putString("handoff_name", handoffName)
                                    }
                                }
                                channel!!.send(msg)
                                requestDispatched.set(true)
                            } catch (error: Exception) {
                                complete(
                                    Result.failure(
                                        TransientDisconnectException(
                                            "IPC_UNAVAILABLE: 请求尚未送达后台服务，可安全重试（${error.message ?: error.javaClass.simpleName}）",
                                        ),
                                    ),
                                )
                            }
                        }

                        override fun onServiceDisconnected(component: ComponentName) {
                            val msg = if (requestDispatched.get()) {
                                "RESULT_UNKNOWN: 请求已发出（operation_id=$requestId）但服务在回复前断连；请先查询项目或构建历史确认执行结果，勿直接重放写操作"
                            } else {
                                "IPC_UNAVAILABLE: 后台服务在请求发送前断连，可安全重试"
                            }
                            complete(Result.failure(TransientDisconnectException(msg)))
                        }

                        override fun onBindingDied(component: ComponentName) {
                            val msg = if (requestDispatched.get()) {
                                "RESULT_UNKNOWN: 请求已发出（operation_id=$requestId）但服务连接失效；请先查询项目或构建历史确认执行结果，勿直接重放写操作"
                            } else {
                                "IPC_UNAVAILABLE: 后台服务绑定在请求发送前失效，可安全重试"
                            }
                            complete(Result.failure(TransientDisconnectException(msg)))
                        }

                        override fun onNullBinding(component: ComponentName) {
                            complete(Result.failure(IllegalStateException("WebToApp service returned null binder")))
                        }
                    }

                    try {
                        bound = context.bindService(
                            Intent(context, WebToAppAgentService::class.java),
                            connection,
                            Context.BIND_AUTO_CREATE,
                        )
                        if (!bound) {
                            complete(Result.failure(IllegalStateException("Cannot bind WebToApp agent service")))
                        }
                    } catch (error: Exception) {
                        complete(Result.failure(error))
                    }

                    continuation.invokeOnCancellation {
                        Handler(Looper.getMainLooper()).post {
                            runCatching {
                                channel?.send(
                                    Message.obtain(null, MSG_CANCEL).apply {
                                        data = Bundle().apply { putString("id", requestId) }
                                    },
                                )
                            }
                            release()
                        }
                    }
                }
            }
        }
    }
}

/**
 * 运行在 `:webtoapp` 进程内的非导出 AI 能力执行服务，同 UID 校验，直接访问唯一仓库与打包器。
 * 全链路异常捕获保证任何错误都以结构化消息返回，绝不崩溃 `:webtoapp` 进程或中断前台工作台。
 */
class WebToAppAgentService : WebToAppService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<String, Job>()
    private val completedResults = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 32
    }

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            val replyTo = message.replyTo
            try {
                val senderUid = message.sendingUid
                if (senderUid >= 0 && senderUid != Process.myUid()) return

                val data = message.data ?: Bundle.EMPTY
                val id = data.getString("id") ?: return
                if (message.what == WebToAppAgentClient.MSG_CANCEL) {
                    jobs[id]?.cancel()
                    return
                }
                if (message.what != WebToAppAgentClient.MSG_REQUEST) return
                if (replyTo == null) return
                val cached = synchronized(completedResults) { completedResults[id] }
                if (cached != null) {
                    scope.launch { sendSuccessPayload(replyTo, id, cached) }
                    return
                }
                if (jobs.containsKey(id)) {
                    sendReply(
                        replyTo,
                        WebToAppAgentClient.REPLY_ERROR,
                        Bundle().apply { putString("error", "BUSY: operation_id=$id 仍在执行中，请勿重复提交") },
                    )
                    return
                }

                val inlineRequest = data.getString("request")
                val rawRequestFile = data.getString("request_file")
                val rawHandoffRoot = data.getString("handoff_root")
                val handoffName = data.getString("handoff_name")

                val job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val handoffDir = resolveValidatedHandoffDir(rawHandoffRoot, handoffName)
                        val rawRequest = when {
                            !inlineRequest.isNullOrBlank() -> inlineRequest
                            !rawRequestFile.isNullOrBlank() -> {
                                val file = File(rawRequestFile).canonicalFile
                                val allowedParent = handoffDir?.canonicalFile
                                require(allowedParent != null && file.parentFile == allowedParent && file.isFile) {
                                    "Invalid agent request payload file"
                                }
                                withContext(Dispatchers.IO) { file.readText(Charsets.UTF_8) }
                            }
                            else -> throw IllegalArgumentException("INVALID_ARGUMENT: 请求体为空")
                        }

                        val request = JSONObject(rawRequest)
                        val response = withContext(Dispatchers.IO) {
                            handleAction(
                                request = request,
                                handoffDir = handoffDir,
                                onProgress = { percent, status ->
                                    sendReply(
                                        replyTo,
                                        WebToAppAgentClient.REPLY_PROGRESS,
                                        Bundle().apply {
                                            putInt("progress", percent)
                                            putString("status", status)
                                        },
                                    )
                                },
                            )
                        }
                        val payload = response.toString()
                        if (request.has("operation_id")) {
                            synchronized(completedResults) { completedResults[id] = payload }
                        }
                        sendSuccessPayload(replyTo, id, payload)
                    } catch (cancelled: CancellationException) {
                        sendReply(
                            replyTo,
                            WebToAppAgentClient.REPLY_ERROR,
                            Bundle().apply { putString("error", "CANCELLED: 操作已取消") },
                        )
                        throw cancelled
                    } catch (error: Throwable) {
                        AppLogger.e("WebToAppAgentService", "Action failed", error as? Exception)
                        sendReply(
                            replyTo,
                            WebToAppAgentClient.REPLY_ERROR,
                            Bundle().apply { putString("error", error.message ?: error.javaClass.simpleName) },
                        )
                    } finally {
                        jobs.remove(id)
                    }
                }
                jobs[id] = job
                job.start()
            } catch (error: Throwable) {
                AppLogger.e("WebToAppAgentService", "IPC handleMessage failed", error as? Exception)
                if (replyTo != null) {
                    sendReply(
                        replyTo,
                        WebToAppAgentClient.REPLY_ERROR,
                        Bundle().apply { putString("error", error.message ?: error.javaClass.simpleName) },
                    )
                }
            }
        }
    })

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun resolveValidatedHandoffDir(rawHandoffRoot: String?, handoffName: String?): File? {
        if (rawHandoffRoot.isNullOrBlank()) return null
        val candidate = File(rawHandoffRoot).canonicalFile
        val allowed = File(applicationInfo.dataDir, "cache/${WebToAppAgentClient.HANDOFF_DIR_NAME}").canonicalFile
        require(
            candidate.parentFile == allowed &&
                (handoffName.isNullOrBlank() || candidate.name == handoffName) &&
                candidate.isDirectory,
        ) {
            "Invalid agent handoff directory"
        }
        return candidate
    }

    private suspend fun sendSuccessPayload(replyTo: Messenger, requestId: String, payload: String) {
        if (payload.length <= WebToAppAgentClient.INLINE_PAYLOAD_LIMIT_CHARS) {
            sendReply(
                replyTo,
                WebToAppAgentClient.REPLY_SUCCESS,
                Bundle().apply { putString("response", payload) },
            )
            return
        }
        val replyFile = withContext(Dispatchers.IO) {
            val dir = File(applicationInfo.dataDir, "cache/${WebToAppAgentClient.REPLY_DIR_NAME}").apply {
                mkdirs()
            }
            val safeId = requestId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
            File(dir, "$safeId.json").apply { writeText(payload, Charsets.UTF_8) }
        }
        sendReply(
            replyTo,
            WebToAppAgentClient.REPLY_SUCCESS,
            Bundle().apply { putString("response_file", replyFile.absolutePath) },
        )
    }

    private fun sendReply(replyTo: Messenger, what: Int, data: Bundle) {
        runCatching {
            replyTo.send(
                Message.obtain(null, what).apply {
                    this.data = data
                },
            )
        }
    }

    private suspend fun handleAction(request: JSONObject, handoffDir: File?, onProgress: (Int, String) -> Unit): JSONObject {
        val action = request.optString("action")
        return if (action in setOf("create_web_project", "create_html_project", "create_multi_web_project", "update_project", "delete_project", "clear_cache", "create_category", "delete_category", "cleanup_builds")) {
            AppStudioOperations.exclusive { performAction(request, handoffDir, onProgress) }
        } else performAction(request, handoffDir, onProgress)
    }

    private suspend fun performAction(
        request: JSONObject,
        handoffDir: File?,
        onProgress: (Int, String) -> Unit,
    ): JSONObject {
        AppStudioInputs.validateRequest(request)
        val action = request.optString("action").trim()
        val repository = WebToAppApplication.repository
        val categoryRepository = WebToAppApplication.categoryRepository

        return when (action) {
            "diagnose" -> {
                val allApps = repository.allWebApps.first()
                val categories = categoryRepository.allCategories.first()
                val activeBuilds = WebToAppBuildSessionManager.sessions.value.values.filter { it.isActive }
                val builtDir = WebToAppBuildSessionManager.resolveBuiltApksDir(this)
                JSONObject()
                    .put("connected", true)
                    .put("process", ":webtoapp")
                    .put("runtime_initialized", WebToAppRuntime.initialized)
                    .put("project_count", allApps.size)
                    .put("category_count", categories.size)
                    .put("active_build_count", activeBuilds.size)
                    .put(
                        "active_builds",
                        JSONArray(
                            activeBuilds.map { s ->
                                JSONObject()
                                    .put("project_id", s.appId)
                                    .put("name", s.appName)
                                    .put("phase", s.phase.name)
                                    .put("progress", s.progress)
                                    .put("status", s.statusText)
                            },
                        ),
                    )
                    .put("built_apks_dir", builtDir.absolutePath)
                    .put("public_export_dir", WebToAppDesign.publicExportDirPath(this) ?: JSONObject.NULL)
            }

            "list_projects" -> {
                val query = request.optString("query").trim()
                val typeFilter = request.optString("app_type").trim().takeIf { it.isNotBlank() }
                val categoryFilter = if (request.has("category_id") && !request.isNull("category_id")) {
                    request.optLong("category_id", Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }
                } else {
                    null
                }
                val allApps = repository.allWebApps.first()
                val categories = categoryRepository.allCategories.first()
                val filtered = allApps.filter { app ->
                    val matchesQuery = query.isBlank() ||
                        app.name.contains(query, ignoreCase = true) ||
                        app.url.contains(query, ignoreCase = true) ||
                        app.packageName.orEmpty().contains(query, ignoreCase = true)
                    val matchesType = typeFilter == null || app.appType.name.equals(typeFilter, ignoreCase = true)
                    val matchesCategory = categoryFilter == null || app.categoryId == categoryFilter
                    matchesQuery && matchesType && matchesCategory
                }
                val activeSessions = WebToAppBuildSessionManager.sessions.value
                JSONObject()
                    .put("count", filtered.size)
                    .put(
                        "projects",
                        JSONArray(
                            filtered.map { app ->
                                val resolvedPkg = ApkBuilder.resolvePackageName(app)
                                val session = activeSessions[app.id]
                                JSONObject()
                                    .put("project_id", app.id)
                                    .put("name", app.name)
                                    .put("app_type", app.appType.name)
                                    .put("url", app.url)
                                    .put("package_name", resolvedPkg)
                                    .put("category_id", app.categoryId ?: JSONObject.NULL)
                                    .put("has_icon", !app.iconPath.isNullOrBlank())
                                    .put("version_name", app.apkExportConfig?.customVersionName ?: "1.0.0")
                                    .put("version_code", app.apkExportConfig?.customVersionCode ?: 1)
                                    .put("updated_at_ms", app.updatedAt)
                                    .put("build_phase", session?.phase?.name ?: "IDLE")
                            },
                        ),
                    )
                    .put(
                        "categories",
                        JSONArray(
                            categories.map { c ->
                                JSONObject()
                                    .put("category_id", c.id)
                                    .put("name", c.name)
                                    .put("icon", c.icon)
                            },
                        ),
                    )
            }

            "get_project" -> {
                val id = request.optLong("project_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
                val app = repository.getWebApp(id)
                    ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
                val resolvedPkg = ApkBuilder.resolvePackageName(app)
                val installed = ApkBuilder.findInstalledVersionCode(this, resolvedPkg) != null
                val suggested = ApkBuilder.suggestedVersionForInstall(this, app)
                val history = BuildHistoryReader(this).listFor(resolvedPkg, app.name)
                val localHtml = WebToAppBuildSessionManager.resolveLocalHtmlProjectDir(this, app)
                val session = WebToAppBuildSessionManager.snapshotOf(id)

                val projectJson = JSONObject()
                    .put("project_id", app.id)
                    .put("name", app.name)
                    .put("app_type", app.appType.name)
                    .put("url", app.url)
                    .put("package_name", resolvedPkg)
                    .put("icon_path", app.iconPath ?: JSONObject.NULL)
                    .put("category_id", app.categoryId ?: JSONObject.NULL)
                    .put("installed_on_device", installed)
                    .put("suggested_version_code", suggested?.first ?: (app.apkExportConfig?.customVersionCode ?: 1))
                    .put("suggested_version_name", suggested?.second ?: (app.apkExportConfig?.customVersionName ?: "1.0.0"))
                    .put("local_html_dir", localHtml?.first?.absolutePath ?: JSONObject.NULL)
                    .put("local_html_entry", localHtml?.second ?: JSONObject.NULL)
                    .put("build_history_total", history.size)
                    .put(
                        "build_session",
                        JSONObject()
                            .put("phase", session?.phase?.name ?: "IDLE")
                            .put("active", session?.isActive == true)
                            .put("progress", session?.progress ?: 0)
                            .put("status", session?.statusText.orEmpty())
                            .put("public_export_path", session?.publicExportPath ?: JSONObject.NULL),
                    )
                    .put(
                        "webview_config",
                        JSONObject()
                            .put("fullscreen", app.webViewConfig.fullscreenEnabled)
                            .put("hide_toolbar", !app.webViewConfig.browserToolbarEnabled)
                            .put("browser_toolbar_enabled", app.webViewConfig.browserToolbarEnabled)
                            .put("desktop_mode", app.webViewConfig.desktopMode)
                            .put("landscape_mode", app.webViewConfig.landscapeMode)
                            .put("orientation", app.webViewConfig.orientationMode.name)
                            .put("javascript_enabled", app.htmlConfig?.enableJavaScript ?: app.webViewConfig.javaScriptEnabled)
                            .put("local_storage_enabled", app.htmlConfig?.enableLocalStorage ?: app.webViewConfig.domStorageEnabled)
                            .put("user_agent", app.webViewConfig.customUserAgent ?: JSONObject.NULL)
                            .put("user_agent_mode", app.webViewConfig.userAgentMode.name)
                            .put("ad_block_enabled", app.adBlockEnabled)
                            .put("ad_block_rules_count", app.adBlockRules.size)
                            .put("ad_block_subscriptions_count", app.adBlockSubscriptions.size),
                    )
                    .put(
                        "export_config",
                        JSONObject()
                            .put("version_name", app.apkExportConfig?.customVersionName ?: "1.0.0")
                            .put("version_code", app.apkExportConfig?.customVersionCode ?: 1)
                            .put("engine_type", app.apkExportConfig?.engineType ?: "SYSTEM_WEBVIEW")
                            .put("android_tv_mode", app.apkExportConfig?.androidTvMode == true)
                            .put("per_app_signing", app.apkExportConfig?.perAppSigningEnabled == true)
                            .put("background_run_enabled", app.apkExportConfig?.backgroundRunEnabled == true)
                            .put("notification_enabled", app.apkExportConfig?.notificationEnabled == true)
                            .put("auto_version_bump", app.apkExportConfig?.autoVersionBump ?: true),
                    )
                    .put(
                        "build_history",
                        JSONArray(
                            history.take(10).map { h ->
                                JSONObject()
                                    .put("file_name", h.apkFileName)
                                    .put("apk_path", h.apkPath ?: JSONObject.NULL)
                                    .put("apk_exists", h.apkExists)
                                    .put("version_name", h.versionName ?: JSONObject.NULL)
                                    .put("version_code", h.versionCode ?: JSONObject.NULL)
                                    .put("size_bytes", h.sizeBytes ?: JSONObject.NULL)
                                    .put("build_mode", h.buildMode ?: JSONObject.NULL)
                                    .put("generated_at_ms", h.generatedAtMs)
                            },
                        ),
                    )
                app.multiWebConfig?.let { multi ->
                    projectJson
                        .put("display_mode", multi.displayMode)
                        .put(
                            "sites",
                            JSONArray(
                                multi.sites.map { site ->
                                    JSONObject()
                                        .put("id", site.id)
                                        .put("name", site.name)
                                        .put("url", site.url)
                                },
                            ),
                        )
                }
                projectJson
            }

            "list_categories" -> {
                val categories = categoryRepository.allCategories.first()
                JSONObject().put(
                    "categories",
                    JSONArray(
                        categories.map { c ->
                            JSONObject()
                                .put("category_id", c.id)
                                .put("name", c.name)
                                .put("icon", c.icon)
                        },
                    ),
                )
            }

            "create_category" -> {
                val name = request.optString("name").trim()
                require(name.isNotBlank()) { "INVALID_ARGUMENT: 分类名称不能为空" }
                val icon = request.optString("icon").trim().ifBlank { "folder" }
                require(categoryRepository.allCategories.first().none { it.name.equals(name, true) }) { "INVALID_ARGUMENT: 分类名称已存在" }
                val id = categoryRepository.createCategory(AppCategory(name = name, icon = icon))
                JSONObject().put("category_id", id).put("name", name).put("created", true)
            }

            "delete_category" -> {
                val id = request.optLong("category_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: category_id 必须为正整数" }
                require(categoryRepository.getCategoryById(id) != null) { "NOT_FOUND: 分类不存在" }
                val database = com.webtoapp.data.database.AppDatabase.getInstance(this)
                database.withTransaction {
                    repository.clearCategoryId(id)
                    categoryRepository.deleteCategoryById(id)
                }
                JSONObject().put("deleted_category_id", id).put("deleted", true)
            }

            "create_web_project" -> createWebProject(repository, request, handoffDir)

            "create_html_project" -> createHtmlProject(repository, request, handoffDir)

            "create_multi_web_project" -> createMultiWebProject(repository, request, handoffDir)

            "update_project" -> updateProject(repository, request, handoffDir)

            "delete_project" -> {
                val id = request.optLong("project_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
                AppStudioOperations.requireProjectNotBuilding(id)
                val existing = repository.getWebApp(id)
                    ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
                val resolvedPkg = ApkBuilder.resolvePackageName(existing)
                repository.deleteWebAppById(id)
                UserScriptStorage.deleteScriptsForApp(this, id)
                ProjectDirCleaner.deleteForApp(this, existing)
                val cleanup = if (request.optBoolean("delete_builds", false)) {
                    AppStudioArtifacts.deleteProjectBuilds(this, resolvedPkg, existing.name, keepCount = 0)
                } else {
                    null
                }
                JSONObject()
                    .put("deleted_project_id", id)
                    .put("name", existing.name)
                    .put("deleted", true)
                    .put("removed_builds_count", cleanup?.removedCount ?: 0)
                    .put("freed_bytes", cleanup?.freedBytes ?: 0L)
                    .put("public_exports_preserved", true)
            }

            "clear_cache" -> {
                val id = request.optLong("project_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
                AppStudioOperations.requireProjectNotBuilding(id)
                val existing = repository.getWebApp(id)
                    ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
                AppCacheCleaner.clearForApp(this, existing)
                JSONObject().put("project_id", id).put("cleared", true)
            }

            "preflight_build" -> {
                val id = request.optLong("project_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
                val app = repository.getWebApp(id)
                    ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
                val prepared = app.withRuntimePermissionsSyncedFromFeatures()
                val preflight = ApkExportPreflight.check(this, prepared)
                val needsCronet = prepared.webViewConfig.forceHttp3 || prepared.webViewConfig.dnsConfig.echEffective
                val needsRuntime = ExportRuntimeEnsure.needsEnsure(
                    this,
                    prepared.appType,
                    needsCronet,
                    neededAbis = prepared.apkExportConfig?.architecture?.abiFilters,
                )
                val resolvedPkg = ApkBuilder.resolvePackageName(prepared)
                val suggested = ApkBuilder.suggestedVersionForInstall(this, prepared)
                JSONObject()
                    .put("project_id", id)
                    .put("name", prepared.name)
                    .put("package_name", resolvedPkg)
                    .put("ready_to_build", !preflight.hasErrors)
                    .put("needs_runtime_download", needsRuntime)
                    .put("suggested_version_code", suggested?.first ?: (prepared.apkExportConfig?.customVersionCode ?: 1))
                    .put("suggested_version_name", suggested?.second ?: (prepared.apkExportConfig?.customVersionName ?: "1.0.0"))
                    .put("errors", JSONArray(preflight.errors.map { it.summary() }))
                    .put("warnings", JSONArray(preflight.warnings.map { it.summary() }))
            }

            "build_apk" -> {
                val id = request.optLong("project_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
                buildProjectApk(repository, id, request, onProgress)
            }

            "pack_apk" -> {
                // 一步到位工作流：按 project_id / 已有同名项目 / 新建项目准备工程，随后立即构建已签名 APK。
                val explicitId = request.optLong("project_id", -1L).takeIf { it > 0L }
                val hasHtmlInput = request.has("html_content") ||
                    (handoffDir != null && File(handoffDir, "source").isDirectory)
                val hasMultiSites = (request.optJSONArray("sites")?.length() ?: 0) > 0
                val hasUrl = request.optString("url").trim().isNotBlank()

                val (targetId, reusedExisting, projectAction) = AppStudioOperations.exclusive {
                    when {
                        explicitId != null -> {
                            updateProject(repository, request, handoffDir)
                            Triple(explicitId, true, "updated")
                        }
                        else -> {
                            val name = request.optString("name").trim()
                            require(name.isNotBlank()) { "INVALID_ARGUMENT: pack_apk 需要提供 project_id 或 name" }
                            val reuseExisting = request.optBoolean("reuse_existing", true)
                            val desiredType = when {
                                hasHtmlInput -> AppType.HTML
                                hasMultiSites -> AppType.MULTI_WEB
                                hasUrl -> AppType.WEB
                                else -> throw IllegalArgumentException(
                                    "INVALID_ARGUMENT: pack_apk 需要提供 project_id，或提供 source_dir/html_file/html_content/url/sites 之一",
                                )
                            }
                            val matched = if (reuseExisting) {
                                repository.allWebApps.first().firstOrNull {
                                    it.name.equals(name, ignoreCase = true) && it.appType == desiredType
                                }
                            } else {
                                null
                            }
                            if (matched != null) {
                                val updateReq = JSONObject(request.toString()).put("project_id", matched.id)
                                updateProject(repository, updateReq, handoffDir)
                                Triple(matched.id, true, "updated")
                            } else {
                                val created = when (desiredType) {
                                    AppType.HTML -> createHtmlProject(repository, request, handoffDir)
                                    AppType.MULTI_WEB -> createMultiWebProject(repository, request, handoffDir)
                                    else -> createWebProject(repository, request, handoffDir)
                                }
                                Triple(created.getLong("project_id"), false, "created")
                            }
                        }
                    }
                }
                buildProjectApk(repository, targetId, request, onProgress)
                    .put("one_shot", true)
                    .put("reused_existing", reusedExisting)
                    .put("project_action", projectAction)
            }

            "cancel_build" -> {
                val id = request.optLong("project_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
                val active = WebToAppBuildSessionManager.isBuilding(id)
                withContext(Dispatchers.Main.immediate) { WebToAppBuildSessionManager.cancelBuild(id) }
                JSONObject().put("project_id", id).put("cancellation_requested", active)
            }

            "cleanup_builds" -> {
                val id = request.optLong("project_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
                val app = repository.getWebApp(id) ?: throw IllegalArgumentException("NOT_FOUND: 项目不存在")
                AppStudioOperations.requireProjectNotBuilding(id)
                val keepCount = request.optInt("keep_count", 5)
                val cleanup = AppStudioArtifacts.deleteProjectBuilds(
                    context = this,
                    packageName = ApkBuilder.resolvePackageName(app),
                    appName = app.name,
                    keepCount = keepCount,
                )
                JSONObject()
                    .put("project_id", id)
                    .put("removed_count", cleanup.removedCount)
                    .put("kept_count", cleanup.keptCount)
                    .put("freed_bytes", cleanup.freedBytes)
                    .put("public_exports_preserved", true)
            }

            "list_builds" -> {
                val id = request.optLong("project_id", -1L).takeIf { it > 0L }
                val reader = BuildHistoryReader(this)
                val entries = if (id != null) {
                    val app = repository.getWebApp(id)
                        ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
                    reader.listFor(ApkBuilder.resolvePackageName(app), app.name)
                } else {
                    reader.listAll()
                }
                val offset = request.optInt("offset", 0)
                val limit = request.optInt("limit", 20).coerceAtMost(100)
                val page = entries.drop(offset).take(limit)
                JSONObject()
                    .put("count", entries.size)
                    .put("offset", offset).put("limit", limit)
                    .put("returned_count", page.size)
                    .put("next_offset", if (offset + page.size < entries.size) offset + page.size else JSONObject.NULL)
                    .put(
                        "builds",
                        JSONArray(
                            page.map { h ->
                                JSONObject()
                                    .put("file_name", h.apkFileName)
                                    .put("app_name", h.appName)
                                    .put("package_name", h.packageName ?: JSONObject.NULL)
                                    .put("apk_path", h.apkPath ?: JSONObject.NULL)
                                    .put("apk_exists", h.apkExists)
                                    .put("version_name", h.versionName ?: JSONObject.NULL)
                                    .put("version_code", h.versionCode ?: JSONObject.NULL)
                                    .put("size_bytes", h.sizeBytes ?: JSONObject.NULL)
                                    .put("build_mode", h.buildMode ?: JSONObject.NULL)
                                    .put("generated_at_ms", h.generatedAtMs)
                            },
                        ),
                    )
            }

            else -> throw IllegalArgumentException("INVALID_ARGUMENT: 未知 web_packager 操作：$action")
        }
    }

    private fun resolveOrientation(request: JSONObject, fallback: OrientationMode = OrientationMode.PORTRAIT): Pair<Boolean, OrientationMode> {
        val rawOrientation = request.optString("orientation").trim().uppercase()
        val mode = when (rawOrientation) {
            "LANDSCAPE" -> OrientationMode.LANDSCAPE
            "PORTRAIT" -> OrientationMode.PORTRAIT
            "AUTO" -> OrientationMode.AUTO
            else -> if (request.has("landscape")) {
                if (request.optBoolean("landscape")) OrientationMode.LANDSCAPE else OrientationMode.PORTRAIT
            } else {
                fallback
            }
        }
        return (mode == OrientationMode.LANDSCAPE) to mode
    }

    private suspend fun createWebProject(
        repository: com.webtoapp.data.repository.WebAppRepository,
        request: JSONObject,
        handoffDir: File?,
    ): JSONObject {
        val name = request.optString("name").trim()
        val rawUrl = request.optString("url").trim()
        require(name.isNotBlank()) { "INVALID_ARGUMENT: name 不能为空" }
        require(rawUrl.isNotBlank()) { "INVALID_ARGUMENT: url 不能为空" }
        val normalizedUrl = if (rawUrl.startsWith("http://", ignoreCase = true) ||
            rawUrl.startsWith("https://", ignoreCase = true)
        ) rawUrl else "https://$rawUrl"
        val pkg = request.optString("package_name").trim().takeIf { it.isNotBlank() }
        val iconPath = copyStagedIcon(handoffDir)
        val (landscape, orientationMode) = resolveOrientation(request)
        val customUa = request.optString("user_agent").trim().takeIf { it.isNotBlank() }

        val app = WebApp(
            name = name,
            url = normalizedUrl,
            iconPath = iconPath,
            packageName = pkg,
            appType = AppType.WEB,
            adBlockEnabled = request.optBoolean("ad_block_enabled", false),
            categoryId = request.optLong("category_id", -1L).takeIf { it > 0L },
            webViewConfig = WebViewConfig(
                fullscreenEnabled = request.optBoolean("fullscreen", true),
                hideToolbar = request.optBoolean("fullscreen", true),
                browserToolbarEnabled = request.optBoolean("browser_toolbar_enabled", !request.optBoolean("hide_toolbar", true)),
                desktopMode = request.optBoolean("desktop_mode", false),
                landscapeMode = landscape,
                orientationMode = orientationMode,
                javaScriptEnabled = request.optBoolean("enable_javascript", true),
                domStorageEnabled = request.optBoolean("enable_local_storage", true),
                customUserAgent = customUa,
                userAgentMode = if (customUa != null) UserAgentMode.CUSTOM else UserAgentMode.DEFAULT,
            ),
            apkExportConfig = ApkExportConfig(
                customPackageName = pkg,
                customVersionName = request.optString("version_name").trim().ifBlank { "1.0.0" },
                customVersionCode = request.optInt("version_code", 1).coerceAtLeast(1),
                androidTvMode = request.optBoolean("android_tv_mode", false),
                perAppSigningEnabled = request.optBoolean("per_app_signing", false),
                backgroundRunEnabled = request.optBoolean("background_run_enabled", false),
                notificationEnabled = request.optBoolean("notification_enabled", false),
            ),
        )
        val id = try {
            repository.createWebApp(AppStudioOptions.apply(app, request))
        } catch (error: Throwable) {
            iconPath?.let { File(it).delete() }
            throw error
        }
        val saved = repository.getWebApp(id) ?: app.copy(id = id)
        return JSONObject()
            .put("project_id", id)
            .put("name", saved.name)
            .put("app_type", saved.appType.name)
            .put("url", saved.url)
            .put("package_name", ApkBuilder.resolvePackageName(saved))
            .put("created", true)
    }

    private suspend fun createHtmlProject(
        repository: com.webtoapp.data.repository.WebAppRepository,
        request: JSONObject,
        handoffDir: File?,
    ): JSONObject {
        val name = request.optString("name").trim()
        require(name.isNotBlank()) { "INVALID_ARGUMENT: name 不能为空" }
        val entryFile = request.optString("entry_file").trim().ifBlank { "index.html" }
        val projectKey = UUID.randomUUID().toString()
        val htmlConfig = AppStudioHtmlStore.prepare(
            context = this,
            projectKey = projectKey,
            entryFile = entryFile,
            handoffDir = handoffDir,
            inlineHtml = request.optString("html_content").takeIf { request.has("html_content") && it.isNotBlank() },
            inlineCss = request.optString("css_content").takeIf { request.has("css_content") },
            inlineJs = request.optString("js_content").takeIf { request.has("js_content") },
            enableJavaScript = request.optBoolean("enable_javascript", true),
            enableLocalStorage = request.optBoolean("enable_local_storage", true),
            requireExplicitEntry = request.has("entry_file"),
        )
        val pkg = request.optString("package_name").trim().takeIf { it.isNotBlank() }
        val iconPath = try {
            copyStagedIcon(handoffDir)
        } catch (error: Throwable) {
            htmlConfig.projectDir?.let { File(it).deleteRecursively() }
            throw error
        }
        val (landscape, orientationMode) = resolveOrientation(request)

        val app = WebApp(
            name = name,
            url = "",
            iconPath = iconPath,
            packageName = pkg,
            appType = AppType.HTML,
            htmlConfig = htmlConfig,
            categoryId = request.optLong("category_id", -1L).takeIf { it > 0L },
            webViewConfig = WebViewConfig(
                fullscreenEnabled = request.optBoolean("fullscreen", true),
                hideToolbar = request.optBoolean("fullscreen", true),
                browserToolbarEnabled = request.optBoolean("browser_toolbar_enabled", !request.optBoolean("hide_toolbar", true)),
                landscapeMode = landscape,
                orientationMode = orientationMode,
                javaScriptEnabled = request.optBoolean("enable_javascript", true),
                domStorageEnabled = request.optBoolean("enable_local_storage", true),
            ),
            apkExportConfig = ApkExportConfig(
                customPackageName = pkg,
                customVersionName = request.optString("version_name").trim().ifBlank { "1.0.0" },
                customVersionCode = request.optInt("version_code", 1).coerceAtLeast(1),
                androidTvMode = request.optBoolean("android_tv_mode", false),
                perAppSigningEnabled = request.optBoolean("per_app_signing", false),
                backgroundRunEnabled = request.optBoolean("background_run_enabled", false),
                notificationEnabled = request.optBoolean("notification_enabled", false),
            ),
        )
        val id = try {
            repository.createWebApp(AppStudioOptions.apply(app, request))
        } catch (error: Throwable) {
            htmlConfig.projectDir?.let { File(it).deleteRecursively() }
            iconPath?.let { File(it).delete() }
            throw error
        }
        val saved = repository.getWebApp(id) ?: app.copy(id = id)
        return JSONObject()
            .put("project_id", id)
            .put("name", saved.name)
            .put("app_type", saved.appType.name)
            .put("package_name", ApkBuilder.resolvePackageName(saved))
            .put("entry_file", htmlConfig.entryFile)
            .put("file_count", htmlConfig.files.size)
            .put("local_html_dir", htmlConfig.projectDir)
            .put("created", true)
    }

    private suspend fun createMultiWebProject(
        repository: com.webtoapp.data.repository.WebAppRepository,
        request: JSONObject,
        handoffDir: File?,
    ): JSONObject {
        val name = request.optString("name").trim()
        require(name.isNotBlank()) { "INVALID_ARGUMENT: name 不能为空" }
        val sitesArray = request.optJSONArray("sites")
        require(sitesArray != null && sitesArray.length() > 0) { "INVALID_ARGUMENT: sites 至少需要包含一个站点" }
        val sites = buildList {
            for (i in 0 until sitesArray.length()) {
                val item = sitesArray.getJSONObject(i)
                val siteName = item.optString("name").trim().ifBlank { "站点 ${i + 1}" }
                val rawSiteUrl = item.optString("url").trim()
                require(rawSiteUrl.isNotBlank()) { "INVALID_ARGUMENT: 第 ${i + 1} 个站点缺少 url" }
                val normalized = if (rawSiteUrl.startsWith("http://", ignoreCase = true) ||
                    rawSiteUrl.startsWith("https://", ignoreCase = true)
                ) rawSiteUrl else "https://$rawSiteUrl"
                add(
                    MultiWebSite(
                        id = UUID.randomUUID().toString().take(8),
                        name = siteName,
                        url = normalized,
                        sortIndex = i,
                    ),
                )
            }
        }
        val displayMode = request.optString("display_mode").trim().uppercase().ifBlank { "TABS" }
        val pkg = request.optString("package_name").trim().takeIf { it.isNotBlank() }
        val iconPath = copyStagedIcon(handoffDir)

        val app = WebApp(
            name = name,
            url = sites.first().url,
            iconPath = iconPath,
            packageName = pkg,
            appType = AppType.MULTI_WEB,
            multiWebConfig = MultiWebConfig(
                sites = sites,
                displayMode = displayMode,
                projectId = UUID.randomUUID().toString().take(8),
            ),
            categoryId = request.optLong("category_id", -1L).takeIf { it > 0L },
            apkExportConfig = ApkExportConfig(
                customPackageName = pkg,
                customVersionName = request.optString("version_name").trim().ifBlank { "1.0.0" },
                customVersionCode = request.optInt("version_code", 1).coerceAtLeast(1),
            ),
        )
        val id = try {
            repository.createWebApp(AppStudioOptions.apply(app, request))
        } catch (error: Throwable) {
            iconPath?.let { File(it).delete() }
            throw error
        }
        val saved = repository.getWebApp(id) ?: app.copy(id = id)
        return JSONObject()
            .put("project_id", id)
            .put("name", saved.name)
            .put("app_type", saved.appType.name)
            .put("site_count", sites.size)
            .put("package_name", ApkBuilder.resolvePackageName(saved))
            .put("created", true)
    }

    private suspend fun updateProject(
        repository: com.webtoapp.data.repository.WebAppRepository,
        request: JSONObject,
        handoffDir: File?,
    ): JSONObject {
        val id = request.optLong("project_id", -1L)
        require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
        AppStudioOperations.requireProjectNotBuilding(id)
        val current = repository.getWebApp(id)
            ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
        var updated = current

        if (request.has("name")) {
            val nextName = request.optString("name").trim()
            require(nextName.isNotBlank()) { "INVALID_ARGUMENT: name 不能为空" }
            updated = updated.copy(name = nextName)
        }
        if (request.has("url")) {
            require(current.appType == AppType.WEB) { "INVALID_ARGUMENT: url 仅适用于 WEB 项目，请用 sites 更新多网页" }
            val rawUrl = request.optString("url").trim()
            updated = updated.copy(url = rawUrl)
        }
        if (request.has("package_name")) {
            val pkg = request.optString("package_name").trim().takeIf { it.isNotBlank() }
            updated = updated.copy(
                packageName = pkg,
                apkExportConfig = (updated.apkExportConfig ?: ApkExportConfig()).copy(customPackageName = pkg),
            )
        }
        if (request.has("category_id")) {
            val cat = if (request.isNull("category_id")) null else request.optLong("category_id", -1L).takeIf { it > 0L }
            updated = updated.copy(categoryId = cat)
        }
        updated = AppStudioOptions.apply(updated, request)
        if (request.has("sites") || request.has("display_mode")) {
            require(updated.appType == AppType.MULTI_WEB) { "INVALID_ARGUMENT: sites/display_mode 仅适用于 MULTI_WEB" }
            val cfg = requireNotNull(updated.multiWebConfig)
            val sites = request.optJSONArray("sites")?.let { array ->
                require(array.length() in 1..100) { "INVALID_ARGUMENT: 站点数量必须为 1–100" }
                (0 until array.length()).map { i ->
                    val site = array.getJSONObject(i)
                    MultiWebSite(
                        id = cfg.sites.getOrNull(i)?.id ?: UUID.randomUUID().toString(),
                        name = site.optString("name").trim().ifBlank { "站点 ${i + 1}" },
                        url = AppStudioInputs.url(site.getString("url")),
                        sortIndex = i,
                    )
                }
            } ?: cfg.sites
            updated = updated.copy(
                url = sites.first().url,
                multiWebConfig = cfg.copy(
                    sites = sites,
                    displayMode = request.optString("display_mode").ifBlank { cfg.displayMode },
                ),
            )
        }
        if (updated.appType == AppType.HTML) {
            updated = updated.copy(
                htmlConfig = updated.htmlConfig?.copy(
                    enableJavaScript = updated.webViewConfig.javaScriptEnabled,
                    enableLocalStorage = updated.webViewConfig.domStorageEnabled,
                ),
            )
        }
        val hasStagedSource = handoffDir != null && File(handoffDir, "source").isDirectory
        val replacesHtml = listOf("html_content", "css_content", "js_content", "entry_file").any(request::has) || hasStagedSource
        require(!replacesHtml || updated.appType == AppType.HTML) { "INVALID_ARGUMENT: HTML 内容仅适用于 HTML 项目" }

        var newHtmlDir: File? = null
        var newIconFile: File? = null
        try {
            if (replacesHtml) {
                val projectKey = UUID.randomUUID().toString()
                val entryFile = request.optString("entry_file").trim().ifBlank { updated.htmlConfig?.entryFile ?: "index.html" }
                val refreshedHtml = AppStudioHtmlStore.prepare(
                    context = this,
                    projectKey = projectKey,
                    entryFile = entryFile,
                    handoffDir = handoffDir,
                    inlineHtml = request.optString("html_content").takeIf { request.has("html_content") && it.isNotBlank() },
                    inlineCss = request.optString("css_content").takeIf { request.has("css_content") },
                    inlineJs = request.optString("js_content").takeIf { request.has("js_content") },
                    enableJavaScript = updated.webViewConfig.javaScriptEnabled,
                    enableLocalStorage = updated.webViewConfig.domStorageEnabled,
                    previous = current.htmlConfig,
                    requireExplicitEntry = request.has("entry_file"),
                )
                newHtmlDir = refreshedHtml.projectDir?.let(::File)
                updated = updated.copy(htmlConfig = refreshedHtml)
            }
            copyStagedIcon(handoffDir)?.let { copied ->
                newIconFile = File(copied)
                updated = updated.copy(iconPath = copied)
            }
            repository.updateWebApp(updated)
        } catch (error: Throwable) {
            newHtmlDir?.deleteRecursively()
            newIconFile?.delete()
            throw error
        }
        if (replacesHtml) ProjectDirCleaner.deleteForApp(this, current)
        val saved = requireNotNull(repository.getWebApp(id))
        val appliedFields = buildList {
            request.keys().forEach { key ->
                if (key !in setOf("action", "project_id", "operation_id", "reuse_existing", "export_to_public")) add(key)
            }
            if (hasStagedSource) add("html_source")
            if (newIconFile != null) add("icon")
        }.distinct()
        val resp = JSONObject()
            .put("project_id", saved.id)
            .put("name", saved.name)
            .put("package_name", ApkBuilder.resolvePackageName(saved))
            .put("category_id", saved.categoryId ?: JSONObject.NULL)
            .put("version_name", saved.apkExportConfig?.customVersionName ?: "1.0.0")
            .put("version_code", saved.apkExportConfig?.customVersionCode ?: 1)
            .put("applied_fields", JSONArray(appliedFields))
            .put("updated", true)
        if (replacesHtml) {
            saved.htmlConfig?.let { html ->
                resp.put("entry_file", html.entryFile)
                    .put("file_count", html.files.size)
                    .put("local_html_dir", html.projectDir ?: JSONObject.NULL)
            }
        }
        if (saved.appType == AppType.MULTI_WEB) {
            saved.multiWebConfig?.let { multi ->
                resp.put("site_count", multi.sites.size)
                    .put("display_mode", multi.displayMode)
            }
        }
        return resp
    }

    private suspend fun buildProjectApk(
        repository: com.webtoapp.data.repository.WebAppRepository,
        id: Long,
        request: JSONObject,
        onProgress: (Int, String) -> Unit,
    ): JSONObject {
        val baseApp = repository.getWebApp(id)
            ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
        val forceFullRebuild = request.optBoolean("force_full_rebuild", baseApp.apkExportConfig?.forceFullRebuild ?: false)
        val baseCfg = baseApp.apkExportConfig ?: ApkExportConfig()
        val suggested = if (request.optBoolean("auto_version_bump", false)) ApkBuilder.suggestedVersionForInstall(this, baseApp) else null
        val overrideVersionName = request.optString("version_name").trim().takeIf { it.isNotBlank() }
        val overrideVersionCode = if (request.has("version_code")) request.optInt("version_code", -1).takeIf { it > 0 } else null
        val overridePackage = request.optString("package_name").trim().takeIf { it.isNotBlank() }

        val requestedVersionCode = overrideVersionCode ?: (baseCfg.customVersionCode ?: 1)
        val requestedVersionName = overrideVersionName ?: (baseCfg.customVersionName ?: "1.0.0")
        val finalVersionCode = overrideVersionCode
            ?: suggested?.first?.takeIf { it > (baseCfg.customVersionCode ?: 1) }
            ?: (baseCfg.customVersionCode ?: 1)
        val finalVersionName = overrideVersionName
            ?: suggested?.second?.takeIf { overrideVersionCode == null && finalVersionCode == suggested.first }
            ?: (baseCfg.customVersionName ?: "1.0.0")

        val buildApp = baseApp.copy(
            packageName = overridePackage ?: baseApp.packageName,
            apkExportConfig = baseCfg.copy(
                customPackageName = overridePackage ?: baseCfg.customPackageName,
                customVersionName = finalVersionName,
                customVersionCode = finalVersionCode,
                forceFullRebuild = forceFullRebuild,
                autoVersionBump = false,
            ),
        ).withRuntimePermissionsSyncedFromFeatures()

        val startMs = System.currentTimeMillis()
        val result = WebToAppBuildSessionManager.buildAndAwait(this, buildApp, forceFullRebuild, onProgress)
        return when (result) {
            is BuildResult.Success -> {
                val apkFile = result.apkFile
                val metadata = AppStudioArtifacts.readMetadataOrNull(apkFile)
                val actual = metadata?.optJSONObject("app")
                val actualPackageName = actual?.optString("packageName")?.takeIf(String::isNotBlank)
                    ?: ApkBuilder.resolvePackageName(buildApp)
                val actualVersionName = actual?.optString("versionName")?.takeIf(String::isNotBlank)
                    ?: finalVersionName
                val actualVersionCode = actual?.optInt("versionCode", -1)?.takeIf { it > 0 }
                    ?: finalVersionCode
                val durationMs = metadata?.optJSONObject("build")?.optLong("durationMs", -1L)
                    ?.takeIf { it >= 0L }
                    ?: (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                JSONObject()
                    .put("project_id", id)
                    .put("name", buildApp.name)
                    .put("package_name", actualPackageName)
                    .put("version_name", actualVersionName)
                    .put("version_code", actualVersionCode)
                    .put("requested_version_name", requestedVersionName)
                    .put("requested_version_code", requestedVersionCode)
                    .put("version_adjusted", actualVersionCode != requestedVersionCode || actualVersionName != requestedVersionName)
                    .put("metadata_verified", actual != null)
                    .put("apk_path", apkFile.absolutePath)
                    .put("size_bytes", apkFile.length())
                    .put("sha256", sha256Hex(apkFile))
                    .put("build_mode", result.buildMode)
                    .put("duration_ms", durationMs)
                    .put("built", true)
            }
            is BuildResult.Error -> {
                throw IllegalStateException("BUILD_FAILED: ${result.message}")
            }
        }
    }

    private fun copyStagedIcon(handoffDir: File?): String? {
        val stagedIcon = handoffDir?.let { File(it, "icon") }?.takeIf { it.isFile && it.length() > 0L }
            ?: return null
        AppStudioInputs.icon(stagedIcon)
        val iconsDir = File(filesDir, "app_icons").apply { mkdirs() }
        val target = File(iconsDir, "agent_icon_${UUID.randomUUID().toString().take(8)}.png")
        stagedIcon.copyTo(target, overwrite = true)
        return target.absolutePath
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
