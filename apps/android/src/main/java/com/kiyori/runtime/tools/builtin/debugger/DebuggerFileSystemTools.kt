package com.kiyori.runtime.tools.builtin.debugger

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.ai.assistance.operit.BuildConfig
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
import com.kiyori.platform.util.AndroidUserPathUtils
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.FileUtils
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.ToolExecutionLimits
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.runtime.tools.builtin.PathValidator
import com.kiyori.runtime.tools.builtin.accessbility.AccessibilityFileSystemTools
import com.kiyori.runtime.tools.builtin.standard.FileMediaReadPolicy
import com.kiyori.runtime.tools.builtin.standard.FileMediaReader
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import com.kiyori.runtime.tools.system.ShizukuAuthorizer
import com.kiyori.runtime.tools.system.shell.ShellCommandDiagnostics
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.exp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 调试者级别的文件系统工具，继承无障碍版本 */
open class DebuggerFileSystemTools(context: Context) : AccessibilityFileSystemTools(context) {
    companion object {
        private const val TAG = "DebuggerFileSystemTools"
        private const val SYMLINK_CHECK_CHUNK_SIZE = 64
        private val MULTIPLE_SLASHES = Regex("/+")
        // Android 11+ Scoped Storage 对 Android/data 与 Android/obb 会静默过滤 Java File.listFiles() 结果，
        // 即使持有 MANAGE_EXTERNAL_STORAGE 也必须交由 Shizuku / Root 读取。
        private val SCOPED_STORAGE_RESTRICTED_REGEX = Regex(
            "^(/sdcard|/storage/emulated/[^/]+|/storage/[^/]+|/mnt/(?:user/\\d+/emulated/\\d+|pass_through/\\d+/emulated/\\d+|runtime/(?:default|read|write|full)/emulated/\\d+))/android/(?:data|obb)(?:/.*)?$",
            RegexOption.IGNORE_CASE,
        )
        private val EXTERNAL_SHARED_STORAGE_REGEX = Regex(
            "^(/sdcard(?:/.*)?|/storage/emulated/[^/]+(?:/.*)?|/storage/(?!emulated(?:/|$)|self(?:/|$))[^/]+(?:/.*)?)$",
        )
        // Toybox / Android ls -lan 格式：支持 SELinux/ACL 标记（./+）、设备号（major, minor）与可选秒/时区，
        // 时间与文件名之间严格使用单个空格分隔，完整保留文件名首尾及连续空格。
        private val ISO_LISTING_REGEX = Regex(
            """^([\-dlcbps][\w\-]{9}[.+]?)\s+\d+\s+\S+\s+\S+\s+(?:(\d+)|\d+,\s*\d+)\s+(\d{4}-\d{2}-\d{2})\s+(\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:\s+[+\-]\d{4})?) (.+)$""",
        )
        // BusyBox / GNU ls -lan 格式：MMM dd HH:mm 或 MMM dd YYYY。
        private val POSIX_LISTING_REGEX = Regex(
            """^([\-dlcbps][\w\-]{9}[.+]?)\s+\d+\s+\S+\s+\S+\s+(?:(\d+)|\d+,\s*\d+)\s+([A-Z][a-z]{2}\s+\d{1,2}\s+(?:\d{2}:\d{2}|\d{4})) (.+)$""",
        )

        internal fun isOperitInternalPath(path: String): Boolean {
            val normalizedPath = path.trim()
            val appPackage = BuildConfig.APPLICATION_ID
            return listOf("/data/data/$appPackage", AndroidUserPathUtils.currentUserPackageDataPath(appPackage)).any { own ->
                normalizedPath == own || normalizedPath.startsWith("$own/")
            }
        }

        private fun normalizeRoutingPath(path: String): String {
            val collapsed = MULTIPLE_SLASHES.replace(path.trim(), "/")
            return if (collapsed.length > 1) collapsed.trimEnd('/') else collapsed
        }

        internal fun isScopedStorageRestrictedPath(path: String): Boolean {
            val normalized = normalizeRoutingPath(path)
            return SCOPED_STORAGE_RESTRICTED_REGEX.matches(normalized)
        }

        /**
         * 普通共享存储（非 Android/data 与 Android/obb）优先用应用自身 File API 直接列目录：
         * 避免 Shizuku 与应用 FUSE 挂载命名空间不一致、保留毫秒时间与原始 UTF-8/空格文件名并消除 Shell 开销；
         * 若应用自身无权读取再继续走 Shizuku / Root。
         */
        internal fun shouldPreferDirectLocalListing(path: String): Boolean {
            val normalized = normalizeRoutingPath(path)
            if (isScopedStorageRestrictedPath(normalized)) return false
            return EXTERNAL_SHARED_STORAGE_REGEX.matches(normalized)
        }

        /**
         * Toybox ls -lan 在目录本身 opendir 成功但个别子项因 SELinux 拒绝 lstat 时会返回退出码 1，
         * 同时仍在 stdout 输出其余可读条目（及 total / . / ..）。此时必须保留已列出的目录内容，
         * 不能因为单个受限子项把整个目录（如 /、/proc、/sys、/vendor）判成不可读。
         */
        internal fun hasDirectoryListingOutput(
            stdout: String,
            parsedEntries: List<DirectoryListingData.FileEntry>,
        ): Boolean {
            if (parsedEntries.isNotEmpty()) return true
            return stdout.lineSequence().any { raw ->
                val line = raw.removeSuffix("\r")
                line.startsWith("total ") ||
                    line.endsWith(" .") ||
                    line.endsWith(" ..")
            }
        }

        internal fun parseListingLines(
            output: String,
            nowMillis: Long = System.currentTimeMillis(),
        ): List<DirectoryListingData.FileEntry> {
            val lines = output.split('\n').map { it.removeSuffix("\r") }
            val entries = mutableListOf<DirectoryListingData.FileEntry>()

            val isoMinuteFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            val isoSecondFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            val posixYearFormat = SimpleDateFormat("MMM d yyyy", Locale.US)
            val posixTimeFormat = SimpleDateFormat("MMM d HH:mm yyyy", Locale.US)
            val currentYear = Calendar.getInstance().apply { timeInMillis = nowMillis }.get(Calendar.YEAR)

            for (line in lines) {
                if (line.isBlank()) continue
                if (line.startsWith("total ") || line == "total") continue
                // Toybox 对 lstat 被 SELinux 拒绝的条目会输出 "?--------- ? ? ? ? ? name"，跳过不可 stat 占位行。
                if (line.startsWith("?")) continue

                val isoMatch = ISO_LISTING_REGEX.find(line)
                if (isoMatch != null) {
                    val permissions = isoMatch.groupValues[1]
                    val size = isoMatch.groupValues[2].toLongOrNull() ?: 0L
                    val date = isoMatch.groupValues[3]
                    val timeRaw = isoMatch.groupValues[4]
                    var name = isoMatch.groupValues[5]
                    val isDirectory = permissions.startsWith("d")
                    val isSymlink = permissions.startsWith("l")

                    if (isSymlink && name.contains(" -> ")) {
                        name = name.substringBefore(" -> ")
                    }
                    if (name == "." || name == "..") continue

                    val cleanTime = timeRaw.substringBefore(' ').substringBefore('.')
                    val epochMillis = try {
                        val parsed = if (cleanTime.count { it == ':' } >= 2) {
                            isoSecondFormat.parse("$date $cleanTime")
                        } else {
                            isoMinuteFormat.parse("$date $cleanTime")
                        }
                        parsed?.time ?: 0L
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        0L
                    }

                    entries.add(
                        DirectoryListingData.FileEntry(
                            name = name,
                            isDirectory = isDirectory,
                            size = size,
                            permissions = permissions,
                            lastModified = epochMillis.toString(),
                            lastModifiedEpochMillis = epochMillis.takeIf { it > 0L },
                        ),
                    )
                    continue
                }

                val posixMatch = POSIX_LISTING_REGEX.find(line)
                if (posixMatch != null) {
                    val permissions = posixMatch.groupValues[1]
                    val size = posixMatch.groupValues[2].toLongOrNull() ?: 0L
                    val dateToken = posixMatch.groupValues[3].replace(Regex("\\s+"), " ").trim()
                    var name = posixMatch.groupValues[4]
                    val isDirectory = permissions.startsWith("d")
                    val isSymlink = permissions.startsWith("l")

                    if (isSymlink && name.contains(" -> ")) {
                        name = name.substringBefore(" -> ")
                    }
                    if (name == "." || name == "..") continue

                    val epochMillis = try {
                        if (dateToken.contains(':')) {
                            var parsed = posixTimeFormat.parse("$dateToken $currentYear")?.time ?: 0L
                            if (parsed > nowMillis + 86_400_000L) {
                                parsed = posixTimeFormat.parse("$dateToken ${currentYear - 1}")?.time ?: parsed
                            }
                            parsed
                        } else {
                            posixYearFormat.parse(dateToken)?.time ?: 0L
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        0L
                    }

                    entries.add(
                        DirectoryListingData.FileEntry(
                            name = name,
                            isDirectory = isDirectory,
                            size = size,
                            permissions = permissions,
                            lastModified = epochMillis.toString(),
                            lastModifiedEpochMillis = epochMillis.takeIf { it > 0L },
                        ),
                    )
                    continue
                }
            }

            return entries
        }

        internal fun formatListingIdentityLabel(
            privileged: Boolean,
            effectiveLevel: AndroidPermissionLevel,
            shizukuUid: Int?,
        ): String = when {
            effectiveLevel == AndroidPermissionLevel.ROOT -> "Root (UID 0)"
            privileged && shizukuUid == 0 -> "Shizuku Root (UID 0)"
            privileged && shizukuUid == 2000 -> "Shizuku ADB (UID 2000)"
            privileged -> "Shizuku / Root"
            else -> "当前配置身份"
        }
    }
    
    /**
     * 判断路径是否为Operit应用的内部存储路径
     * 仅针对 Operit 应用自身数据目录路径返回true
     */
    protected fun isOperitInternalPath(path: String): Boolean {
        return Companion.isOperitInternalPath(path)
    }

    private fun shQuote(value: String): String {
        return "'" + value.replace("'", "'\"'\"'") + "'"
    }

    private fun smoothProgress(count: Int, scale: Float): Float {
        if (count <= 0) return 0f
        return (1f - exp(-count / scale)).coerceIn(0f, 0.99f)
    }

    private fun updateProgressFloor(progressFloor: AtomicInteger, candidate: Int) {
        while (true) {
            val old = progressFloor.get()
            if (candidate <= old) return
            if (progressFloor.compareAndSet(old, candidate)) return
        }
    }

    /** List files in a directory */
    override suspend fun listFiles(tool: AITool): ToolResult {
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.listFiles(tool)
        }
        if (isSafEnvironment(environment)) {
            return super.listFiles(tool)
        }

        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        
        // 如果是Operit内部存储路径，使用super（AccessibilityFileSystemTools）的高权限方法
        if (isOperitInternalPath(path)) {
            return super.listFiles(tool)
        }

        if (path.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path parameter is required"
            )
        }

