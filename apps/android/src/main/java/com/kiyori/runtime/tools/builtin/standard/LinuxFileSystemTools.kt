package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.BinaryFileContentData
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.core.tools.FileInfoData
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.core.tools.FilePartContentData
import com.ai.assistance.operit.core.tools.FindFilesResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.terminal.provider.filesystem.FileSystemProvider
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.FileUtils
import com.kiyori.runtime.tools.ToolExecutionLimits
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.runtime.tools.builtin.PathValidator
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Linux文件系统工具类，专门处理Linux环境下的文件操作
 * 使用SSH/本地文件系统提供者来操作Linux文件系统
 */
open class LinuxFileSystemTools(context: Context) : StandardFileSystemTools(context) {
    companion object {
        private const val TAG = "LinuxFileSystemTools"
    }

    // 新操作使用当前 SSH/本地后端；操作内部和委托读取必须共享捕获的实例。
    private val fs get() = getLinuxFileSystem()

    /** 列出Linux目录中的文件 */
    override suspend fun listFiles(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        return try {
            val provider = fs
            // 文件管理器的 Linux 是本地工作区；捕获同一个 provider，避免检查与枚举之间切换后端。
            check(tool.parameters.none { it.name == "local_linux_only" && it.value == "true" } ||
                provider is com.ai.assistance.operit.terminal.provider.filesystem.LocalFileSystemProvider) {
                "当前 Linux 指向 SSH，请切回本地 Linux；文件管理器不会混用远端与本地路径"
            }
            if (!provider.exists(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Directory does not exist: $path"
                )
            }

            if (!provider.isDirectory(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path is not a directory: $path"
                )
            }

            val fileInfoList = provider.listDirectory(path)
            if (fileInfoList == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to list directory: $path"
                )
            }

            val entries = fileInfoList.map { fileInfo ->
                DirectoryListingData.FileEntry(
                    name = fileInfo.name,
                    isDirectory = fileInfo.isDirectory,
                    size = fileInfo.size,
                    permissions = fileInfo.permissions,
                    lastModified = fileInfo.lastModified
                )
            }

            AppLogger.d(TAG, "Listed ${entries.size} entries in directory $path")

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = DirectoryListingData(path = path, entries = entries, env = "linux"),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error listing directory", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error listing directory: ${e.message}"
            )
        }
    }

    /** 读取Linux文件的完整内容 */
    override suspend fun readFileFull(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "read_mode" } && !FileMediaReadPolicy.requested(tool)) return executeLocalManagerTool(tool, "linux")
        PathValidator.validateLinuxPath(tool.parameters.find { it.name == "path" }?.value.orEmpty(), tool.name)?.let { return it }
        val provider = fs
        return readFileFullWithProvider(tool, provider)
    }

    private suspend fun readFileFullWithProvider(tool: AITool, provider: FileSystemProvider): ToolResult {
        if (tool.parameters.any { it.name == "read_mode" } && !FileMediaReadPolicy.requested(tool)) return executeLocalManagerTool(tool, "linux", provider)
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val textOnly = tool.parameters.find { it.name == "text_only" }?.value?.toBoolean() ?: false
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        try {
            if (!provider.exists(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "File does not exist: $path"
                )
            }

            if (!provider.isFile(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path is not a file: $path"
                )
            }

            val fileExt = path.substringAfterLast('.', "").lowercase()
            
            FileMediaReadPolicy.resolve(tool, path)?.let { format ->
                // 固定本次提供者；活动 SSH 路径不能当作 Android 或本地 Ubuntu 路径。
                val size = provider.getFileSize(path)
                require(size in 1..FileMediaReadPolicy.MAX_TRANSFER_BYTES.toLong()) { "Media transfer must be between 1 byte and 20 MiB" }
                val bytes = provider.readFileBytes(path) ?: error("Failed to read media bytes")
                require(bytes.size.toLong() == size) { "Media changed while reading; retry with a stable file" }
                return FileMediaReader.fromBytes(tool, path, format, "linux", bytes)
            }
            require(FileMediaReadPolicy.format(path) == null) {
                "Media files require the matching direct_image, direct_audio or direct_video parameter in Linux; binary media cannot be read as text"
            }

            if (fileExt in listOf("doc", "docx", "pdf", "jpg", "jpeg", "png", "gif", "bmp", "webp")) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Special file types (images, PDF, Word) are not supported in Linux environment. Please use local environment."
                )
            }

            // 检查文件是否是文本文件（如果启用了 text_only）
            if (textOnly) {
                val sample = provider.readFileSample(path, 512)
                if (sample == null || !FileUtils.isTextLike(sample)) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Skipped non-text file: $path"
                    )
                }
            }

            val content = provider.readFile(path)
            if (content == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to read file: $path"
                )
            }

            val fileSize = provider.getFileSize(path)
            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FileContentData(
                    path = path,
                    content = content,
                    size = fileSize,
                    env = "linux"
                ),
                error = ""
            )
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error reading file (full)", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error reading file: ${e.message}"
            )
        }
    }

    /** 读取Linux二进制文件内容并返回Base64编码数据 */
    override suspend fun readFileBinary(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        return try {
            val provider = fs
            if (!provider.exists(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "File does not exist: $path"
                )
            }

            if (!provider.isFile(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path is not a file: $path"
                )
            }

            val maxBytes = tool.parameters.find { it.name == "max_bytes" }?.value?.toLongOrNull()
            val declaredSize = provider.getFileSize(path)
            if (maxBytes != null && maxBytes > 0L) {
                if (declaredSize < 0L) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Unable to determine file size before bounded binary read: $path"
                    )
                }
                if (declaredSize > maxBytes) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "FILE_TOO_LARGE: file exceeds maximum allowed size ($maxBytes bytes)"
                    )
                }
            }

            val bytes = provider.readFileBytes(path)
            if (bytes == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to read file bytes: $path"
                )
            }
            if (maxBytes != null && maxBytes > 0L && bytes.size.toLong() > maxBytes) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "FILE_TOO_LARGE: file exceeds maximum allowed size ($maxBytes bytes)"
                )
            }

            val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            val size = bytes.size.toLong()

            ToolResult(
                toolName = tool.name,
                success = true,
                result = BinaryFileContentData(
                    path = path,
                    contentBase64 = base64,
                    size = size,
                    env = "linux"
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error reading binary file", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error reading binary file: ${e.message}"
            )
        }
    }

    /** 检查Linux文件是否存在 */
    override suspend fun fileExists(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        return try {
            val provider = fs
            val exists = provider.exists(path)

            if (!exists) {
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = FileExistsData(path = path, exists = false, env = "linux"),
                    error = ""
                )
            }

            val isDirectory = provider.isDirectory(path)
            val size = provider.getFileSize(path)

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FileExistsData(
                    path = path,
                    exists = true,
                    isDirectory = isDirectory,
                    size = size,
                    env = "linux"
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error checking file existence", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileExistsData(
                    path = path,
                    exists = false,
                    isDirectory = false,
                    size = 0,
                    env = "linux"
                ),
                error = "Error checking file existence: ${e.message}"
            )
        }
    }

    /** 读取Linux文件（基础版本，带大小限制） */
    override suspend fun readFile(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        try {
            val provider = fs
            if (!provider.exists(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "File does not exist: $path"
                )
            }

            if (!provider.isFile(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path is not a file: $path"
                )
            }

            val fileExt = path.substringAfterLast('.', "").lowercase()

            if (FileMediaReadPolicy.requested(tool) || FileMediaReadPolicy.format(path) != null) return readFileFullWithProvider(tool, provider)

            // 特殊文件类型不支持
            if (fileExt in listOf("doc", "docx", "pdf", "jpg", "jpeg", "png", "gif", "bmp", "webp")) {
                // 对于特殊类型，先尝试读取完整文件
                return readFileFullWithProvider(tool, provider)
            }

            // 检查文件大小
            val fileSize = provider.getFileSize(path)
            val maxFileSizeBytes = ToolExecutionLimits.MAX_FILE_READ_BYTES

            if (fileSize > maxFileSizeBytes) {
                // 文件过大，读取限制大小
                val content = provider.readFileWithLimit(path, maxFileSizeBytes)
                if (content == null) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Failed to read file: $path"
                    )
                }

                val truncatedMsg = "\n\n[File truncated. Size: $fileSize bytes, showing first $maxFileSizeBytes bytes]"
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = FileContentData(
                        path = path,
                        content = content + truncatedMsg,
                        size = fileSize,
                        env = "linux"
                    ),
                    error = ""
                )
            } else {
                // 文件大小合适，读取完整内容
                return readFileFullWithProvider(tool, provider)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error reading file", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error reading file: ${e.message}"
            )
        }
    }

    /** 按行号范围读取Linux文件内容（行号从1开始，包括开始行和结束行） */
    override suspend fun readFilePart(tool: AITool): ToolResult {
        PathValidator.validateLinuxPath(tool.parameters.find { it.name == "path" }?.value.orEmpty(), tool.name)?.let { return it }
        return try {
            val provider = fs
            readFilePartWithProvider(tool, provider)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            filePartReadFailure(tool, e)
        }
    }

    internal suspend fun readFilePartWithProvider(tool: AITool, provider: FileSystemProvider): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val startLineParam = tool.parameters.find { it.name == "start_line" }?.value?.toIntOrNull() ?: 1
        val endLineParam = tool.parameters.find { it.name == "end_line" }?.value?.toIntOrNull()
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        return try {
            if (!provider.exists(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "File does not exist or is not a regular file: $path"
                )
            }

            if (!provider.isFile(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path is not a file: $path"
                )
            }

            // 获取总行数
            val totalLines = provider.getLineCount(path)

            // 计算实际的行号范围（行号从1开始）
            val startLine = maxOf(1, startLineParam).coerceIn(1, maxOf(1, totalLines))
            val endLine =
                (endLineParam
                        ?: (startLine + ToolExecutionLimits.DEFAULT_FILE_READ_PART_LINES - 1))
                    .coerceIn(startLine, maxOf(1, totalLines))

            val partContent = if (totalLines > 0) {
                provider.readFileLines(path, startLine, endLine) ?: ""
            } else {
                ""
            }

            val maxFileSizeBytes = ToolExecutionLimits.MAX_FILE_READ_BYTES
            val expectedLineCount = if (totalLines > 0) (endLine - startLine + 1) else 0
            // SSHFileSystemProvider.readFileLines 会在末行后附加 '\n'，而 LocalFileSystemProvider 以 '\n' 拼接无末尾换行；
            // 结合期望行数判断是否去掉单一末尾换行，避免 SSH 出现幽灵空行或误删 Local 末行空内容。
            val parsedLines = when {
                expectedLineCount == 0 -> emptyList()
                expectedLineCount == 1 && partContent.isEmpty() -> listOf("")
                else -> {
                    val rawLines = partContent.lines()
                    val hasTrailingNewline = partContent.endsWith("\n") || partContent.endsWith("\r")
                    if (hasTrailingNewline && rawLines.size > expectedLineCount) {
                        splitLinesForNumbering(partContent, stripTrailingNewline = true)
                    } else {
                        rawLines
                    }
                }
            }
            val (boundedLines, isTruncated) = truncateLinesToCharLimit(parsedLines, maxFileSizeBytes)

            var contentWithLineNumbers = addLineNumbers(boundedLines, startLine - 1, totalLines)
            if (isTruncated) {
                contentWithLineNumbers += "\n\n... (file content truncated) ..."
            }

            ToolResult(
                toolName = tool.name,
                success = true,
                result = FilePartContentData(
                    path = path,
                    content = contentWithLineNumbers,
                    partIndex = 0, // 保留兼容性，但不再使用
                    totalParts = 1, // 保留兼容性，但不再使用
                    startLine = startLine - 1, // 转为0-based
                    endLine = endLine,
                    totalLines = totalLines,
                    env = "linux"
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            filePartReadFailure(tool, e)
        }
    }

    private fun filePartReadFailure(tool: AITool, error: Exception): ToolResult {
        AppLogger.e(TAG, "Error reading file part", error)
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = "Error reading file part: ${error.message}"
        )
    }

    /** 写入Linux文件 */
    override suspend fun writeFile(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val content = tool.parameters.find { it.name == "content" }?.value ?: ""
        val append = tool.parameters.find { it.name == "append" }?.value?.toBoolean() ?: false
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "write",
                    env = "linux",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val provider = fs
            val result = provider.writeFile(path, content, append)

            if (!result.success) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FileOperationData(
                        operation = if (append) "append" else "write",
                        env = "linux",
                        path = path,
                        successful = false,
                        details = result.message
                    ),
                    error = result.message
                )
            }

            val operation = if (append) "append" else "write"
            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FileOperationData(
                    operation = operation,
                    env = "linux",
                    path = path,
                    successful = true,
                    details = result.message
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error writing to file", e)
            val errorMessage = "Error writing to file: ${e.message}"

            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = if (append) "append" else "write",
                    env = "linux",
                    path = path,
                    successful = false,
                    details = errorMessage
                ),
                error = errorMessage
            )
        }
    }

    /** 写入二进制文件到Linux */
    override suspend fun writeFileBinary(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val base64Content = tool.parameters.find { it.name == "base64Content" }?.value ?: ""
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "write_binary",
                    env = "linux",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val provider = fs
            // 解码base64内容
            val bytes = android.util.Base64.decode(base64Content, android.util.Base64.DEFAULT)
            val result = provider.writeFileBytes(path, bytes)

            if (!result.success) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FileOperationData(
                        operation = "write_binary",
                        env = "linux",
                        path = path,
                        successful = false,
                        details = result.message
                    ),
                    error = result.message
                )
            }

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FileOperationData(
                    operation = "write_binary",
                    env = "linux",
                    path = path,
                    successful = true,
                    details = result.message
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error writing binary file", e)
            val errorMessage = "Error writing binary file: ${e.message}"

            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "write_binary",
                    env = "linux",
                    path = path,
                    successful = false,
                    details = errorMessage
                ),
                error = errorMessage
            )
        }
    }

    /** 删除Linux文件或目录 */
    override suspend fun deleteFile(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "delete_mode" }) return executeLocalManagerTool(tool, "linux")
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val recursive = tool.parameters.find { it.name == "recursive" }?.value?.toBoolean() ?: false
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "delete",
                    env = "linux",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val provider = fs
            if (!provider.exists(path)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FileOperationData(
                        operation = "delete",
                        env = "linux",
                        path = path,
                        successful = false,
                        details = "Path does not exist: $path"
                    ),
                    error = "Path does not exist: $path"
                )
            }

            val result = provider.delete(path, recursive)

            if (!result.success) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FileOperationData(
                        operation = "delete",
                        env = "linux",
                        path = path,
                        successful = false,
                        details = result.message
                    ),
                    error = result.message
                )
            }

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FileOperationData(
                    operation = "delete",
                    env = "linux",
                    path = path,
                    successful = true,
                    details = result.message
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error deleting file", e)
            val errorMessage = "Error deleting file: ${e.message}"

            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "delete",
                    env = "linux",
                    path = path,
                    successful = false,
                    details = errorMessage
                ),
                error = errorMessage
            )
        }
    }

    /** 移动/重命名Linux文件 */
    override suspend fun moveFile(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "move_mode" }) return executeLocalManagerTool(tool, "linux")
        val sourcePath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val destPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        PathValidator.validateLinuxPath(sourcePath, tool.name, "source")?.let { return it }
        PathValidator.validateLinuxPath(destPath, tool.name, "destination")?.let { return it }

        if (sourcePath.isBlank() || destPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "move",
                    env = "linux",
                    path = sourcePath,
                    successful = false,
                    details = "Both sourcePath and destPath parameters are required"
                ),
                error = "Both sourcePath and destPath parameters are required"
            )
        }

        return try {
            val provider = fs
            if (!provider.exists(sourcePath)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FileOperationData(
                        operation = "move",
                        env = "linux",
                        path = sourcePath,
                        successful = false,
                        details = "Source path does not exist: $sourcePath"
                    ),
                    error = "Source path does not exist: $sourcePath"
                )
            }

            val result = provider.move(sourcePath, destPath)

            if (!result.success) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FileOperationData(
                        operation = "move",
                        env = "linux",
                        path = sourcePath,
                        successful = false,
                        details = result.message
                    ),
                    error = result.message
                )
            }

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FileOperationData(
                    operation = "move",
                    env = "linux",
                    path = sourcePath,
                    successful = true,
                    details = result.message
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error moving file", e)
            val errorMessage = "Error moving file: ${e.message}"

            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "move",
                    env = "linux",
                    path = sourcePath,
                    successful = false,
                    details = errorMessage
                ),
                error = errorMessage
            )
        }
    }

    /** 复制Linux文件或目录 */
    override suspend fun copyFile(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "copy_mode" }) return executeLocalManagerTool(tool, "linux")
        val sourcePath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val destPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        val recursive = tool.parameters.find { it.name == "recursive" }?.value?.toBoolean() ?: true
        PathValidator.validateLinuxPath(sourcePath, tool.name, "source")?.let { return it }
        PathValidator.validateLinuxPath(destPath, tool.name, "destination")?.let { return it }

        if (sourcePath.isBlank() || destPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "copy",
                    env = "linux",
                    path = sourcePath,
                    successful = false,
                    details = "Both sourcePath and destPath parameters are required"
                ),
                error = "Both sourcePath and destPath parameters are required"
            )
        }

        return try {
            val provider = fs
            val result = provider.copy(sourcePath, destPath, recursive)

            if (!result.success) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FileOperationData(
                        operation = "copy",
                        env = "linux",
                        path = sourcePath,
                        successful = false,
                        details = result.message
                    ),
                    error = result.message
                )
            }

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FileOperationData(
                    operation = "copy",
                    env = "linux",
                    path = sourcePath,
                    successful = true,
                    details = result.message
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error copying file", e)
            val errorMessage = "Error copying file: ${e.message}"

            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "copy",
                    env = "linux",
                    path = sourcePath,
                    successful = false,
                    details = errorMessage
                ),
                error = errorMessage
            )
        }
    }

    /** 创建Linux目录 */
    override suspend fun makeDirectory(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "create_mode" }) return executeLocalManagerTool(tool, "linux")
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val createParents = tool.parameters.find { it.name == "create_parents" }?.value?.toBoolean() ?: false
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "mkdir",
                    env = "linux",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val provider = fs
            val result = provider.createDirectory(path, createParents)

            if (!result.success) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FileOperationData(
                        operation = "mkdir",
                        env = "linux",
                        path = path,
                        successful = false,
                        details = result.message
                    ),
                    error = result.message
                )
            }

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FileOperationData(
                    operation = "mkdir",
                    env = "linux",
                    path = path,
                    successful = true,
                    details = result.message
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error creating directory", e)
            val errorMessage = "Error creating directory: ${e.message}"

            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "mkdir",
                    env = "linux",
                    path = path,
                    successful = false,
                    details = errorMessage
                ),
                error = errorMessage
            )
        }
    }

    /** 在Linux文件系统中查找文件 */
    override suspend fun findFiles(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "search_mode" }) return executeFileManagerSearch(tool, "linux")
        val basePath = tool.parameters.find { it.name == "path" }?.value ?: ""
        val pattern = tool.parameters.find { it.name == "pattern" }?.value ?: ""
        // 与 Android/SAF 一致，0 表示只枚举当前目录；不能把用户条件硬编码成递归和区分大小写。
        val maxDepth = tool.parameters.find { it.name == "max_depth" }?.value?.toIntOrNull() ?: -1
        val caseInsensitive = tool.parameters.find { it.name == "case_insensitive" }?.value?.toBoolean() ?: false
        PathValidator.validateLinuxPath(basePath, tool.name, "path")?.let { return it }

        if (basePath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FindFilesResultData(path = basePath, pattern = pattern, files = emptyList(), env = "linux"),
                error = "basePath parameter is required"
            )
        }

        if (pattern.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FindFilesResultData(path = basePath, pattern = pattern, files = emptyList(), env = "linux"),
                error = "pattern parameter is required"
            )
        }

        return try {
            val provider = fs
            ToolProgressBus.update(tool.name, -1f, "Searching...")
            if (!provider.exists(basePath)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FindFilesResultData(path = basePath, pattern = pattern, files = emptyList(), env = "linux"),
                    error = "Base path does not exist: $basePath"
                )
            }

            if (!provider.isDirectory(basePath)) {
                val fileName = basePath.substringAfterLast('/')
                val regex = globToRegex(pattern, caseInsensitive = caseInsensitive)
                val files = if (regex.matches(fileName)) listOf(basePath) else emptyList()

                ToolProgressBus.update(tool.name, 1f, "Search completed, found ${files.size}")

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = FindFilesResultData(path = basePath, pattern = pattern, files = files, env = "linux"),
                    error = ""
                )
            }

            val files = provider.findFiles(
                basePath = basePath,
                pattern = pattern,
                maxDepth = maxDepth,
                caseInsensitive = caseInsensitive
            )

            ToolProgressBus.update(tool.name, 1f, "Search completed, found ${files.size}")

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FindFilesResultData(path = basePath, pattern = pattern, files = files, env = "linux"),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error finding files", e)
            ToolProgressBus.update(tool.name, 1f, "Search failed")
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FindFilesResultData(path = basePath, pattern = pattern, files = emptyList(), env = "linux"),
                error = "Error finding files: ${e.message}"
            )
        }
    }

    /** 获取Linux文件信息 */
    override suspend fun fileInfo(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "info_mode" }) return executeLocalManagerTool(tool, "linux")
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileInfoData(
                    path = "",
                    exists = false,
                    fileType = "",
                    size = 0,
                    permissions = "",
                    owner = "",
                    group = "",
                    lastModified = "",
                    rawStatOutput = "",
                    env = "linux"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val provider = fs
            val fileInfo = provider.getFileInfo(path)
            if (fileInfo == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = FileInfoData(
                        path = path,
                        exists = false,
                        fileType = "",
                        size = 0,
                        permissions = "",
                        owner = "",
                        group = "",
                        lastModified = "",
                        rawStatOutput = "",
                        env = "linux"
                    ),
                    error = "File does not exist: $path"
                )
            }

            val fileType = if (fileInfo.isDirectory) "directory" else "file"
            val rawInfo = buildString {
                appendLine("File: $path")
                appendLine("Size: ${fileInfo.size} bytes")
                appendLine("Type: $fileType")
                appendLine("Permissions: ${fileInfo.permissions}")
                appendLine("Last Modified: ${fileInfo.lastModified}")
            }

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = FileInfoData(
                    path = path,
                    exists = true,
                    fileType = fileType,
                    size = fileInfo.size,
                    permissions = fileInfo.permissions,
                    owner = "",
                    group = "",
                    lastModified = fileInfo.lastModified,
                    rawStatOutput = rawInfo,
                    env = "linux"
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error getting file info", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileInfoData(
                    path = path,
                    exists = false,
                    fileType = "",
                    size = 0,
                    permissions = "",
                    owner = "",
                    group = "",
                    lastModified = "",
                    rawStatOutput = "",
                    env = "linux"
                ),
                error = "Error getting file info: ${e.message}"
            )
        }
    }

    /** 打开Linux文件（暂不支持） */
    override suspend fun openFile(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = "Opening files is not supported in Linux environment. Use readFile instead."
        )
    }

    override suspend fun grepCode(tool: AITool): ToolResult = codeSearchTools.grepCode(tool, "linux")

    override suspend fun grepContext(tool: AITool): ToolResult = codeSearchTools.grepContext(tool, "linux")

    /** 分享Linux文件（暂不支持） */
    override suspend fun shareFile(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateLinuxPath(path, tool.name)?.let { return it }

        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = "File sharing is not supported in Linux environment"
        )
    }
}
