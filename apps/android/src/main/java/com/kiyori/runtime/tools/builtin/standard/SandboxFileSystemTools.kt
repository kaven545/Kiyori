package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import android.util.Base64
import com.ai.assistance.operit.core.tools.BinaryFileContentData
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.DirectoryListingData.FileEntry
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.core.tools.FileInfoData
import com.ai.assistance.operit.core.tools.FileInspectionData
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.core.tools.FilePartContentData
import com.ai.assistance.operit.core.tools.FindFilesResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.capability.engines.EngineId
import com.kiyori.engine.ipc.SandboxFilesystemContract
import com.kiyori.integration.ai.engines.RuntimeSandboxStorageRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Standard file-system tool router for companion sandbox environments (`sandbox:codex` and
 * `sandbox:antigravity`). Integrates directly into [FileManagerViewModel] and [DocumentWorkspace]
 * so users can browse directories hierarchically, preview/edit files, create folders/files,
 * rename, delete, and transfer files bidirectionally with Android / local Linux storage.
 */
internal object SandboxFileSystemTools {
    const val ENV_CODEX: String = "sandbox:codex"
    const val ENV_ANTIGRAVITY: String = "sandbox:antigravity"
    private const val COPY_BUFFER_BYTES = 64 * 1024
    private const val MAX_TEXT_READ_BYTES = 8L * 1024L * 1024L

    fun isSandboxEnvironment(environment: String?): Boolean =
        environment.equals(ENV_CODEX, ignoreCase = true) ||
            environment.equals(ENV_ANTIGRAVITY, ignoreCase = true)

    fun engineForEnvironment(environment: String?): EngineId? = when {
        environment.equals(ENV_CODEX, ignoreCase = true) -> EngineId.CODEX
        environment.equals(ENV_ANTIGRAVITY, ignoreCase = true) -> EngineId.ANTIGRAVITY
        else -> null
    }

    fun hasSandboxEnvironment(tool: AITool): Boolean = tool.parameters.any {
        it.name in setOf("environment", "source_environment", "destination_environment", "dest_environment", "target_environment") &&
            isSandboxEnvironment(it.value)
    }

    suspend fun stageReadableFileForOpen(context: Context, environment: String, virtualPath: String): File {
        val engineId = engineForEnvironment(environment)
            ?: throw IllegalArgumentException("不支持的运行时沙箱环境：$environment")
        val repo = RuntimeSandboxStorageRepository(context)
        return repo.stageReadableFile(engineId, virtualPath)
            .getOrElse { throw IllegalStateException(friendlyError(engineId, it)) }
    }

