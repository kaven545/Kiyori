package com.webtoapp.embedded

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
    ): String {
        val appContext = context.applicationContext
        val baseRequestId = handoffRoot?.name ?: UUID.randomUUID().toString()
        var effectiveHandoffRoot = handoffRoot
        var inlineRequest: String? = requestJson
        var requestFilePath: String? = null
        var lastError: Throwable? = null

        try {
            if (requestJson.length > INLINE_PAYLOAD_LIMIT_CHARS) {
                val staged = withContext(Dispatchers.IO) {
                    val dir = effectiveHandoffRoot
                        ?: File(File(appContext.cacheDir, HANDOFF_DIR_NAME), baseRequestId).apply {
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

            // 冷启动偶发绑定竞争时自动重试一次；业务逻辑错误不重试。
            for (attempt in 0..1) {
                try {
                    return executeOnce(
                        context = appContext,
                        requestId = "${baseRequestId}_$attempt",
                        handoffName = effectiveHandoffRoot?.name,
                        inlineRequest = inlineRequest,
                        requestFilePath = requestFilePath,
                        handoffRoot = effectiveHandoffRoot,
                        timeoutMs = timeoutMs,
                        onProgress = onProgress,
                    )
                } catch (err: TransientDisconnectException) {
                    lastError = err
                    if (attempt == 0) {
                        delay(250L)
                        continue
                    }
                    throw err
                }
            }
            throw lastError ?: IllegalStateException("WebToApp agent service unavailable")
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
                            } catch (error: Exception) {
                                complete(Result.failure(TransientDisconnectException("WebToApp IPC send failed: ${error.message}")))
                            }
                        }

                        override fun onServiceDisconnected(component: ComponentName) {
                            complete(Result.failure(TransientDisconnectException("WebToApp service disconnected before reply")))
                        }

                        override fun onBindingDied(component: ComponentName) {
                            complete(Result.failure(TransientDisconnectException("WebToApp service binding died")))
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
                if (message.what != WebToAppAgentClient.MSG_REQUEST || jobs.containsKey(id)) return
                if (replyTo == null) return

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
                        sendSuccessPayload(replyTo, id, response.toString())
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

    private suspend fun handleAction(
        request: JSONObject,
        handoffDir: File?,
        onProgress: (Int, String) -> Unit,
    ): JSONObject {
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
                    .put("built_apks_dir", builtDir.absolutePath)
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

                JSONObject()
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
                    .put(
                        "webview_config",
                        JSONObject()
                            .put("fullscreen", app.webViewConfig.fullscreenEnabled)
                            .put("hide_toolbar", app.webViewConfig.hideToolbar)
                            .put("desktop_mode", app.webViewConfig.desktopMode)
                            .put("landscape_mode", app.webViewConfig.landscapeMode)
                            .put("orientation", app.webViewConfig.orientationMode.name)
                            .put("javascript_enabled", app.webViewConfig.javaScriptEnabled)
                            .put("ad_block_enabled", app.adBlockEnabled),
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
                            .put("notification_enabled", app.apkExportConfig?.notificationEnabled == true),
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
                val id = categoryRepository.createCategory(AppCategory(name = name, icon = icon))
                JSONObject().put("category_id", id).put("name", name).put("created", true)
            }

            "delete_category" -> {
                val id = request.optLong("category_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: category_id 必须为正整数" }
                categoryRepository.deleteCategoryById(id)
                JSONObject().put("deleted_category_id", id).put("deleted", true)
            }

            "create_web_project" -> createWebProject(repository, request, handoffDir)

            "create_html_project" -> createHtmlProject(repository, request, handoffDir)

            "create_multi_web_project" -> createMultiWebProject(repository, request, handoffDir)

            "update_project" -> updateProject(repository, request, handoffDir)

            "delete_project" -> {
                val id = request.optLong("project_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
                val existing = repository.getWebApp(id)
                    ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
                repository.deleteWebAppById(id)
                UserScriptStorage.deleteScriptsForApp(this, id)
                ProjectDirCleaner.deleteForApp(this, existing)
                JSONObject()
                    .put("deleted_project_id", id)
                    .put("name", existing.name)
                    .put("deleted", true)
            }

            "clear_cache" -> {
                val id = request.optLong("project_id", -1L)
                require(id > 0L) { "INVALID_ARGUMENT: project_id 必须为正整数" }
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

                val targetId: Long = when {
                    explicitId != null -> {
                        updateProject(repository, request, handoffDir)
                        explicitId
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
                            matched.id
                        } else {
                            val created = when (desiredType) {
                                AppType.HTML -> createHtmlProject(repository, request, handoffDir)
                                AppType.MULTI_WEB -> createMultiWebProject(repository, request, handoffDir)
                                else -> createWebProject(repository, request, handoffDir)
                            }
                            created.getLong("project_id")
                        }
                    }
                }
                buildProjectApk(repository, targetId, request, onProgress)
                    .put("one_shot", true)
            }

            "list_builds" -> {
                val id = request.optLong("project_id", -1L).takeIf { it > 0L }
                val reader = BuildHistoryReader(this)
                val entries = if (id != null) {
                    val app = repository.getWebApp(id)
                        ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
                    reader.listFor(ApkBuilder.resolvePackageName(app), app.name)
                } else {
                    repository.allWebApps.first().flatMap { app ->
                        reader.listFor(ApkBuilder.resolvePackageName(app), app.name)
                    }.distinctBy { it.apkFileName + "_" + it.generatedAtMs }
                        .sortedByDescending { it.generatedAtMs }
                }
                JSONObject()
                    .put("count", entries.size)
                    .put(
                        "builds",
                        JSONArray(
                            entries.take(30).map { h ->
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
                hideToolbar = request.optBoolean("hide_toolbar", true),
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
        val id = repository.createWebApp(app)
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
        val projectKey = HtmlStorage.generateProjectId()
        val htmlConfig = materializeHtmlProject(
            projectKey = projectKey,
            entryFile = entryFile,
            handoffDir = handoffDir,
            inlineHtml = request.optString("html_content").takeIf { request.has("html_content") && it.isNotBlank() },
            inlineCss = request.optString("css_content").takeIf { request.has("css_content") && it.isNotBlank() },
            inlineJs = request.optString("js_content").takeIf { request.has("js_content") && it.isNotBlank() },
            enableJavaScript = request.optBoolean("enable_javascript", true),
            enableLocalStorage = request.optBoolean("enable_local_storage", true),
        )
        val pkg = request.optString("package_name").trim().takeIf { it.isNotBlank() }
        val iconPath = copyStagedIcon(handoffDir)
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
                hideToolbar = request.optBoolean("hide_toolbar", true),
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
        val id = repository.createWebApp(app)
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
        val id = repository.createWebApp(app)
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
        val current = repository.getWebApp(id)
            ?: throw IllegalArgumentException("NOT_FOUND: 找不到打包项目 $id")
        var updated = current

        if (request.has("name")) {
            val nextName = request.optString("name").trim()
            require(nextName.isNotBlank()) { "INVALID_ARGUMENT: name 不能为空" }
            updated = updated.copy(name = nextName)
        }
        if (request.has("url")) {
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
        if (request.has("ad_block_enabled")) {
            updated = updated.copy(adBlockEnabled = request.optBoolean("ad_block_enabled"))
        }
        copyStagedIcon(handoffDir)?.let { newIcon ->
            updated = updated.copy(iconPath = newIcon)
        }
        if (request.has("fullscreen") || request.has("hide_toolbar") ||
            request.has("desktop_mode") || request.has("landscape") ||
            request.has("orientation") || request.has("user_agent") ||
            request.has("enable_javascript") || request.has("enable_local_storage")
        ) {
            val wv = updated.webViewConfig
            val (nextLandscape, nextOrientation) = resolveOrientation(request, wv.orientationMode)
            val nextUa = if (request.has("user_agent")) {
                request.optString("user_agent").trim().takeIf { it.isNotBlank() }
            } else {
                wv.customUserAgent
            }
            updated = updated.copy(
                webViewConfig = wv.copy(
                    fullscreenEnabled = if (request.has("fullscreen")) request.optBoolean("fullscreen") else wv.fullscreenEnabled,
                    hideToolbar = if (request.has("hide_toolbar")) request.optBoolean("hide_toolbar") else wv.hideToolbar,
                    desktopMode = if (request.has("desktop_mode")) request.optBoolean("desktop_mode") else wv.desktopMode,
                    landscapeMode = nextLandscape,
                    orientationMode = nextOrientation,
                    javaScriptEnabled = if (request.has("enable_javascript")) request.optBoolean("enable_javascript") else wv.javaScriptEnabled,
                    domStorageEnabled = if (request.has("enable_local_storage")) request.optBoolean("enable_local_storage") else wv.domStorageEnabled,
                    customUserAgent = nextUa,
                    userAgentMode = if (nextUa != null) UserAgentMode.CUSTOM else UserAgentMode.DEFAULT,
                ),
            )
        }
        if (request.has("version_name") || request.has("version_code") ||
            request.has("engine_type") || request.has("android_tv_mode") ||
            request.has("per_app_signing") || request.has("force_full_rebuild") ||
            request.has("background_run_enabled") || request.has("notification_enabled")
        ) {
            val cfg = updated.apkExportConfig ?: ApkExportConfig()
            updated = updated.copy(
                apkExportConfig = cfg.copy(
                    customVersionName = if (request.has("version_name")) request.optString("version_name").trim().ifBlank { cfg.customVersionName } else cfg.customVersionName,
                    customVersionCode = if (request.has("version_code")) request.optInt("version_code", cfg.customVersionCode ?: 1).coerceAtLeast(1) else cfg.customVersionCode,
                    engineType = if (request.has("engine_type")) request.optString("engine_type").trim().ifBlank { cfg.engineType } else cfg.engineType,
                    androidTvMode = if (request.has("android_tv_mode")) request.optBoolean("android_tv_mode") else cfg.androidTvMode,
                    perAppSigningEnabled = if (request.has("per_app_signing")) request.optBoolean("per_app_signing") else cfg.perAppSigningEnabled,
                    forceFullRebuild = if (request.has("force_full_rebuild")) request.optBoolean("force_full_rebuild") else cfg.forceFullRebuild,
                    backgroundRunEnabled = if (request.has("background_run_enabled")) request.optBoolean("background_run_enabled") else cfg.backgroundRunEnabled,
                    notificationEnabled = if (request.has("notification_enabled")) request.optBoolean("notification_enabled") else cfg.notificationEnabled,
                ),
            )
        }
        if (updated.appType == AppType.HTML && (request.has("html_content") || (handoffDir != null && File(handoffDir, "source").isDirectory))) {
            val projectKey = updated.htmlConfig?.projectId?.takeIf { it.isNotBlank() } ?: HtmlStorage.generateProjectId()
            val entryFile = request.optString("entry_file").trim().ifBlank { updated.htmlConfig?.entryFile ?: "index.html" }
            val refreshedHtml = materializeHtmlProject(
                projectKey = projectKey,
                entryFile = entryFile,
                handoffDir = handoffDir,
                inlineHtml = request.optString("html_content").takeIf { request.has("html_content") && it.isNotBlank() },
                inlineCss = request.optString("css_content").takeIf { request.has("css_content") && it.isNotBlank() },
                inlineJs = request.optString("js_content").takeIf { request.has("js_content") && it.isNotBlank() },
                enableJavaScript = updated.webViewConfig.javaScriptEnabled,
                enableLocalStorage = updated.webViewConfig.domStorageEnabled,
            )
            updated = updated.copy(htmlConfig = refreshedHtml)
        }

        repository.updateWebApp(updated)
        return JSONObject()
            .put("project_id", updated.id)
            .put("name", updated.name)
            .put("package_name", ApkBuilder.resolvePackageName(updated))
            .put("updated", true)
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
        val suggested = ApkBuilder.suggestedVersionForInstall(this, baseApp)
        val overrideVersionName = request.optString("version_name").trim().takeIf { it.isNotBlank() }
        val overrideVersionCode = if (request.has("version_code")) request.optInt("version_code", -1).takeIf { it > 0 } else null
        val overridePackage = request.optString("package_name").trim().takeIf { it.isNotBlank() }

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
            ),
        ).withRuntimePermissionsSyncedFromFeatures()

        onProgress(5, "准备构建运行时…")
        val needsCronet = buildApp.webViewConfig.forceHttp3 || buildApp.webViewConfig.dnsConfig.echEffective
        val ensureOk = ExportRuntimeEnsure.ensure(
            this,
            buildApp.appType,
            needsCronet,
            neededAbis = buildApp.apkExportConfig?.architecture?.abiFilters,
        )
        require(ensureOk) { "RUNTIME_UNAVAILABLE: 所需运行环境准备失败，请在应用工坊的工具页下载对应运行时后重试" }

        onProgress(10, "执行构建预检…")
        val preflight = ApkExportPreflight.check(this, buildApp)
        if (preflight.hasErrors) {
            val reasons = preflight.errors.joinToString("; ") { it.summary() }
            throw IllegalStateException("PREFLIGHT_FAILED: $reasons")
        }

        val startMs = System.currentTimeMillis()
        val opContext = currentCoroutineContext()
        val result = ApkBuilder(this).buildApk(buildApp, forceFullRebuild = forceFullRebuild) { percent, status ->
            opContext.ensureActive()
            onProgress(percent.coerceIn(10, 99), status)
        }
        return when (result) {
            is BuildResult.Success -> {
                val apkFile = result.apkFile
                JSONObject()
                    .put("project_id", id)
                    .put("name", buildApp.name)
                    .put("package_name", ApkBuilder.resolvePackageName(buildApp))
                    .put("version_name", finalVersionName)
                    .put("version_code", finalVersionCode)
                    .put("apk_path", apkFile.absolutePath)
                    .put("size_bytes", apkFile.length())
                    .put("sha256", sha256Hex(apkFile))
                    .put("build_mode", result.buildMode)
                    .put("duration_ms", System.currentTimeMillis() - startMs)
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
        val iconsDir = File(filesDir, "app_icons").apply { mkdirs() }
        val target = File(iconsDir, "agent_icon_${UUID.randomUUID().toString().take(8)}.png")
        stagedIcon.copyTo(target, overwrite = true)
        return target.absolutePath
    }

    private suspend fun materializeHtmlProject(
        projectKey: String,
        entryFile: String,
        handoffDir: File?,
        inlineHtml: String?,
        inlineCss: String?,
        inlineJs: String?,
        enableJavaScript: Boolean = true,
        enableLocalStorage: Boolean = true,
    ): HtmlConfig {
        val projectDir = File(File(filesDir, "html_projects"), projectKey).apply {
            if (exists()) deleteRecursively()
            check(mkdirs()) { "Cannot create HTML project directory" }
        }
        val stagedSource = handoffDir?.let { File(it, "source") }?.takeIf { it.isDirectory }
        if (stagedSource != null) {
            stagedSource.walkTopDown().forEach { file ->
                currentCoroutineContext().ensureActive()
                require(!java.nio.file.Files.isSymbolicLink(file.toPath())) { "Symbolic links are not allowed" }
                val rel = file.relativeTo(stagedSource)
                if (rel.path.isEmpty()) return@forEach
                val dest = File(projectDir, rel.path)
                if (file.isDirectory) {
                    dest.mkdirs()
                } else {
                    dest.parentFile?.mkdirs()
                    file.copyTo(dest, overwrite = true)
                }
            }
        } else if (!inlineHtml.isNullOrBlank()) {
            HtmlStorage.saveProcessedHtml(this, inlineHtml, entryFile, projectKey)
            if (!inlineCss.isNullOrBlank()) {
                HtmlStorage.saveProcessedHtml(this, inlineCss, "styles.css", projectKey)
            }
            if (!inlineJs.isNullOrBlank()) {
                HtmlStorage.saveProcessedHtml(this, inlineJs, "script.js", projectKey)
            }
        } else {
            throw IllegalArgumentException("INVALID_ARGUMENT: 必须提供 source_dir、html_file 或 html_content 之一")
        }

        val files = projectDir.walkTopDown()
            .filter { it.isFile }
            .map { file ->
                val relName = file.relativeTo(projectDir).invariantSeparatorsPath
                HtmlFile(
                    name = relName,
                    path = file.absolutePath,
                    type = HtmlProjectHelper.detectFileType(relName),
                )
            }
            .toList()
            .sortedBy { it.name }

        require(files.isNotEmpty()) { "INVALID_ARGUMENT: HTML 工程目录为空" }
        val resolvedEntry = when {
            files.any { it.name.equals(entryFile, ignoreCase = true) } ->
                files.first { it.name.equals(entryFile, ignoreCase = true) }.name
            files.any { it.name.equals("index.html", ignoreCase = true) } ->
                files.first { it.name.equals("index.html", ignoreCase = true) }.name
            files.any { it.name.endsWith(".html", ignoreCase = true) || it.name.endsWith(".htm", ignoreCase = true) } ->
                files.first { it.name.endsWith(".html", ignoreCase = true) || it.name.endsWith(".htm", ignoreCase = true) }.name
            else -> throw IllegalArgumentException("INVALID_ARGUMENT: 目录中未找到可用的 HTML 入口文件")
        }
        return HtmlConfig(
            projectId = projectKey,
            projectDir = projectDir.absolutePath,
            entryFile = resolvedEntry,
            files = files,
            enableJavaScript = enableJavaScript,
            enableLocalStorage = enableLocalStorage,
        )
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
