package com.webtoapp.embedded

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.ResultReceiver
import com.webtoapp.WebToAppApplication
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.core.apkbuilder.ApkExportPreflight
import com.webtoapp.core.apkbuilder.BuildHistoryReader
import com.webtoapp.core.apkbuilder.BuildResult
import com.webtoapp.core.apkbuilder.ExportRuntimeEnsure
import com.webtoapp.core.app.ProjectDirCleaner
import com.webtoapp.core.appcache.AppCacheCleaner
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
 */
object WebToAppAgentClient {
    const val HANDOFF_DIR_NAME = "webtoapp-agent-handoff"
    private const val MSG_REQUEST = 1
    private const val MSG_CANCEL = 2

    suspend fun execute(
        context: Context,
        requestJson: String,
        handoffRoot: File? = null,
        timeoutMs: Long = 240_000L,
    ): String {
        val requestId = handoffRoot?.name ?: UUID.randomUUID().toString()
        val handedOff = AtomicBoolean(false)
        val terminal = AtomicBoolean(false)
        try {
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
                            terminal.set(true)
                            release()
                            continuation.resumeWith(result)
                        }

                        val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                            override fun onReceiveResult(code: Int, resultData: Bundle?) {
                                val data = resultData ?: Bundle.EMPTY
                                if (code == 1) {
                                    complete(Result.success(data.getString("response").orEmpty()))
                                } else {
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

                        connection = object : ServiceConnection {
                            override fun onServiceConnected(component: ComponentName, binder: IBinder) {
                                if (!continuation.isActive) {
                                    release()
                                    return
                                }
                                channel = Messenger(binder)
                                try {
                                    val msg = Message.obtain(null, MSG_REQUEST).apply {
                                        data = Bundle().apply {
                                            putString("id", requestId)
                                            putString("request", requestJson)
                                            if (handoffRoot != null) putString("handoff_root", handoffRoot.absolutePath)
                                            putParcelable("receiver", receiver)
                                        }
                                    }
                                    channel!!.send(msg)
                                    handedOff.set(true)
                                } catch (error: Exception) {
                                    complete(Result.failure(error))
                                }
                            }

                            override fun onServiceDisconnected(component: ComponentName) {
                                complete(Result.failure(IllegalStateException("WebToApp service disconnected")))
                            }

                            override fun onBindingDied(component: ComponentName) {
                                onServiceDisconnected(component)
                            }

                            override fun onNullBinding(component: ComponentName) {
                                onServiceDisconnected(component)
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
        } finally {
            if (handoffRoot != null) {
                val shouldClean = withContext(NonCancellable + Dispatchers.Main.immediate) {
                    !handedOff.get() || terminal.get()
                }
                if (shouldClean) {
                    withContext(NonCancellable + Dispatchers.IO) { handoffRoot.deleteRecursively() }
                }
            }
        }
    }
}

/**
 * 运行在 `:webtoapp` 进程内的非导出 AI 能力执行服务，同 UID 校验，直接访问唯一仓库与打包器。
 */
class WebToAppAgentService : WebToAppService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<String, Job>()

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            if (Binder.getCallingUid() != Process.myUid()) return
            val data = message.data.apply { classLoader = ResultReceiver::class.java.classLoader }
            val id = data.getString("id") ?: return
            if (message.what == 2) {
                jobs[id]?.cancel()
                return
            }
            if (message.what != 1 || jobs.containsKey(id)) return
            @Suppress("DEPRECATION")
            val receiver = data.getParcelable<ResultReceiver>("receiver") ?: return
            val rawRequest = data.getString("request") ?: return
            val rawHandoffRoot = data.getString("handoff_root")

            val job = scope.launch(start = CoroutineStart.LAZY) {
                var handoffDir: File? = null
                try {
                    if (!rawHandoffRoot.isNullOrBlank()) {
                        val candidate = File(rawHandoffRoot).canonicalFile
                        val allowed = File(applicationInfo.dataDir, "cache/${WebToAppAgentClient.HANDOFF_DIR_NAME}").canonicalFile
                        require(candidate.parentFile == allowed && candidate.name == id && candidate.isDirectory) {
                            "Invalid agent handoff directory"
                        }
                        handoffDir = candidate
                    }
                    val request = JSONObject(rawRequest)
                    val response = withContext(Dispatchers.IO) {
                        handleAction(request, handoffDir)
                    }
                    receiver.send(1, Bundle().apply { putString("response", response.toString()) })
                } catch (cancelled: CancellationException) {
                    receiver.send(-1, Bundle().apply { putString("error", "CANCELLED: 操作已取消") })
                    throw cancelled
                } catch (error: Exception) {
                    receiver.send(
                        -1,
                        Bundle().apply { putString("error", error.message ?: error.javaClass.simpleName) },
                    )
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) {
                        handoffDir?.deleteRecursively()
                    }
                    jobs.remove(id)
                }
            }
            jobs[id] = job
            job.start()
        }
    })

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun handleAction(request: JSONObject, handoffDir: File?): JSONObject {
        val action = request.optString("action").trim()
        val repository = WebToAppApplication.repository
        val categoryRepository = WebToAppApplication.categoryRepository

        return when (action) {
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

            "create_web_project" -> {
                val name = request.optString("name").trim()
                val rawUrl = request.optString("url").trim()
                require(name.isNotBlank()) { "INVALID_ARGUMENT: name 不能为空" }
                require(rawUrl.isNotBlank()) { "INVALID_ARGUMENT: url 不能为空" }
                val normalizedUrl = if (rawUrl.startsWith("http://", ignoreCase = true) ||
                    rawUrl.startsWith("https://", ignoreCase = true)
                ) rawUrl else "https://$rawUrl"
                val pkg = request.optString("package_name").trim().takeIf { it.isNotBlank() }
                val iconPath = copyStagedIcon(handoffDir)
                val landscape = request.optBoolean("landscape", false)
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
                        orientationMode = if (landscape) OrientationMode.LANDSCAPE else OrientationMode.PORTRAIT,
                        customUserAgent = customUa,
                        userAgentMode = if (customUa != null) UserAgentMode.CUSTOM else UserAgentMode.DEFAULT,
                    ),
                    apkExportConfig = ApkExportConfig(
                        customPackageName = pkg,
                        customVersionName = request.optString("version_name").trim().ifBlank { "1.0.0" },
                        customVersionCode = request.optInt("version_code", 1).coerceAtLeast(1),
                    ),
                )
                val id = repository.createWebApp(app)
                val saved = repository.getWebApp(id) ?: app.copy(id = id)
                JSONObject()
                    .put("project_id", id)
                    .put("name", saved.name)
                    .put("app_type", saved.appType.name)
                    .put("url", saved.url)
                    .put("package_name", ApkBuilder.resolvePackageName(saved))
                    .put("created", true)
            }

            "create_html_project" -> {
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
                )
                val pkg = request.optString("package_name").trim().takeIf { it.isNotBlank() }
                val iconPath = copyStagedIcon(handoffDir)
                val landscape = request.optBoolean("landscape", false)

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
                        orientationMode = if (landscape) OrientationMode.LANDSCAPE else OrientationMode.PORTRAIT,
                    ),
                    apkExportConfig = ApkExportConfig(
                        customPackageName = pkg,
                        customVersionName = request.optString("version_name").trim().ifBlank { "1.0.0" },
                        customVersionCode = request.optInt("version_code", 1).coerceAtLeast(1),
                    ),
                )
                val id = repository.createWebApp(app)
                val saved = repository.getWebApp(id) ?: app.copy(id = id)
                JSONObject()
                    .put("project_id", id)
                    .put("name", saved.name)
                    .put("app_type", saved.appType.name)
                    .put("package_name", ApkBuilder.resolvePackageName(saved))
                    .put("entry_file", htmlConfig.entryFile)
                    .put("file_count", htmlConfig.files.size)
                    .put("local_html_dir", htmlConfig.projectDir)
                    .put("created", true)
            }

            "create_multi_web_project" -> {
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
                JSONObject()
                    .put("project_id", id)
                    .put("name", saved.name)
                    .put("app_type", saved.appType.name)
                    .put("site_count", sites.size)
                    .put("package_name", ApkBuilder.resolvePackageName(saved))
                    .put("created", true)
            }

            "update_project" -> {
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
                    request.has("desktop_mode") || request.has("landscape") || request.has("user_agent")
                ) {
                    val wv = updated.webViewConfig
                    val nextLandscape = if (request.has("landscape")) request.optBoolean("landscape") else wv.landscapeMode
                    val nextUa = if (request.has("user_agent")) request.optString("user_agent").trim().takeIf { it.isNotBlank() } else wv.customUserAgent
                    updated = updated.copy(
                        webViewConfig = wv.copy(
                            fullscreenEnabled = if (request.has("fullscreen")) request.optBoolean("fullscreen") else wv.fullscreenEnabled,
                            hideToolbar = if (request.has("hide_toolbar")) request.optBoolean("hide_toolbar") else wv.hideToolbar,
                            desktopMode = if (request.has("desktop_mode")) request.optBoolean("desktop_mode") else wv.desktopMode,
                            landscapeMode = nextLandscape,
                            orientationMode = if (nextLandscape) OrientationMode.LANDSCAPE else OrientationMode.PORTRAIT,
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
                    )
                    updated = updated.copy(htmlConfig = refreshedHtml)
                }

                repository.updateWebApp(updated)
                JSONObject()
                    .put("project_id", updated.id)
                    .put("name", updated.name)
                    .put("package_name", ApkBuilder.resolvePackageName(updated))
                    .put("updated", true)
            }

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

                val needsCronet = buildApp.webViewConfig.forceHttp3 || buildApp.webViewConfig.dnsConfig.echEffective
                val ensureOk = ExportRuntimeEnsure.ensure(
                    this,
                    buildApp.appType,
                    needsCronet,
                    neededAbis = buildApp.apkExportConfig?.architecture?.abiFilters,
                )
                require(ensureOk) { "RUNTIME_UNAVAILABLE: 所需运行环境准备失败，请在工具页下载对应运行时后重试" }

                val preflight = ApkExportPreflight.check(this, buildApp)
                if (preflight.hasErrors) {
                    val reasons = preflight.errors.joinToString("; ") { it.summary() }
                    throw IllegalStateException("PREFLIGHT_FAILED: $reasons")
                }

                val startMs = System.currentTimeMillis()
                val opContext = currentCoroutineContext()
                val result = ApkBuilder(this).buildApk(buildApp, forceFullRebuild = forceFullRebuild) { _, _ ->
                    opContext.ensureActive()
                }
                when (result) {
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