    suspend fun executeIfSandbox(context: Context, tool: AITool): ToolResult? {
        if (!hasSandboxEnvironment(tool)) return null
        val repo = RuntimeSandboxStorageRepository(context)
        val env = tool.param("environment")
        val path = tool.param("path") ?: "/"
        fun fail(op: String, opEnv: String, opPath: String, message: String, code: String? = null) = ToolResult(
            toolName = tool.name,
            success = false,
            result = FileOperationData(op, opEnv, opPath, false, message, code),
            error = message,
        )

        return try {
            when (tool.name) {
                "list_files" -> handleListFiles(repo, env, path)
                "file_exists" -> handleFileExists(repo, env, path)
                "file_info" -> handleFileInfo(repo, tool, env, path)
                "read_file", "read_file_full" -> handleReadFile(repo, tool.name, env, path)
                "read_file_part" -> handleReadFilePart(repo, tool, env, path)
                "read_file_binary" -> handleReadFileBinary(repo, env, path)
                "write_file" -> handleWriteFile(repo, tool, env, path)
                "write_file_binary" -> handleWriteFileBinary(repo, tool, env, path)
                "create_file" -> handleCreateFile(repo, tool, env, path)
                "make_directory" -> handleMakeDirectory(repo, env, path)
                "delete_file" -> handleDeleteFile(repo, tool, env, path)
                "move_file" -> handleMoveOrCopy(context, repo, tool, move = true)
                "copy_file" -> handleMoveOrCopy(context, repo, tool, move = false)
                "find_files" -> handleFindFiles(repo, tool, env, path)
                "zip_files" -> fail(
                    tool.name,
                    env ?: "sandbox",
                    path,
                    "运行时沙箱暂不支持直接压缩/解压，请先复制到手机存储或本地 Linux 目录。",
                    FileCopyErrorCode.UNSUPPORTED,
                )
                else -> fail(
                    tool.name,
                    env ?: "sandbox",
                    path,
                    "运行时沙箱暂不支持此文件操作：${tool.name}",
                    FileCopyErrorCode.UNSUPPORTED,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val engine = engineForEnvironment(env)
                ?: engineForEnvironment(tool.param("source_environment"))
                ?: engineForEnvironment(tool.param("dest_environment"))
            val msg = if (engine != null) friendlyError(engine, failure) else (failure.message ?: "沙箱文件操作失败")
            fail(tool.name, env ?: "sandbox", path, msg)
        }
    }

    private suspend fun handleListFiles(
        repo: RuntimeSandboxStorageRepository,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env)
            ?: return ToolResult("list_files", false, FileOperationData("list_files", env.orEmpty(), rawPath, false, "无效沙箱环境"), "无效沙箱环境")
        val listing = repo.listDir(engineId, rawPath)
            .getOrElse { return ToolResult("list_files", false, FileOperationData("list_files", env!!, rawPath, false, friendlyError(engineId, it)), friendlyError(engineId, it)) }
        if (!listing.accepted) {
            val msg = friendlyErrorCode(engineId, listing.errorCode, "无法读取目录")
            return ToolResult("list_files", false, FileOperationData("list_files", env!!, rawPath, false, msg), msg)
        }
        val entries = listing.entries.map { e ->
            FileEntry(
                name = e.name,
                isDirectory = e.isDirectory,
                size = e.sizeBytes,
                permissions = if (e.inUse) "r--" else if (e.writable) "rw-" else "r--",
                lastModified = formatTimestamp(e.lastModifiedMs),
                lastModifiedEpochMillis = e.lastModifiedMs.takeIf { it > 0L },
            )
        }
        return ToolResult("list_files", true, DirectoryListingData(listing.path, entries, env!!))
    }

    private suspend fun handleFileExists(
        repo: RuntimeSandboxStorageRepository,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("file_exists", env, rawPath)
        val stat = repo.statPath(engineId, rawPath)
            .getOrElse { return errorOpResult("file_exists", env!!, rawPath, friendlyError(engineId, it)) }
        return ToolResult(
            "file_exists",
            true,
            FileExistsData(stat.path, stat.exists, stat.isDirectory, stat.sizeBytes, env!!),
        )
    }

    private suspend fun handleFileInfo(
        repo: RuntimeSandboxStorageRepository,
        tool: AITool,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("file_info", env, rawPath)
        val infoMode = tool.param("info_mode")
        val stat = repo.statPath(engineId, rawPath)
            .getOrElse { return errorOpResult("file_info", env!!, rawPath, friendlyError(engineId, it)) }
        if (!stat.accepted || !stat.exists) {
            val msg = friendlyErrorCode(engineId, stat.errorCode, "文件或目录不存在")
            return errorOpResult("file_info", env!!, rawPath, msg)
        }
        if (infoMode == "manager" || infoMode == "manager_sha256" || infoMode == "manager_size") {
            var fileCount = if (stat.isDirectory) 0 else 1
            var dirCount = if (stat.isDirectory) 1 else 0
            var totalBytes = stat.sizeBytes
            if (stat.isDirectory) {
                val listing = repo.listDir(engineId, stat.path).getOrNull()
                if (listing != null && listing.accepted) {
                    fileCount = listing.entries.count { !it.isDirectory }
                    dirCount = listing.entries.count { it.isDirectory }
                    totalBytes = listing.entries.filterNot { it.isDirectory }.sumOf { it.sizeBytes }
                }
            }
            val sha256 = if (infoMode == "manager_sha256" && !stat.isDirectory) {
                repo.withReadStream(engineId, stat.path) { input ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        digest.update(buf, 0, n)
                    }
                    digest.digest().joinToString("") { "%02x".format(it) }
                }.getOrNull()
            } else null
            val fingerprint = "sandbox:${engineId.value}:${stat.path}:${stat.isDirectory}:$totalBytes:${stat.lastModifiedMs}"
            return ToolResult(
                "file_info",
                true,
                FileInspectionData(
                    path = stat.path,
                    directory = stat.isDirectory,
                    bytes = totalBytes,
                    files = fileCount,
                    directories = dirCount,
                    modified = stat.lastModifiedMs,
                    readable = true,
                    writable = stat.writable && !stat.inUse,
                    fingerprint = fingerprint,
                    sha256 = sha256,
                ),
            )
        }
        return ToolResult(
            "file_info",
            true,
            FileInfoData(
                path = stat.path,
                exists = true,
                fileType = if (stat.isDirectory) "directory" else "file",
                size = stat.sizeBytes,
                permissions = if (stat.writable && !stat.inUse) "rw-" else "r--",
                owner = engineId.value,
                group = engineId.value,
                lastModified = formatTimestamp(stat.lastModifiedMs),
                rawStatOutput = "sandbox:${engineId.value} ${stat.path} size=${stat.sizeBytes} inUse=${stat.inUse}",
                env = env!!,
            ),
        )
    }

