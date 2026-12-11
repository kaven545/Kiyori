package com.kiyori.runtime.tools.builtin.standard

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.tools.BinaryFileContentData
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileApplyResultData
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
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.terminal.TerminalManager
import com.ai.assistance.operit.terminal.provider.filesystem.FileSystemProvider
import com.ai.assistance.operit.terminal.provider.filesystem.LocalFileSystemProvider
import com.ai.assistance.operit.terminal.provider.filesystem.PRootMountMapping
import com.ai.assistance.operit.terminal.utils.SSHFileConnectionManager
import com.kiyori.platform.network.KiyoriNetworkErrorCode
import com.kiyori.platform.network.KiyoriNetworkException
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriScriptNetworkCallIdentity
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.FFmpegUtil
import com.kiyori.platform.util.FileUtils
import com.kiyori.platform.util.HttpMultiPartDownloader
import com.kiyori.platform.util.PathMapper
import com.kiyori.runtime.api.chat.enhance.FileBindingService
import com.kiyori.runtime.tools.ToolExecutionLimits
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.runtime.tools.builtin.PathValidator
import com.kiyori.runtime.tools.builtin.standard.search.CodeContextSearch
import com.kiyori.runtime.tools.builtin.standard.search.CodeSearchTarget
import com.kiyori.runtime.tools.builtin.standard.search.CodeSearchTools
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Collection of file system operation tools for the AI assistant These tools use Java File APIs for
 * file operations
 */
open class StandardFileSystemTools(protected val context: Context) {
    companion object {
        protected const val TAG = "FileSystemTools"
        // 特殊文件类型扩展名列表（需要特殊处理提取文本的文件类型）
        protected val SPECIAL_FILE_EXTENSIONS = listOf(
            "doc", "docx",      // Word documents
            "pdf",              // PDF documents
            "jpg", "jpeg",      // Image files
            "png", "gif", "bmp",
            "mp3", "wav", "m4a", "aac", "flac", "ogg", "opus",
            "mp4", "mkv", "mov", "webm", "avi", "m4v"
        )
    }

    // ApiPreferences 实例，用于动态获取配置
    protected val apiPreferences: ApiPreferences by lazy {
        ApiPreferences.getInstance(context)
    }

    // SSH文件管理器（单例，懒加载）
    private val sshFileManager by lazy {
        SSHFileConnectionManager.getInstance(context)
    }

    // TerminalManager（单例，懒加载）
    private val terminalManager by lazy {
        TerminalManager.getInstance(context)
    }

    private var lastLinuxFileSystemProviderLabel: String? = null

    // Linux文件系统提供者，优先使用SSH连接，否则从TerminalManager获取
    protected open fun getLinuxFileSystem(): FileSystemProvider {
        // 先尝试获取SSH连接的文件系统
        val sshProvider = sshFileManager.getFileSystemProvider()
        
        // 如果SSH已登录，使用SSH文件系统
        if (sshProvider != null) {
            if (lastLinuxFileSystemProviderLabel != "ssh") {
                AppLogger.d(TAG, "Using SSH file system provider")
                lastLinuxFileSystemProviderLabel = "ssh"
            }
            return sshProvider
        }
        
        // 否则使用本地Terminal的文件系统
        if (lastLinuxFileSystemProviderLabel != "local") {
            AppLogger.d(TAG, "Using local terminal file system provider")
            lastLinuxFileSystemProviderLabel = "local"
        }
        return terminalManager.getFileSystemProvider()
    }

    private val managedLocalBridge by lazy {
        ManagedLocalFileBridge(context) {
            check(getLinuxFileSystem() is LocalFileSystemProvider) { "当前 Linux 指向 SSH；本地文件操作不会映射远端路径，请切回本地 Linux" }
        }
    }

    protected suspend fun executeLocalManagerTool(tool: AITool, backend: String = "android"): ToolResult =
        executeLocalManagerTool(tool, backend, null)

    protected suspend fun executeLocalManagerTool(
        tool: AITool,
        backend: String,
        provider: FileSystemProvider?
    ): ToolResult {
        // 同一次映射可能包含来源、目标与多个 sources；只在首次需要 Linux 时获取一次。
        val pinnedProvider by lazy { provider ?: getLinuxFileSystem() }
        return ManagedLocalFileBridge(context) {
            check(pinnedProvider is LocalFileSystemProvider) { "当前 Linux 指向 SSH；本地文件操作不会映射远端路径，请切回本地 Linux" }
        }.execute(tool, backend)
    }

    fun resolveManagedContentPath(path: String, environment: String): String = managedLocalBridge.resolve(path, environment)

    // Linux文件系统工具实例
    protected val linuxTools: LinuxFileSystemTools by lazy {
        LinuxFileSystemTools(context)
    }

    private val safTools: SafFileSystemTools by lazy {
        SafFileSystemTools(context, apiPreferences)
    }

    protected fun isSafEnvironment(environment: String?): Boolean {
        return environment?.startsWith("repo:", ignoreCase = true) == true
    }

    /** 检查是否是Linux环境 */
    protected fun isLinuxEnvironment(environment: String?): Boolean {
        return environment?.lowercase() == "linux"
    }

    internal val codeSearchTools by lazy {
        CodeSearchTools(::resolveLinuxCodeSearchTarget, CodeContextSearch(context, ::readFilePart))
    }

    internal fun resolveLinuxCodeSearchTarget(path: String): CodeSearchTools.LinuxSearchSession {
        val provider = getLinuxFileSystem()
        // 文件提供者可能来自独立 SSH 登录；不能将远端路径误映射到本机同名文件。
        check(provider is LocalFileSystemProvider) {
            "Native code search is unavailable for the active SSH file system. " +
                "Use read_file/read_file_part with environment=linux, or run grep in the matching SSH terminal."
        }
        val ubuntuRoot = File(context.filesDir, "usr/var/lib/proot-distro/installed-rootfs/ubuntu")
        check(ubuntuRoot.isDirectory) {
            "Local Ubuntu file system is not installed. Set up the terminal environment before Linux search."
        }
        val target = CodeSearchTarget.linux(path) { guestPath ->
            PRootMountMapping.mapLinuxPathToHostPath(
                linuxPath = guestPath,
                ubuntuRoot = ubuntuRoot,
                homeDir = context.filesDir.absolutePath,
                appDataDir = context.applicationInfo.dataDir,
                packageName = context.packageName,
                chrootEnabled = context.getSharedPreferences("terminal_settings", Context.MODE_PRIVATE)
                    .getBoolean("chroot_enabled", false)
            )
        }
        return CodeSearchTools.LinuxSearchSession(target) { request ->
            linuxTools.readFilePartWithProvider(request, provider)
        }
    }

    /**
     * 将文本按逻辑行拆分；当文本来自原始文件或以行终止符结尾的命令输出时，
     * 去除单一末尾换行符，避免在末尾多出一个幽灵空行。
     */
    protected fun splitLinesForNumbering(content: String, stripTrailingNewline: Boolean = true): List<String> {
        if (content.isEmpty()) return emptyList()
        val normalized = if (stripTrailingNewline) {
            when {
                content.endsWith("\r\n") -> content.dropLast(2)
                content.endsWith('\n') -> content.dropLast(1)
                content.endsWith('\r') -> content.dropLast(1)
                else -> content
            }
        } else {
            content
        }
        return normalized.lines()
    }

    /** 按字符上限截断行列表，保留行边界语义（不丢失单行空行）。 */
    protected fun truncateLinesToCharLimit(lines: List<String>, maxChars: Int): Pair<List<String>, Boolean> {
        if (lines.isEmpty()) return emptyList<String>() to false
        val result = ArrayList<String>(lines.size)
        var used = 0
        for ((index, line) in lines.withIndex()) {
            val separator = if (index > 0) 1 else 0
            if (used + separator + line.length > maxChars) {
                val remaining = (maxChars - used - separator).coerceAtLeast(0)
                if (remaining > 0 || result.isEmpty()) {
                    result.add(line.substring(0, minOf(remaining, line.length)))
                }
                return result to true
            }
            result.add(line)
            used += separator + line.length
        }
        return result to false
    }

    /** Adds line numbers to a list of lines, starting from a 0-based line index. */
    protected fun addLineNumbers(lines: List<String>, startLineZeroBased: Int, totalLines: Int): String {
        if (lines.isEmpty()) return ""
        val maxLineNumber = maxOf(totalLines, startLineZeroBased + lines.size)
        val maxDigits = maxLineNumber.toString().length
        return lines.mapIndexed { index, line ->
            "${(startLineZeroBased + index + 1).toString().padStart(maxDigits, ' ')}| $line"
        }.joinToString("\n")
    }

    /** Adds line numbers to a string of content. */
    protected fun addLineNumbers(content: String): String {
        val lines = splitLinesForNumbering(content, stripTrailingNewline = true)
        return addLineNumbers(lines, startLineZeroBased = 0, totalLines = lines.size)
    }

    /** Adds line numbers to a string of content, starting from a 0-based line index. */
    protected fun addLineNumbers(
        content: String,
        startLine: Int,
        totalLines: Int,
        stripTrailingNewline: Boolean = true
    ): String {
        val lines = splitLinesForNumbering(content, stripTrailingNewline = stripTrailingNewline)
        return addLineNumbers(lines, startLineZeroBased = startLine, totalLines = totalLines)
    }

    /** 判断是否为需要特殊处理的文件类型 */
    protected fun isSpecialFileType(fileExtension: String): Boolean {
        return fileExtension.lowercase() in SPECIAL_FILE_EXTENSIONS
    }

    /** 统计文件总行数 */
    protected fun countFileLines(file: File): Int {
        var totalLines = 0
        file.bufferedReader().use { reader ->
            while (reader.readLine() != null) {
                totalLines++
            }
        }
        return totalLines
    }