        // 普通共享存储目录优先尝试应用自身 File API，避免 Shizuku FUSE 命名空间差异、保留完整毫秒时间与精确文件名；
        // 若应用无权读取（返回 null）再走 Shizuku / Root。
        if (shouldPreferDirectLocalListing(path)) {
            val directCanRead = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(path)
                    dir.exists() && dir.isDirectory && dir.listFiles() != null
                }.getOrElse { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    false
                }
            }
            if (directCanRead) {
                val directResult = super.listFiles(tool)
                if (directResult.success) {
                    return directResult
                }
            }
        }

        return try {
            // 确保目录路径末尾有斜杠
            val normalizedPath = if (path.endsWith("/")) path else "$path/"

            AppLogger.d(
                TAG,
                "Using ls -lan command for path (${ShellCommandDiagnostics.describe(normalizedPath)})",
            )
            // 使用 C.UTF-8 保持 POSIX 日期格式并完整保留中文/Unicode 文件名；引号防止路径逃逸。
            val command = "LC_ALL=C.UTF-8 ls -lan -- ${shQuote(normalizedPath)}"
            val privileged = AndroidShellExecutor.isPrivilegedExecutionConfiguredOrAvailable()
            val listResult = if (privileged) AndroidShellExecutor.executePrivilegedShellCommand(command)
                else AndroidShellExecutor.executeShellCommand(command) // 保留显式 ADMIN 的既有执行身份。

            val parsedEntries = if (listResult.stdout.isNotBlank()) {
                parseDetailedDirectoryListing(listResult.stdout, normalizedPath)
            } else {
                emptyList()
            }

            if (listResult.success || hasDirectoryListingOutput(listResult.stdout, parsedEntries)) {
                if (!listResult.success) {
                    AppLogger.d(
                        TAG,
                        "ls -lan exited with ${listResult.exitCode} due to partial restricted entries, " +
                            "retaining ${parsedEntries.size} readable entries",
                    )
                }

                val resolvedEntries = resolveSymlinkDirectories(parsedEntries, normalizedPath, privileged)
                AppLogger.d(TAG, "Parsed ${resolvedEntries.size} entries from ls -lan output")

                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = DirectoryListingData(path, resolvedEntries),
                        error = ""
                )
            } else {
                AppLogger.w(
                    TAG,
                    "ls -lan command failed (${ShellCommandDiagnostics.describe(listResult.stderr)})",
                )

                val identityLabel = formatListingIdentityLabel(
                    privileged = privileged,
                    effectiveLevel = AndroidShellExecutor.currentEffectiveShellLevel(),
                    shizukuUid = ShizukuAuthorizer.getStatusSnapshot().uid,
                )

                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "无法读取目录（$identityLabel，退出码 ${listResult.exitCode}）：${listResult.stderr.ifBlank { "系统拒绝访问" }}"
                )
            }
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

    /** 批量解析指向目录的符号链接（如 /sdcard、/etc、/bin），仅在目录实际包含符号链接时执行。 */
    private suspend fun resolveSymlinkDirectories(
        entries: List<DirectoryListingData.FileEntry>,
        normalizedPath: String,
        privileged: Boolean,
    ): List<DirectoryListingData.FileEntry> {
        val symlinkNames = entries.filter { !it.isDirectory && it.permissions.startsWith("l") }.map { it.name }
        if (symlinkNames.isEmpty()) return entries

        val directoryTargets = HashSet<String>()
        for (chunk in symlinkNames.chunked(SYMLINK_CHECK_CHUNK_SIZE)) {
            val script = buildString {
                append("for p in")
                chunk.forEach { name -> append(' ').append(shQuote(normalizedPath + name)) }
                append("; do [ -d \"\$p\" ] && printf '%s\\n' \"\$p\"; done; true")
            }
            val checkResult = if (privileged) {
                AndroidShellExecutor.executePrivilegedShellCommand(script)
            } else {
                AndroidShellExecutor.executeShellCommand(script)
            }
            if (checkResult.stdout.isNotBlank()) {
                checkResult.stdout.split('\n').forEach { raw ->
                    val resolved = raw.removeSuffix("\r")
                    if (resolved.startsWith(normalizedPath)) {
                        directoryTargets.add(resolved.removePrefix(normalizedPath))
                    }
                }
            }
        }
        if (directoryTargets.isEmpty()) return entries

        return entries.map { entry ->
            if (!entry.isDirectory && entry.permissions.startsWith("l") && entry.name in directoryTargets) {
                entry.copy(isDirectory = true)
            } else {
                entry
            }
        }
    }

    /** Parse the output of the ls -lan command into structured data */
    protected fun parseDetailedDirectoryListing(
            output: String,
            path: String
    ): List<DirectoryListingData.FileEntry> {
        return parseListingLines(output)
    }

    /** 将八进制权限格式转换为字符串表示 (如 "rwxr-xr-x") */
    protected fun convertOctalPermToString(octalPerm: String): String {
        try {
            val permInt = octalPerm.toInt(8)
            val permChars = CharArray(9)

            // 所有者权限
            permChars[0] = if (permInt and 0x100 != 0) 'r' else '-'
            permChars[1] = if (permInt and 0x80 != 0) 'w' else '-'
            permChars[2] = if (permInt and 0x40 != 0) 'x' else '-'

            // 组权限
            permChars[3] = if (permInt and 0x20 != 0) 'r' else '-'
            permChars[4] = if (permInt and 0x10 != 0) 'w' else '-'
            permChars[5] = if (permInt and 0x8 != 0) 'x' else '-'

            // 其他用户权限
            permChars[6] = if (permInt and 0x4 != 0) 'r' else '-'
            permChars[7] = if (permInt and 0x2 != 0) 'w' else '-'
            permChars[8] = if (permInt and 0x1 != 0) 'x' else '-'

            return String(permChars)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(
                TAG,
                "Error converting octal permission (${ShellCommandDiagnostics.describe(octalPerm)})",
                e,
            )
            return "???"
        }
    }

    /** 使用当前 shell 身份读取媒体，注册完成后释放搬运文件。 */
    private suspend fun readDirectMediaWithShellAccess(
        tool: AITool,
        path: String,
        format: FileMediaReadPolicy.Format,
    ): ToolResult {
        val source = File(path)
        if (source.isFile && source.canRead()) {
            return FileMediaReader.fromFile(tool, path, format)
        }
        // shell-only 文件必须通过已选择的执行身份搬运真实字节，不能绕回 OCR 或把二进制 cat 成文本。
        val directory = requireNotNull(context.externalCacheDir) { "Shared cache is unavailable for privileged media read" }
        val temporary = File.createTempFile("direct_media_", ".${path.substringAfterLast('.', "bin")}", directory)
        try {
            val limit = FileMediaReadPolicy.MAX_TRANSFER_BYTES
            val copied = AndroidShellExecutor.executeShellCommand(
                "test -f ${shQuote(path)} && head -c ${limit + 1} ${shQuote(path)} > ${shQuote(temporary.absolutePath)}"
            )
            check(copied.success) { "Privileged media read failed" }
            require(temporary.length() in 1..limit.toLong()) { "Privileged media transfer must be between 1 byte and 20 MiB" }
            val result = FileMediaReader.fromFile(tool, temporary.absolutePath, format)
            return result.copy(result = (result.result as FileContentData).copy(path = path))
        } finally {
            if (temporary.exists() && !temporary.delete()) AppLogger.w(TAG, "Failed to remove privileged media transfer cache")
        }
    }

    override suspend fun readFileFull(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "read_mode" }) return super.readFileFull(tool)
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.readFileFull(tool)
        }
        if (isSafEnvironment(environment)) {
            return super.readFileFull(tool)
        }
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        val textOnly = tool.parameters.find { it.name == "text_only" }?.value?.toBoolean() ?: false
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        
        // 如果是Operit内部存储路径，使用super的高权限方法
        if (isOperitInternalPath(path)) {
            return super.readFileFull(tool)
        }

        if (path.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path parameter is required"
            )
        }
        
        try {
            FileMediaReadPolicy.resolve(tool, path)?.let { format ->
                return readDirectMediaWithShellAccess(tool, path, format)
            }
            // First check if the file exists using shell command
            val existsResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -f ${shQuote(path)} && echo 'exists' || echo 'not exists'"
                    )
            if (existsResult.stdout.trim() != "exists") {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "File does not exist: $path"
                )
            }

            // Check file extension
            val fileExt = path.substringAfterLast('.', "").lowercase()

            // Handle special file types by calling the parent's handler
            val specialReadResult = super.handleSpecialFileRead(tool, path, fileExt)
            if (specialReadResult != null) {
                // If the parent handled it, return its result.
                // But if it failed, we might want to fall back to shell `cat` for some types.
                 if (specialReadResult.success) {
                    return specialReadResult
                }
                 // Optional: Could add fallback logic here if superclass fails for some reason
            }

            // Check if file is text-like by reading first few bytes (if text_only is enabled)
            if (textOnly) {
                // First, get a sample of the file
                val sampleResult = AndroidShellExecutor.executeShellCommand("head -c 512 ${shQuote(path)}")
                if (!sampleResult.success) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Failed to sample file: ${sampleResult.stderr}"
                    )
                }

                // Analyze the sample bytes
                val sampleBytes = sampleResult.stdout.toByteArray()
                if (!FileUtils.isTextLike(sampleBytes)) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Skipped non-text file: $path"
                    )
                }
            }

            // For text-like files, use shell `cat` to read full content
            val result = AndroidShellExecutor.executeShellCommand("cat ${shQuote(path)}")
            if (result.success) {
                val sizeResult =
                    AndroidShellExecutor.executeShellCommand("stat -c %s ${shQuote(path)}")
                val size =
                        sizeResult.stdout.trim().toLongOrNull()
                                ?: result.stdout.length.toLong()

                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                FileContentData(
                                        path = path,
                                        content = result.stdout,
                                        size = size
                                ),
                        error = ""
                )
            } else {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Failed to read file: ${result.stderr}"
                )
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

    /** Read file content */
    override suspend fun readFile(tool: AITool): ToolResult {
        if (FileMediaReadPolicy.requested(tool)) return readFileFull(tool)
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.readFile(tool)
        }
        if (isSafEnvironment(environment)) {
            return super.readFile(tool)
        }
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        
        // 如果是Operit内部存储路径，使用super的高权限方法
        if (isOperitInternalPath(path)) {
            return super.readFile(tool)
        }

        if (path.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path parameter is required"
            )
        }

        try {
            val fileExt = path.substringAfterLast('.', "").lowercase()

            // For special types, full read then truncate text is the only way.
            if (isSpecialFileType(fileExt)) {
                val fullResult = readFileFull(tool)
                if (!fullResult.success) return fullResult

                val contentData = fullResult.result as FileContentData
                var content = contentData.content
                val isTruncated = content.length > ToolExecutionLimits.MAX_FILE_READ_BYTES
                if (isTruncated) {
                    content = content.substring(0, ToolExecutionLimits.MAX_FILE_READ_BYTES)
                }

                var contentWithLineNumbers = addLineNumbers(content)
                if (isTruncated) {
                    contentWithLineNumbers += "\n\n... (file content truncated) ..."
                }

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = FileContentData(path = path, content = contentWithLineNumbers, size = contentWithLineNumbers.length.toLong()),
                    error = ""
                )
            }

            // For text-based files, read only the beginning.
            // Check if file is text-like by analyzing a sample
            val sampleResult = AndroidShellExecutor.executeShellCommand("head -c 512 ${shQuote(path)}")
            if (sampleResult.success) {
                val sampleBytes = sampleResult.stdout.toByteArray()
                if (!FileUtils.isTextLike(sampleBytes)) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "File does not appear to be a text file. Use readFileFull tool for special file types."
                    )
                }
            }

            // Check file size to see if truncation is needed
            val sizeResult = AndroidShellExecutor.executeShellCommand("stat -c %s ${shQuote(path)}")
            val size = sizeResult.stdout.trim().toLongOrNull() ?: 0
            val truncated = size > ToolExecutionLimits.MAX_FILE_READ_BYTES

            val readCommand = "head -c ${ToolExecutionLimits.MAX_FILE_READ_BYTES} ${shQuote(path)}"
            val readResult = AndroidShellExecutor.executeShellCommand(readCommand)

            if (!readResult.success) {
                 return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Failed to read file: ${readResult.stderr}"
                )
            }

            var content = readResult.stdout
            var contentWithLineNumbers = addLineNumbers(content)
            if (truncated) {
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
    override suspend fun readFilePart(tool: AITool): ToolResult {
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.readFilePart(tool)
        }
        if (isSafEnvironment(environment)) {
            return super.readFilePart(tool)
        }
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        
        // 如果是Operit内部存储路径，使用super的高权限方法
        if (isOperitInternalPath(path)) {
            return super.readFilePart(tool)
        }
        val startLineParam = tool.parameters.find { it.name == "start_line" }?.value?.toIntOrNull() ?: 1
        val endLineParam = tool.parameters.find { it.name == "end_line" }?.value?.toIntOrNull()

        if (path.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path parameter is required"
            )
        }

        return try {
            // 0. 特殊文件类型检查
            // 如果是Word/PDF/图片等特殊文件，使用父类（StandardFileSystemTools）的逻辑处理
            // 因为Shell命令(cat/sed)无法正确解析这些二进制格式
            val fileExt = path.substringAfterLast('.', "").lowercase()
            if (isSpecialFileType(fileExt)) {
                 return super.readFilePart(tool)
            }

            // 1. Check if file exists
            val existsResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -f ${shQuote(path)} && echo 'exists' || echo 'not exists'"
                    )
            if (existsResult.stdout.trim() != "exists") {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "File does not exist: $path"
                )
            }

            // 2. Get total number of lines (sed -n '$=' counts actual lines even without a trailing newline, unlike wc -l)
            val lineCountResult = AndroidShellExecutor.executeShellCommand("sed -n '\$=' ${shQuote(path)}")
            if (!lineCountResult.success) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Failed to count lines in file: ${lineCountResult.stderr}"
                )
            }

            val totalLines = lineCountResult.stdout.trim().toIntOrNull() ?: 0

            // 3. 计算实际的行号范围（行号从1开始）
            val startLine = maxOf(1, startLineParam).coerceIn(1, maxOf(1, totalLines))
            val endLine =
                (endLineParam
                        ?: (startLine + ToolExecutionLimits.DEFAULT_FILE_READ_PART_LINES - 1))
                    .coerceIn(startLine, maxOf(1, totalLines))

            if (totalLines == 0 || startLine > endLine) {
                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                FilePartContentData(
                                        path = path,
                                        content = "",
                                        partIndex = 0, // 保留兼容性，但不再使用
                                        totalParts = 1, // 保留兼容性，但不再使用
                                        startLine = startLine - 1, // 转为0-based
                                        endLine = endLine,
                                        totalLines = totalLines
                                ),
                        error = ""
                )
            }

            // 4. Extract the specific part using sed
            val sedCommand = "sed -n '${startLine},${endLine}p' ${shQuote(path)}"
            val partResult = AndroidShellExecutor.executeShellCommand(sedCommand)

            if (!partResult.success) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Failed to read file part: ${partResult.stderr}"
                )
            }

            val maxFileSizeBytes = ToolExecutionLimits.MAX_FILE_READ_BYTES
            var content = partResult.stdout
            val isTruncated = content.length > maxFileSizeBytes
            if (isTruncated) {
                content = content.substring(0, maxFileSizeBytes)
            }

            // addLineNumbers 接收 0-based 起始行索引；传入 1-based startLine 会导致行号整体 +1 偏移。
            var contentWithLineNumbers = addLineNumbers(content, startLine - 1, totalLines, stripTrailingNewline = true)
            if (isTruncated) {
                contentWithLineNumbers += "\n\n... (file content truncated) ..."
            }

            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                            FilePartContentData(
                                    path = path,
                                    content = contentWithLineNumbers,
                                    partIndex = 0, // 保留兼容性，但不再使用
                                    totalParts = 1, // 保留兼容性，但不再使用
                                    startLine = startLine - 1, // To 0-indexed for response
                                    endLine = endLine,
                                    totalLines = totalLines
                            ),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error reading file part", e)
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error reading file part: ${e.message}"
            )
        }
    }

    /**
     * 重写特殊文件读取逻辑
     * 对于受保护的路径（如 /Android/data），先通过Shell命令复制到缓存目录，
     * 再调用父类的解析逻辑。
     */
    override suspend fun handleSpecialFileRead(
        tool: AITool,
        path: String,
        fileExt: String
    ): ToolResult? {
        val file = File(path)

        if (isOperitInternalPath(path)) {
            return super.handleSpecialFileRead(tool, path, fileExt)
        }
        
        // 如果文件可读，直接使用父类逻辑（更高效）
        if (file.exists() && file.canRead()) {
            return super.handleSpecialFileRead(tool, path, fileExt)
        }

        AppLogger.d(
            TAG,
            "File not directly readable (permission restricted), trying Shell copy for " +
                "${ShellCommandDiagnostics.describe(path)}",
        )
        
        // 创建临时文件用于中转
        val tempFile = File(context.cacheDir, "shell_copy_${System.currentTimeMillis()}.$fileExt")
        
        return try {
            // 使用cat命令复制文件内容
            // 注意：使用cat而不是cp，因为cp可能保留权限属性导致仍然无法读取
            val copyResult = AndroidShellExecutor.executeShellCommand("cat ${shQuote(path)} > ${shQuote(tempFile.absolutePath)}")
            
            if (!copyResult.success) {
                AppLogger.w(
                    TAG,
                    "Shell copy failed (${ShellCommandDiagnostics.describe(copyResult.stderr)})",
                )
                // 复制失败，回退到父类逻辑（虽然很可能也失败，但能返回一致的错误信息）
                return super.handleSpecialFileRead(tool, path, fileExt)
            }
            
            // 检查临时文件是否有效
            if (!tempFile.exists() || tempFile.length() == 0L) {
                AppLogger.w(TAG, "Temp file is empty or does not exist after copy")
                return super.handleSpecialFileRead(tool, path, fileExt)
            }

            // 使用临时文件路径调用父类处理逻辑
            val tempToolResult = super.handleSpecialFileRead(tool, tempFile.absolutePath, fileExt)
            
            // 如果处理成功，修正返回结果中的 path 为原始路径
            if (tempToolResult != null && tempToolResult.success) {
                val resultData = tempToolResult.result
                if (resultData is FileContentData) {
                    return tempToolResult.copy(
                        result = resultData.copy(path = path)
                    )
                }
            }
            
            tempToolResult
            
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error in shell copy strategy", e)
            super.handleSpecialFileRead(tool, path, fileExt)
        } finally {
            // 清理临时文件
            try {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                AppLogger.e(TAG, "Failed to clean up temp file", e)
            }
        }
    }

    /** Write content to a file */
    override suspend fun writeFile(tool: AITool): ToolResult {
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.writeFile(tool)
        }
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        if (isSafEnvironment(environment)) {
            return super.writeFile(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        val content = tool.parameters.find { it.name == "content" }?.value ?: ""
        val append = tool.parameters.find { it.name == "append" }?.value?.toBoolean() ?: false
        
        // 如果是Operit内部存储路径，使用super的高权限方法
        if (isOperitInternalPath(path)) {
            return super.writeFile(tool)
        }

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

        return try {
            // 确保目标目录存在
            val directory = File(path).parent
            if (directory != null) {
                val mkdirResult = AndroidShellExecutor.executeShellCommand("mkdir -p ${shQuote(directory)}")
                if (!mkdirResult.success) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = FileOperationData(
                            operation = if (append) "append" else "write",
                            path = path,
                            successful = false,
                            details = "Parent directory creation failed",
                        ),
                        error = "Failed to create parent directory: ${mkdirResult.stderr}",
                    )
                }
            }

            // 直接使用echo命令写入内容
            // 对内容进行base64编码，避免特殊字符问题
            val contentBase64 =
                    android.util.Base64.encodeToString(
                            content.toByteArray(),
                            android.util.Base64.NO_WRAP
                    )

            // 使用固定的 base64 写入链路；失败后不能换方法重写，append 可能已经产生部分副作用。
            val redirectOperator = if (append) ">>" else ">"
            val maxInlineBase64 = 32768
            val base64ChunkSize = 16384 // 4的倍数，保证base64解码边界正确
            val writeResult =
                    if (contentBase64.length <= maxInlineBase64) {
                        AndroidShellExecutor.executeShellCommand(
                                "echo '$contentBase64' | base64 -d $redirectOperator ${shQuote(path)}"
                        )
                    } else {
                        var chunkFailure: AndroidShellExecutor.CommandResult? = null
                        var firstChunk = true
                        var index = 0
                        while (index < contentBase64.length) {
                            val end = (index + base64ChunkSize).coerceAtMost(contentBase64.length)
                            val chunk = contentBase64.substring(index, end)
                            val chunkRedirect = if (firstChunk) redirectOperator else ">>"
                            val chunkResult =
                                    AndroidShellExecutor.executeShellCommand(
                                            "echo '$chunk' | base64 -d $chunkRedirect ${shQuote(path)}"
                                    )
                            if (!chunkResult.success) {
                                AppLogger.e(
                                        TAG,
                                        "Failed to write base64 chunk " +
                                            "(${ShellCommandDiagnostics.describe(chunkResult.stderr)})"
                                )
                                chunkFailure = chunkResult
                                break
                            }
                            firstChunk = false
                            index = end
                        }
                        chunkFailure ?: AndroidShellExecutor.CommandResult(true, "", "", 0)
                    }

            if (!writeResult.success) {
                AppLogger.e(
                    TAG,
                    "Failed to write with base64 method " +
                        "(${ShellCommandDiagnostics.describe(writeResult.stderr)})",
                )
                return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result =
                                    FileOperationData(
                                            operation = if (append) "append" else "write",
                                            path = path,
                                            successful = false,
                                            details =
                                                    "Failed to write to file: ${writeResult.stderr}"
                                    ),
                            error = "Failed to write to file: ${writeResult.stderr}"
                )
            }

            // 验证写入是否成功
            val verifyResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -f ${shQuote(path)} && echo 'exists' || echo 'not exists'"
                    )
            if (verifyResult.stdout.trim() != "exists") {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = if (append) "append" else "write",
                                        path = path,
                                        successful = false,
                                        details =
                                                "Write command completed but file does not exist. Possible permission issue."
                                ),
                        error =
                                "Write command completed but file does not exist. Possible permission issue."
                )
            }

            // 检查文件大小确认内容被写入
            val sizeResult =
                    AndroidShellExecutor.executeShellCommand(
                            "stat -c %s ${shQuote(path)} 2>/dev/null || echo '0'"
                    )
            val size = sizeResult.stdout.trim().toLongOrNull() ?: 0
            if (size == 0L && content.isNotEmpty()) {
                // 文件存在但是大小为0，可能写入失败
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = if (append) "append" else "write",
                                        path = path,
                                        successful = false,
                                        details =
                                                "File was created but appears to be empty. Possible write failure."
                                ),
                        error = "File was created but appears to be empty. Possible write failure."
                )
            }

            val operation = if (append) "append" else "write"
            val details = if (append) "Content appended to $path" else "Content written to $path"

            return ToolResult(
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
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error writing to file", e)

            // 提供更具体的错误信息
            val errorMessage =
                    when {
                        e is InterruptedException ||
                                e.message?.contains("interrupted", ignoreCase = true) == true ->
                                "ADB connection interrupted, possibly due to network instability. Please check ADB connection and retry. Error details: ${e.message}"
                        e is java.net.SocketException ||
                                e.message?.contains("socket", ignoreCase = true) == true ->
                                "ADB network connection exception, please check if device is still connected and retry. Error details: ${e.message}"
                        e is java.io.IOException -> "File IO error: ${e.message}. Please check if the file path has write permission."
                        e.message?.contains("permission", ignoreCase = true) == true ->
                                "Permission denied, cannot write to file: ${e.message}. Please check if the app has appropriate permissions."
                        else -> "Error writing to file: ${e.message}"
                    }

            return ToolResult(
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

    /** Delete a file or directory */
    override suspend fun deleteFile(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "delete_mode" }) return super.deleteFile(tool)
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.deleteFile(tool)
        }

        if (isSafEnvironment(environment)) {
            return super.deleteFile(tool)
        }

        val path = tool.parameters.find { it.name == "path" }?.value ?: ""

        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        
        // 如果是Operit内部存储路径，使用super的高权限方法
        if (isOperitInternalPath(path)) {
            return super.deleteFile(tool)
        }
        val recursive = tool.parameters.find { it.name == "recursive" }?.value?.toBoolean() ?: false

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
            val quotedPath = shQuote(path)
            val existsResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -e $quotedPath && echo 'exists' || echo 'missing'"
                    )
            if (existsResult.stdout.trim() != "exists") {
                ToolProgressBus.update(tool.name, 1f, "Delete failed")
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = "delete",
                                        path = path,
                                        successful = false,
                                        details = "File or directory does not exist: $path"
                                ),
                        error = "File or directory does not exist: $path"
                )
            }

            val typeResult =
                    AndroidShellExecutor.executeShellCommand(
                            "if test -d $quotedPath; then echo 'directory'; elif test -f $quotedPath; then echo 'file'; else echo 'other'; fi"
                    )
            val isDirectory = typeResult.stdout.trim() == "directory"

            ToolProgressBus.update(
                    tool.name,
                    0.1f,
                    if (isDirectory) "Deleting directory..." else "Deleting file..."
            )

            val deleteCommand =
                    if (recursive) "rm -rf $quotedPath" else if (isDirectory) "rmdir $quotedPath" else "rm -f $quotedPath"
            val result = AndroidShellExecutor.executeShellCommand(deleteCommand)

            if (result.success && isDirectory && recursive) {
                ToolProgressBus.update(tool.name, 0.85f, "Finalizing directory deletion...")
                AndroidShellExecutor.executeShellCommand("rmdir $quotedPath")
            }

            val verifyDeletedResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -e $quotedPath && echo 'exists' || echo 'missing'"
                    )
            val deleted = verifyDeletedResult.stdout.trim() != "exists"

            if (result.success && deleted) {
                ToolProgressBus.update(tool.name, 1f, "Delete completed")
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
                val errorMessage =
                        when {
                            !result.success && result.stderr.isNotBlank() ->
                                    "Failed to delete: ${result.stderr}"
                            !deleted -> "Failed to delete: target still exists after delete command"
                            else -> "Failed to delete: unknown error"
                        }
                ToolProgressBus.update(tool.name, 1f, "Delete failed")
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = "delete",
                                        path = path,
                                        successful = false,
                                        details = errorMessage
                                ),
                        error = errorMessage
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error deleting file/directory", e)
            ToolProgressBus.update(tool.name, 1f, "Delete failed")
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
    override suspend fun fileExists(tool: AITool): ToolResult {
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.fileExists(tool)
        }

        if (isSafEnvironment(environment)) {
            return super.fileExists(tool)
        }

        val path = tool.parameters.find { it.name == "path" }?.value ?: ""

        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        
        // 如果是Operit内部存储路径，使用super的高权限方法
        if (isOperitInternalPath(path)) {
            return super.fileExists(tool)
        }

        if (path.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Path parameter is required"
            )
        }

        return try {
            // Check if the path exists
            val existsResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -e ${shQuote(path)} && echo 'exists' || echo 'not exists'"
                    )
            val exists = existsResult.success && existsResult.stdout.trim() == "exists"

            if (!exists) {
                // If it doesn't exist, return a simple FileExistsData with
                // exists=false
                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = FileExistsData(path = path, exists = false),
                        error = ""
                )
            }

            // If it exists, check if it's a directory
            val isDirResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -d ${shQuote(path)} && echo 'true' || echo 'false'"
                    )
            val isDirectory = isDirResult.success && isDirResult.stdout.trim() == "true"

            // Get the size
            val sizeResult =
                    AndroidShellExecutor.executeShellCommand(
                            "stat -c %s ${shQuote(path)} 2>/dev/null || echo '0'"
                    )
            val size = sizeResult.stdout.trim().toLongOrNull() ?: 0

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
    override suspend fun moveFile(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "move_mode" }) return super.moveFile(tool)
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.moveFile(tool)
        }
        val sourcePath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val destPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        if (isSafEnvironment(environment)) {
            return super.moveFile(tool)
        }
        PathValidator.validateAndroidPath(sourcePath, tool.name)?.let { return it }
        PathValidator.validateAndroidPath(destPath, tool.name)?.let { return it }
        
        // 如果源文件或目标文件在Operit内部存储，使用super的高权限方法
        if (isOperitInternalPath(sourcePath) || isOperitInternalPath(destPath)) {
            return super.moveFile(tool)
        }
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
                                    details = "Source and destination parameters are required"
                            ),
                    error = "Source and destination parameters are required"
            )
        }


        return try {
            val result = AndroidShellExecutor.executeShellCommand("mv ${shQuote(sourcePath)} ${shQuote(destPath)}")

            if (result.success) {
                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                FileOperationData(
                                        operation = "move",
                                        path = sourcePath,
                                        successful = true,
                                        details = "Successfully moved $sourcePath to $destPath"
                                ),
                        error = ""
                )
            } else {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = "move",
                                        path = sourcePath,
                                        successful = false,
                                        details = "Failed to move file: ${result.stderr}"
                                ),
                        error = "Failed to move file: ${result.stderr}"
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

    /** Copy a file or directory */
    override suspend fun copyFile(tool: AITool): ToolResult {
        // 严格模式由应用身份执行，不退回会覆盖目标的提权 cp；无访问权限时明确失败。
        if (tool.parameters.any { it.name == "copy_mode" }) return super.copyFile(tool)
        // 检查是否是 Linux 环境或跨环境操作
        val environment = tool.parameters.find { it.name == "environment" }?.value
        val sourceEnvironment = tool.parameters.find { it.name == "source_environment" }?.value
        val destEnvironment = tool.parameters.find { it.name == "dest_environment" }?.value
        
        // 确定源和目标环境
        val srcEnv = sourceEnvironment ?: environment ?: "android"
        val dstEnv = destEnvironment ?: environment ?: "android"
        
        // 如果是 Linux 环境或跨环境操作，委托给父类处理
        if (srcEnv.lowercase() == "linux" || dstEnv.lowercase() == "linux") {
            return super.copyFile(tool)
        }
        
        val sourcePath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val destPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        val recursive = tool.parameters.find { it.name == "recursive" }?.value?.toBoolean() ?: true
        if (sourcePath.startsWith("content://", ignoreCase = true) || destPath.startsWith("content://", ignoreCase = true)) {
            return super.copyFile(tool)
        }
        PathValidator.validateAndroidPath(sourcePath, tool.name, "source")?.let { return it }
        PathValidator.validateAndroidPath(destPath, tool.name, "destination")?.let { return it }
        
        // 如果源文件或目标文件在Operit内部存储，使用super的高权限方法
        if (isOperitInternalPath(sourcePath) || isOperitInternalPath(destPath)) {
            return super.copyFile(tool)
        }

        if (sourcePath.isBlank() || destPath.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                            FileOperationData(
                                    operation = "copy",
                                    path = sourcePath,
                                    successful = false,
                                    details = "Source and destination parameters are required"
                            ),
                    error = "Source and destination parameters are required"
            )
        }

        return try {
            // 首先检查源路径是否存在
            val existsResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -e ${shQuote(sourcePath)} && echo 'exists' || echo 'not exists'"
                    )
            if (existsResult.stdout.trim() != "exists") {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = "copy",
                                        path = sourcePath,
                                        successful = false,
                                        details = "Source path does not exist: $sourcePath"
                                ),
                        error = "Source path does not exist: $sourcePath"
                )
            }

            // 检查是否为目录
            val isDirResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -d ${shQuote(sourcePath)} && echo 'true' || echo 'false'"
                    )
            val isDirectory = isDirResult.stdout.trim() == "true"

            // 确保目标父目录存在
            val destParentDir = destPath.substringBeforeLast('/')
            if (destParentDir.isNotEmpty()) {
                AndroidShellExecutor.executeShellCommand("mkdir -p ${shQuote(destParentDir)}")
            }

            // 根据是否为目录选择不同的复制命令
            val copyCommand =
                    if (isDirectory && recursive) {
                        "cp -r ${shQuote(sourcePath)} ${shQuote(destPath)}"
                    } else if (!isDirectory) {
                        "cp ${shQuote(sourcePath)} ${shQuote(destPath)}"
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
                                error = "Cannot copy directory without recursive flag"
                        )
                    }

            val result = AndroidShellExecutor.executeShellCommand(copyCommand)

            if (result.success) {
                // 验证复制是否成功
                val verifyResult =
                        AndroidShellExecutor.executeShellCommand(
                                "test -e ${shQuote(destPath)} && echo 'exists' || echo 'not exists'"
                        )
                if (verifyResult.stdout.trim() != "exists") {
                    return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result =
                                    FileOperationData(
                                            operation = "copy",
                                            path = sourcePath,
                                            successful = false,
                                            details =
                                                    "Copy command completed but destination does not exist"
                                    ),
                            error = "Copy command completed but destination does not exist"
                    )
                }

                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                FileOperationData(
                                        operation = "copy",
                                        path = sourcePath,
                                        successful = true,
                                        details =
                                                "Successfully copied ${if (isDirectory) "directory" else "file"} $sourcePath to $destPath"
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
                                        details = "Failed to copy: ${result.stderr}"
                                ),
                        error = "Failed to copy: ${result.stderr}"
                )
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
                                    details = "Error copying file/directory: ${e.message}"
                            ),
                    error = "Error copying file/directory: ${e.message}"
            )
        }
    }

    /** Create a directory */
    override suspend fun makeDirectory(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "create_mode" }) return super.makeDirectory(tool)
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.makeDirectory(tool)
        }
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        if (isSafEnvironment(environment)) {
            return super.makeDirectory(tool)
        }
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        
        // 如果是Operit内部存储路径，使用super的高权限方法
        if (isOperitInternalPath(path)) {
            return super.makeDirectory(tool)
        }
        val createParents =
                tool.parameters.find { it.name == "create_parents" }?.value?.toBoolean() ?: false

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
            // 首先检查目录是否已存在
            val checkDirResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -d ${shQuote(path)} && echo 'exists' || echo 'not exists'"
                    )
            
            if (checkDirResult.success && checkDirResult.stdout.trim() == "exists") {
                // 目录已存在，返回成功
                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                FileOperationData(
                                        operation = "mkdir",
                                        path = path,
                                        successful = true,
                                        details = "Directory already exists: $path"
                                ),
                        error = ""
                )
            }

            val mkdirCommand = if (createParents) "mkdir -p ${shQuote(path)}" else "mkdir ${shQuote(path)}"
            val result = AndroidShellExecutor.executeShellCommand(mkdirCommand)

            if (result.success) {
                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                FileOperationData(
                                        operation = "mkdir",
                                        path = path,
                                        successful = true,
                                        details = "Successfully created directory $path"
                                ),
                        error = ""
                )
            } else {
                // 创建失败后再次检查是否已存在（可能在执行过程中被创建）
                val recheckDirResult =
                        AndroidShellExecutor.executeShellCommand(
                                "test -d ${shQuote(path)} && echo 'exists' || echo 'not exists'"
                        )
                
                if (recheckDirResult.success && recheckDirResult.stdout.trim() == "exists") {
                    // 目录已存在，返回成功
                    return ToolResult(
                            toolName = tool.name,
                            success = true,
                            result =
                                    FileOperationData(
                                            operation = "mkdir",
                                            path = path,
                                            successful = true,
                                            details = "Directory already exists: $path"
                                    ),
                            error = ""
                    )
                }
                
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = "mkdir",
                                        path = path,
                                        successful = false,
                                        details = "Failed to create directory: ${result.stderr}"
                                ),
                        error = "Failed to create directory: ${result.stderr}"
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
    override suspend fun findFiles(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "search_mode" }) return super.findFiles(tool)
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.findFiles(tool)
        }

        if (isSafEnvironment(environment)) {
            return super.findFiles(tool)
        }

        val path = tool.parameters.find { it.name == "path" }?.value ?: ""

        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        val pattern = tool.parameters.find { it.name == "pattern" }?.value ?: ""

        if (isOperitInternalPath(path)) {
            return super.findFiles(tool)
        }

        if (path.isBlank() || pattern.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                            FindFilesResultData(
                                    path = path,
                                    pattern = pattern,
                                    files = emptyList()
                            ),
                    error = "Path and pattern parameters are required"
            )
        }

        return try {
            ToolProgressBus.update(tool.name, 0.02f, "Searching (device)...")
            // Add options for different search modes
            val usePathPattern =
                    tool.parameters.find { it.name == "use_path_pattern" }?.value?.toBoolean()
                            ?: false
            val caseInsensitive =
                    tool.parameters.find { it.name == "case_insensitive" }?.value?.toBoolean()
                            ?: false

            val isFileResult =
                AndroidShellExecutor.executeShellCommand(
                    "test -f ${shQuote(path)} && echo file || echo not_file"
                )
            if (isFileResult.success && isFileResult.stdout.trim() == "file") {
                val fileName = path.substringAfterLast('/')
                val testString = if (usePathPattern) path else fileName
                val regex = globToRegex(pattern, caseInsensitive)
                val files = if (regex.matches(testString)) listOf(path) else emptyList()

                ToolProgressBus.update(tool.name, 1f, "Search completed, found ${files.size}")

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = FindFilesResultData(path = path, pattern = pattern, files = files),
                    error = ""
                )
            }

            // Add depth control parameter (default to -1 for unlimited depth/fully
            // recursive)
            val maxDepth =
                    tool.parameters.find { it.name == "max_depth" }?.value?.toIntOrNull() ?: -1

            // Determine which search option to use
            val searchOption =
                    if (usePathPattern) {
                        if (caseInsensitive) "-ipath" else "-path"
                    } else {
                        if (caseInsensitive) "-iname" else "-name"
                    }

            // Properly escape the pattern if quotes are required
            val escapedPattern = pattern.replace("'", "'\\''")
            val patternForCommand = "'$escapedPattern'"

            // Build the command with depth control if specified
            val depthOption = if (maxDepth >= 0) "-maxdepth $maxDepth" else ""
            val command =
                    "find ${shQuote(if (path.endsWith("/")) path else "$path/")} $depthOption $searchOption $patternForCommand"

            val files = mutableListOf<String>()
            val foundCount = AtomicInteger(0)
            val progressFloor = AtomicInteger(2)
            val stderrBuilder = StringBuilder()

            val process = AndroidShellExecutor.startShellProcess(command)
            try {
                val exitCode = coroutineScope {
                    val stdoutJob = launch {
                        process.stdout.collect { line ->
                            val v = line.trim()
                            if (v.isNotEmpty()) {
                                files.add(v)
                                val found = foundCount.incrementAndGet()
                                val p = (smoothProgress(found, 250f) * 100).toInt().coerceIn(0, 99)
                                updateProgressFloor(progressFloor, p)
                                if (found % 20 == 0) {
                                    ToolProgressBus.update(
                                        tool.name,
                                        progressFloor.get() / 100f,
                                        "Searching... found $found"
                                    )
                                }
                            }
                        }
                    }
                    val stderrJob = launch {
                        process.stderr.collect { line ->
                            if (line.isNotBlank()) {
                                stderrBuilder.appendLine(line)
                            }
                        }
                    }
                    val tickerJob = launch {
                        while (isActive && process.isAlive) {
                            delay(500)
                            val current = progressFloor.get()
                            if (current < 95) {
                                progressFloor.compareAndSet(current, current + 1)
                                ToolProgressBus.update(
                                    tool.name,
                                    progressFloor.get() / 100f,
                                    "Searching... found ${foundCount.get()}"
                                )
                            }
                        }
                    }

                    try {
                        val code = process.waitFor()
                        stdoutJob.join()
                        stderrJob.join()
                        tickerJob.cancelAndJoin()
                        code
                    } finally {
                        // scope 退出前先解除读取阻塞，否则取消会等待仍在读取管道的子任务。
                        process.destroy()
                    }
                }

                if (exitCode != 0) {
                    val err = stderrBuilder.toString().trim()
                    // 递归搜索遇到个别无权进入的子目录时，find 会返回退出码 1 但已输出有效命中项。
                    if (files.isEmpty() || err.contains("No such file or directory", ignoreCase = true)) {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = FindFilesResultData(path = path, pattern = pattern, files = emptyList()),
                            error = if (err.isNotBlank()) err else "find command failed with exitCode=$exitCode"
                        )
                    }
                    AppLogger.d(TAG, "find completed with exitCode=$exitCode and ${files.size} partial matches")
                }
            } finally {
                process.destroy()
            }

            ToolProgressBus.update(tool.name, 1f, "Search completed, found ${files.size}")

            return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = FindFilesResultData(path = path, pattern = pattern, files = files),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error searching for files", e)
            ToolProgressBus.update(tool.name, 1f, "Search failed")
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                            FindFilesResultData(
                                    path = path,
                                    pattern = pattern,
                                    files = emptyList()
                            ),
                    error = "Error searching for files: ${e.message}"
            )
        }
    }

    /** Get file information */
    override suspend fun fileInfo(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "info_mode" }) return super.fileInfo(tool)
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.fileInfo(tool)
        }

        if (isSafEnvironment(environment)) {
            return super.fileInfo(tool)
        }

        val path = tool.parameters.find { it.name == "path" }?.value ?: ""

        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        
        // 如果是Operit内部存储路径，使用super的高权限方法
        if (isOperitInternalPath(path)) {
            return super.fileInfo(tool)
        }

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
                                    rawStatOutput = ""
                            ),
                    error = "Path parameter is required"
            )
        }

        if (shouldPreferDirectLocalListing(path)) {
            val directExists = withContext(Dispatchers.IO) {
                runCatching { File(path).exists() }.getOrElse { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    false
                }
            }
            if (directExists) {
                val directResult = super.fileInfo(tool)
                if (directResult.success) return directResult
            }
        }

        return try {
            val q = shQuote(path)
            // 单次 Shell 调用完成存在性检查与完整 stat，避免原先 8 次独立进程派生开销。
            val probeCommand =
                "if [ ! -e $q ] && [ ! -L $q ]; then echo '__MISSING__'; exit 0; fi; " +
                    "if [ -d $q ]; then t='directory'; elif [ -f $q ]; then t='file'; else t='other'; fi; " +
                    "s=\$(stat -c '%s|%A|%U|%G|%Y' $q 2>/dev/null || echo '0||||'); " +
                    "printf '__META__|%s|%s\\n' \"\$t\" \"\$s\"; " +
                    "stat $q 2>/dev/null || true"
            val probeResult = AndroidShellExecutor.executeShellCommand(probeCommand)
            val lines = probeResult.stdout.lines()
            if (lines.firstOrNull()?.trim() == "__MISSING__") {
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
                                        rawStatOutput = ""
                                ),
                        error = "File or directory does not exist: $path"
                )
            }

            val metaLine = lines.firstOrNull { it.startsWith("__META__|") }
            if (probeResult.success && metaLine != null) {
                val fields = metaLine.split('|')
                val fileType = fields.getOrNull(1).orEmpty()
                val size = fields.getOrNull(2)?.toLongOrNull() ?: 0L
                val permissions = fields.getOrNull(3).orEmpty()
                val owner = fields.getOrNull(4).orEmpty()
                val group = fields.getOrNull(5).orEmpty()
                val lastModifiedEpochSec = fields.getOrNull(6)?.toLongOrNull()
                val lastModified =
                        if (lastModifiedEpochSec != null && lastModifiedEpochSec > 0) {
                            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                                .format(Date(lastModifiedEpochSec * 1000L))
                        } else {
                            ""
                        }
                val rawStatOutput = lines.drop(lines.indexOf(metaLine) + 1).joinToString("\n").trim()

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
                                        rawStatOutput = rawStatOutput
                                ),
                        error = ""
                )
            } else {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileInfoData(
                                        path = path,
                                        exists = true,
                                        fileType = "",
                                        size = 0,
                                        permissions = "",
                                        owner = "",
                                        group = "",
                                        lastModified = "",
                                        rawStatOutput = ""
                                ),
                        error = "Failed to get file information: ${probeResult.stderr}"
                )
            }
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
                                    rawStatOutput = ""
                            ),
                    error = "Error getting file information: ${e.message}"
            )
        }
    }

    /** Zip files or directories */
    override suspend fun zipFiles(tool: AITool): ToolResult {
        if (tool.parameters.any { it.name == "zip_mode" }) return super.zipFiles(tool)
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.zipFiles(tool)
        }
        val sourcePath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val zipPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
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

        if (isOperitInternalPath(sourcePath) || isOperitInternalPath(zipPath)) {
            return super.zipFiles(tool)
        }

        if (sourcePath.isBlank() || zipPath.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Source and destination parameters are required"
            )
        }

        return try {
            val archiveSourcePath =
                    sourcePath.trimEnd('/').let {
                        if (it.isEmpty() && sourcePath.startsWith("/")) "/" else it
                    }
            // First, check if the source path exists
            val existsResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -e ${shQuote(archiveSourcePath)} && echo 'exists' || echo 'not exists'"
                    )
            if (existsResult.stdout.trim() != "exists") {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Source file or directory does not exist: $sourcePath"
                )
            }

            // Check if source is a directory
            val isDirResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -d ${shQuote(archiveSourcePath)} && echo 'true' || echo 'false'"
                    )
            val isDirectory = isDirResult.stdout.trim() == "true"

            // Create parent directory for zip file if needed
            val zipDir = File(zipPath).parent
            if (zipDir != null) {
                AndroidShellExecutor.executeShellCommand("mkdir -p ${shQuote(zipDir)}")
            }

            // Use Java's ZipOutputStream to create the zip file
            // We'll use ADB to copy files to/from the device and process locally
            val sourceFile = File(archiveSourcePath)

            // Initialize buffer for file copy
            val buffer = ByteArray(1024)

            // Create temporary file for processing - using external files directory for
            // better
            // permissions
            val tempDir = context.getExternalFilesDir(null) ?: context.cacheDir
            val tempSourceFile = File(tempDir, "temp_source_${System.currentTimeMillis()}")
            val tempZipFile = File(tempDir, "temp_zip_${System.currentTimeMillis()}.zip")

            try {
                // Make sure the temp directory exists
                tempDir.mkdirs()

                if (isDirectory) {
                    // For directories, we need to list all files and add them
                    // to the zip
                    val listResult =
                            AndroidShellExecutor.executeShellCommand("find ${shQuote(archiveSourcePath)} -type f")
                    val fileList = listResult.stdout.trim().split("\n").filter { it.isNotEmpty() }

                    // Create ZIP output stream
                    FileOutputStream(tempZipFile).use { fos ->
                        ZipOutputStream(BufferedOutputStream(fos)).use { zos ->
                            for (filePath in fileList) {
                                // Get the file path relative to the source
                                // directory
                                val pathInsideSource =
                                        if (archiveSourcePath == "/") {
                                            filePath.removePrefix("/")
                                        } else {
                                            filePath.removePrefix("$archiveSourcePath/")
                                        }
                                val relativePath =
                                        if (includeRootDirectory && sourceFile.name.isNotEmpty()) {
                                            "${sourceFile.name}/$pathInsideSource"
                                        } else {
                                            pathInsideSource
                                        }

                                // Copy the file from device to temp file
                                val pullResult =
                                        AndroidShellExecutor.executeShellCommand(
                                                "cat ${shQuote(filePath)} > ${shQuote(tempSourceFile.absolutePath)}"
                                        )
                                if (!pullResult.success) {
                                    continue // Skip this file if we
                                    // can't pull it
                                }

                                // Add the file to the ZIP
                                try {
                                    FileInputStream(tempSourceFile).use { fis ->
                                        BufferedInputStream(fis).use { bis ->
                                            // Add ZIP entry
                                            val entry = ZipEntry(relativePath)
                                            zos.putNextEntry(entry)

                                            // Write file content to ZIP
                                            var len: Int
                                            while (bis.read(buffer).also { len = it } > 0) {
                                                zos.write(buffer, 0, len)
                                            }

                                            zos.closeEntry()
                                        }
                                    }
                                } finally {
                                    tempSourceFile.delete()
                                }
                            }
                        }
                    }
                } else {
                    // For a single file, simpler process
                    // Copy the file from device to temp file
                    val pullResult =
                            AndroidShellExecutor.executeShellCommand(
                                    "cat ${shQuote(archiveSourcePath)} > ${shQuote(tempSourceFile.absolutePath)}"
                            )
                    if (!pullResult.success) {
                        return ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = "Failed to read source file: ${pullResult.stderr}"
                        )
                    }

                    // Create zip file with single entry
                    FileOutputStream(tempZipFile).use { fos ->
                        ZipOutputStream(BufferedOutputStream(fos)).use { zos ->
                            FileInputStream(tempSourceFile).use { fis ->
                                BufferedInputStream(fis).use { bis ->
                                    // Add ZIP entry
                                    val entry = ZipEntry(sourceFile.name)
                                    zos.putNextEntry(entry)

                                    // Write file content to ZIP
                                    var len: Int
                                    while (bis.read(buffer).also { len = it } > 0) {
                                        zos.write(buffer, 0, len)
                                    }

                                    zos.closeEntry()
                                }
                            }
                        }
                    }
                }

                // Log information about the temp ZIP file
                AppLogger.d(
                        TAG,
                        "Temp ZIP file created at: ${tempZipFile.absolutePath}, size: ${tempZipFile.length()} bytes"
                )

                // Push the ZIP file to the destination
                val pushResult =
                        AndroidShellExecutor.executeShellCommand(
                                "cat ${shQuote(tempZipFile.absolutePath)} > ${shQuote(zipPath)}"
                        )
                if (!pushResult.success) {
                    return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Failed to write ZIP file: ${pushResult.stderr}"
                    )
                }

                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                FileOperationData(
                                        operation = "zip",
                                        path = sourcePath,
                                        successful = true,
                                        details = "Successfully compressed $sourcePath to $zipPath"
                                ),
                        error = ""
                )
            } finally {
                // Clean up temporary files
                tempSourceFile.delete()
                tempZipFile.delete()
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

    /** Unzip a zip file */
    override suspend fun unzipFiles(tool: AITool): ToolResult {
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.unzipFiles(tool)
        }
        val zipPath = tool.parameters.find { it.name == "source" }?.value ?: ""
        val destPath = tool.parameters.find { it.name == "destination" }?.value ?: ""
        PathValidator.validateAndroidPath(zipPath, tool.name, "source")?.let { return it }
        PathValidator.validateAndroidPath(destPath, tool.name, "destination")?.let { return it }

        if (isOperitInternalPath(zipPath) || isOperitInternalPath(destPath)) {
            return super.unzipFiles(tool)
        }

        val actualZipPath = zipPath
        val actualDestPath = destPath

        if (zipPath.isBlank() || destPath.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Source and destination parameters are required"
            )
        }

        return try {
            ToolProgressBus.update(tool.name, -1f, "Unzipping...")
            // Check if the zip file exists
            val existsResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -f ${shQuote(zipPath)} && echo 'exists' || echo 'not exists'"
                    )
            if (existsResult.stdout.trim() != "exists") {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Zip file does not exist: $zipPath"
                )
            }

            // Create destination directory if it doesn't exist
            AndroidShellExecutor.executeShellCommand("mkdir -p ${shQuote(destPath)};")

            val deviceUnzipCommands =
                listOf(
                    "unzip -o ${shQuote(zipPath)} -d ${shQuote(destPath)}",
                    "toybox unzip -o ${shQuote(zipPath)} -d ${shQuote(destPath)}",
                    "busybox unzip -o ${shQuote(zipPath)} -d ${shQuote(destPath)}"
                )

            for (cmd in deviceUnzipCommands) {
                try {
                    ToolProgressBus.update(tool.name, 0.02f, "Unzipping (device)...")
                    val extractedCount = AtomicInteger(0)
                    val progressFloor = AtomicInteger(2)
                    val stderrBuilder = StringBuilder()

                    val process = AndroidShellExecutor.startShellProcess("$cmd;")
                    try {
                        val exitCode = coroutineScope {
                            val stdoutJob = launch {
                                process.stdout.collect { line ->
                                    val t = line.trimStart()
                                    val isProgressLine =
                                        t.startsWith("inflating:") ||
                                        t.startsWith("extracting:") ||
                                        t.startsWith("creating:") ||
                                        t.startsWith("  inflating:") ||
                                        t.startsWith("  extracting:")

                                    if (isProgressLine) {
                                        val extracted = extractedCount.incrementAndGet()
                                        val p = (smoothProgress(extracted, 120f) * 100).toInt().coerceIn(0, 99)
                                        updateProgressFloor(progressFloor, p)
                                        if (extracted % 10 == 0) {
                                            ToolProgressBus.update(
                                                tool.name,
                                                progressFloor.get() / 100f,
                                                "Unzipping... extracted $extracted"
                                            )
                                        }
                                    }
                                }
                            }
                            val stderrJob = launch {
                                process.stderr.collect { line ->
                                    if (line.isNotBlank()) {
                                        stderrBuilder.appendLine(line)
                                    }

                                    val t = line.trimStart()
                                    val isProgressLine =
                                        t.startsWith("inflating:") ||
                                        t.startsWith("extracting:") ||
                                        t.startsWith("creating:") ||
                                        t.startsWith("  inflating:") ||
                                        t.startsWith("  extracting:")

                                    if (isProgressLine) {
                                        val extracted = extractedCount.incrementAndGet()
                                        val p = (smoothProgress(extracted, 120f) * 100).toInt().coerceIn(0, 99)
                                        updateProgressFloor(progressFloor, p)
                                        if (extracted % 10 == 0) {
                                            ToolProgressBus.update(
                                                tool.name,
                                                progressFloor.get() / 100f,
                                                "Unzipping... extracted $extracted"
                                            )
                                        }
                                    }
                                }
                            }
                            val tickerJob = launch {
                                while (isActive && process.isAlive) {
                                    delay(500)
                                    val current = progressFloor.get()
                                    if (current < 95) {
                                        progressFloor.compareAndSet(current, current + 1)
                                        ToolProgressBus.update(
                                            tool.name,
                                            progressFloor.get() / 100f,
                                            "Unzipping..."
                                        )
                                    }
                                }
                            }

                            val code = process.waitFor()
                            stdoutJob.join()
                            stderrJob.join()
                            tickerJob.cancelAndJoin()
                            code
                        }

                        if (exitCode == 0) {
                            ToolProgressBus.update(tool.name, 1f, "Unzip completed")
                            return ToolResult(
                                toolName = tool.name,
                                success = true,
                                result =
                                    FileOperationData(
                                        operation = "unzip",
                                        path = zipPath,
                                        successful = true,
                                        details = "Successfully extracted $zipPath to $destPath"
                                    ),
                                error = ""
                            )
                        }
                    } finally {
                        if (process.isAlive) {
                            process.destroy()
                        }
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    AppLogger.w(
                        TAG,
                        "Device-side unzip failed (${ShellCommandDiagnostics.describe(cmd)})",
                        e,
                    )
                }
            }

            // Create temporary files for processing - using external files directory
            // for better
            // permissions
            val tempDir = context.getExternalFilesDir(null) ?: context.cacheDir
            val tempZipFile = File(tempDir, "temp_zip_${System.currentTimeMillis()}.zip")

            try {
                // Make sure the temp directory exists
                tempDir.mkdirs()

                // Copy the zip file from device to temp file
                val pullResult =
                        AndroidShellExecutor.executeShellCommand(
                                "cat ${shQuote(zipPath)} > ${shQuote(tempZipFile.absolutePath)}"
                        )
                if (!pullResult.success) {
                    return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Failed to read zip file: ${pullResult.stderr}"
                    )
                }

                // Log information about the temp ZIP file
                AppLogger.d(
                        TAG,
                        "Temp ZIP file loaded " +
                            "(${ShellCommandDiagnostics.describe(tempZipFile.absolutePath)}), " +
                            "size=${tempZipFile.length()} bytes"
                )

                val totalEntries = try {
                    ZipFile(tempZipFile).use { it.size() }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    null
                }
                var processedEntries = 0

                // Extract files using ZipInputStream
                val buffer = ByteArray(64 * 1024)
                ZipInputStream(BufferedInputStream(FileInputStream(tempZipFile))).use { zipInputStream ->
                    var zipEntry: ZipEntry? = zipInputStream.nextEntry
                    while (zipEntry != null) {
                        val fileName = zipEntry.name
                        if (fileName.startsWith("/") || fileName.contains("..") || fileName.contains("\\")) {
                            zipInputStream.closeEntry()
                            zipEntry = zipInputStream.nextEntry
                            continue
                        }

                        val newFile = File(tempDir, fileName)

                        val newFileCanonical = newFile.canonicalPath
                        val tempDirCanonical = tempDir.canonicalPath + File.separator
                        if (!newFileCanonical.startsWith(tempDirCanonical)) {
                            zipInputStream.closeEntry()
                            zipEntry = zipInputStream.nextEntry
                            continue
                        }

                        // Skip directories, but make sure they exist
                        if (zipEntry.isDirectory) {
                            newFile.mkdirs()
                            val dirPath = "$destPath/$fileName"
                            AndroidShellExecutor.executeShellCommand("mkdir -p ${shQuote(dirPath)};")
                            zipInputStream.closeEntry()
                            zipEntry = zipInputStream.nextEntry
                            continue
                        }

                        // Create parent directories if needed
                        val filePath = "$destPath/$fileName"
                        val parentDirPath = File(filePath).parent
                        if (parentDirPath != null) {
                            AndroidShellExecutor.executeShellCommand("mkdir -p ${shQuote(parentDirPath)};")
                        }

                        newFile.parentFile?.mkdirs()

                        // Extract file
                        FileOutputStream(newFile).use { fileOutputStream ->
                            var len: Int
                            while (zipInputStream.read(buffer).also { len = it } > 0) {
                                fileOutputStream.write(buffer, 0, len)
                            }
                        }

                        // Copy the extracted file to device
                        val pushResult =
                                AndroidShellExecutor.executeShellCommand(
                                        "cat ${shQuote(newFile.absolutePath)} > ${shQuote(filePath)}"
                                )
                        if (!pushResult.success) {
                            AppLogger.w(
                                TAG,
                                "Failed to copy extracted file " +
                                    "(${ShellCommandDiagnostics.describe(fileName)} -> " +
                                    "${ShellCommandDiagnostics.describe(filePath)})",
                            )
                            // Continue with next file
                        }

                        // Clean up temp file
                        newFile.delete()

                        zipInputStream.closeEntry()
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
                        zipEntry = zipInputStream.nextEntry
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
                                        details = "Successfully extracted $zipPath to $destPath"
                                ),
                        error = ""
                )
            } finally {
                tempZipFile.delete()
            }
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

    /** 打开文件 使用系统默认应用打开文件 */
    override suspend fun openFile(tool: AITool): ToolResult {
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.openFile(tool)
        }
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }

        if (isOperitInternalPath(path)) {
            return super.openFile(tool)
        }

        if (path.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                            FileOperationData(
                                    operation = "open",
                                    path = "",
                                    successful = false,
                                    details = "Must provide path parameter"
                            ),
                    error = "Must provide path parameter"
            )
        }

        return try {
            // 首先检查文件是否存在
            val existsResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -f ${shQuote(path)} && echo 'exists' || echo 'not exists'"
                    )
            if (existsResult.stdout.trim() != "exists") {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = "open",
                                        path = path,
                                        successful = false,
                                        details = "File does not exist: $path"
                                ),
                        error = "File does not exist: $path"
                )
            }

            // 获取文件MIME类型
            val mimeTypeResult =
                    AndroidShellExecutor.executeShellCommand("file --mime-type -b ${shQuote(path)}")
            val mimeType =
                    if (mimeTypeResult.success) mimeTypeResult.stdout.trim()
                    else "application/octet-stream"

            // 使用Android intent打开文件
            val command = "am start -a android.intent.action.VIEW -d 'file://$path' -t '$mimeType'"
            val result = AndroidShellExecutor.executeShellCommand(command)

            if (result.success) {
                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                FileOperationData(
                                        operation = "open",
                                        path = path,
                                        successful = true,
                                        details = "Opened file with system app: $path"
                                ),
                        error = ""
                )
            } else {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = "open",
                                        path = path,
                                        successful = false,
                                        details = "Failed to open file: ${result.stderr}"
                                ),
                        error = "Failed to open file: ${result.stderr}"
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLogger.e(TAG, "Error opening file", e)
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                            FileOperationData(
                                    operation = "open",
                                    path = path,
                                    successful = false,
                                    details = "Error opening file: ${e.message}"
                            ),
                    error = "Error opening file: ${e.message}"
            )
        }
    }

    /** 分享文件 调用系统分享功能 */
    override suspend fun shareFile(tool: AITool): ToolResult {
        val environment = tool.parameters.find { it.name == "environment" }?.value
        if (environment == "linux") {
            return super.shareFile(tool)
        }
        val path = tool.parameters.find { it.name == "path" }?.value ?: ""
        PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
        val title = tool.parameters.find { it.name == "title" }?.value ?: "Share File"

        if (isOperitInternalPath(path)) {
            return super.shareFile(tool)
        }

        if (path.isBlank()) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                            FileOperationData(
                                    operation = "share",
                                    path = "",
                                    successful = false,
                                    details = "Must provide path parameter"
                            ),
                    error = "Must provide path parameter"
            )
        }

        return try {
            val existsResult =
                    AndroidShellExecutor.executeShellCommand(
                            "test -f ${shQuote(path)} && echo 'exists' || echo 'not exists'"
                    )
            if (existsResult.stdout.trim() != "exists") {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = "share",
                                        path = path,
                                        successful = false,
                                        details = "File does not exist: $path"
                                ),
                        error = "File does not exist: $path"
                )
            }

            val stagingRoot = (context.getExternalFilesDir(null) ?: context.cacheDir)
            val stagingDir = File(stagingRoot, "share_tmp")
            if (!stagingDir.exists()) {
                stagingDir.mkdirs()
            }

            val sourceName = File(path).name.ifBlank { "shared_file" }
            val stagedFile = File(stagingDir, "${System.currentTimeMillis()}_$sourceName")
            val copyResult =
                    AndroidShellExecutor.executeShellCommand(
                            "cat ${shQuote(path)} > ${shQuote(stagedFile.absolutePath)}"
                    )

            if (!copyResult.success || !stagedFile.exists()) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result =
                                FileOperationData(
                                        operation = "share",
                                        path = path,
                                        successful = false,
                                        details = "Failed to prepare file for sharing: ${copyResult.stderr}"
                                ),
                        error = "Failed to prepare file for sharing: ${copyResult.stderr}"
                )
            }

            val extension = stagedFile.extension.lowercase(Locale.US)
            val mimeType =
                    if (extension.isNotEmpty()) {
                        MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                                ?: "application/octet-stream"
                    } else {
                        "application/octet-stream"
                    }

            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, stagedFile)
            val shareIntent =
                    Intent(Intent.ACTION_SEND).apply {
                        type = mimeType
                        putExtra(Intent.EXTRA_STREAM, contentUri)
                        putExtra(Intent.EXTRA_SUBJECT, title)
                        clipData =
                                ClipData.newUri(
                                        context.contentResolver,
                                        stagedFile.name,
                                        contentUri
                                )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
            val chooserIntent =
                    Intent.createChooser(shareIntent, title).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
            context.startActivity(chooserIntent)

            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                            FileOperationData(
                                    operation = "share",
                                    path = path,
                                    successful = true,
                                    details = "Opened share interface, sharing file: $path"
                            ),
                    error = ""
            )
        } catch (e: ActivityNotFoundException) {
            AppLogger.e(
                TAG,
                "No activity found to handle sharing file " +
                    "(${ShellCommandDiagnostics.describe(path)})",
                e,
            )
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result =
                            FileOperationData(
                                    operation = "share",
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
                                    path = path,
                                    successful = false,
                                    details = "Error sharing file: ${e.message}"
                            ),
                    error = "Error sharing file: ${e.message}"
            )
        }
    }

    /** 下载文件 从网络URL下载文件到指定路径 */
    override suspend fun downloadFile(tool: AITool): ToolResult {
        return super.downloadFile(tool)
    }

    /** Write base64 encoded content to a binary file */