    private suspend fun handleReadFile(
        repo: RuntimeSandboxStorageRepository,
        toolName: String,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult(toolName, env, rawPath)
        val bytes = readBoundedBytes(repo, engineId, rawPath, MAX_TEXT_READ_BYTES)
            .getOrElse { return errorOpResult(toolName, env!!, rawPath, friendlyError(engineId, it)) }
        val text = bytes.toString(Charsets.UTF_8)
        return ToolResult(toolName, true, FileContentData(rawPath, text, bytes.size.toLong(), env!!))
    }

    private suspend fun handleReadFilePart(
        repo: RuntimeSandboxStorageRepository,
        tool: AITool,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("read_file_part", env, rawPath)
        val bytes = readBoundedBytes(repo, engineId, rawPath, MAX_TEXT_READ_BYTES)
            .getOrElse { return errorOpResult("read_file_part", env!!, rawPath, friendlyError(engineId, it)) }
        val lines = bytes.toString(Charsets.UTF_8).lines()
        val totalLines = lines.size
        val startLine = (tool.param("start_line")?.toIntOrNull() ?: 1).coerceIn(1, totalLines.coerceAtLeast(1))
        val endLine = (tool.param("end_line")?.toIntOrNull() ?: totalLines).coerceIn(startLine, totalLines.coerceAtLeast(1))
        val slice = if (totalLines == 0) "" else lines.subList(startLine - 1, endLine).joinToString("\n")
        return ToolResult(
            "read_file_part",
            true,
            FilePartContentData(
                path = rawPath,
                content = slice,
                partIndex = 0,
                totalParts = 1,
                startLine = startLine,
                endLine = endLine,
                totalLines = totalLines,
                env = env!!,
            ),
        )
    }

    private suspend fun handleReadFileBinary(
        repo: RuntimeSandboxStorageRepository,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("read_file_binary", env, rawPath)
        val bytes = readBoundedBytes(repo, engineId, rawPath, SandboxFilesystemContract.MAX_FILE_OPEN_BYTES)
            .getOrElse { return errorOpResult("read_file_binary", env!!, rawPath, friendlyError(engineId, it)) }
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return ToolResult("read_file_binary", true, BinaryFileContentData(rawPath, b64, bytes.size.toLong(), env!!))
    }

    private suspend fun handleWriteFile(
        repo: RuntimeSandboxStorageRepository,
        tool: AITool,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("write_file", env, rawPath)
        val content = tool.param("content") ?: ""
        val append = tool.param("append").equals("true", ignoreCase = true)
        val res = repo.withWriteStream(engineId, rawPath, append = append) { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        }
        return res.fold(
            onSuccess = {
                ToolResult("write_file", true, FileOperationData("write_file", env!!, rawPath, true, "已写入文件"))
            },
            onFailure = { errorOpResult("write_file", env!!, rawPath, friendlyError(engineId, it)) },
        )
    }

