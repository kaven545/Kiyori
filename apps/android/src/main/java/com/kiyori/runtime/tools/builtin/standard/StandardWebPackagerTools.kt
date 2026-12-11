package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.feature.chat.components.exportWindowsApp
import com.kiyori.integration.webtoapp.KiyoriWebToAppChrome
import com.kiyori.integration.webtoapp.WebToAppLauncher
import com.kiyori.platform.storage.KiyoriPaths
import com.webtoapp.embedded.WebToAppAgentClient
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kiyori AI 应用工坊能力桥（工具名 `web_packager`），供 `assets/packages/web_packager.js` 脚本调用。
 *
 * 设计特点：
 * - 完全后台运行：所有项目读写、预检与 Android APK 签名构建均经非导出跨进程 `WebToAppAgentClient`
 *   委托 `:webtoapp` 唯一状态所有者执行，不打断前台聊天页，也不需要用户先打开工坊界面；
 * - 智能工作区路径解析：自动识别绝对路径、`/sdcard/...` 以及 AI 常用的相对工作区路径
 *   （如 `workspace/touhou-bullet` 或 `touhou-bullet/index.html`）；
 * - 支持一步到位 `pack_apk`（创建/更新 + 预检 + 构建 + 原子导出到 `当前导出目录/WebApps/`）
 *   以及完整细粒度增删改查、Windows EXE 导出、自检诊断 `diagnose` 和界面直达。
 */