//         if (path.isBlank()) {
//             return ToolResult(
//                     toolName = tool.name,
//                     success = false,
//                     result =
//                     FileOperationData(
//                             operation = "write_binary",
//                             path = "",
//                             successful = false,
//                             details = "Path parameter is required"
//                     ),
//                     error = "Path parameter is required"
//             )
//         }

//         return try {
//             // Ensure parent directory exists
//             val directory = File(path).parent
//             if (directory != null) {
//                 AndroidShellExecutor.executeShellCommand("mkdir -p '$directory'")
//             }

//             // Write content using echo and base64 decode
//             val writeResult =
//                     AndroidShellExecutor.executeShellCommand(
//                             "echo '$base64Content' | base64 -d > '$path'"
//                     )

//             if (!writeResult.success) {
//                 return ToolResult(
//                         toolName = tool.name,
//                         success = false,
//                         result =
//                         FileOperationData(
//                                 operation = "write_binary",
//                                 path = path,
//                                 successful = false,
//                                 details = "Failed to write binary file: ${writeResult.stderr}"
//                         ),
//                         error = "Failed to write binary file: ${writeResult.stderr}"
//                 )
//             }

//             // Verify write was successful
//             val sizeResult =
//                     AndroidShellExecutor.executeShellCommand("stat -c %s '$path' 2>/dev/null || echo '0'")
//             val size = sizeResult.stdout.trim().toLongOrNull() ?: 0
//             val originalSize =
//                     android.util.Base64.decode(base64Content, android.util.Base64.NO_WRAP).size

//             if (size.toLong() != originalSize.toLong()) {
//                  return ToolResult(
//                     toolName = tool.name,
//                     success = false,
//                     result =
//                     FileOperationData(
//                             operation = "write_binary",
//                             path = path,
//                             successful = false,
//                             details = "Write completed but file size mismatch. Expected: $originalSize, Got: $size. Possible write failure."
//                     ),
//                     error = "Write completed but file size mismatch. Expected: $originalSize, Got: $size. Possible write failure."
//                 )
//             }

//             return ToolResult(
//                     toolName = tool.name,
//                     success = true,
//                     result =
//                     FileOperationData(
//                             operation = "write_binary",
//                             path = path,
//                             successful = true,
//                             details = "Binary content written to $path"
//                     ),
//                     error = ""
//             )
//         } catch (e: Exception) {
//             AppLogger.e(TAG, "Error writing binary file", e)
//             return ToolResult(
//                     toolName = tool.name,
//                     success = false,
//                     result =
//                     FileOperationData(
//                             operation = "write_binary",
//                             path = path,
//                             successful = false,
//                             details = "Error writing binary file: ${e.message}"
//                     ),
//                     error = "Error writing binary file: ${e.message}"
//             )
//         }
//     }
}