    /** 从文件中读取指定范围的行（startLine 为 0-based 包含，endLine 为 0-based 不包含） */
    private fun readLinesFromFile(file: File, startLine: Int, endLine: Int): List<String> {
        val selected = mutableListOf<String>()
        var currentLine = 0
        file.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (currentLine >= endLine) break
                if (currentLine >= startLine) {
                    selected.add(line)
                }
                currentLine++
            }
        }
        return selected
    }

    /** List files in a directory */
    open suspend fun listFiles(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.listFiles(tool)
        }
        if (isSafEnvironment(environment)) {
            return safTools.listFiles(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        // 标准工具本身保证磁盘读取离开 Main，所有文件选择/AI 调用者都共享这一线程边界。
        return withContext(Dispatchers.IO) { listAndroidDirectory(tool, path) }
    }

    private suspend fun listAndroidDirectory(tool: AITool, path: String): ToolResult {
        return try {
            val directory = File(path)

            if (!directory.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Directory does not exist: $path"
                )
            }

            if (!directory.isDirectory) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path is not a directory: $path"
                )
            }

            val entries = mutableListOf<DirectoryListingData.FileEntry>()
            val files = directory.listFiles() ?: throw IOException("无法读取目录：$path。请检查存储权限；Android/data 需可用的 Shizuku 或系统允许的访问身份。")

            val dateFormat = SimpleDateFormat("MMM dd HH:mm", Locale.US)

            for (file in files) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (file.name != "." && file.name != "..") {
                    val modified = file.lastModified()
                    entries.add(
                        DirectoryListingData.FileEntry(
                            name = file.name,
                            isDirectory = file.isDirectory,
                            size = file.length(),
                            permissions = getFilePermissions(file),
                            lastModified =
                            dateFormat.format(
                                Date(modified)
                            ),
                            lastModifiedEpochMillis = modified,
                        )
                    )
                }
            }

            AppLogger.d(TAG, "Listed ${entries.size} entries in directory $path")

            return ToolResult(
                toolName = tool.name,
                success = true,
                result = DirectoryListingData(path, entries),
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

    /** Get file permissions as a string like "rwxr-xr-x" */
    protected fun getFilePermissions(file: File): String {
        // Java has limited capabilities for getting Unix-style file permissions
        // This is a simplified version that checks basic permissions
        val canRead = if (file.canRead()) 'r' else '-'
        val canWrite = if (file.canWrite()) 'w' else '-'
        val canExecute = if (file.canExecute()) 'x' else '-'

        // For simplicity, we'll use the same permissions for user, group, and others
        return "$canRead$canWrite$canExecute$canRead-$canExecute$canRead-$canExecute"
    }

    /**
     * Handles reading special file types that require conversion or OCR. Returns a ToolResult
     * if the file type is special, otherwise null.
     */
    protected open suspend fun handleSpecialFileRead(
        tool: AITool,
        path: String,
        fileExt: String
    ): ToolResult? {
        return when (fileExt) {
            "doc", "docx" -> {
                AppLogger.d(
                    TAG,
                    "Detected Word document, attempting to extract text"
                )
                val tempFilePath =
                    "${path}_converted_${System.currentTimeMillis()}.txt"
                try {
                    val sourceFile = File(path)
                    val tempFile = File(tempFilePath)
                    val success = com.kiyori.platform.util.DocumentConversionUtil.extractTextFromWord(sourceFile, tempFile, fileExt)

                    if (success && tempFile.exists()) {
                        AppLogger.d(
                            TAG,
                            "Successfully extracted text from Word document"
                        )
                        val content = tempFile.readText()
                        tempFile.delete() // Clean up
                        ToolResult(
                            toolName = tool.name,
                            success = true,
                            result =
                            FileContentData(
                                path = path,
                                content = content,
                                size = content.length.toLong(),
                            ),
                            error = ""
                        )
                    } else {
                        AppLogger.w(
                            TAG,
                            "Word text extraction failed, returning error"
                        )
                        ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Failed to extract text from Word document"
                        )
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    AppLogger.e(TAG, "Error during Word document text extraction", e)
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Error extracting text from Word document: ${e.message}"
                    )
                }
            }

            "pdf" -> {
                AppLogger.d(
                    TAG,
                    "Detected PDF document, attempting to extract text"
                )
                val tempFilePath =
                    "${path}_converted_${System.currentTimeMillis()}.txt"
                try {
                    val sourceFile = File(path)
                    val tempFile = File(tempFilePath)
                    val success = com.kiyori.platform.util.DocumentConversionUtil.extractTextFromPdf(context, sourceFile, tempFile)

                    if (success && tempFile.exists()) {
                        AppLogger.d(
                            TAG,
                            "Successfully extracted text from PDF document"
                        )
                        val content = tempFile.readText()
                        tempFile.delete() // Clean up
                        ToolResult(
                            toolName = tool.name,
                            success = true,
                            result =
                            FileContentData(
                                path = path,
                                content = content,
                                size = content.length.toLong(),
                            ),
                            error = ""
                        )
                    } else {
                        AppLogger.w(
                            TAG,
                            "PDF text extraction failed, returning error"
                        )
                        ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Failed to extract text from PDF document"
                        )
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    AppLogger.e(TAG, "Error during PDF document text extraction", e)
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Error extracting text from PDF document: ${e.message}"
                    )
                }
            }

            "jpg", "jpeg", "png", "gif", "bmp", "webp" -> {
                // 直接媒体读取已在统一入口处理；这里保留显式后端识别与 OCR。
                val intent = tool.parameters.find { it.name == "intent" }?.value

                AppLogger.d(
                    TAG,
                    "Detected image file, intent=${intent ?: "无"}"
                )

                // 情况2：提供了 intent，使用后端识图模型
                if (!intent.isNullOrBlank()) {
                    try {
                        val enhancedService =
                            com.ai.assistance.operit.api.chat.EnhancedAIService.getInstance(context)
                        val analysisResult = enhancedService.analyzeImageWithIntent(path, intent)

                        return ToolResult(
                            toolName = tool.name,
                            success = true,
                            result = FileContentData(
                                path = path,
                                content = analysisResult,
                                size = analysisResult.length.toLong()
                            ),
                            error = ""
                        )
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        // 显式识别失败必须成为失败结果，不能用 OCR/元数据伪装已完成识别。
                        return ToolResult(tool.name, false, StringResultData(""),
                            "Requested media recognition failed: ${e.message}")
                    }
                }

                // 情况3：默认OCR处理
                try {
                    withContext(Dispatchers.IO) {
                        val bitmap = android.graphics.BitmapFactory.decodeFile(path)
                        if (bitmap != null) {
                            try {
                                val ocrText = com.ai.assistance.operit.util.OCRUtils.recognizeText(context, bitmap)
                                if (ocrText.isNotBlank()) {
                                    AppLogger.d(
                                        TAG,
                                        "Successfully extracted text from image using OCR"
                                    )
                                    ToolResult(
                                        toolName = tool.name,
                                        success = true,
                                        result =
                                        FileContentData(
                                            path = path,
                                            content = ocrText,
                                            size =
                                            ocrText.length
                                                .toLong()
                                        ),
                                        error = ""
                                    )
                                } else {
                                    AppLogger.w(
                                        TAG,
                                        "OCR extraction returned empty text, returning no text detected message"
                                    )
                                    ToolResult(
                                        toolName = tool.name,
                                        success = true,
                                        result =
                                        FileContentData(
                                            path = path,
                                            content =
                                            "No text detected in image.",
                                            size =
                                            "No text detected in image."
                                                .length
                                                .toLong()
                                        ),
                                        error = ""
                                    )
                                }
                            } finally {
                                // OCR 的完成、空结果和取消都必须释放本次解码的图片。
                                if (!bitmap.isRecycled) bitmap.recycle()
                            }
                        } else {
                            AppLogger.w(
                                TAG,
                                "Failed to decode image file, returning error message"
                            )
                            ToolResult(
                                toolName = tool.name,
                                success = true,
                                result =
                                FileContentData(
                                    path = path,
                                    content =
                                    "Failed to decode image file.",
                                    size =
                                    "Failed to decode image file."
                                        .length
                                        .toLong()
                                ),
                                error = ""
                            )
                        }
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    AppLogger.e(TAG, "Error during OCR text extraction", e)
                    ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                        FileContentData(
                            path = path,
                            content =
                            "Error extracting text from image: ${e.message}",
                            size =
                            "Error extracting text from image: ${e.message}"
                                .length.toLong()
                        ),
                        error = ""
                    )
                }
            }

            "mp3", "wav", "m4a", "aac", "flac", "ogg", "opus" -> {
                val intent = tool.parameters.find { it.name == "intent" }?.value

                AppLogger.d(TAG, "Detected audio file, intent=${intent ?: "无"}")

                if (!intent.isNullOrBlank()) {
                    try {
                        val enhancedService = com.ai.assistance.operit.api.chat.EnhancedAIService.getInstance(context)
                        val analysisResult = enhancedService.analyzeAudioWithIntent(path, intent)

                        return ToolResult(
                            toolName = tool.name,
                            success = true,
                            result = FileContentData(
                                path = path,
                                content = analysisResult,
                                size = analysisResult.length.toLong()
                            ),
                            error = ""
                        )
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        // 显式识别失败必须成为失败结果，不能用 OCR/元数据伪装已完成识别。
                        return ToolResult(tool.name, false, StringResultData(""),
                            "Requested media recognition failed: ${e.message}")
                    }
                }

                val file = File(path)
                val probeResponse = FFmpegUtil.probeMedia(path)
                require(probeResponse.succeeded) {
                    "FFprobe failed: state=${probeResponse.result.terminalState}, " +
                        "returnCode=${probeResponse.result.returnCode}, output=${probeResponse.output}"
                }
                val mediaInfo =
                    requireNotNull(probeResponse.result.mediaInformation) {
                        "FFprobe did not return audio metadata"
                    }
                val infoText = buildString {
                    appendLine("Audio file info:")
                    appendLine("- path: $path")
                    appendLine("- size_bytes: ${file.length()}")
                    appendLine("- extension: $fileExt")
                    appendLine("- format: ${mediaInfo.format}")
                    appendLine("- duration: ${mediaInfo.duration}")
                    appendLine("- bitrate: ${mediaInfo.bitrate}")
                    val streams = mediaInfo.streams
                    if (streams.isNotEmpty()) {
                        val audioStreams = streams.filter { it.type.equals("audio", ignoreCase = true) }
                        appendLine("- audio_streams: ${audioStreams.size}")
                    }
                }.trim()

                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = FileContentData(
                        path = path,
                        content = infoText,
                        size = infoText.length.toLong()
                    ),
                    error = ""
                )
            }

            "mp4", "mkv", "mov", "webm", "avi", "m4v" -> {
                val intent = tool.parameters.find { it.name == "intent" }?.value

                AppLogger.d(TAG, "Detected video file, intent=${intent ?: "无"}")

                if (!intent.isNullOrBlank()) {
                    try {
                        val enhancedService = com.ai.assistance.operit.api.chat.EnhancedAIService.getInstance(context)
                        val analysisResult = enhancedService.analyzeVideoWithIntent(path, intent)

                        return ToolResult(
                            toolName = tool.name,
                            success = true,
                            result = FileContentData(
                                path = path,
                                content = analysisResult,
                                size = analysisResult.length.toLong()
                            ),
                            error = ""
                        )
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        // 显式识别失败必须成为失败结果，不能用 OCR/元数据伪装已完成识别。
                        return ToolResult(tool.name, false, StringResultData(""),
                            "Requested media recognition failed: ${e.message}")
                    }
                }

                val file = File(path)
                val probeResponse = FFmpegUtil.probeMedia(path)
                require(probeResponse.succeeded) {
                    "FFprobe failed: state=${probeResponse.result.terminalState}, " +
                        "returnCode=${probeResponse.result.returnCode}, output=${probeResponse.output}"
                }
                val mediaInfo =
                    requireNotNull(probeResponse.result.mediaInformation) {
                        "FFprobe did not return video metadata"
                    }
                val infoText = buildString {
                    appendLine("Video file info:")
                    appendLine("- path: $path")
                    appendLine("- size_bytes: ${file.length()}")
                    appendLine("- extension: $fileExt")
                    appendLine("- format: ${mediaInfo.format}")
                    appendLine("- duration: ${mediaInfo.duration}")
                    appendLine("- bitrate: ${mediaInfo.bitrate}")
                    val streams = mediaInfo.streams
                    if (streams.isNotEmpty()) {
                        val videoStreams = streams.filter { it.type.equals("video", ignoreCase = true) }
                        val audioStreams = streams.filter { it.type.equals("audio", ignoreCase = true) }
                        appendLine("- video_streams: ${videoStreams.size}")
                        appendLine("- audio_streams: ${audioStreams.size}")
                    }
                }.trim()

                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = FileContentData(
                        path = path,
                        content = infoText,
                        size = infoText.length.toLong()
                    ),
                    error = ""
                )
            }

            else -> null
        }
    }

    /**
     * Reads the full content of a file as a new tool, handling different file types. This
     * function does not enforce a size limit.
     */
    open suspend fun readFileFull(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "read_mode" } && !FileMediaReadPolicy.requested(tool)) return executeLocalManagerTool(tool)
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val textOnly = tool.parameters.find { it.name == "text_only" }?.value?.toBoolean() ?: false

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.readFileFull(tool)
        }

        if (isSafEnvironment(environment)) {
            return safTools.readFileFull(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        try {
            val file = File(path)

            if (!file.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "File does not exist: $path"
                )
            }

            if (!file.isFile) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path is not a file: $path"
                )
            }

            val fileExt = file.extension.lowercase()

            FileMediaReadPolicy.resolve(tool, path)?.let { format ->
                return FileMediaReader.fromFile(tool, path, format)
            }

            // 如果启用了 text_only 模式，检查文件是否为文本
            if (textOnly) {
                // 读取文件前 512 字节进行判断
                if (!FileUtils.isTextLike(file, 512)) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Skipped non-text file: $path"
                    )
                }
            }

            // 尝试特殊文件处理
            if (isSpecialFileType(fileExt)) {
                val specialReadResult = handleSpecialFileRead(tool, path, fileExt)
                if (specialReadResult != null) {
                    return specialReadResult
                }
            }

            // Check if file is text-like by analyzing content
            if (FileUtils.isTextLike(file)) {
                val content = file.readText()
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                    FileContentData(
                        path = path,
                        content = content,
                        size = file.length()
                    ),
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "File does not appear to be a text file. Use specialized tools for binary files."
                )
            }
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

    /** Read binary file content and return base64-encoded data */
    internal fun readBoundedFileBytes(file: File, maxBytes: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    return null
                }
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }

    open suspend fun readFileBinary(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.readFileBinary(tool)
        }

        if (isSafEnvironment(environment)) {
            return safTools.readFileBinary(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        return withContext(Dispatchers.IO) {
            try {
                val file = File(path)
                if (!file.exists() || !file.isFile) {
                    return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "File does not exist or is not a regular file: $path"
                    )
                }

                val maxBytes = tool.parameters.find { it.name == "max_bytes" }?.value?.toLongOrNull()
                if (maxBytes != null && maxBytes > 0L && file.length() > maxBytes) {
                    return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "FILE_TOO_LARGE: file exceeds maximum allowed size ($maxBytes bytes)"
                    )
                }

                val bytes = if (maxBytes != null && maxBytes > 0L) {
                    readBoundedFileBytes(file, maxBytes)
                        ?: return@withContext ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "FILE_TOO_LARGE: file grew beyond maximum allowed size ($maxBytes bytes)"
                        )
                } else {
                    file.readBytes()
                }
                val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)

                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BinaryFileContentData(
                        path = path,
                        contentBase64 = base64,
                        size = bytes.size.toLong()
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
    }

    /** Read file content, truncated to configured max size */
    open suspend fun readFile(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.readFile(tool)
        }

        if (isSafEnvironment(environment)) {
            return safTools.readFile(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        try {
            // 从配置中获取最大文件大小
            val maxFileSizeBytes = ToolExecutionLimits.MAX_FILE_READ_BYTES

            val file = File(path)
            if (!file.exists() || !file.isFile) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path is not a file: $path"
                )
            }

            val fileExt = file.extension.lowercase()

            if (FileMediaReadPolicy.requested(tool)) return readFileFull(tool)

            // For special types, full read then truncate text is the only way.
            if (isSpecialFileType(fileExt)) {
                val fullResult = readFileFull(tool)
                if (!fullResult.success) return fullResult

                val contentData = fullResult.result as FileContentData
                var content = contentData.content
                val isTruncated = content.length > maxFileSizeBytes
                if (isTruncated) {
                    content = content.substring(0, maxFileSizeBytes)
                }

                var contentWithLineNumbers = addLineNumbers(content)
                if (isTruncated) {
                    contentWithLineNumbers += "\n\n... (file content truncated) ..."
                }
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                    FileContentData(
                        path = path,
                        content = contentWithLineNumbers,
                        size = contentWithLineNumbers.length.toLong()
                    ),
                    error = ""
                )
            }

            // For text-based files, read only the beginning.
            // Check if file is text-like by analyzing content
            if (!FileUtils.isTextLike(file)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error =
                    "File does not appear to be a text file. Use readFileFull tool for special file types."
                )
            }

            val content =
                file.bufferedReader().use {
                    val buffer = CharArray(maxFileSizeBytes)
                    val charsRead = it.read(buffer, 0, maxFileSizeBytes)
                    if (charsRead > 0) String(buffer, 0, charsRead) else ""
                }

            val truncated = file.length() > maxFileSizeBytes
            var finalContent = addLineNumbers(content)
            if (truncated) {
                finalContent += "\n\n... (file content truncated) ..."
            }

            return ToolResult(
                toolName = tool.name,
                success = true,
                result =
                FileContentData(
                    path = path,
                    content = finalContent,
                    size = finalContent.length.toLong()
                ),
                error = ""
            )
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

    /** 按行号范围读取文件内容（行号从1开始，包括开始行和结束行） */
    open suspend fun readFilePart(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val startLineParam = tool.parameters.find { it.name == "start_line" }?.value?.toIntOrNull() ?: 1
        val endLineParam = tool.parameters.find { it.name == "end_line" }?.value?.toIntOrNull()

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.readFilePart(tool)
        }

        if (isSafEnvironment(environment)) {
            return safTools.readFilePart(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        return withContext(Dispatchers.IO) {
            try {
                val file = File(path)
                val maxFileSizeBytes = ToolExecutionLimits.MAX_FILE_READ_BYTES

                if (!file.exists() || !file.isFile) {
                    return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "File does not exist or is not a regular file: $path"
                    )
                }

                // 1. 准备数据源 & 获取总行数
                // 如果是特殊文件，先提取所有文本到内存；如果是普通文件，只统计行数
                val inMemoryLines: List<String>?
                val totalLines: Int

                if (isSpecialFileType(file.extension)) {
                    val specialResult = handleSpecialFileRead(tool, path, file.extension.lowercase())
                    if (specialResult != null && !specialResult.success) return@withContext specialResult

                    if (specialResult != null) {
                        val content = (specialResult.result as FileContentData).content
                        inMemoryLines = content.lines()
                        totalLines = inMemoryLines.size
                    } else {
                        // Fallback if handleSpecialFileRead returns null (shouldn't happen given check)
                        inMemoryLines = null
                        totalLines = 0
                    }
                } else {
                    inMemoryLines = null
                    totalLines = countFileLines(file)
                }

                // 2. 计算实际的行号范围（行号从1开始，转换为0-based索引）
                val startLine = maxOf(1, startLineParam).coerceIn(1, maxOf(1, totalLines))
                val endLine =
                    (endLineParam
                            ?: (startLine + ToolExecutionLimits.DEFAULT_FILE_READ_PART_LINES - 1))
                        .coerceIn(startLine, maxOf(1, totalLines))
                
                // 转换为0-based索引
                val startIndex = startLine - 1
                val endIndex = endLine // endLine 本身就是最后一行的1-based行号，转成exclusive的end需要不减1

                // 3. 获取分段内容
                val selectedLines = if (inMemoryLines != null) {
                    // 内存模式：直接切片
                    if (totalLines > 0 && startIndex < totalLines) {
                        inMemoryLines.subList(startIndex, minOf(endIndex, totalLines))
                    } else emptyList()
                } else {
                    // 磁盘流模式：读取指定行
                    if (totalLines > 0) readLinesFromFile(file, startIndex, endIndex) else emptyList()
                }

                // 4. 封装返回结果
                val (boundedLines, isTruncated) = truncateLinesToCharLimit(selectedLines, maxFileSizeBytes)

                var contentWithLineNumbers = addLineNumbers(boundedLines, startIndex, totalLines)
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
                        startLine = startIndex,
                        endLine = minOf(endIndex, totalLines),
                        totalLines = totalLines
                    ),
                    error = ""
                )
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                AppLogger.e(TAG, "Error reading file part", e)
                return@withContext ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error reading file part: ${e.message}"
                )
            }
        }
    }

    /** Write content to a file */
    open suspend fun writeFile(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val content = tool.parameters.find { it.name == "content" }?.value ?: ""
        val append =
            tool.parameters.find { it.name == "append" }?.value?.toBoolean() ?: false

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.writeFile(tool)
        }
        if (isSafEnvironment(environment)) {
            return safTools.writeFile(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "write",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }

        return withContext(Dispatchers.IO) {
            try {
                val file = File(path)

                // Create parent directories if needed
                val parentDir = file.parentFile
                if (parentDir != null && !parentDir.exists()) {
                    if (!parentDir.mkdirs()) {
                        AppLogger.w(
                            TAG,
                            "Failed to create parent directory: ${parentDir.absolutePath}"
                        )
                    }
                }

                // Write content to file
                if (append && file.exists()) {
                    file.appendText(content)
                } else {
                    writeLocalTextStaged(file, content,
                        expectedContent = tool.parameters.firstOrNull { it.name == "expected_content" }?.value,
                        createOnly = tool.parameters.firstOrNull { it.name == "create_only" }?.value == "true",
                        checkActive = { coroutineContext.ensureActive() })
                }

                // Verify write was successful
                if (!file.exists()) {
                    return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation =
                            if (append) "append" else "write",
                            path = path,
                            successful = false,
                            details =
                            "Write completed but file does not exist. Possible permission issue."
                        ),
                        error =
                        "Write completed but file does not exist. Possible permission issue."
                    )
                }

                if (file.length() == 0L && content.isNotEmpty()) {
                    return@withContext ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation =
                            if (append) "append" else "write",
                            path = path,
                            successful = false,
                            details =
                            "File was created but appears to be empty. Possible write failure."
                        ),
                        error =
                        "File was created but appears to be empty. Possible write failure."
                    )
                }

                val operation = if (append) "append" else "write"
                val details =
                    if (append) "Content appended to $path"
                    else "Content written to $path"

                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                    FileOperationData(
                        operation = operation,
                        path = path,
                        successful = true,
                        details = details
                    ),
                    error = ""
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error writing to file", e)

                val errorMessage =
                    when {
                        e is IOException ->
                            "File I/O error: ${e.message}. Please check if the path has write permissions."

                        e.message?.contains("permission", ignoreCase = true) ==
                                true ->
                            "Permission denied, cannot write to file: ${e.message}. Please check if the app has proper permissions."

                        else -> "Error writing to file: ${e.message}"
                    }

                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = if (append) "append" else "write",
                        path = path,
                        successful = false,
                        details = errorMessage
                    ),
                    error = errorMessage
                )
            }
        }
    }

    /** Write base64 encoded content to a binary file */
    open suspend fun writeFileBinary(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val base64Content = tool.parameters.find { it.name == "base64Content" }?.value ?: ""

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.writeFileBinary(tool)
        }
        if (isSafEnvironment(environment)) {
            return safTools.writeFileBinary(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "write_binary",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val file = File(path)

            // Create parent directories if needed
            val parentDir = file.parentFile
            if (parentDir != null && !parentDir.exists()) {
                if (!parentDir.mkdirs()) {
                    AppLogger.w(
                        TAG,
                        "Failed to create parent directory: ${parentDir.absolutePath}"
                    )
                }
            }

            // Decode base64 and write bytes
            val decodedBytes =
                android.util.Base64.decode(base64Content, android.util.Base64.DEFAULT)
            file.writeBytes(decodedBytes)

            // Verify write was successful
            if (!file.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "write_binary",
                        path = path,
                        successful = false,
                        details =
                        "Write completed but file does not exist. Possible permission issue."
                    ),
                    error =
                    "Write completed but file does not exist. Possible permission issue."
                )
            }

            if (file.length() == 0L && decodedBytes.isNotEmpty()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "write_binary",
                        path = path,
                        successful = false,
                        details =
                        "File was created but appears to be empty. Possible write failure."
                    ),
                    error =
                    "File was created but appears to be empty. Possible write failure."
                )
            }

            val details = "Binary content written to $path"

            return ToolResult(
                toolName = tool.name,
                success = true,
                result =
                FileOperationData(
                    operation = "write_binary",
                    path = path,
                    successful = true,
                    details = details
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error writing binary file", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "write_binary",
                    path = path,
                    successful = false,
                    details = "Error writing binary file: ${e.message}"
                ),
                error = "Error writing binary file: ${e.message}"
            )
        }
    }

    /** Delete a file or directory */
    open suspend fun deleteFile(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "delete_mode" }) return executeLocalManagerTool(tool)
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val recursive =
            tool.parameters.find { it.name == "recursive" }?.value?.toBoolean() ?: false

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.deleteFile(tool)
        }
        if (isSafEnvironment(environment)) {
            return safTools.deleteFile(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "delete",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }


        return try {
            val file = File(path)

            if (!file.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "delete",
                        path = path,
                        successful = false,
                        details =
                        "File or directory does not exist: $path"
                    ),
                    error = "File or directory does not exist: $path"
                )
            }

            var success = false

            if (file.isDirectory) {
                if (recursive) {
                    success = file.deleteRecursively()
                } else {
                    // Only delete if directory is empty
                    val files = file.listFiles() ?: emptyArray()
                    if (files.isEmpty()) {
                        success = file.delete()
                    } else {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result =
                            FileOperationData(
                                operation = "delete",
                                path = path,
                                successful = false,
                                details =
                                "Directory is not empty and recursive flag is not set"
                            ),
                            error =
                            "Directory is not empty and recursive flag is not set"
                        )
                    }
                }
            } else {
                success = file.delete()
            }

            if (success) {
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                    FileOperationData(
                        operation = "delete",
                        path = path,
                        successful = true,
                        details = "Successfully deleted $path"
                    ),
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "delete",
                        path = path,
                        successful = false,
                        details =
                        "Failed to delete: permission denied or file in use"
                    ),
                    error = "Failed to delete: permission denied or file in use"
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error deleting file/directory", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "delete",
                    path = path,
                    successful = false,
                    details = "Error deleting file/directory: ${e.message}"
                ),
                error = "Error deleting file/directory: ${e.message}"
            )
        }
    }

    /** Check if a file or directory exists */
    open suspend fun fileExists(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.fileExists(tool)
        }
        if (isSafEnvironment(environment)) {
            return safTools.fileExists(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Path parameter is required"
            )
        }

        return try {
            val file = File(path)
            val exists = file.exists()

            if (!exists) {
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = FileExistsData(path = path, exists = false),
                    error = ""
                )
            }

            val isDirectory = file.isDirectory
            val size = file.length()

            return ToolResult(
                toolName = tool.name,
                success = true,
                result =
                FileExistsData(
                    path = path,
                    exists = true,
                    isDirectory = isDirectory,
                    size = size
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error checking file existence", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileExistsData(
                    path = path,
                    exists = false,
                    isDirectory = false,
                    size = 0
                ),
                error = "Error checking file existence: ${e.message}"
            )
        }
    }

    /** Move or rename a file or directory */
    open suspend fun moveFile(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "move_mode" && it.value == "restore_recycled" }) return executeLocalManagerTool(tool)
        if (tool.parameters.any { it.name == "move_mode" }) return executeLocalManagerTool(tool)
        val sourcePath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val destPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.moveFile(tool)
        }

        if (isSafEnvironment(environment)) {
            return safTools.moveFile(tool)
        }
        PathValidator.validateAndroidPath(sourcePath, tool.name, "source")?.let { return it }
        PathValidator.validateAndroidPath(destPath, tool.name, "destination")?.let { return it }

        if (sourcePath.isBlank() || destPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "move",
                    path = sourcePath,
                    successful = false,
                    details =
                    "Source and destination parameters are required"
                ),
                error = "Source and destination parameters are required"
            )
        }


        return try {
            val sourceFile = File(sourcePath)
            val destFile = File(destPath)

            if (!sourceFile.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "move",
                        path = sourcePath,
                        successful = false,
                        details =
                        "Source file does not exist: $sourcePath"
                    ),
                    error = "Source file does not exist: $sourcePath"
                )
            }

            // Create parent directory if needed
            val destParent = destFile.parentFile
            if (destParent != null && !destParent.exists()) {
                destParent.mkdirs()
            }

            // Perform move operation
            if (sourceFile.renameTo(destFile)) {
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                    FileOperationData(
                        operation = "move",
                        path = sourcePath,
                        successful = true,
                        details =
                        "Successfully moved $sourcePath to $destPath"
                    ),
                    error = ""
                )
            } else {
                // If simple rename fails, try copy and delete (could be across
                // filesystems)
                if (sourceFile.isDirectory) {
                    // For directories, use directory copy utility
                    val copySuccess = copyDirectory(sourceFile, destFile)
                    if (copySuccess && sourceFile.deleteRecursively()) {
                        return ToolResult(
                            toolName = tool.name,
                            success = true,
                            result =
                            FileOperationData(
                                operation = "move",
                                path = sourcePath,
                                successful = true,
                                details =
                                "Successfully moved $sourcePath to $destPath (via copy and delete)"
                            ),
                            error = ""
                        )
                    }
                } else {
                    // For files, copy the content then delete original
                    sourceFile.inputStream().use { input ->
                        destFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }

                    if (destFile.exists() &&
                        destFile.length() == sourceFile.length() &&
                        sourceFile.delete()
                    ) {
                        return ToolResult(
                            toolName = tool.name,
                            success = true,
                            result =
                            FileOperationData(
                                operation = "move",
                                path = sourcePath,
                                successful = true,
                                details =
                                "Successfully moved $sourcePath to $destPath (via copy and delete)"
                            ),
                            error = ""
                        )
                    }
                }

                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "move",
                        path = sourcePath,
                        successful = false,
                        details =
                        "Failed to move file: possibly a permissions issue or destination already exists"
                    ),
                    error =
                    "Failed to move file: possibly a permissions issue or destination already exists"
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error moving file", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "move",
                    path = sourcePath,
                    successful = false,
                    details = "Error moving file: ${e.message}"
                ),
                error = "Error moving file: ${e.message}"
            )
        }
    }

    /** 子目录失败不得被丢弃，否则 moveFile 会把不完整复制当成成功并删除源。 */
    private fun copyDirectory(sourceDir: File, destDir: File): Boolean = try {
        copyLocalDirectory(sourceDir, destDir)
        true
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        AppLogger.e(TAG, "Directory copy failed: " + e.javaClass.simpleName)
        false
    }

    /**
     * 跨环境复制文件或目录
     * 支持 Android <-> Linux 之间的文件复制
     */
    private suspend fun copyFileCrossEnvironment(
        toolName: String,
        sourcePath: String,
        destPath: String,
        sourceEnvironment: String,
        destEnvironment: String,
        recursive: Boolean,
        pinnedProvider: FileSystemProvider? = null
    ): ToolResult {
        // 目标路径保持原样，让 Linux 文件系统提供者处理 ~ 的展开
        val finalDestPath = destPath

        return try {
            // 根调用固定一次，所有递归子项复用；纯 Android/SAF 路径不初始化 Linux。
            val provider = pinnedProvider ?: if (isLinuxEnvironment(sourceEnvironment) || isLinuxEnvironment(destEnvironment)) {
                getLinuxFileSystem()
            } else null
            AppLogger.d(
                TAG,
                "Cross-environment copy: $sourceEnvironment:$sourcePath -> $destEnvironment:$finalDestPath"
            )

            // 1. 检查源文件是否存在
            val sourceExists = if (isLinuxEnvironment(sourceEnvironment)) {
                requireNotNull(provider).exists(sourcePath)
            } else {
                File(sourcePath).exists()
            }

            if (!sourceExists) {
                return ToolResult(
                    toolName = toolName,
                    success = false,
                    result = FileOperationData(
                        operation = "copy",
                        path = sourcePath,
                        successful = false,
                        details = "Failed to read source file"
                    ),
                    error = "Failed to read source file"
                )
            }

            // 2. 检查是否是目录
            val isDirectory = if (isLinuxEnvironment(sourceEnvironment)) {
                requireNotNull(provider).isDirectory(sourcePath)
            } else {
                File(sourcePath).isDirectory
            }

            if (isDirectory) {
                if (!recursive) {
                    return ToolResult(
                        toolName = toolName,
                        success = false,
                        result = FileOperationData(
                            operation = "copy",
                            path = sourcePath,
                            successful = false,
                            details = "Cannot copy directory without recursive flag"
                        ),
                        error = "Cannot copy directory without recursive flag"
                    )
                }

                // 目录复制：递归复制所有文件
                return copyDirectoryCrossEnvironment(
                    toolName,
                    sourcePath,
                    finalDestPath,
                    sourceEnvironment,
                    destEnvironment,
                    provider
                )
            }

            // 3. 获取文件大小
            val fileSize = if (isLinuxEnvironment(sourceEnvironment)) {
                requireNotNull(provider).getFileSize(sourcePath)
            } else {
                File(sourcePath).length()
            }

            // 4. 统一分块传输（10MB 缓冲）
            val BUFFER_SIZE = 10 * 1024 * 1024
            var totalBytes = 0L

            if (isLinuxEnvironment(sourceEnvironment)) {
                // 从 Linux 读取并写入。必须用 readFileBytes：readFile 走文本解码，
                // 会把二进制中的非法 UTF-8 字节替换成 U+FFFD，产物（docx/xlsx/pptx/jpg）
                // 看起来复制成功但实际已损坏，且体积会变大。
                val bytes = requireNotNull(provider).readFileBytes(sourcePath) ?: return ToolResult(
                    toolName = toolName,
                    success = false,
                    result = FileOperationData(
                        operation = "copy",
                        path = sourcePath,
                        successful = false,
                        details = "Failed to read source file bytes: $sourcePath"
                    ),
                    error = "Failed to read source file bytes: $sourcePath"
                )

                if (isLinuxEnvironment(destEnvironment)) {
                    val result = requireNotNull(provider).writeFileBytes(finalDestPath, bytes)
                    if (!result.success) {
                        return ToolResult(
                            toolName = toolName,
                            success = false,
                            result = FileOperationData(
                                operation = "copy",
                                path = sourcePath,
                                successful = false,
                                details = result.message
                            ),
                            error = result.message
                        )
                    }
                } else {
                    File(finalDestPath).apply { parentFile?.mkdirs() }.writeBytes(bytes)
                }
                totalBytes = bytes.size.toLong()
            } else {
                // 从 Android 读取并写入
                val sourceFile = File(sourcePath)
                sourceFile.inputStream().use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    val outputStream = if (isLinuxEnvironment(destEnvironment)) {
                        java.io.ByteArrayOutputStream()
                    } else {
                        File(finalDestPath).apply { parentFile?.mkdirs() }.outputStream()
                    }

                    outputStream.use { output ->
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            totalBytes += bytesRead
                        }
                    }

                    if (isLinuxEnvironment(destEnvironment)) {
                        val bytes = (outputStream as java.io.ByteArrayOutputStream).toByteArray()
                        val result = requireNotNull(provider).writeFileBytes(finalDestPath, bytes)
                        if (!result.success) {
                            return ToolResult(
                                toolName = toolName,
                                success = false,
                                result = FileOperationData(
                                    operation = "copy",
                                    path = sourcePath,
                                    successful = false,
                                    details = result.message
                                ),
                                error = result.message
                            )
                        }
                    }
                }
            }

            // 5. 验证成功
            AppLogger.d(TAG, "Successfully copied file cross-environment: $totalBytes bytes")
            return ToolResult(
                toolName = toolName,
                success = true,
                result = FileOperationData(
                    operation = "copy",
                    path = sourcePath,
                    successful = true,
                    details = "Successfully copied file from $sourceEnvironment:$sourcePath to $destEnvironment:$finalDestPath ($totalBytes bytes)"
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error copying file cross-environment", e)
            return ToolResult(
                toolName = toolName,
                success = false,
                result = FileOperationData(
                    operation = "copy",
                    path = sourcePath,
                    successful = false,
                    details = "Error copying file cross-environment: ${e.message}"
                ),
                error = "Error copying file cross-environment: ${e.message}"
            )
        }
    }

    /**
     * 跨环境递归复制目录
     */
    private suspend fun copyDirectoryCrossEnvironment(
        toolName: String,
        sourcePath: String,
        destPath: String,
        sourceEnvironment: String,
        destEnvironment: String,
        provider: FileSystemProvider?
    ): ToolResult {
        // 目标路径保持原样，让 Linux 文件系统提供者处理 ~ 的展开
        val finalDestPath = destPath

        return try {
            AppLogger.d(
                TAG,
                "Cross-environment directory copy: $sourceEnvironment:$sourcePath -> $destEnvironment:$finalDestPath"
            )

            // 1. 创建目标目录
            if (isLinuxEnvironment(destEnvironment)) {
                val result = requireNotNull(provider).createDirectory(finalDestPath, createParents = true)
                if (!result.success) {
                    return ToolResult(
                        toolName = toolName,
                        success = false,
                        result = FileOperationData(
                            operation = "copy",
                            path = sourcePath,
                            successful = false,
                            details = "Failed to create destination directory: ${result.message}"
                        ),
                        error = "Failed to create destination directory: ${result.message}"
                    )
                }
            } else {
                val destDir = File(finalDestPath)
                if (!destDir.exists()) {
                    destDir.mkdirs()
                }
            }

            // 2. 列出源目录内容
            val entries = if (isLinuxEnvironment(sourceEnvironment)) {
                requireNotNull(provider).listDirectory(sourcePath)?.map { fileInfo ->
                    Pair(fileInfo.name, fileInfo.isDirectory)
                } ?: emptyList()
            } else {
                File(sourcePath).listFiles()?.map { file ->
                    Pair(file.name, file.isDirectory)
                } ?: emptyList()
            }

            // 3. 递归复制每个条目
            var copiedFiles = 0
            var copiedDirs = 0
            for ((name, isDir) in entries) {
                val srcFullPath =
                    if (sourcePath.endsWith("/")) "$sourcePath$name" else "$sourcePath/$name"
                val dstFullPath =
                    if (finalDestPath.endsWith("/")) "$finalDestPath$name" else "$finalDestPath/$name"

                if (isDir) {
                    val result = copyDirectoryCrossEnvironment(
                        toolName,
                        srcFullPath,
                        dstFullPath,
                        sourceEnvironment,
                        destEnvironment,
                        provider
                    )
                    if (result.success) {
                        copiedDirs++
                    } else {
                        AppLogger.w(TAG, "Failed to copy directory: $srcFullPath")
                    }
                } else {
                    val result = copyFileCrossEnvironment(
                        toolName,
                        srcFullPath,
                        dstFullPath,
                        sourceEnvironment,
                        destEnvironment,
                        recursive = false,
                        pinnedProvider = provider
                    )
                    if (result.success) {
                        copiedFiles++
                    } else {
                        AppLogger.w(TAG, "Failed to copy file: $srcFullPath")
                    }
                }
            }

            AppLogger.d(
                TAG,
                "Successfully copied directory: $copiedFiles files, $copiedDirs subdirectories"
            )
            return ToolResult(
                toolName = toolName,
                success = true,
                result = FileOperationData(
                    operation = "copy",
                    path = sourcePath,
                    successful = true,
                    details = "Successfully copied directory from $sourceEnvironment:$sourcePath to $destEnvironment:$finalDestPath ($copiedFiles files, $copiedDirs subdirectories)"
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error copying directory cross-environment", e)
            return ToolResult(
                toolName = toolName,
                success = false,
                result = FileOperationData(
                    operation = "copy",
                    path = sourcePath,
                    successful = false,
                    details = "Error copying directory cross-environment: ${e.message}"
                ),
                error = "Error copying directory cross-environment: ${e.message}"
            )
        }
    }

    /** Copy a file or directory */
    open suspend fun copyFile(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "copy_mode" }) return executeLocalManagerTool(tool)
        val sourcePath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val destPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        val sourceEnvironment = tool.parameters.find { it.name == "source_environment" }?.value
        val destEnvironment = tool.parameters.find { it.name == "dest_environment" }?.value
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val recursive =
            tool.parameters.find { it.name == "recursive" }?.value?.toBoolean() ?: true

        if (sourcePath.isBlank() || destPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "copy",
                    path = sourcePath,
                    successful = false,
                    details =
                    "Source and destination parameters are required"
                ),
                error = "Source and destination parameters are required"
            )
        }

        // 确定源和目标环境
        val srcEnv = sourceEnvironment ?: environment ?: "android"
        val dstEnv = destEnvironment ?: environment ?: "android"

        if ((isSafEnvironment(srcEnv) || isSafEnvironment(dstEnv)) &&
            (isLinuxEnvironment(srcEnv) || isLinuxEnvironment(dstEnv))) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = FileOperationData(
                    operation = "copy",
                    path = sourcePath,
                    successful = false,
                    details = "Repository environment cannot be used with linux environment"
                ),
                error = "Repository environment cannot be used with linux environment"
            )
        }

        // 检查是否是跨环境复制
        val isCrossEnvironment = srcEnv.lowercase() != dstEnv.lowercase()

        // 如果是跨环境复制，使用特殊处理
        if (isCrossEnvironment) {
            return copyFileCrossEnvironment(
                toolName = tool.name,
                sourcePath = sourcePath,
                destPath = destPath,
                sourceEnvironment = srcEnv,
                destEnvironment = dstEnv,
                recursive = recursive
            )
        }

        // 同环境复制 - 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(srcEnv)) {
            return linuxTools.copyFile(
                AITool(
                    name = tool.name,
                    parameters = listOf(
                        ToolParameter("source", sourcePath),
                        ToolParameter("destination", destPath),
                        ToolParameter("recursive", recursive.toString())
                    )
                )
            )
        }

        if (isSafEnvironment(srcEnv) || isSafEnvironment(dstEnv) || isSafEnvironment(environment)) {
            return safTools.copyFile(tool)
        }
        PathValidator.validateAndroidPath(sourcePath, tool.name, "source")?.let { return it }
        PathValidator.validateAndroidPath(destPath, tool.name, "destination")?.let { return it }

        // Android环境内复制
        return try {
            val sourceFile = File(sourcePath)
            val destFile = File(destPath)

            if (!sourceFile.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "copy",
                        path = sourcePath,
                        successful = false,
                        details =
                        "Source path does not exist: $sourcePath"
                    ),
                    error = "Source path does not exist: $sourcePath"
                )
            }

            // Create parent directory if needed
            val destParent = destFile.parentFile
            if (destParent != null && !destParent.exists()) {
                destParent.mkdirs()
            }

            if (sourceFile.isDirectory) {
                if (recursive) {
                    val success = copyDirectory(sourceFile, destFile)
                    if (success) {
                        return ToolResult(
                            toolName = tool.name,
                            success = true,
                            result =
                            FileOperationData(
                                operation = "copy",
                                path = sourcePath,
                                successful = true,
                                details =
                                "Successfully copied directory $sourcePath to $destPath"
                            ),
                            error = ""
                        )
                    } else {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result =
                            FileOperationData(
                                operation = "copy",
                                path = sourcePath,
                                successful = false,
                                details =
                                "Failed to copy directory: possible permission issue"
                            ),
                            error =
                            "Failed to copy directory: possible permission issue"
                        )
                    }
                } else {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation = "copy",
                            path = sourcePath,
                            successful = false,
                            details =
                            "Cannot copy directory without recursive flag"
                        ),
                        error =
                        "Cannot copy directory without recursive flag"
                    )
                }
            } else {
                // Copy file
                sourceFile.inputStream().use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }

                // Verify copy was successful
                if (destFile.exists() && destFile.length() == sourceFile.length()) {
                    return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                        FileOperationData(
                            operation = "copy",
                            path = sourcePath,
                            successful = true,
                            details =
                            "Successfully copied file $sourcePath to $destPath"
                        ),
                        error = ""
                    )
                } else {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation = "copy",
                            path = sourcePath,
                            successful = false,
                            details =
                            "Copy operation completed but verification failed"
                        ),
                        error =
                        "Copy operation completed but verification failed"
                    )
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error copying file/directory", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "copy",
                    path = sourcePath,
                    successful = false,
                    details =
                    "Error copying file/directory: ${e.message}"
                ),
                error = "Error copying file/directory: ${e.message}"
            )
        }
    }

    /** Create a directory */
    open suspend fun makeDirectory(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "create_mode" }) return executeLocalManagerTool(tool)
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val createParents =
            tool.parameters.find { it.name == "create_parents" }?.value?.toBoolean()
                ?: false

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.makeDirectory(tool)
        }
        if (isSafEnvironment(environment)) {
            return safTools.makeDirectory(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "mkdir",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val directory = File(path)

            // Check if directory already exists
            if (directory.exists()) {
                if (directory.isDirectory) {
                    return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                        FileOperationData(
                            operation = "mkdir",
                            path = path,
                            successful = true,
                            details =
                            "Directory already exists: $path"
                        ),
                        error = ""
                    )
                } else {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation = "mkdir",
                            path = path,
                            successful = false,
                            details =
                            "Path exists but is not a directory: $path"
                        ),
                        error = "Path exists but is not a directory: $path"
                    )
                }
            }

            // Create directory
            val success =
                if (createParents) {
                    directory.mkdirs()
                } else {
                    directory.mkdir()
                }

            if (success) {
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                    FileOperationData(
                        operation = "mkdir",
                        path = path,
                        successful = true,
                        details =
                        "Successfully created directory $path"
                    ),
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "mkdir",
                        path = path,
                        successful = false,
                        details =
                        "Failed to create directory: parent directory may not exist or permission denied"
                    ),
                    error =
                    "Failed to create directory: parent directory may not exist or permission denied"
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error creating directory", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "mkdir",
                    path = path,
                    successful = false,
                    details = "Error creating directory: ${e.message}"
                ),
                error = "Error creating directory: ${e.message}"
            )
        }
    }

    /** Search for files matching a pattern */
    open suspend fun findFiles(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "search_mode" }) return executeFileManagerSearch(tool)
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val pattern = tool.parameters.find { it.name == "pattern" }?.value ?: ""

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.findFiles(tool)
        }
        if (isSafEnvironment(environment)) {
            return safTools.findFiles(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank() || pattern.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FindFilesResultData(
                    path = path,
                    pattern = pattern,
                    files = emptyList(),
                    env = "android"
                ),
                error = "Path and pattern parameters are required"
            )
        }

        return try {
            ToolProgressBus.update(tool.name, 0f, "Searching...")
            val rootDir = File(path)

            // Get search options
            val usePathPattern =
                tool.parameters
                    .find { it.name == "use_path_pattern" }
                    ?.value
                    ?.toBoolean()
                    ?: false
            val caseInsensitive =
                tool.parameters
                    .find { it.name == "case_insensitive" }
                    ?.value
                    ?.toBoolean()
                    ?: false
            val maxDepth =
                tool.parameters
                    .find { it.name == "max_depth" }
                    ?.value
                    ?.toIntOrNull()
                    ?: -1

            // Convert glob pattern to regex
            val regex = globToRegex(pattern, caseInsensitive)

            if (rootDir.exists() && rootDir.isFile) {
                val testString = if (usePathPattern) rootDir.name else rootDir.name
                val matchingFiles = if (regex.matches(testString)) {
                    listOf(rootDir.absolutePath)
                } else {
                    emptyList()
                }

                ToolProgressBus.update(tool.name, 1f, "Search completed, found ${matchingFiles.size}")

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                    FindFilesResultData(
                        path = path,
                        pattern = pattern,
                        files = matchingFiles,
                        env = "android"
                    ),
                    error = ""
                )
            }

            if (!rootDir.exists() || !rootDir.isDirectory) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FindFilesResultData(
                        path = path,
                        pattern = pattern,
                        files = emptyList(),
                        env = "android"
                    ),
                    error = "Path does not exist or is not a directory: $path"
                )
            }

            // Recursively find matching files
            val matchingFiles = mutableListOf<String>()
            val progress = FindFilesProgressState(lastPath = rootDir.absolutePath)
            findMatchingFiles(
                rootDir,
                regex,
                matchingFiles,
                usePathPattern,
                maxDepth,
                0,
                rootDir.absolutePath,
                tool.name,
                progress
            )

            ToolProgressBus.update(tool.name, 1f, "Search completed, found ${matchingFiles.size}")

            return ToolResult(
                toolName = tool.name,
                success = true,
                result =
                FindFilesResultData(
                    path = path,
                    pattern = pattern,
                    files = matchingFiles,
                    env = "android"
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error searching for files", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FindFilesResultData(
                    path = path,
                    pattern = pattern,
                    files = emptyList(),
                    env = "android"
                ),
                error = "Error searching for files: ${e.message}"
            )
        }
    }

    /** Helper method to convert glob pattern to regex */
    protected fun globToRegex(glob: String, caseInsensitive: Boolean): Regex {
        val regex = StringBuilder("^")

        for (i in glob.indices) {
            val c = glob[i]
            when (c) {
                '*' -> regex.append(".*")
                '?' -> regex.append(".")
                '.' -> regex.append("\\.")
                '\\' -> regex.append("\\\\")
                '[' -> regex.append("[")
                ']' -> regex.append("]")
                '(' -> regex.append("\\(")
                ')' -> regex.append("\\)")
                '{' -> regex.append("(")
                '}' -> regex.append(")")
                ',' -> regex.append("|")
                else -> regex.append(c)
            }
        }

        regex.append("$")

        return if (caseInsensitive) {
            Regex(regex.toString(), RegexOption.IGNORE_CASE)
        } else {
            Regex(regex.toString())
        }
    }

    private data class FindFilesProgressState(
        var visited: Int = 0,
        var discovered: Int = 1,
        var matched: Int = 0,
        var progressFloor: Float = 0f,
        var lastUpdateTimeMs: Long = 0L,
        var lastPath: String = ""
    )

    /** Helper method to recursively find files matching a pattern */
    private fun findMatchingFiles(
        dir: File,
        regex: Regex,
        results: MutableList<String>,
        usePathPattern: Boolean,
        maxDepth: Int,
        currentDepth: Int,
        rootPath: String,
        toolName: String,
        progress: FindFilesProgressState
    ) {
        if (maxDepth >= 0 && currentDepth > maxDepth) {
            return
        }

        val files = dir.listFiles() ?: return

        progress.visited++
        progress.discovered += files.size
        progress.lastPath = dir.absolutePath

        val now = System.currentTimeMillis()
        if (progress.lastUpdateTimeMs == 0L) {
            progress.lastUpdateTimeMs = now
        }
        if (now - progress.lastUpdateTimeMs >= 500L || progress.visited % 200 == 0) {
            val candidate =
                if (progress.discovered > 0) {
                    (progress.visited.toFloat() / progress.discovered.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
            if (candidate > progress.progressFloor) {
                progress.progressFloor = candidate
            }
            val rel =
                if (progress.lastPath.startsWith(rootPath)) {
                    progress.lastPath.removePrefix(rootPath).trimStart(File.separatorChar).ifBlank { "." }
                } else {
                    progress.lastPath
                }
            ToolProgressBus.update(
                toolName,
                progress.progressFloor,
                "Searching... scanned ${progress.visited}, found ${progress.matched} (at $rel)"
            )
            progress.lastUpdateTimeMs = now
        }

        for (file in files) {
            val relativePath = file.absolutePath.substring(rootPath.length + 1)

            val testString = if (usePathPattern) relativePath else file.name

            if (regex.matches(testString)) {
                results.add(file.absolutePath)
                progress.matched++
            }

            if (file.isDirectory) {
                if (maxDepth >= 0 && currentDepth + 1 > maxDepth) {
                    continue
                }
                findMatchingFiles(
                    file,
                    regex,
                    results,
                    usePathPattern,
                    maxDepth,
                    currentDepth + 1,
                    rootPath,
                    toolName,
                    progress
                )
            } else {
                progress.visited++
                progress.lastPath = file.absolutePath
                val nowFile = System.currentTimeMillis()
                if (nowFile - progress.lastUpdateTimeMs >= 500L || progress.visited % 200 == 0) {
                    val candidate =
                        if (progress.discovered > 0) {
                            (progress.visited.toFloat() / progress.discovered.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                    if (candidate > progress.progressFloor) {
                        progress.progressFloor = candidate
                    }
                    val rel =
                        if (progress.lastPath.startsWith(rootPath)) {
                            progress.lastPath.removePrefix(rootPath).trimStart(File.separatorChar)
                        } else {
                            progress.lastPath
                        }
                    ToolProgressBus.update(
                        toolName,
                        progress.progressFloor,
                        "Searching... scanned ${progress.visited}, found ${progress.matched} (at $rel)"
                    )
                    progress.lastUpdateTimeMs = nowFile
                }
            }
        }
    }

    /** Get file information */
    open suspend fun fileInfo(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "info_mode" }) return executeLocalManagerTool(tool)
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.fileInfo(tool)
        }

        if (isSafEnvironment(environment)) {
            return safTools.fileInfo(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileInfoData(
                    path = "",
                    exists = false,
                    fileType = "",
                    size = 0,
                    permissions = "",
                    owner = "",
                    group = "",
                    lastModified = "",
                    rawStatOutput = "",
                    env = "android"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val file = File(path)

            if (!file.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileInfoData(
                        path = path,
                        exists = false,
                        fileType = "",
                        size = 0,
                        permissions = "",
                        owner = "",
                        group = "",
                        lastModified = "",
                        rawStatOutput = "",
                        env = "android"
                    ),
                    error = "File or directory does not exist: $path"
                )
            }

            // Get file type
            val fileType =
                when {
                    file.isDirectory -> "directory"
                    file.isFile -> "file"
                    else -> "other"
                }

            // Get permissions
            val permissions = getFilePermissions(file)

            // Owner and group info are not easily available in Java
            val owner = System.getProperty("user.name") ?: ""
            val group = ""

            // Last modified time
            val lastModified =
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                    .format(Date(file.lastModified()))

            // Size
            val size = if (file.isFile) file.length() else 0

            // Collect all file info into a raw string
            val rawInfo = StringBuilder()
            rawInfo.append("File: $path\n")
            rawInfo.append("Size: $size bytes\n")
            rawInfo.append("Type: $fileType\n")
            rawInfo.append("Permissions: $permissions\n")
            rawInfo.append("Last Modified: $lastModified\n")
            rawInfo.append("Owner: $owner\n")
            if (file.canRead()) rawInfo.append("Access: Readable\n")
            if (file.canWrite()) rawInfo.append("Access: Writable\n")
            if (file.canExecute()) rawInfo.append("Access: Executable\n")
            if (file.isHidden()) rawInfo.append("Hidden: Yes\n")

            return ToolResult(
                toolName = tool.name,
                success = true,
                result =
                FileInfoData(
                    path = path,
                    exists = true,
                    fileType = fileType,
                    size = size,
                    permissions = permissions,
                    owner = owner,
                    group = group,
                    lastModified = lastModified,
                    rawStatOutput = rawInfo.toString(),
                    env = "android"
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error getting file information", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileInfoData(
                    path = path,
                    exists = false,
                    fileType = "",
                    size = 0,
                    permissions = "",
                    owner = "",
                    group = "",
                    lastModified = "",
                    rawStatOutput = "",
                    env = "android"
                ),
                error = "Error getting file information: ${e.message}"
            )
        }
    }

    /** Zip files or directories */
    open suspend fun zipFiles(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "zip_mode" }) return executeLocalManagerTool(tool)
        val sourcePath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val zipPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val includeRootDirectoryParameter = tool.parameters.find { it.name == "include_root_directory" }
        val includeRootDirectory =
            if (includeRootDirectoryParameter == null) {
                true
            } else {
                includeRootDirectoryParameter.value.toBooleanStrictOrNull()
                    ?: return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "include_root_directory must be true or false"
                    )
            }
        PathValidator.validateAndroidPath(sourcePath, tool.name, "source")?.let { return it }
        PathValidator.validateAndroidPath(zipPath, tool.name, "destination")?.let { return it }

        val actualSourcePath = PathMapper.resolvePath(context, sourcePath, environment)
        val actualZipPath = PathMapper.resolvePath(context, zipPath, environment)

        if (sourcePath.isBlank() || zipPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Source and destination parameters are required"
            )
        }

        return try {
            val sourceFile = File(actualSourcePath)
            val destZipFile = File(actualZipPath)

            if (!sourceFile.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error =
                    "Source file or directory does not exist: $sourcePath"
                )
            }

            // Create parent directory for zip file if needed
            val zipDir = destZipFile.parentFile
            if (zipDir != null && !zipDir.exists()) {
                zipDir.mkdirs()
            }

            // Initialize buffer for file operations
            val buffer = ByteArray(1024)

            ZipOutputStream(BufferedOutputStream(FileOutputStream(destZipFile))).use { zos ->
                if (sourceFile.isDirectory) {
                    // Keep legacy behavior by default, but allow callers to zip only directory contents.
                    if (includeRootDirectory) {
                        addDirectoryToZip(sourceFile, sourceFile.name, zos)
                    } else {
                        addDirectoryContentsToZip(sourceFile, sourceFile, zos)
                    }
                } else {
                    // For a single file, add it directly
                    val entryName = sourceFile.name
                    zos.putNextEntry(ZipEntry(entryName))

                    FileInputStream(sourceFile).use { fis ->
                        BufferedInputStream(fis).use { bis ->
                            var len: Int
                            while (bis.read(buffer).also { len = it } >
                                0) {
                                zos.write(buffer, 0, len)
                            }
                        }
                    }

                    zos.closeEntry()
                }
            }

            if (destZipFile.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                    FileOperationData(
                        operation = "zip",
                        path = sourcePath,
                        successful = true,
                        details =
                        "Successfully compressed $sourcePath to $zipPath"
                    ),
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to create zip file"
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error compressing files", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error compressing files: ${e.message}"
            )
        }
    }

    /** Helper method to add directory contents to zip */
    private fun addDirectoryToZip(dir: File, baseName: String, zos: ZipOutputStream) {
        val buffer = ByteArray(1024)
        val files = dir.listFiles() ?: return

        for (file in files) {
            if (file.isDirectory) {
                addDirectoryToZip(file, "$baseName/${file.name}", zos)
                continue
            }

            val entryName = "$baseName/${file.name}"
            zos.putNextEntry(ZipEntry(entryName))

            FileInputStream(file).use { fis ->
                BufferedInputStream(fis).use { bis ->
                    var len: Int
                    while (bis.read(buffer).also { len = it } > 0) {
                        zos.write(buffer, 0, len)
                    }
                }
            }

            zos.closeEntry()
        }
    }

    /** Helper method to add directory contents to zip without prefixing the source directory name */
    private fun addDirectoryContentsToZip(rootDir: File, currentDir: File, zos: ZipOutputStream) {
        val buffer = ByteArray(1024)
        val files = currentDir.listFiles() ?: return

        for (file in files) {
            if (file.isDirectory) {
                addDirectoryContentsToZip(rootDir, file, zos)
                continue
            }

            val entryName = file.relativeTo(rootDir).invariantSeparatorsPath
            zos.putNextEntry(ZipEntry(entryName))

            FileInputStream(file).use { fis ->
                BufferedInputStream(fis).use { bis ->
                    var len: Int
                    while (bis.read(buffer).also { len = it } > 0) {
                        zos.write(buffer, 0, len)
                    }
                }
            }

            zos.closeEntry()
        }
    }

    /** Unzip a zip file */
    open suspend fun unzipFiles(tool: AITool): ToolResult {
        val zipPath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val destPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        PathValidator.validateAndroidPath(zipPath, tool.name, "source")?.let { return it }
        PathValidator.validateAndroidPath(destPath, tool.name, "destination")?.let { return it }

        val actualZipPath = PathMapper.resolvePath(context, zipPath, environment)
        val actualDestPath = PathMapper.resolvePath(context, destPath, environment)

        if (zipPath.isBlank() || destPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Source and destination parameters are required"
            )
        }

        return try {
            ToolProgressBus.update(tool.name, -1f, "Preparing to unzip...")
            val zipFile = File(actualZipPath)
            val destDir = File(actualDestPath)

            if (!zipFile.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Zip file does not exist: $zipPath"
                )
            }

            if (!zipFile.isFile) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Source path is not a file: $zipPath"
                )
            }

            // Create destination directory if needed
            if (!destDir.exists()) {
                destDir.mkdirs()
            }

            val totalEntries = try {
                ZipFile(zipFile).use { it.size() }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
            var processedEntries = 0

            val destDirCanonical = destDir.canonicalPath + File.separator
            val buffer = ByteArray(64 * 1024)

            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                var zipEntry: ZipEntry? = zis.nextEntry

                while (zipEntry != null) {
                    val fileName = zipEntry.name
                    val newFile = File(destDir, fileName)

                    val newFileCanonical = newFile.canonicalPath
                    if (!newFileCanonical.startsWith(destDirCanonical)) {
                        throw SecurityException("Zip entry is outside of the target dir: $fileName")
                    }

                    // Create parent directories if needed
                    val parentDir = newFile.parentFile
                    if (parentDir != null && !parentDir.exists()) {
                        parentDir.mkdirs()
                    }

                    if (zipEntry.isDirectory) {
                        // Create directory if it doesn't exist
                        if (!newFile.exists()) {
                            newFile.mkdirs()
                        }
                    } else {
                        // Extract file
                        FileOutputStream(newFile).use { fos ->
                            BufferedOutputStream(fos).use { bos ->
                                var len: Int
                                while (zis.read(buffer).also {
                                        len = it
                                    } > 0) {
                                    bos.write(buffer, 0, len)
                                }
                            }
                        }
                    }

                    zis.closeEntry()
                    processedEntries++
                    val progress =
                        if (totalEntries != null && totalEntries > 0) {
                            (processedEntries.toFloat() / totalEntries.toFloat()).coerceIn(0f, 1f)
                        } else {
                            -1f
                        }
                    val msg =
                        if (totalEntries != null && totalEntries > 0) {
                            "Unzipping... ($processedEntries/$totalEntries)"
                        } else {
                            "Unzipping..."
                        }
                    ToolProgressBus.update(tool.name, progress, msg)
                    zipEntry = zis.nextEntry
                }
            }

            ToolProgressBus.update(tool.name, 1f, "Unzip completed")
            return ToolResult(
                toolName = tool.name,
                success = true,
                result =
                FileOperationData(
                    operation = "unzip",
                    path = zipPath,
                    successful = true,
                    details =
                    "Successfully extracted $zipPath to $destPath"
                ),
                error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error extracting zip file", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error extracting zip file: ${e.message}"
            )
        } finally {
            ToolProgressBus.clear()
        }
    }

    /** Create a file by delegating to apply_file with type=create */
    open suspend fun createFile(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "create_mode" }) return executeLocalManagerTool(tool)
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val newContent = tool.parameters.find { it.name == "new" }?.value ?: ""

        val applyResult = applyFile(
            AITool(
                name = "apply_file",
                parameters = listOfNotNull(
                    ToolParameter("path", path),
                    ToolParameter("type", "create"),
                    ToolParameter("diffMode", tool.parameters.find { it.name == "diffMode" }?.value ?: "summary"),
                    ToolParameter("new", newContent),
                    environment?.takeIf { it.isNotBlank() }?.let { ToolParameter("environment", it) }
                )
            )
        ).last()

        return wrapApplyFileResult(tool.name, applyResult)
    }

    /** Edit a file by delegating to apply_file with type=replace */
    open suspend fun editFile(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val oldContent = tool.parameters.find { it.name == "old" }?.value ?: ""
        val newContent = tool.parameters.find { it.name == "new" }?.value ?: ""

        val applyResult = applyFile(
            AITool(
                name = "apply_file",
                parameters = listOfNotNull(
                    ToolParameter("path", path),
                    ToolParameter("type", "replace"),
                    ToolParameter("diffMode", tool.parameters.find { it.name == "diffMode" }?.value ?: "summary"),
                    ToolParameter("old", oldContent),
                    ToolParameter("new", newContent),
                    environment?.takeIf { it.isNotBlank() }?.let { ToolParameter("environment", it) }
                )
            )
        ).last()

        return wrapApplyFileResult(tool.name, applyResult)
    }

    private fun wrapApplyFileResult(toolName: String, applyResult: ToolResult): ToolResult {
        return applyResult.copy(toolName = toolName)
    }

    /**
     * 智能应用文件绑定，将AI生成的代码与原始文件内容智能合并 该工具会读取原始文件内容，应用AI生成的代码（通常包含//existing code标记）， 然后将合并后的内容写回文件
     */
    open fun applyFile(tool: AITool): Flow<ToolResult> = flow {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val typeParam = tool.parameters.find { it.name == "type" }?.value
        val oldParam = tool.parameters.find { it.name == "old" }?.value
        val newParam = tool.parameters.find { it.name == "new" }?.value
        ToolProgressBus.update(tool.name, 0f, "Preparing...")
        try {
            val diffMode = FileToolResponsePolicy.mode(tool.parameters.find { it.name == "diffMode" }?.value)
            val invalidPath = when {
                isSafEnvironment(environment) -> null
                isLinuxEnvironment(environment) -> PathValidator.validateLinuxPath(path, tool.name)
                else -> PathValidator.validateAndroidPath(path, tool.name)
            }
            invalidPath?.let {
                emit(it)
                return@flow
            }

            if (path.isBlank()) {
                emit(
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation = "apply",
                            path = "",
                            successful = false,
                            details = "Path parameter is required"
                        ),
                        error = "Path parameter is required"
                    )
                )
                return@flow
            }

            val operationType = typeParam?.trim()?.lowercase()
            if (operationType.isNullOrBlank()) {
                emit(
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                            FileOperationData(
                                operation = "apply",
                                path = path,
                                successful = false,
                                details = "Type parameter is required (replace | delete | create | overwrite)"
                            ),
                        error = "Type parameter is required (replace | delete | create | overwrite)"
                    )
                )
                return@flow
            }

            ToolProgressBus.update(tool.name, 0.05f, "Checking file...")
            val fileExistsResult =
                fileExists(
                    AITool(
                        name = "file_exists", parameters = listOf(
                            ToolParameter("path", path),
                            ToolParameter("environment", environment ?: "")
                        )
                    )
                )

            // 查询失败不能被当成不存在，否则权限/传输错误会转成意外创建或覆盖。
            if (!fileExistsResult.success || fileExistsResult.result !is FileExistsData) {
                emit(fileExistsResult.copy(toolName = tool.name, success = false,
                    error = fileExistsResult.error ?: "Unable to determine whether the file exists"))
                return@flow
            }
            if (!fileExistsResult.result.exists) {
                if (operationType != "create") {
                    emit(
                        ToolResult(
                            toolName = tool.name,
                            success = false,
                            result =
                                FileOperationData(
                                    operation = "apply",
                                    path = path,
                                    successful = false,
                                    details = "File does not exist. Use type=create with 'new' to create it."
                                ),
                            error = "File does not exist. Use type=create with 'new' to create it."
                        )
                    )
                    return@flow
                }

                val newContent = newParam ?: ""
                if (newParam == null) {
                    emit(
                        ToolResult(
                            toolName = tool.name,
                            success = false,
                            result =
                                FileOperationData(
                                    operation = "create",
                                    env = environment.orEmpty().trim().ifBlank { "android" },
                                    path = path,
                                    successful = false,
                                    details = "Parameter 'new' is required for type=create"
                                ),
                            error = "Parameter 'new' is required for type=create"
                        )
                    )
                    return@flow
                }

                ToolProgressBus.update(tool.name, 0.4f, "Creating file...")
                AppLogger.d(TAG, "File does not exist. Creating new file '$path'...")

                val diffContent = if (diffMode == "full") withContext(Dispatchers.Default) {
                    FileBindingService(context).generateUnifiedDiff("", newContent)
                } else null
                val contentSummary = withContext(Dispatchers.Default) { FileToolResponsePolicy.summary(newContent, path) }

                val writeResult =
                    writeFile(
                        AITool(
                            name = "write_file",
                            parameters =
                                listOf(
                                    ToolParameter("path", path),
                                    ToolParameter("content", newContent),
                                    ToolParameter("create_only", "true"),
                                    ToolParameter("environment", environment ?: "")
                                )
                        )
                    )

                if (writeResult.success) {
                    ToolProgressBus.update(tool.name, 1f, "Completed")
                    emit(
                        ToolResult(
                            toolName = tool.name,
                            success = true,
                            result =
                                FileApplyResultData(
                                    operation =
                                        FileOperationData(
                                            operation = "create",
                                            env = environment.orEmpty().trim().ifBlank { "android" },
                                            path = path,
                                            successful = true,
                                            details = "Successfully created new file: $path"
                                        ),
                                    aiDiffInstructions = "",
                                    diffContent = diffContent,
                                    summary = contentSummary,
                                )
                        )
                    )
                } else {
                    emit(
                        ToolResult(
                            toolName = tool.name,
                            success = false,
                            result =
                                FileOperationData(
                                    operation = "create",
                                    env = environment.orEmpty().trim().ifBlank { "android" },
                                    path = path,
                                    successful = false,
                                    details = "Failed to create new file: ${writeResult.error}"
                                ),
                            error = "Failed to create new file: ${writeResult.error}"
                        )
                    )
                }
                return@flow
            }

            if (operationType == "create") {
                val errorMsg =
                    "File already exists. Use type=replace for a targeted edit or type=overwrite with the complete 'new' content. Do not delete the original file first."
                emit(
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                            FileOperationData(
                                operation = "apply",
                                env = environment.orEmpty().trim().ifBlank { "android" },
                                path = path,
                                successful = false,
                                details = errorMsg
                            ),
                        error = errorMsg
                    )
                )
                return@flow
            }

            ToolProgressBus.update(tool.name, 0.15f, "Reading file...")
            val readResult =
                readFileFull(
                    AITool(
                        name = "read_file_full", parameters = listOf(
                            ToolParameter("path", path),
                            ToolParameter("environment", environment ?: "")
                        )
                    )
                )

            if (!readResult.success) {
                emit(
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation = "apply",
                            env = environment.orEmpty().trim().ifBlank { "android" },
                            path = path,
                            successful = false,
                            details =
                            "Failed to read original file: ${readResult.error}"
                        ),
                        error = "Failed to read original file: ${readResult.error}"
                    )
                )
                return@flow
            }

            val originalContent = (readResult.result as? FileContentData)?.content
                ?: error("File read did not return editable text")

            if (operationType == "overwrite") {
                requireNotNull(newParam) { "Parameter 'new' is required for type=overwrite (empty content is allowed)" }
                // 可选完整 old 是乐观并发检查，不做模糊匹配；避免覆盖模型读取后的修改。
                require(oldParam == null || oldParam == originalContent) {
                    "File changed since it was read; read it again before overwriting"
                }
            }

            val editOperations =
                when (operationType) {
                    "overwrite" -> emptyList()
                    "replace" -> {
                        val oldContent = oldParam ?: ""
                        val newContent = newParam ?: ""
                        if (oldContent.isBlank() || newContent.isBlank()) {
                            emit(
                                ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result =
                                        FileOperationData(
                                            operation = "apply",
                                            env = environment.orEmpty().trim().ifBlank { "android" },
                                            path = path,
                                            successful = false,
                                            details = "Both 'old' and 'new' are required for type=replace"
                                        ),
                                    error = "Both 'old' and 'new' are required for type=replace"
                                )
                            )
                            return@flow
                        }
                        listOf(
                            FileBindingService.StructuredEditOperation(
                                action = FileBindingService.StructuredEditAction.REPLACE,
                                oldContent = oldContent,
                                newContent = newContent
                            )
                        )
                    }
                    "delete" -> {
                        val oldContent = oldParam ?: ""
                        if (oldContent.isBlank()) {
                            emit(
                                ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result =
                                        FileOperationData(
                                            operation = "apply",
                                            env = environment.orEmpty().trim().ifBlank { "android" },
                                            path = path,
                                            successful = false,
                                            details = "Parameter 'old' is required for type=delete"
                                        ),
                                    error = "Parameter 'old' is required for type=delete"
                                )
                            )
                            return@flow
                        }
                        listOf(
                            FileBindingService.StructuredEditOperation(
                                action = FileBindingService.StructuredEditAction.DELETE,
                                oldContent = oldContent
                            )
                        )
                    }
                    else -> {
                        emit(
                            ToolResult(
                                toolName = tool.name,
                                success = false,
                                result =
                                    FileOperationData(
                                        operation = "apply",
                                        env = environment.orEmpty().trim().ifBlank { "android" },
                                        path = path,
                                        successful = false,
                                        details = "Unsupported type: $operationType (expected replace | delete | create | overwrite)"
                                    ),
                                error = "Unsupported type: $operationType (expected replace | delete | create | overwrite)"
                            )
                        )
                        return@flow
                    }
                }

            ToolProgressBus.update(tool.name, 0.2f, "Applying patch...")
            val lastEmitMs = java.util.concurrent.atomic.AtomicLong(0L)
            val bindingResult = if (operationType == "overwrite") {
                newParam!! to ""
            } else {
                EnhancedAIService.applyFileBindingOperations(context, originalContent, editOperations) { p, msg ->
                    val now = System.currentTimeMillis()
                    val last = lastEmitMs.get()
                    if (now - last < 200L) return@applyFileBindingOperations
                    if (!lastEmitMs.compareAndSet(last, now)) return@applyFileBindingOperations

                    val mapped = (0.2f + 0.6f * p).coerceIn(0f, 0.99f)
                    ToolProgressBus.update(tool.name, mapped, msg)
                }
            }
            val mergedContent = bindingResult.first
            val aiInstructions = bindingResult.second

            if (aiInstructions.startsWith("Error", ignoreCase = true)) {
                AppLogger.e(TAG, "File binding failed: $aiInstructions")
                emit(
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation = "apply",
                            env = environment.orEmpty().trim().ifBlank { "android" },
                            path = path,
                            successful = false,
                            details = "File binding failed: $aiInstructions"
                        ),
                        error = aiInstructions
                    )
                )
                return@flow
            }

            // 所有可能失败的差异计算在写入前完成；不能已覆盖磁盘后因 UI diff 失败报“未写入”。
            val diffContent = withContext(Dispatchers.Default) {
                if (diffMode == "none") null else FileToolResponsePolicy.diff(
                    FileBindingService(context).generateUnifiedDiff(originalContent, mergedContent, fullReplacement = operationType == "overwrite"), diffMode)
            }
            val contentSummary = withContext(Dispatchers.Default) { FileToolResponsePolicy.summary(mergedContent, path) }
            ToolProgressBus.update(tool.name, 0.85f, "Writing file...")
            val writeResult =
                writeFile(
                    AITool(
                        name = "write_file",
                        parameters =
                        listOf(
                            ToolParameter("path", path),
                            ToolParameter("content", mergedContent),
                            ToolParameter("expected_content", originalContent),
                            ToolParameter("append", "false"),
                            ToolParameter("environment", environment ?: "")
                        )
                    )
                )

            if (!writeResult.success) {
                emit(
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation = "apply",
                            env = environment.orEmpty().trim().ifBlank { "android" },
                            path = path,
                            successful = false,
                            details =
                            "Failed to write merged content: ${writeResult.error}"
                        ),
                        error = "Failed to write merged content: ${writeResult.error}"
                    )
                )
                return@flow
            }

            val operationData =
                FileOperationData(
                    operation = "apply",
                    env = environment.orEmpty().trim().ifBlank { "android" },
                    path = path,
                    successful = true,
                    details = "Successfully applied AI code to file: $path"
                )

            ToolProgressBus.update(tool.name, 1f, "Completed")

            emit(
                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                    FileApplyResultData(
                        operation = operationData,
                        aiDiffInstructions = if (diffMode == "full") aiInstructions else "",
                        diffContent = diffContent,
                        summary = contentSummary,
                    ),
                    error = ""
                )
            )
        } finally {
            ToolProgressBus.clear()
        }
    }
        .catch { e ->
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Error applying file binding", e)
            val path = tool.parameters.find { it.name == "path" }?.value ?: "unknown"
            emit(
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "apply",
                        env = tool.parameters.find { it.name == "environment" }?.value.orEmpty().trim().ifBlank { "android" },
                        path = path,
                        successful = false,
                        details = "Error applying file binding: ${e.message}"
                    ),
                    error = "Error applying file binding: ${e.message}"
                )
            )
        }

        .flowOn(Dispatchers.IO)

    /** Download file from URL */
    open suspend fun downloadFile(tool: AITool): ToolResult {
        val urlParam = tool.parameters.find { it.name == "url" }?.value ?: ""
        val visitKey = tool.parameters.find { it.name == "visit_key" }?.value ?: ""
        val linkNumberStr = tool.parameters.find { it.name == "link_number" }?.value
        val imageNumberStr = tool.parameters.find { it.name == "image_number" }?.value

        val destPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        val headersParam = tool.parameters.find { it.name == "headers" }?.value
        val scriptPackageName =
            tool.parameters
                .find { it.name == KiyoriScriptNetworkCallIdentity.INTERNAL_PACKAGE_PARAMETER }
                ?.value
                ?.trim()
                ?.ifBlank { null }
        val environment = tool.parameters.find { it.name == "environment" }?.value
        PathValidator.validateAndroidPath(destPath, tool.name, "destination")?.let { return it }

        val actualDestPath = PathMapper.resolvePath(context, destPath, environment)

        fun parseHeaders(headersJson: String?): Map<String, String> {
            if (headersJson.isNullOrBlank()) return emptyMap()
            return try {
                val result = mutableMapOf<String, String>()
                val jsonObj = JSONObject(headersJson)
                val keys = jsonObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    result[key] = jsonObj.getString(key)
                }
                result
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                emptyMap()
            }
        }

        fun parseIndex(raw: String?): Int? {
            val v = raw?.trim().orEmpty()
            if (v.isEmpty()) return null
            return v.toIntOrNull()
        }

        var resolvedUrl = urlParam

        if (resolvedUrl.isBlank()) {
            val linkNumber = parseIndex(linkNumberStr)
            val imageNumber = parseIndex(imageNumberStr)
            if (visitKey.isBlank() || (linkNumber == null && imageNumber == null)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "download",
                        path = destPath,
                        successful = false,
                        details = "Either url or (visit_key + link_number/image_number) is required"
                    ),
                    error = "Either url or (visit_key + link_number/image_number) is required"
                )
            }

            val cached = StandardWebVisitTool.getCachedVisitResult(visitKey)
            if (cached == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "download",
                        path = destPath,
                        successful = false,
                        details = "Invalid visit key."
                    ),
                    error = "Invalid visit key."
                )
            }

            resolvedUrl =
                when {
                    linkNumber != null -> cached.links.getOrNull(linkNumber - 1)?.url
                    else -> cached.imageLinks.getOrNull(imageNumber!! - 1)
                } ?: ""

            if (resolvedUrl.isBlank()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "download",
                        path = destPath,
                        successful = false,
                        details = "Index out of bounds."
                    ),
                    error = "Index out of bounds."
                )
            }
        }

        if (resolvedUrl.isBlank() || destPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "download",
                    path = destPath,
                    successful = false,
                    details =
                    "URL and destination parameters are required"
                ),
                error = "URL and destination parameters are required"
            )
        }

        // Validate URL format
        if (!resolvedUrl.startsWith("http://") && !resolvedUrl.startsWith("https://")) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "download",
                    path = destPath,
                    successful = false,
                    details = "URL must start with http:// or https://"
                ),
                error = "URL must start with http:// or https://"
            )
        }

        return try {
            val destFile = File(actualDestPath)

            fun formatSize(bytes: Long): String {
                return when {
                    bytes > 1024 * 1024 -> String.format(java.util.Locale.getDefault(), "%.2f MB", bytes / (1024.0 * 1024.0))
                    bytes > 1024 -> String.format(java.util.Locale.getDefault(), "%.2f KB", bytes / 1024.0)
                    else -> "$bytes bytes"
                }
            }

            ToolProgressBus.update(tool.name, 0f, "Connecting...")
            try {
                val destParent = destFile.parentFile
                if (destParent != null && !destParent.exists()) {
                    destParent.mkdirs()
                }

                val lastEmitMs = java.util.concurrent.atomic.AtomicLong(0L)
                val headers = parseHeaders(headersParam)
                if (scriptPackageName != null) {
                    return downloadScriptNetworkFile(
                        toolName = tool.name,
                        scriptPackageName = scriptPackageName,
                        resolvedUrl = resolvedUrl,
                        destPath = destPath,
                        destFile = destFile,
                        headers = headers,
                        formatSize = ::formatSize,
                    )
                }
                val downloadConnectionFactory =
                    KiyoriNetworkProxyManager.getInstance(context)
                        .connectionFactoryBlocking(KiyoriNetworkModule.AI_TOOLS)
                HttpMultiPartDownloader.download(
                    url = resolvedUrl,
                    dest = destFile,
                    headers = headers,
                    connectionFactory = downloadConnectionFactory,
                    threadCount = 4,
                ) { downloaded, total ->
                    val now = System.currentTimeMillis()
                    val last = lastEmitMs.get()
                    if (now - last < 200L) return@download
                    if (!lastEmitMs.compareAndSet(last, now)) return@download

                    val p = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else -1f
                    val msg =
                        if (total > 0L) {
                            val percent = ((downloaded.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 99)
                            "Downloading... $percent% (${formatSize(downloaded)}/${formatSize(total)})"
                        } else {
                            "Downloading... ${formatSize(downloaded)}"
                        }
                    ToolProgressBus.update(tool.name, p, msg)
                }
                ToolProgressBus.update(tool.name, 1f, "Completed")

                if (destFile.exists()) {
                    val fileSize = destFile.length()
                    val formattedSize = formatSize(fileSize)
                    return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                        FileOperationData(
                            operation = "download",
                            path = destPath,
                            successful = true,
                            details =
                            "File downloaded successfully: $resolvedUrl -> $destPath (file size: $formattedSize)"
                        ),
                        error = ""
                    )
                } else {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                        FileOperationData(
                            operation = "download",
                            path = destPath,
                            successful = false,
                            details =
                            "Download completed but file was not created"
                        ),
                        error = "Download completed but file was not created"
                    )
                }
            } finally {
                ToolProgressBus.clear()
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error downloading file", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "download",
                    path = destPath,
                    successful = false,
                    details = "Error downloading file: ${e.message}"
                ),
                error = "Error downloading file: ${e.message}"
            )
        }
    }

    private suspend fun downloadScriptNetworkFile(
        toolName: String,
        scriptPackageName: String,
        resolvedUrl: String,
        destPath: String,
        destFile: File,
        headers: Map<String, String>,
        formatSize: (Long) -> String,
    ): ToolResult {
        val parent = destFile.parentFile
            ?: throw IllegalArgumentException("Download destination must have a parent directory")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Unable to create the download destination directory")
        }
        val temporary = parent.resolve(".${destFile.name}.kiyori-${UUID.randomUUID()}.part")
        val builder =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
        KiyoriNetworkProxyManager.getInstance(context)
            .applyRoute(
                builder = builder,
                module = KiyoriNetworkModule.SCRIPTS,
                scriptPackageName = scriptPackageName,
                mapFailures = true,
            )
        val requestBuilder =
            Request.Builder()
                .url(resolvedUrl)
                .header("User-Agent", "Kiyori-Script-Download/1")
        headers.forEach { (name, value) -> requestBuilder.header(name, value) }

        try {
            builder.build().newCall(requestBuilder.get().build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw KiyoriNetworkException(
                        KiyoriNetworkErrorCode.HTTP_FAILED,
                        "Script download returned HTTP ${response.code}.",
                    )
                }
                val body = response.body

                val total = body.contentLength()
                var downloaded = 0L
                var lastProgressAt = 0L
                body.byteStream().buffered().use { input ->
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastProgressAt >= 200L) {
                                lastProgressAt = now
                                val progress =
                                    if (total > 0L) {
                                        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        -1f
                                    }
                                ToolProgressBus.update(
                                    toolName,
                                    progress,
                                    if (total > 0L) {
                                        "Downloading... ${formatSize(downloaded)}/${formatSize(total)}"
                                    } else {
                                        "Downloading... ${formatSize(downloaded)}"
                                    },
                                )
                            }
                        }
                    }
                }
            }
            Files.move(
                temporary.toPath(),
                destFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            ToolProgressBus.update(toolName, 1f, "Completed")
            return ToolResult(
                toolName = toolName,
                success = true,
                result =
                    FileOperationData(
                        operation = "download",
                        path = destPath,
                        successful = true,
                        details =
                            "File downloaded successfully: $resolvedUrl -> $destPath " +
                                "(file size: ${formatSize(destFile.length())})",
                    ),
                error = "",
            )
        } finally {
            if (temporary.exists() && !temporary.delete()) {
                AppLogger.w(TAG, "Unable to delete incomplete script download: ${temporary.name}")
            }
            ToolProgressBus.clear()
        }
    }

    /** Open file with system default app */
    open suspend fun openFile(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.openFile(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "open",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val file = File(path)
            if (!file.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "open",
                        env = "android",
                        path = path,
                        successful = false,
                        details = "File does not exist: $path"
                    ),
                    error = "File does not exist: $path"
                )
            }

            val uri = com.kiyori.platform.storage.FileProviderShareGuard.getGuardedUriForFile(context, file)
            val mimeType =
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension)
                    ?: "*/*"

            val intent =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

            context.startActivity(intent)

            ToolResult(
                toolName = tool.name,
                success = true,
                result =
                FileOperationData(
                    operation = "open",
                    env = "android",
                    path = path,
                    successful = true,
                    details = "Request to open file sent to system: $path"
                ),
                error = ""
            )
        } catch (e: ActivityNotFoundException) {
            AppLogger.e(TAG, "No activity found to handle opening file: $path", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "open",
                    env = "android",
                    path = path,
                    successful = false,
                    details = "No application found to open this file type."
                ),
                error = "No application found to open this file type."
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error opening file", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "open",
                    env = "android",
                    path = path,
                    successful = false,
                    details = "Error opening file: ${e.message}"
                ),
                error = "Error opening file: ${e.message}"
            )
        }
    }

    /** native ripgrep 搜索；Linux 路径必须先按当前文件系统解析，结果再还原。 */
    open suspend fun grepCode(tool: AITool): ToolResult {
        val environment = codeSearchEnvironment(tool)
        return if (isLinuxEnvironment(environment)) linuxTools.grepCode(tool) else
            codeSearchTools.grepCode(tool, environment)
    }

    open suspend fun grepContext(tool: AITool): ToolResult {
        val environment = codeSearchEnvironment(tool)
        return if (isLinuxEnvironment(environment)) linuxTools.grepContext(tool) else
            codeSearchTools.grepContext(tool, environment)
    }

    private fun codeSearchEnvironment(tool: AITool): String =
        tool.parameters.firstOrNull { it.name == "environment" }?.value.orEmpty().trim().lowercase().ifEmpty { "android" }

    /** Share file via system share dialog */
    open suspend fun shareFile(tool: AITool): ToolResult {
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val title = tool.parameters.find { it.name == "title" }?.value ?: "Share File"

        // 如果是Linux环境，委托给LinuxFileSystemTools
        if (isLinuxEnvironment(environment)) {
            return linuxTools.shareFile(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (path.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "share",
                    path = "",
                    successful = false,
                    details = "Path parameter is required"
                ),
                error = "Path parameter is required"
            )
        }

        return try {
            val file = File(path)
            if (!file.exists()) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                    FileOperationData(
                        operation = "share",
                        env = "android",
                        path = path,
                        successful = false,
                        details = "File does not exist: $path"
                    ),
                    error = "File does not exist: $path"
                )
            }

            val uri = com.kiyori.platform.storage.FileProviderShareGuard.getGuardedUriForFile(context, file)
            val mimeType =
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension)
                    ?: "*/*"

            val intent =
                Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

            val chooser =
                Intent.createChooser(intent, title).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            context.startActivity(chooser)

            ToolResult(
                toolName = tool.name,
                success = true,
                result =
                FileOperationData(
                    operation = "share",
                    env = "android",
                    path = path,
                    successful = true,
                    details = "Share dialog for file opened: $path"
                ),
                error = ""
            )
        } catch (e: ActivityNotFoundException) {
            AppLogger.e(TAG, "No activity found to handle sharing file: $path", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "share",
                    env = "android",
                    path = path,
                    successful = false,
                    details = "No application found to share this file type."
                ),
                error = "No application found to share this file type."
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error sharing file", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result =
                FileOperationData(
                    operation = "share",
                    env = "android",
                    path = path,
                    successful = false,
                    details = "Error sharing file: ${e.message}"
                ),
                error = "Error sharing file: ${e.message}"
            )
        }
    }
}
