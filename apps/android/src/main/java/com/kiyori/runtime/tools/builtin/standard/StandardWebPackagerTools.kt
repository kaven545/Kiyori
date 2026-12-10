package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import android.net.Uri
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.feature.chat.components.exportWindowsApp
import com.kiyori.integration.webtoapp.KiyoriWebToAppChrome
import com.kiyori.integration.webtoapp.WebToAppLauncher
import com.webtoapp.embedded.WebToAppAgentClient
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Kiyori AI 网页打包能力桥（工具名 `web_packager`），供 `assets/packages/web_packager.js` 脚本调用。
 *
 * 所有项目读写、预检与 Android APK 签名构建均经非导出跨进程 `WebToAppAgentClient` 委托 `:webtoapp`
 * 唯一状态所有者执行；Windows EXE 导出复用主进程既有 `exportWindowsApp`；产物发布原子落盘到
 * Kiyori 主动导出目录 `Download/Kiyori/WebApps/`。
 */
class StandardWebPackagerTools internal constructor(
    private val context: Context,
    private val remoteExecutor: suspend (requestJson: String, handoffRoot: File?) -> String,
    private val publicExporter: suspend (apkFile: File, displayName: String) -> Result<String>,
    private val workbenchOpener: (initialRoute: String?) -> Unit,
    private val windowsExporter: suspend (appName: String, iconFile: File?, sourceDir: File) -> String,
) {
    constructor(context: Context) : this(
        context = context.applicationContext,
        remoteExecutor = { requestJson, handoffRoot ->
            WebToAppAgentClient.execute(context.applicationContext, requestJson, handoffRoot)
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
    )

    private class PackagerToolException(val code: String, override val message: String) : Exception(message)

    suspend fun execute(tool: AITool): ToolResult {
        return try {
            val raw = tool.parameters.firstOrNull { it.name == "request" }?.value.orEmpty()
            checkArg(raw.length in 2..512_000, "request 必须是有界 JSON 对象")
            val request = try {
                JSONObject(raw)
            } catch (_: Exception) {
                throw PackagerToolException("INVALID_ARGUMENT", "request 必须是合法 JSON 对象")
            }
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
            ToolResult(
                tool.name,
                false,
                StringResultData(""),
                "WEB_PACKAGER_FAILED: ${err.message ?: err.javaClass.simpleName}",
            )
        }
    }

    private suspend fun dispatch(action: String, input: JSONObject): JSONObject {
        return when (action) {
            "help" -> JSONObject()
                .put("tool", "web_packager")
                .put(
                    "summary",
                    "与 Kiyori 工具箱「网页打包」共用唯一项目仓库、独立签名器与 APK/Windows 导出引擎。" +
                        "AI 可直接创建网址/多网页/本地或内联 HTML 应用、修改配置、执行构建预检、打包已签名 Android APK 并导出到公开下载目录，或导出 Windows 应用包。",
                )
                .put(
                    "actions",
                    JSONArray(
                        listOf(
                            "list_projects",
                            "get_project",
                            "create_web_project",
                            "create_html_project",
                            "create_multi_web_project",
                            "update_project",
                            "delete_project",
                            "preflight_build",
                            "build_apk",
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

            "open_workbench" -> {
                val projectId = input.optLong("project_id", -1L).takeIf { it > 0L }
                val target = input.optString("page").trim().lowercase()
                val route = when {
                    projectId != null && target == "build" -> "build_apk/$projectId"
                    projectId != null && target == "edit" -> "edit_app/$projectId"
                    target == "play_store" || target == "aab" -> "play_store?appId=${projectId ?: ""}&autoStart=false"
                    else -> null
                }
                workbenchOpener(route)
                JSONObject()
                    .put("opened", true)
                    .put("route", route ?: "home")
            }

            "export_build" -> {
                val apkPath = reqString(input, "apk_path")
                val apkFile = File(apkPath)
                checkArg(apkFile.isFile && apkFile.length() > 0L, "找不到有效 APK 文件：$apkPath")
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
                    explicitDir != null -> File(explicitDir).also {
                        checkArg(it.isDirectory, "source_dir 不是有效目录：$explicitDir")
                    }
                    projectId != null -> {
                        val projectResp = JSONObject(
                            remoteExecutor(
                                JSONObject().put("action", "get_project").put("project_id", projectId).toString(),
                                null,
                            ),
                        )
                        if (appName.isBlank()) appName = projectResp.optString("name").trim()
                        val htmlDir = projectResp.optString("local_html_dir").trim()
                        checkArg(htmlDir.isNotBlank(), "该项目不包含本地 HTML/前端目录，Windows 导出仅支持 HTML/前端项目或显式提供 source_dir")
                        File(htmlDir).also { checkArg(it.isDirectory, "项目 HTML 目录不可访问：$htmlDir") }
                    }
                    else -> throw PackagerToolException("INVALID_ARGUMENT", "build_windows_exe 需要提供 project_id 或 source_dir")
                }
                if (appName.isBlank()) appName = sourceDir.name.ifBlank { "WebApp" }
                val iconFile = input.optString("icon_path").trim().takeIf { it.isNotBlank() }?.let { path ->
                    File(path).also { checkArg(it.isFile, "找不到图标文件：$path") }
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
            "list_builds" -> {
                JSONObject(remoteExecutor(input.toString(), null))
            }

            "create_web_project",
            "create_multi_web_project",
            "create_html_project",
            "update_project" -> {
                val handoff = stageInputsIfNeeded(input)
                val forwarded = JSONObject(input.toString()).apply {
                    remove("source_dir")
                    remove("html_file")
                    remove("icon_path")
                }
                JSONObject(remoteExecutor(forwarded.toString(), handoff))
            }

            "build_apk" -> {
                val rawResp = remoteExecutor(input.toString(), null)
                val resp = JSONObject(rawResp)
                val exportToPublic = input.optBoolean("export_to_public", true)
                if (exportToPublic && resp.optBoolean("built", false)) {
                    val apkPath = resp.optString("apk_path")
                    val apkFile = File(apkPath)
                    if (apkFile.isFile) {
                        val displayName = resp.optString("name").ifBlank { "WebApp" }
                        publicExporter(apkFile, displayName).onSuccess { publicPath ->
                            resp.put("exported_path", publicPath)
                        }.onFailure { err ->
                            resp.put("export_warning", err.message ?: err.javaClass.simpleName)
                        }
                    }
                }
                resp
            }

            else -> throw PackagerToolException("INVALID_ARGUMENT", "未知 web_packager 操作：$action")
        }
    }

    private suspend fun stageInputsIfNeeded(input: JSONObject): File? {
        val sourceDirPath = input.optString("source_dir").trim().takeIf { it.isNotBlank() }
        val htmlFilePath = input.optString("html_file").trim().takeIf { it.isNotBlank() }
        val iconPath = input.optString("icon_path").trim().takeIf { it.isNotBlank() }
        if (sourceDirPath == null && htmlFilePath == null && iconPath == null) return null

        return withContext(Dispatchers.IO) {
            val root = File(File(context.cacheDir, WebToAppAgentClient.HANDOFF_DIR_NAME), UUID.randomUUID().toString())
            check(root.mkdirs()) { "Unable to create agent staging directory" }
            try {
                if (sourceDirPath != null) {
                    val srcDir = File(sourceDirPath)
                    checkArg(srcDir.isDirectory, "source_dir 不是有效目录：$sourceDirPath")
                    val destSource = File(root, "source").apply { check(mkdirs()) }
                    copyDirectorySafely(srcDir, destSource)
                } else if (htmlFilePath != null) {
                    val srcFile = File(htmlFilePath)
                    checkArg(srcFile.isFile, "html_file 不是有效文件：$htmlFilePath")
                    checkArg(!Files.isSymbolicLink(srcFile.toPath()), "不允许符号链接作为打包输入")
                    val destSource = File(root, "source").apply { check(mkdirs()) }
                    val targetName = input.optString("entry_file").trim().ifBlank { srcFile.name }
                    srcFile.copyTo(File(destSource, targetName), overwrite = true)
                }
                if (iconPath != null) {
                    val iconFile = File(iconPath)
                    checkArg(iconFile.isFile, "icon_path 不是有效文件：$iconPath")
                    checkArg(!Files.isSymbolicLink(iconFile.toPath()), "不允许符号链接作为图标输入")
                    iconFile.copyTo(File(root, "icon"), overwrite = true)
                }
                root
            } catch (error: Throwable) {
                root.deleteRecursively()
                throw error
            }
        }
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