class StandardWebPackagerTools internal constructor(
    private val context: Context,
    private val remoteExecutor: suspend (requestJson: String, handoffRoot: File?) -> String,
    private val publicExporter: suspend (apkFile: File, displayName: String) -> Result<String>,
    private val workbenchOpener: (initialRoute: String?) -> Unit,
    private val windowsExporter: suspend (appName: String, iconFile: File?, sourceDir: File) -> String,
    private val searchRootsProvider: () -> List<File> = { defaultSearchRoots(context) },
    private val publicExportDirProvider: () -> String = { KiyoriWebToAppChrome.publicExportDirPath(context) },
) {
    constructor(context: Context) : this(
        context = context.applicationContext,
        remoteExecutor = { requestJson, handoffRoot ->
            val opId = runCatching { JSONObject(requestJson).optString("operation_id").trim().takeIf(String::isNotEmpty) }.getOrNull()
            WebToAppAgentClient.execute(
                context = context.applicationContext,
                requestJson = requestJson,
                handoffRoot = handoffRoot,
                explicitOperationId = opId,
            )
        },
        publicExporter = { apkFile, displayName ->
            KiyoriWebToAppChrome.exportApkToPublic(context.applicationContext, apkFile, displayName)
        },
        workbenchOpener = { initialRoute ->
            WebToAppLauncher.open(context.applicationContext, initialRoute)
        },
        windowsExporter = { appName, iconFile, sourceDir ->
            exportWindowsBlocking(context.applicationContext, appName, iconFile, sourceDir)
        },
        searchRootsProvider = { defaultSearchRoots(context.applicationContext) },
        publicExportDirProvider = { KiyoriWebToAppChrome.publicExportDirPath(context.applicationContext) },
    )

    private class PackagerToolException(val code: String, override val message: String) : Exception(message)

    suspend fun execute(tool: AITool): ToolResult {
        return try {
            val raw = tool.parameters.firstOrNull { it.name == "request" }?.value.orEmpty()
            checkArg(raw.length in 2..2_097_152, "request 必须是有界 JSON 对象（<= 2 MB）")
            val request = try {
                JSONObject(raw)
            } catch (_: Exception) {
                throw PackagerToolException("INVALID_ARGUMENT", "request 必须是合法 JSON 对象")
            }
            com.webtoapp.embedded.AppStudioInputs.validateRequest(request)
            val action = reqString(request, "action")
            val payload = dispatch(action, request)
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(
                    payload
                        .put("schema_version", 1)
                        .put("action", action)
                        .toString(),
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: PackagerToolException) {
            ToolResult(tool.name, false, StringResultData(""), "${err.code}: ${err.message}")
        } catch (err: Exception) {
            val rawMsg = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
            val normalizedError = if (KNOWN_ERROR_PREFIXES.any { rawMsg.startsWith(it) }) {
                rawMsg
            } else {
                "WEB_PACKAGER_FAILED: $rawMsg"
            }
            ToolResult(tool.name, false, StringResultData(""), normalizedError)
        }
    }

    private suspend fun dispatch(action: String, input: JSONObject): JSONObject {
        return when (action) {
            "help" -> JSONObject()
                .put("tool", "web_packager")
                .put(
                    "summary",
                    "与 Kiyori 工具箱「应用工坊」共用唯一项目仓库、独立签名器与 APK/Windows 导出引擎。" +
                        "全程后台执行，无需先打开工坊界面；支持一步到位 pack_apk、相对工作区路径（如 workspace/my-app）以及完整细粒度项目管理。",
                )
                .put(
                    "recommended_workflow",
                    JSONArray(
                        listOf(
                            "快速将本地 HTML 目录/文件或网址打包为可安装 APK：直接调用 pack_apk（自动创建或复用同名项目、预检、签名构建并导出至 当前导出目录/WebApps/）。",
                            "精细管理项目：先调用 list_projects / get_project，再用 create_web_project / create_html_project / create_multi_web_project / update_project / preflight_build / build_apk。",
                            "若不确定服务状态，可先调用 diagnose 检查后台通道与运行时。",
                        ),
                    ),
                )
                .put(
                    "actions",
                    JSONArray(
                        listOf(
                            "diagnose",
                            "pack_apk",
                            "list_projects",
                            "get_project",
                            "create_web_project",
                            "create_html_project",
                            "create_multi_web_project",
                            "update_project",
                            "delete_project",
                            "preflight_build",
                            "build_apk",
                            "cancel_build",
                            "cleanup_builds",
                            "build_windows_exe",
                            "list_builds",
                            "export_build",
                            "list_categories",
                            "create_category",
                            "delete_category",
                            "clear_cache",
                            "open_workbench",
                        ),
                    ),
                )
                .put("public_export_dir", runCatching { publicExportDirProvider() }.getOrDefault(""))
                .put(
                    "error_codes",
                    JSONObject()
                        .put("INVALID_ARGUMENT", "输入校验失败，不会修改原工程或磁盘文件")
                        .put("NOT_FOUND", "目标项目、分类或文件不存在")
                        .put("BUSY", "该项目正在构建或相同 operation_id 仍在执行")
                        .put("IPC_UNAVAILABLE", "请求尚未送达后台服务，可安全重试")
                        .put("RESULT_UNKNOWN", "请求已发出但回复前断连；请先用 list_projects / list_builds 确认状态，勿盲目重放写操作")
                        .put("BUILD_FAILED", "APK 预检或签名构建失败"),
                )

            "diagnose" -> {
                val resp = JSONObject(remoteExecutor(input.toString(), null))
                resp.put(
                    "workspace_search_roots",
                    JSONArray(searchRootsProvider().map { it.absolutePath }),
                )
                if (resp.isNull("public_export_dir") || resp.optString("public_export_dir").isBlank()) {
                    runCatching { publicExportDirProvider() }.getOrNull()?.takeIf(String::isNotBlank)?.let {
                        resp.put("public_export_dir", it)
                    }
                }
                resp
            }

            "open_workbench" -> {
                val projectId = input.optLong("project_id", -1L).takeIf { it > 0L }
                val target = input.optString("page").trim().lowercase()
                val route = when {
                    projectId != null && target == "build" -> "build_apk/$projectId"
                    projectId != null && target == "edit" -> "edit_app/$projectId"
                    target == "play_store" || target == "aab" -> "play_store?appId=${projectId ?: ""}&autoStart=false"
                    target == "plugins" -> "plugins"
                    else -> null
                }
                workbenchOpener(route)
                JSONObject()
                    .put("opened", true)
                    .put("route", route ?: "home")
            }

            "export_build" -> {
                val apkPath = reqString(input, "apk_path")
                val apkFile = resolveInputFile(apkPath, expectDirectory = false)
                com.webtoapp.embedded.AppStudioArtifacts.verifyApk(apkFile)
                val displayName = input.optString("display_name").trim().ifBlank { apkFile.nameWithoutExtension }
                val exportedPath = publicExporter(apkFile, displayName).getOrThrow()
                JSONObject()
                    .put("source_apk_path", apkFile.absolutePath)
                    .put("exported_path", exportedPath)
                    .put("exported", true)
            }

            "build_windows_exe" -> {
                val projectId = input.optLong("project_id", -1L).takeIf { it > 0L }
                val explicitDir = input.optString("source_dir").trim().takeIf { it.isNotBlank() }
                var appName = input.optString("name").trim()
                val sourceDir: File = when {
                    explicitDir != null -> resolveInputFile(explicitDir, expectDirectory = true).also {
                        checkArg(it.isDirectory, "source_dir 不是有效目录：$explicitDir（已解析为 ${it.absolutePath}）")
                    }
                    projectId != null -> {
                        val projectResp = JSONObject(
                            remoteExecutor(
                                JSONObject().put("action", "get_project").put("project_id", projectId).toString(),
                                null,
                            ),
                        )
                        if (appName.isBlank()) appName = projectResp.optString("name").trim()
                        val htmlDir = if (projectResp.isNull("local_html_dir")) "" else projectResp.optString("local_html_dir").trim()
                        checkArg(htmlDir.isNotBlank(), "该项目不包含本地 HTML/前端目录，Windows 导出仅支持 HTML/前端项目或显式提供 source_dir")
                        File(htmlDir).also { checkArg(it.isDirectory, "项目 HTML 目录不可访问：$htmlDir") }
                    }
                    else -> throw PackagerToolException("INVALID_ARGUMENT", "build_windows_exe 需要提供 project_id 或 source_dir")
                }
                if (appName.isBlank()) appName = sourceDir.name.ifBlank { "WebApp" }
                val iconFile = input.optString("icon_path").trim().takeIf { it.isNotBlank() }?.let { path ->
                    resolveInputFile(path, expectDirectory = false).also {
                        checkArg(it.isFile, "找不到图标文件：$path")
                        checkArg(!Files.isSymbolicLink(it.toPath()), "不允许符号链接作为图标输入")
                        com.webtoapp.embedded.AppStudioInputs.icon(it)
                    }
                }
                val zipPath = windowsExporter(appName, iconFile, sourceDir)
                JSONObject()
                    .put("app_name", appName)
                    .put("output_zip_path", zipPath)
                    .put("built", true)
            }

            "list_projects",
            "get_project",
            "list_categories",
            "create_category",
            "delete_category",
            "delete_project",
            "clear_cache",
            "preflight_build",
            "list_builds",
            "cleanup_builds",
            "cancel_build" -> {
                JSONObject(remoteExecutor(input.toString(), null))
            }

            "create_web_project",
            "create_multi_web_project",
            "create_html_project",
            "update_project" -> {
                val (handoff, forwarded) = prepareRemotePayload(input)
                JSONObject(remoteExecutor(forwarded.toString(), handoff))
            }

            "pack_apk" -> {
                val (handoff, forwarded) = prepareRemotePayload(input)
                val rawResp = remoteExecutor(forwarded.toString(), handoff)
                attachPublicExportIfRequested(JSONObject(rawResp), input)
            }

            "build_apk" -> {
                val rawResp = remoteExecutor(input.toString(), null)
                attachPublicExportIfRequested(JSONObject(rawResp), input)
            }

            else -> throw PackagerToolException("INVALID_ARGUMENT", "未知 web_packager 操作：$action")
        }
    }

    private suspend fun attachPublicExportIfRequested(resp: JSONObject, input: JSONObject): JSONObject {
        val exportToPublic = input.optBoolean("export_to_public", true)
        if (exportToPublic && resp.optBoolean("built", false)) {
            val apkPath = resp.optString("apk_path")
            val apkFile = File(apkPath)
            if (apkFile.isFile) {
                val displayName = com.webtoapp.embedded.AppStudioArtifacts.formatExportDisplayName(
                    appName = resp.optString("name"),
                    versionName = resp.optString("version_name"),
                )
                publicExporter(apkFile, displayName).onSuccess { publicPath ->
                    resp.put("exported_path", publicPath).put("exported", true)
                }.onFailure { err ->
                    resp.put("exported", false).put("export_warning", err.message ?: err.javaClass.simpleName)
                }
            }
        }
        return resp
    }

    private suspend fun prepareRemotePayload(input: JSONObject): Pair<File?, JSONObject> {
        val forwarded = JSONObject(input.toString())
        val handoff = stageInputsIfNeeded(input, forwarded)
        forwarded.remove("source_dir")
        forwarded.remove("html_file")
        forwarded.remove("icon_path")
        return handoff to forwarded
    }

    private suspend fun stageInputsIfNeeded(input: JSONObject, forwarded: JSONObject): File? {
        val sourceDirPath = input.optString("source_dir").trim().takeIf { it.isNotBlank() }
        val htmlFilePath = input.optString("html_file").trim().takeIf { it.isNotBlank() }
        val iconPath = input.optString("icon_path").trim().takeIf { it.isNotBlank() }
        if (sourceDirPath == null && htmlFilePath == null && iconPath == null) return null

        return withContext(Dispatchers.IO) {
            val root = File(File(context.cacheDir, WebToAppAgentClient.HANDOFF_DIR_NAME), UUID.randomUUID().toString())
            check(root.mkdirs()) { "Unable to create agent staging directory" }
            try {
                if (sourceDirPath != null) {
                    val resolved = resolveInputFile(sourceDirPath, expectDirectory = true)
                    when {
                        resolved.isDirectory -> {
                            val destSource = File(root, "source").apply { check(mkdirs()) }
                            copyDirectorySafely(resolved, destSource)
                        }
                        resolved.isFile && (
                            resolved.name.endsWith(".html", ignoreCase = true) ||
                                resolved.name.endsWith(".htm", ignoreCase = true)
                            ) -> {
                            // 容错：AI 若误将单个 HTML 文件路径传入 source_dir，直接按单文件导入而不误扫同级无关文件。
                            checkArg(!Files.isSymbolicLink(resolved.toPath()), "不允许符号链接作为打包输入")
                            val destSource = File(root, "source").apply { check(mkdirs()) }
                            val targetName = com.webtoapp.embedded.AppStudioInputs.relativeEntry(input.optString("entry_file").trim().ifBlank { resolved.name })
                            val target = com.webtoapp.embedded.AppStudioInputs.inside(destSource, targetName)
                            target.parentFile?.mkdirs()
                            checkArg(resolved.length() <= 256L * 1024 * 1024, "单文件超过 256 MB 上限")
                            resolved.copyTo(target, overwrite = true)
                            if (forwarded.optString("entry_file").isBlank()) {
                                forwarded.put("entry_file", targetName)
                            }
                        }
                        else -> {
                            val rootsHint = searchRootsProvider().joinToString(", ") { it.absolutePath }
                            throw PackagerToolException(
                                "INVALID_ARGUMENT",
                                "source_dir 不是有效目录：$sourceDirPath（已检索工作区根：$rootsHint）",
                            )
                        }
                    }
                } else if (htmlFilePath != null) {
                    val resolved = resolveInputFile(htmlFilePath, expectDirectory = false)
                    checkArg(
                        resolved.isFile,
                        "html_file 不是有效文件：$htmlFilePath（已解析为 ${resolved.absolutePath}）",
                    )
                    checkArg(!Files.isSymbolicLink(resolved.toPath()), "不允许符号链接作为打包输入")
                    val destSource = File(root, "source").apply { check(mkdirs()) }
                    val entryName = input.optString("entry_file").trim().ifBlank { resolved.name }
                    val targetName = com.webtoapp.embedded.AppStudioInputs.relativeEntry(entryName)
                    val target = com.webtoapp.embedded.AppStudioInputs.inside(destSource, targetName)
                    target.parentFile?.mkdirs()
                    checkArg(resolved.length() <= 256L * 1024 * 1024, "单文件超过 256 MB 上限")
                    resolved.copyTo(target, overwrite = true)
                }
                if (iconPath != null) {
                    val iconFile = resolveInputFile(iconPath, expectDirectory = false)
                    checkArg(iconFile.isFile, "icon_path 不是有效文件：$iconPath（已解析为 ${iconFile.absolutePath}）")
                    checkArg(!Files.isSymbolicLink(iconFile.toPath()), "不允许符号链接作为图标输入")
                    com.webtoapp.embedded.AppStudioInputs.icon(iconFile)
                    iconFile.copyTo(File(root, "icon"), overwrite = true)
                }
                root
            } catch (error: Throwable) {
                root.deleteRecursively()
                throw error
            }
        }
    }

    /**
     * 依次解析绝对路径、`/sdcard` 别名与 AI 常用的相对工作区路径（例如 `workspace/touhou-bullet`）。
     */
    internal fun resolveInputFile(rawPath: String, expectDirectory: Boolean): File {
        val cleaned = rawPath.trim().replace('\\', '/')
        checkArg(!cleaned.split('/').any { it == ".." }, "路径不允许包含 .. 越级片段：$rawPath")

        val normalizedAbsolute = when {
            cleaned == "/sdcard" || cleaned.startsWith("/sdcard/") -> {
                val external = runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrNull()
                if (!external.isNullOrBlank()) external.trimEnd('/') + cleaned.removePrefix("/sdcard") else cleaned
            }
            else -> cleaned
        }

        val direct = File(normalizedAbsolute)
        if (direct.isAbsolute) {
            return direct
        }

        val relative = cleaned.removePrefix("./").trimStart('/')
        val strippedWorkspacePrefix = when {
            relative == "workspace" -> ""
            relative.startsWith("workspace/") -> relative.removePrefix("workspace/")
            else -> null
        }

        val candidates = linkedSetOf<File>()
        for (root in searchRootsProvider()) {
            candidates.add(File(root, relative))
            if (strippedWorkspacePrefix != null) {
                if (strippedWorkspacePrefix.isEmpty()) {
                    candidates.add(root)
                } else {
                    candidates.add(File(root, strippedWorkspacePrefix))
                }
            }
        }

        val exactMatch = candidates.firstOrNull { candidate ->
            if (expectDirectory) candidate.isDirectory else candidate.isFile
        }
        if (exactMatch != null) return exactMatch

        val anyExisting = candidates.firstOrNull { it.exists() }
        if (anyExisting != null) return anyExisting

        return candidates.firstOrNull() ?: direct
    }

    private suspend fun copyDirectorySafely(source: File, destination: File) {
        val canonicalRoot = source.canonicalFile
        var totalBytes = 0L
        var fileCount = 0
        source.walkTopDown().forEach { file ->
            currentCoroutineContext().ensureActive()
            checkArg(!Files.isSymbolicLink(file.toPath()), "不允许符号链接作为打包输入：${file.name}")
            val canonical = file.canonicalFile
            checkArg(
                canonical == canonicalRoot || canonical.path.startsWith(canonicalRoot.path + File.separator),
                "路径越界：${file.name}",
            )
            val relative = file.relativeTo(source)
            if (relative.path.isEmpty()) return@forEach
            val dest = File(destination, relative.path)
            if (file.isDirectory) {
                check(dest.isDirectory || dest.mkdirs())
            } else {
                fileCount++
                checkArg(fileCount <= 4_000, "单次导入文件数量超过 4000 上限")
                totalBytes += file.length()
                checkArg(totalBytes <= 256L * 1024L * 1024L, "单次导入目录总大小超过 256 MB 上限")
                dest.parentFile?.mkdirs()
                file.copyTo(dest, overwrite = true)
            }
        }
    }

    private fun reqString(obj: JSONObject, key: String): String {
        val value = obj.optString(key).trim()
        if (value.isBlank()) throw PackagerToolException("INVALID_ARGUMENT", "缺少必填参数：$key")
        return value
    }

    private fun checkArg(condition: Boolean, message: String) {
        if (!condition) throw PackagerToolException("INVALID_ARGUMENT", message)
    }

    companion object {
        private val KNOWN_ERROR_PREFIXES = listOf(
            "INVALID_ARGUMENT:",
            "NOT_FOUND:",
            "BUSY:",
            "CANCELLED:",
            "RESULT_UNKNOWN:",
            "IPC_UNAVAILABLE:",
            "BUILD_FAILED:",
        )

        private fun defaultSearchRoots(context: Context): List<File> {
            val roots = linkedSetOf<File>()
            runCatching {
                val manager = ChatHistoryManager.getInstance(context)
                val activeChatId = manager.currentChatIdFlow.value
                val activeWorkspace = manager.chatHistoriesFlow.value
                    .firstOrNull { it.id == activeChatId }
                    ?.workspace
                    ?.trim()
                if (!activeWorkspace.isNullOrBlank()) {
                    File(activeWorkspace).takeIf { it.isDirectory }?.let(roots::add)
                }
            }
            runCatching { KiyoriPaths.workspaceDir() }.getOrNull()?.let(roots::add)
            runCatching { File(context.filesDir, "workspace") }.getOrNull()?.let(roots::add)
            runCatching { context.filesDir }.getOrNull()?.let(roots::add)
            runCatching { KiyoriPaths.kiyoriRootDir() }.getOrNull()?.let(roots::add)
            runCatching { Environment.getExternalStorageDirectory() }.getOrNull()?.let(roots::add)
            return roots.toList()
        }

        private suspend fun exportWindowsBlocking(
            context: Context,
            appName: String,
            iconFile: File?,
            sourceDir: File,
        ): String {
            val iconUri = iconFile?.let { Uri.fromFile(it) }
            var outputPath: String? = null
            var errorMsg: String? = null
            exportWindowsApp(
                context = context,
                appName = appName,
                iconUri = iconUri,
                webContentDir = sourceDir,
                onProgress = { _, _ -> },
                onComplete = { success, filePath, errorMessage ->
                    if (success && !filePath.isNullOrBlank()) {
                        outputPath = filePath
                    } else {
                        errorMsg = errorMessage ?: "Windows 应用导出失败"
                    }
                },
            )
            return outputPath ?: throw IllegalStateException(errorMsg ?: "Windows 应用导出失败")
        }
    }
}
