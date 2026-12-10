package com.webtoapp.embedded

import android.content.Context
import com.webtoapp.core.apkbuilder.ApkAnalyzer
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.core.apkbuilder.ApkExportPreflight
import com.webtoapp.core.apkbuilder.BuildResult
import com.webtoapp.core.apkbuilder.ExportRuntimeEnsure
import com.webtoapp.core.i18n.Strings
import com.webtoapp.core.logging.AppLogger
import com.webtoapp.data.model.AppType
import com.webtoapp.data.model.WebApp
import com.webtoapp.ui.screens.BuildFailureAction
import com.webtoapp.ui.screens.BuildFailureReport
import com.webtoapp.ui.screens.buildActionFailureReport
import com.webtoapp.ui.screens.buildBuildFailureReport
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BuildSessionPhase {
    IDLE,
    PREPARING_RUNTIME,
    PREFLIGHT,
    BUILDING,
    CANCELLING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

internal data class BuildSessionSnapshot(
    val appId: Long,
    val appName: String,
    val generation: Long,
    val phase: BuildSessionPhase,
    val progress: Int = 0,
    val statusText: String = "",
    val apkFile: File? = null,
    val analysisReport: ApkAnalyzer.AnalysisReport? = null,
    val buildMode: String? = null,
    val buildReason: String? = null,
    val failureReport: BuildFailureReport? = null,
    val publicExportPath: String? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
    val finishedAtMs: Long? = null,
    val buildResult: BuildResult? = null,
    val actualPackageName: String? = null,
    val actualVersionName: String? = null,
    val actualVersionCode: Int? = null,
    val apkSha256: String? = null,
    val durationMs: Long? = null,
) {
    val isActive: Boolean
        get() = phase == BuildSessionPhase.PREPARING_RUNTIME ||
            phase == BuildSessionPhase.PREFLIGHT ||
            phase == BuildSessionPhase.BUILDING ||
            phase == BuildSessionPhase.CANCELLING
}

/**
 * `:webtoapp` 进程级唯一构建会话所有者。
 *
 * 将构建任务生命周期与 Compose 页面解耦：
 * - 页面旋转、配置变更或用户主动返回列表后任务仍持有真实终态与取消能力；
 * - 每次任务分配严格递增代际，旧回调绝不覆盖新构建状态；
 * - 取消操作必须等待底层协程退出后再落入 `CANCELLED`，不伪造即时取消。
 */
internal object WebToAppBuildSessionManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val generationSeq = AtomicLong(0L)
    private val jobs = ConcurrentHashMap<Long, Job>()

    private val _sessions = MutableStateFlow<Map<Long, BuildSessionSnapshot>>(emptyMap())
    val sessions: StateFlow<Map<Long, BuildSessionSnapshot>> = _sessions.asStateFlow()

    fun snapshotOf(appId: Long): BuildSessionSnapshot? = _sessions.value[appId]

    fun isBuilding(appId: Long): Boolean = _sessions.value[appId]?.isActive == true

    suspend fun buildAndAwait(
        context: Context,
        webApp: WebApp,
        forceFullRebuild: Boolean,
        onProgress: (Int, String) -> Unit,
    ): BuildResult {
        val initial = withContext(Dispatchers.Main.immediate) {
            require(!isBuilding(webApp.id)) { "BUSY: 该项目已有构建任务，请查询或取消后重试" }
            startBuild(context, webApp, forceFullRebuild)
        }
        try {
            val terminal = sessions.map { it[webApp.id] }.onEach { state ->
                if (state?.generation == initial.generation) onProgress(state.progress, state.statusText)
            }.first { it?.generation == initial.generation && !it.isActive }!!
            if (terminal.phase == BuildSessionPhase.CANCELLED) throw CancellationException("构建已取消")
            return terminal.buildResult ?: BuildResult.Error(terminal.failureReport?.summary ?: terminal.statusText)
        } catch (cancelled: CancellationException) {
            // 输入快照只能在底层真正退出后释放；取消请求不是完成证据。
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                if (snapshotOf(webApp.id)?.generation == initial.generation) cancelBuild(webApp.id)
                sessions.first { map -> map[webApp.id]?.let { it.generation != initial.generation || !it.isActive } != false }
            }
            throw cancelled
        }
    }

    fun startBuild(
        context: Context,
        webApp: WebApp,
        forceFullRebuild: Boolean = false,
    ): BuildSessionSnapshot {
        val existing = _sessions.value[webApp.id]
        if (existing != null && existing.isActive) return existing

        val appContext = context.applicationContext
        val generation = generationSeq.incrementAndGet()
        val initial = BuildSessionSnapshot(
            appId = webApp.id,
            appName = webApp.name,
            generation = generation,
            phase = BuildSessionPhase.PREPARING_RUNTIME,
            progress = 0,
            statusText = when (webApp.appType) {
                AppType.PYTHON_APP -> Strings.preparingPythonEnv
                AppType.NODEJS_APP -> Strings.preparingNodeEnv
                else -> Strings.preparing
            },
        )
        publish(webApp.id, generation) { initial }

        val job = scope.launch {
            try {
                AppStudioOperations.withBuildLease(webApp.id) {
                val needsCronet = webApp.webViewConfig.forceHttp3 ||
                    webApp.webViewConfig.dnsConfig.echEffective
                val ensureOk = ExportRuntimeEnsure.ensure(
                    appContext,
                    webApp.appType,
                    needsCronet,
                    neededAbis = webApp.apkExportConfig?.architecture?.abiFilters,
                )
                currentCoroutineContext().ensureActive()
                if (!ensureOk) {
                    val reason = when (webApp.appType) {
                        AppType.PYTHON_APP -> Strings.pythonRuntimeDownloadFailed
                        AppType.NODEJS_APP -> Strings.njsDownloadFailed
                        AppType.PHP_APP, AppType.WORDPRESS -> Strings.wpDownloadFailed
                        else -> Strings.apkBuildFailed
                    }
                    val report = buildActionFailureReport(
                        title = Strings.apkBuildFailed,
                        action = BuildFailureAction.BUILDER_INIT,
                        webApp = webApp,
                        summary = reason,
                    )
                    publish(webApp.id, generation) {
                        it.copy(
                            phase = BuildSessionPhase.FAILED,
                            statusText = reason,
                            failureReport = report,
                            finishedAtMs = System.currentTimeMillis(),
                        )
                    }
                    return@withBuildLease
                }

                publish(webApp.id, generation) {
                    it.copy(
                        phase = BuildSessionPhase.PREFLIGHT,
                        progress = 5,
                        statusText = Strings.apkExportPreflightTitle,
                    )
                }
                val preflight = withContext(Dispatchers.IO) {
                    ApkExportPreflight.check(appContext, webApp)
                }
                currentCoroutineContext().ensureActive()
                if (preflight.hasErrors) {
                    val report = buildActionFailureReport(
                        title = Strings.apkExportPreflightTitle,
                        action = BuildFailureAction.EXPORT_PREFLIGHT,
                        webApp = webApp,
                        summary = Strings.apkExportPreflightBlocked.format(preflight.errors.size),
                        preflight = preflight,
                    )
                    publish(webApp.id, generation) {
                        it.copy(
                            phase = BuildSessionPhase.FAILED,
                            statusText = report.summary,
                            failureReport = report,
                            finishedAtMs = System.currentTimeMillis(),
                        )
                    }
                    return@withBuildLease
                }

                publish(webApp.id, generation) {
                    it.copy(
                        phase = BuildSessionPhase.BUILDING,
                        progress = 10,
                        statusText = Strings.preparing,
                    )
                }
                val apkBuilder = withContext(Dispatchers.IO) { ApkBuilder(appContext) }
                currentCoroutineContext().ensureActive()
                val opContext = currentCoroutineContext()
                val result = apkBuilder.buildApk(
                    webApp = webApp,
                    forceFullRebuild = forceFullRebuild,
                ) { percent, status ->
                    opContext.ensureActive()
                    publish(webApp.id, generation) { current ->
                        if (current.phase == BuildSessionPhase.CANCELLING) {
                            current
                        } else {
                            current.copy(
                                phase = BuildSessionPhase.BUILDING,
                                progress = percent.coerceIn(0, 100),
                                statusText = status,
                            )
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                when (result) {
                    is BuildResult.Success -> {
                        val metadata = withContext(Dispatchers.IO) {
                            AppStudioArtifacts.readMetadataOrNull(result.apkFile)
                        }
                        val appMeta = metadata?.optJSONObject("app")
                        val buildMeta = metadata?.optJSONObject("build")
                        val sha = withContext(Dispatchers.IO) {
                            runCatching { AppStudioArtifacts.sha256(result.apkFile) }.getOrNull()
                        }
                        val finishedAt = System.currentTimeMillis()
                        publish(webApp.id, generation) {
                            it.copy(
                                phase = BuildSessionPhase.SUCCEEDED,
                                progress = 100,
                                statusText = Strings.buildLogSuccess,
                                apkFile = result.apkFile,
                                analysisReport = result.analysisReport,
                                buildMode = result.buildMode,
                                buildResult = result,
                                buildReason = result.buildReason.takeIf { reason -> reason.isNotBlank() },
                                failureReport = null,
                                finishedAtMs = finishedAt,
                                actualPackageName = appMeta?.optString("packageName")?.takeIf(String::isNotBlank)
                                    ?: ApkBuilder.resolvePackageName(webApp),
                                actualVersionName = appMeta?.optString("versionName")?.takeIf(String::isNotBlank)
                                    ?: (webApp.apkExportConfig?.customVersionName ?: "1.0.0"),
                                actualVersionCode = appMeta?.optInt("versionCode", -1)?.takeIf { code -> code > 0 }
                                    ?: (webApp.apkExportConfig?.customVersionCode ?: 1),
                                apkSha256 = sha,
                                durationMs = buildMeta?.optLong("durationMs", -1L)?.takeIf { d -> d >= 0L }
                                    ?: (finishedAt - it.startedAtMs).coerceAtLeast(0L),
                            )
                        }
                    }
                    is BuildResult.Error -> {
                        val report = buildBuildFailureReport(webApp, result)
                        publish(webApp.id, generation) {
                            it.copy(
                                phase = BuildSessionPhase.FAILED,
                                statusText = result.message,
                                failureReport = report,
                                finishedAtMs = System.currentTimeMillis(),
                            )
                        }
                    }
                }
                }
            } catch (cancelled: CancellationException) {
                publish(webApp.id, generation) {
                    it.copy(
                        phase = BuildSessionPhase.CANCELLED,
                        statusText = Strings.btnCancel,
                        finishedAtMs = System.currentTimeMillis(),
                    )
                }
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e("BuildSessionManager", "Unexpected build error for appId=${webApp.id}", error)
                val report = buildActionFailureReport(
                    title = Strings.apkBuildFailed,
                    action = BuildFailureAction.BUILD_APK,
                    webApp = webApp,
                    summary = error.message ?: Strings.unknownError,
                    throwable = error,
                )
                publish(webApp.id, generation) {
                    it.copy(
                        phase = BuildSessionPhase.FAILED,
                        statusText = report.summary,
                        failureReport = report,
                        finishedAtMs = System.currentTimeMillis(),
                    )
                }
            } finally {
                jobs.remove(webApp.id)
            }
        }
        jobs[webApp.id] = job
        return initial
    }

    fun cancelBuild(appId: Long) {
        val current = _sessions.value[appId] ?: return
        if (!current.isActive) return
        publish(appId, current.generation) {
            it.copy(
                phase = BuildSessionPhase.CANCELLING,
                statusText = "正在取消构建…",
            )
        }
        jobs[appId]?.cancel()
    }

    suspend fun exportToKiyoriPublic(
        context: Context,
        appId: Long,
        apkFile: File,
        displayName: String,
    ): Result<String> {
        val result = WebToAppDesign.exportApkToPublic(context, apkFile, displayName)
        result.onSuccess { exportedPath ->
            val existing = _sessions.value[appId]
            if (existing != null) {
                publish(appId, existing.generation) { it.copy(publicExportPath = exportedPath) }
            }
        }
        return result
    }

    fun clearFailure(appId: Long) {
        val existing = _sessions.value[appId] ?: return
        if (existing.phase == BuildSessionPhase.FAILED || existing.phase == BuildSessionPhase.CANCELLED) {
            _sessions.update { it - appId }
        }
    }

    /** 解析本地 HTML / 前端工程目录，供 Windows 导出直接交接，避免二次导入。 */
    fun resolveLocalHtmlProjectDir(context: Context, webApp: WebApp): Pair<File, String>? {
        val htmlConfig = webApp.htmlConfig ?: return null
        val projectId = htmlConfig.projectId.trim()
        if (projectId.isBlank()) return null
        val dir = File(File(context.filesDir, "html_projects"), projectId)
        if (!dir.isDirectory) return null
        val entry = htmlConfig.entryFile.trim().ifBlank { "index.html" }
        return dir to entry
    }

    /** 解析内部 APK 构建产物目录，供 Kiyori 文件管理器或产物面板读取。 */
    fun resolveBuiltApksDir(context: Context): File {
        val external = context.getExternalFilesDir(null)
        if (external != null) {
            val dir = File(external, "built_apks")
            if (dir.exists() || dir.mkdirs()) return dir
        }
        return File(context.filesDir, "built_apks").apply { mkdirs() }
    }

    private fun publish(
        appId: Long,
        generation: Long,
        transform: (BuildSessionSnapshot) -> BuildSessionSnapshot,
    ) {
        _sessions.update { map ->
            val current = map[appId]
            if (current != null && current.generation > generation) {
                map
            } else {
                val base = current ?: BuildSessionSnapshot(
                    appId = appId,
                    appName = "",
                    generation = generation,
                    phase = BuildSessionPhase.IDLE,
                )
                map + (appId to transform(base))
            }
        }
    }
}