    private suspend fun handleWriteFileBinary(
        repo: RuntimeSandboxStorageRepository,
        tool: AITool,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("write_file_binary", env, rawPath)
        val b64 = tool.param("base64Content") ?: tool.param("content") ?: ""
        val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }
            .getOrElse { return errorOpResult("write_file_binary", env!!, rawPath, "Base64 内容无效") }
        val res = repo.withWriteStream(engineId, rawPath, append = false) { out ->
            out.write(decoded)
            out.flush()
        }
        return res.fold(
            onSuccess = {
                ToolResult("write_file_binary", true, FileOperationData("write_file_binary", env!!, rawPath, true, "已写入二进制文件"))
            },
            onFailure = { errorOpResult("write_file_binary", env!!, rawPath, friendlyError(engineId, it)) },
        )
    }

    private suspend fun handleCreateFile(
        repo: RuntimeSandboxStorageRepository,
        tool: AITool,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("create_file", env, rawPath)
        val stat = repo.statPath(engineId, rawPath).getOrNull()
        if (stat != null && stat.exists) {
            return errorOpResult("create_file", env!!, rawPath, "目标文件已存在", FileCopyErrorCode.CONFLICT)
        }
        val content = tool.param("content") ?: ""
        val res = repo.withWriteStream(engineId, rawPath, append = false) { out ->
            if (content.isNotEmpty()) out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        }
        return res.fold(
            onSuccess = {
                ToolResult("create_file", true, FileOperationData("create_file", env!!, rawPath, true, "已创建文件", destination = rawPath))
            },
            onFailure = { errorOpResult("create_file", env!!, rawPath, friendlyError(engineId, it)) },
        )
    }

    private suspend fun handleMakeDirectory(
        repo: RuntimeSandboxStorageRepository,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("make_directory", env, rawPath)
        val op = repo.mkdir(engineId, rawPath)
            .getOrElse { return errorOpResult("make_directory", env!!, rawPath, friendlyError(engineId, it)) }
        return if (op.accepted) {
            ToolResult("make_directory", true, FileOperationData("make_directory", env!!, rawPath, true, "已创建文件夹", destination = rawPath))
        } else {
            val msg = op.message ?: friendlyErrorCode(engineId, op.errorCode, "创建目录失败")
            errorOpResult("make_directory", env!!, rawPath, msg)
        }
    }

    private suspend fun handleDeleteFile(
        repo: RuntimeSandboxStorageRepository,
        tool: AITool,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("delete_file", env, rawPath)
        val recursive = tool.param("recursive").equals("true", ignoreCase = true)
        val op = repo.deletePath(engineId, rawPath, recursive = recursive)
            .getOrElse { return errorOpResult("delete_file", env!!, rawPath, friendlyError(engineId, it)) }
        return if (op.accepted) {
            ToolResult("delete_file", true, FileOperationData("delete_file", env!!, rawPath, true, "已删除"))
        } else {
            val msg = op.message ?: friendlyErrorCode(engineId, op.errorCode, "删除失败")
            errorOpResult("delete_file", env!!, rawPath, msg)
        }
    }

    private suspend fun handleMoveOrCopy(
        context: Context,
        repo: RuntimeSandboxStorageRepository,
        tool: AITool,
        move: Boolean,
    ): ToolResult {
        val opName = tool.name
        val source = tool.param("source").orEmpty()
        val destination = tool.param("destination").orEmpty()
        val defaultEnv = tool.param("environment") ?: "android"
        val srcEnv = tool.param("source_environment") ?: defaultEnv
        val dstEnv = tool.param("dest_environment") ?: tool.param("destination_environment") ?: defaultEnv
        val mode = tool.param("copy_mode") ?: tool.param("move_mode") ?: ""
        val noReplace = mode.contains("no_replace", ignoreCase = true)
        val replace = mode.contains("replace", ignoreCase = true) && !noReplace

        if (source.isBlank() || destination.isBlank()) {
            return errorOpResult(opName, dstEnv, destination, "来源或目标路径为空")
        }

        val srcEngine = engineForEnvironment(srcEnv)
        val dstEngine = engineForEnvironment(dstEnv)

        // Case 1: Same sandbox runtime move / rename
        if (move && srcEngine != null && srcEngine == dstEngine) {
            val dstStat = repo.statPath(dstEngine, destination).getOrNull()
            if (dstStat != null && dstStat.exists) {
                if (noReplace || !replace) {
                    return errorOpResult(opName, dstEnv, destination, "目标位置已存在同名项目", FileCopyErrorCode.CONFLICT)
                }
                val delOld = repo.deletePath(dstEngine, destination, recursive = dstStat.isDirectory).getOrNull()
                if (delOld?.accepted != true) {
                    return errorOpResult(opName, dstEnv, destination, delOld?.message ?: "无法替换已有目标", FileCopyErrorCode.FAILED)
                }
            }
            val op = repo.rename(srcEngine, source, destination)
                .getOrElse { return errorOpResult(opName, dstEnv, destination, friendlyError(srcEngine, it)) }
            return if (op.accepted) {
                ToolResult(opName, true, FileOperationData(opName, dstEnv, destination, true, "已完成", destination = destination))
            } else {
                val code = if (op.errorCode == "ALREADY_EXISTS") FileCopyErrorCode.CONFLICT else FileCopyErrorCode.FAILED
                errorOpResult(opName, dstEnv, destination, op.message ?: friendlyErrorCode(srcEngine, op.errorCode, "操作失败"), code)
            }
        }

        val localBridge = StandardFileSystemTools(context)

        // Helper: check destination conflict before writing
        if (dstEngine != null) {
            val dstStat = repo.statPath(dstEngine, destination)
                .getOrElse { return errorOpResult(opName, dstEnv, destination, friendlyError(dstEngine, it)) }
            if (dstStat.exists) {
                if (noReplace || !replace) {
                    return errorOpResult(opName, dstEnv, destination, "目标位置已存在同名项目", FileCopyErrorCode.CONFLICT)
                }
                val delOld = repo.deletePath(dstEngine, destination, recursive = dstStat.isDirectory).getOrNull()
                if (delOld?.accepted != true) {
                    return errorOpResult(opName, dstEnv, destination, delOld?.message ?: "无法替换目标项目", FileCopyErrorCode.FAILED)
                }
            }
        } else {
            val dstLocal = File(localBridge.resolveManagedContentPath(destination, dstEnv))
            if (dstLocal.exists()) {
                if (noReplace || !replace) {
                    return errorOpResult(opName, dstEnv, destination, "目标位置已存在同名项目", FileCopyErrorCode.CONFLICT)
                }
                if (!dstLocal.deleteRecursively()) {
                    return errorOpResult(opName, dstEnv, destination, "无法替换已有本地目标", FileCopyErrorCode.FAILED)
                }
            }
        }

        // Execute copy across combinations
        when {
            // Sandbox -> Local (Android / Linux)
            srcEngine != null && dstEngine == null -> {
                val dstLocal = File(localBridge.resolveManagedContentPath(destination, dstEnv))
                copySandboxToLocal(repo, srcEngine, source, dstLocal)
            }
            // Local (Android / Linux) -> Sandbox
            srcEngine == null && dstEngine != null -> {
                val srcLocal = File(localBridge.resolveManagedContentPath(source, srcEnv))
                copyLocalToSandbox(repo, srcLocal, dstEngine, destination)
            }
            // Sandbox -> Sandbox (same runtime copy or Codex <-> Antigravity)
            srcEngine != null && dstEngine != null -> {
                copySandboxToSandbox(repo, srcEngine, source, dstEngine, destination)
            }
            else -> return errorOpResult(opName, dstEnv, destination, "无效的沙箱传输路由")
        }

        // Delete source on move
        if (move) {
            if (srcEngine != null) {
                val srcStat = repo.statPath(srcEngine, source).getOrNull()
                val delRes = repo.deletePath(srcEngine, source, recursive = srcStat?.isDirectory == true).getOrNull()
                if (delRes?.accepted != true) {
                    return ToolResult(
                        opName,
                        false,
                        FileOperationData(
                            opName,
                            dstEnv,
                            destination,
                            false,
                            "已复制到目标，但源项目受保护未能删除：${delRes?.message ?: "请检查源位置"}",
                            FileCopyErrorCode.SOURCE_RETAINED,
                            destination = destination,
                        ),
                        "已复制到目标，但源项目未能删除",
                    )
                }
            } else {
                val srcLocal = File(localBridge.resolveManagedContentPath(source, srcEnv))
                if (!srcLocal.deleteRecursively()) {
                    return ToolResult(
                        opName,
                        false,
                        FileOperationData(
                            opName,
                            dstEnv,
                            destination,
                            false,
                            "已复制到沙箱，但未能删除本地源文件",
                            FileCopyErrorCode.SOURCE_RETAINED,
                            destination = destination,
                        ),
                        "已复制到沙箱，但未能删除本地源文件",
                    )
                }
            }
        }

        return ToolResult(
            opName,
            true,
            FileOperationData(opName, dstEnv, destination, true, if (move) "移动成功" else "复制成功", destination = destination),
        )
    }

    private suspend fun copySandboxToLocal(
        repo: RuntimeSandboxStorageRepository,
        srcEngine: EngineId,
        srcPath: String,
        dstLocal: File,
    ) {
        currentCoroutineContext().ensureActive()
        val stat = repo.statPath(srcEngine, srcPath).getOrThrow()
        if (!stat.accepted || !stat.exists) throw IllegalStateException("源项目不存在：$srcPath")
        if (stat.isDirectory) {
            if (!dstLocal.exists() && !dstLocal.mkdirs()) throw IllegalStateException("无法创建目标文件夹：${dstLocal.name}")
            val listing = repo.listDir(srcEngine, stat.path).getOrThrow()
            if (!listing.accepted) throw IllegalStateException("无法列出源目录：${stat.path}")
            for (entry in listing.entries) {
                val childSrc = joinVirtual(stat.path, entry.name)
                copySandboxToLocal(repo, srcEngine, childSrc, File(dstLocal, entry.name))
            }
        } else {
            dstLocal.parentFile?.let { if (!it.exists()) it.mkdirs() }
            repo.withReadStream(srcEngine, stat.path) { input ->
                FileOutputStream(dstLocal).use { out ->
                    val buf = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }.getOrThrow()
        }
    }

    private suspend fun copyLocalToSandbox(
        repo: RuntimeSandboxStorageRepository,
        srcLocal: File,
        dstEngine: EngineId,
        dstPath: String,
    ) {
        currentCoroutineContext().ensureActive()
        if (!srcLocal.exists()) throw IllegalStateException("本地源项目不存在：${srcLocal.name}")
        if (srcLocal.isDirectory) {
            val mk = repo.mkdir(dstEngine, dstPath).getOrThrow()
            if (!mk.accepted) throw IllegalStateException(mk.message ?: "无法在沙箱创建目录：$dstPath")
            srcLocal.listFiles()?.forEach { child ->
                copyLocalToSandbox(repo, child, dstEngine, joinVirtual(dstPath, child.name))
            }
        } else {
            if (srcLocal.length() > SandboxFilesystemContract.MAX_FILE_OPEN_BYTES) {
                throw IllegalStateException("文件超过 64 MiB 沙箱写入限制")
            }
            repo.withWriteStream(dstEngine, dstPath, append = false) { out ->
                FileInputStream(srcLocal).use { input ->
                    val buf = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }.getOrThrow()
        }
    }

    private suspend fun copySandboxToSandbox(
        repo: RuntimeSandboxStorageRepository,
        srcEngine: EngineId,
        srcPath: String,
        dstEngine: EngineId,
        dstPath: String,
    ) {
        currentCoroutineContext().ensureActive()
        val stat = repo.statPath(srcEngine, srcPath).getOrThrow()
        if (!stat.accepted || !stat.exists) throw IllegalStateException("源项目不存在：$srcPath")
        if (stat.isDirectory) {
            val mk = repo.mkdir(dstEngine, dstPath).getOrThrow()
            if (!mk.accepted) throw IllegalStateException(mk.message ?: "无法在目标沙箱创建目录：$dstPath")
            val listing = repo.listDir(srcEngine, stat.path).getOrThrow()
            if (!listing.accepted) throw IllegalStateException("无法读取源目录")
            for (entry in listing.entries) {
                copySandboxToSandbox(repo, srcEngine, joinVirtual(stat.path, entry.name), dstEngine, joinVirtual(dstPath, entry.name))
            }
        } else {
            val bytes = readBoundedBytes(repo, srcEngine, stat.path, SandboxFilesystemContract.MAX_FILE_OPEN_BYTES).getOrThrow()
            repo.withWriteStream(dstEngine, dstPath, append = false) { out ->
                out.write(bytes)
                out.flush()
            }.getOrThrow()
        }
    }

    private suspend fun handleFindFiles(
        repo: RuntimeSandboxStorageRepository,
        tool: AITool,
        env: String?,
        rawPath: String,
    ): ToolResult {
        val engineId = engineForEnvironment(env) ?: return unsupportedEnvResult("find_files", env, rawPath)
        val pattern = tool.param("pattern").orEmpty().trim()
        val regex = if (pattern.isBlank() || pattern == "*") {
            null
        } else {
            val escaped = Regex.escape(pattern).replace("\\*", ".*").replace("\\?", ".")
            Regex(escaped, RegexOption.IGNORE_CASE)
        }
        val matches = mutableListOf<String>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.addLast((SandboxFilesystemContract.normalizeVirtualPath(rawPath) ?: "/") to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < 120 && matches.size < 200) {
            currentCoroutineContext().ensureActive()
            val (dirPath, depth) = queue.removeFirst()
            visited++
            val listing = repo.listDir(engineId, dirPath).getOrNull() ?: continue
            if (!listing.accepted) continue
            for (entry in listing.entries) {
                val childPath = joinVirtual(dirPath, entry.name)
                if (regex == null || regex.containsMatchIn(entry.name)) {
                    matches.add(childPath)
                    if (matches.size >= 200) break
                }
                if (entry.isDirectory && depth < 6) {
                    queue.addLast(childPath to (depth + 1))
                }
            }
        }
        return ToolResult("find_files", true, FindFilesResultData(path = rawPath, pattern = pattern, files = matches, env = env!!))
    }

    private suspend fun readBoundedBytes(
        repo: RuntimeSandboxStorageRepository,
        engineId: EngineId,
        virtualPath: String,
        maxBytes: Long,
    ): Result<ByteArray> = repo.withReadStream(engineId, virtualPath) { input ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(COPY_BUFFER_BYTES)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) throw IllegalStateException("SANDBOX_FILE_TOO_LARGE")
            out.write(buf, 0, n)
        }
        out.toByteArray()
    }

    private fun joinVirtual(base: String, name: String): String =
        if (base == "/") "/$name" else "${base.trimEnd('/')}/$name"

    private fun formatTimestamp(epochMillis: Long): String {
        if (epochMillis <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(epochMillis))
    }

    private fun AITool.param(name: String): String? = parameters.firstOrNull { it.name == name }?.value

    private fun unsupportedEnvResult(op: String, env: String?, path: String) =
        errorOpResult(op, env.orEmpty(), path, "无效的运行时沙箱环境")

    private fun errorOpResult(op: String, env: String, path: String, message: String, code: String? = null) = ToolResult(
        toolName = op,
        success = false,
        result = FileOperationData(op, env, path, false, message, code),
        error = message,
    )

    private fun friendlyError(engineId: EngineId, error: Throwable): String {
        val name = if (engineId == EngineId.CODEX) "Codex" else "Antigravity"
        val raw = error.message.orEmpty()
        return when {
            raw.contains("COMPONENT_UPGRADE_REQUIRED") ->
                "当前安装的 $name 配套组件版本较旧，请更新配套 APK 后即可完整逐级浏览与操作沙箱文件。"
            raw.contains("COMPANION_NOT_INSTALLED") || raw.contains("安装") ->
                "尚未安装 $name 配套组件，安装后即可直接浏览其沙箱目录。"
            raw.contains("SANDBOX_WRITE_REJECTED") ->
                "当前目录受保护或会话正在运行中，请先进入非活动工作目录后再写入。"
            raw.contains("SANDBOX_FILE_TOO_LARGE") ->
                "文件超过沙箱单文件传输上限。"
            raw.contains("SANDBOX_FILE_UNAVAILABLE") ->
                "文件不存在或当前不可读取。"
            raw.isNotBlank() -> raw
            else -> "无法连接 $name 配套服务，请先确认组件已安装并可启动。"
        }
    }

    private fun friendlyErrorCode(engineId: EngineId, code: String?, fallback: String): String {
        val name = if (engineId == EngineId.CODEX) "Codex" else "Antigravity"
        return when (code) {
            "SESSION_IN_USE" -> "当前 $name 会话正在运行中，为防止数据损坏已暂停修改此目录（支持只读查看与复制导出）。"
            "READ_ONLY_CONTAINER" -> "不能直接修改顶层沙箱分类目录，请进入具体子目录后再操作。"
            "ALREADY_EXISTS" -> "目标位置已存在同名文件或文件夹。"
            "NOT_FOUND" -> "文件或目录不存在。"
            "DIR_NOT_EMPTY" -> "目录非空。"
            "HOST_EPOCH_MISMATCH" -> "配套服务会话已更新，请刷新目录重试。"
            else -> fallback
        }
    }
}
