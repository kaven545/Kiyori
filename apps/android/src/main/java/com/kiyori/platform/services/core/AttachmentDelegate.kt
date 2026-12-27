package com.kiyori.platform.services.core

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.util.OCRUtils
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.data.skill.SkillRepository
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.OperitPaths
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** 附件 XML 的统一编码/上限规则；解析端仍按既有 `<attachment ...>body</attachment>` 正则读取。 */
object AttachmentMarkupCodec {
    const val MAX_ATTACHMENT_BYTES = 64L * 1024L * 1024L
    const val MAX_WORKSPACE_MENTION_SOURCE_BYTES = 1024L * 1024L
    const val MAX_WORKSPACE_MENTION_CHARS = 32_000

    fun escapeAttribute(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }

    private val attributeEntityPattern = Regex("&(amp|lt|gt|quot);")

    /** 读取展示/恢复路径还原属性实体；单趟匹配，不会把 `&amp;lt;` 二次解成 `<`。 */
    fun unescapeAttribute(value: String): String =
        attributeEntityPattern.replace(value) { match ->
            when (match.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                else -> match.value
            }
        }

    /**
     * 正文只阻断结束标签序列，避免附件内容注入新的 `<attachment>` 边界；普通正文保持原样，
     * 现有非转义历史与读取方正则仍可解析。
     */
    private val closingAttachmentPattern = Regex("</(attachment)", RegexOption.IGNORE_CASE)

    fun escapeBody(value: String): String =
        closingAttachmentPattern.replace(value) { match ->
            "&lt;/${match.groupValues[1]}"
        }

    private val escapedClosingAttachmentPattern = Regex("&lt;/(attachment)", RegexOption.IGNORE_CASE)

    /** 仅还原正文中被阻断的结束标签；其余正文保持原样。 */
    fun unescapeBody(value: String): String =
        escapedClosingAttachmentPattern.replace(value) { match ->
            "</${match.groupValues[1]}"
        }

    private val safeExtensionPattern = Regex("[A-Za-z0-9]{1,10}")
    private val mimeExtensions = mapOf(
        "image/jpeg" to "jpg",
        "image/jpg" to "jpg",
        "image/png" to "png",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "image/bmp" to "bmp",
        "image/heic" to "heic",
        "image/heif" to "heif",
        "image/avif" to "avif",
        "image/svg+xml" to "svg",
        "application/pdf" to "pdf",
        "application/json" to "json",
        "application/xml" to "xml",
        "application/zip" to "zip",
        "application/msword" to "doc",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "application/vnd.ms-excel" to "xls",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
        "application/vnd.ms-powerpoint" to "ppt",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "audio/aac" to "aac",
        "audio/ogg" to "ogg",
        "audio/flac" to "flac",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "video/mp4" to "mp4",
        "video/x-matroska" to "mkv",
        "video/webm" to "webm",
        "video/3gpp" to "3gp",
        "video/x-msvideo" to "avi",
        "video/quicktime" to "mov",
        "text/plain" to "txt",
        "text/csv" to "csv",
        "text/html" to "html",
    )

    /** 扩展名只来自可信文件名后缀或 MIME；都没有时用通用 .bin，绝不默认伪造 .jpg。 */
    fun resolveFileExtension(fileName: String, mimeType: String?): String {
        val lastDot = fileName.lastIndexOf('.')
        if (lastDot > 0 && lastDot < fileName.lastIndex) {
            val extension = fileName.substring(lastDot + 1).lowercase(Locale.ROOT)
            if (safeExtensionPattern.matches(extension)) return extension
        }
        val normalizedMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        if (!normalizedMime.isNullOrBlank()) {
            mimeExtensions[normalizedMime]?.let { return it }
            if (normalizedMime.startsWith("text/")) return "txt"
        }
        return "bin"
    }
}

internal class AttachmentTooLargeException(maxBytes: Long) : IOException(
    "File exceeds maximum attachment size of ${maxBytes / (1024L * 1024L)}MB"
)

/** 逐块复制并在写出前检查总字节数；返回实际写入字节数。 */
internal fun copyAttachmentBounded(
    input: InputStream,
    output: OutputStream,
    maxBytes: Long = AttachmentMarkupCodec.MAX_ATTACHMENT_BYTES,
): Long {
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) continue
        total += read
        if (total > maxBytes) throw AttachmentTooLargeException(maxBytes)
        output.write(buffer, 0, read)
    }
    return total
}

internal fun boundWorkspaceMentionContent(
    content: String,
    maxChars: Int = AttachmentMarkupCodec.MAX_WORKSPACE_MENTION_CHARS,
): String {
    if (maxChars <= 0) return ""
    if (content.length <= maxChars) return content
    val suffix = "\n\n[Content truncated: ${content.length} characters total, limit $maxChars]"
    if (suffix.length >= maxChars) return content.take(maxChars)
    var keep = maxChars - suffix.length
    if (keep > 0 && content[keep - 1].isHighSurrogate()) keep -= 1
    return content.take(keep).trimEnd() + suffix
}

internal sealed interface WorkspaceMention {
    class Ready(val mimeType: String, val content: String) : WorkspaceMention
    data object Missing : WorkspaceMention
    data object Rejected : WorkspaceMention
}

/** 元数据与正文可能由不同工具执行。两次结果都须属于本次路径和环境，拒读不能变成空内容。 */
internal suspend fun prepareWorkspaceMention(
    workspacePath: String,
    relativePath: String,
    workspaceEnv: String?,
    execute: (AITool) -> ToolResult,
): WorkspaceMention {
    if (workspacePath.isBlank() || relativePath.split('/').any { it.isEmpty() || it == "." || it == ".." }) {
        return WorkspaceMention.Rejected
    }
    val path = workspacePath.trimEnd('/', '\\') + "/" + relativePath
    val environment = workspaceEnv?.takeIf { it.isNotBlank() }
    fun matches(actualPath: String, actualEnv: String): Boolean {
        val expected = environment ?: "android"
        val ignoreCase = expected.equals("android", true) || expected.equals("linux", true)
        return actualPath == path && actualEnv.equals(expected, ignoreCase)
    }
    suspend fun query(name: String): ToolResult? {
        currentCoroutineContext().ensureActive()
        val parameters = buildList {
            add(ToolParameter("path", path))
            if (name == "read_file_full") add(ToolParameter("text_only", "true"))
            if (environment != null) add(ToolParameter("environment", environment))
        }
        val result = execute(AITool(name, parameters))
        currentCoroutineContext().ensureActive()
        return result.takeIf { it.success && it.toolName == name }
    }

    try {
        val metadata = if (environment == null) {
            val file = File(path)
            FileExistsData(path, file.exists(), file.isDirectory, file.length())
        } else {
            query("file_exists")?.result as? FileExistsData ?: return WorkspaceMention.Rejected
        }
        if (!matches(metadata.path, metadata.env)) return WorkspaceMention.Rejected
        if (!metadata.exists) return WorkspaceMention.Missing
        if (metadata.isDirectory) {
            val listing = query("list_files")?.result as? DirectoryListingData
                ?: return WorkspaceMention.Rejected
            if (!matches(listing.path, listing.env)) return WorkspaceMention.Rejected
            val content = buildString {
                appendLine("Selected workspace directory: $relativePath")
                appendLine("This directory was referenced via @ mention.")
                appendLine()
                appendLine("Directory entries:")
                if (listing.entries.isEmpty()) appendLine("(empty)")
                listing.entries.sortedWith(
                    compareBy<DirectoryListingData.FileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() }
                ).forEach { entry ->
                    val kind = if (entry.isDirectory) "[DIR]" else "[FILE]"
                    appendLine("$kind ${entry.name}")
                }
            }
            return WorkspaceMention.Ready("application/vnd.workspace-directory+plain", content)
        }

        val limit = AttachmentMarkupCodec.MAX_WORKSPACE_MENTION_SOURCE_BYTES
        fun omitted(size: Long) = "[File content omitted: $size bytes exceeds the $limit byte @mention limit.]"
        val body = if (metadata.size > limit) {
            omitted(metadata.size)
        } else {
            val file = query("read_file_full")?.result as? FileContentData ?: return WorkspaceMention.Rejected
            if (!matches(file.path, file.env)) return WorkspaceMention.Rejected
            if (file.size > limit) omitted(file.size) else boundWorkspaceMentionContent(file.content)
        }
        return WorkspaceMention.Ready("text/plain", buildString {
            appendLine("Selected workspace file: $relativePath")
            appendLine("This file was referenced via @ mention.")
            appendLine()
            appendLine("File content:")
            append(body)
        })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        return WorkspaceMention.Rejected
    }
}

/**
 * Manages attachment operations for the chat feature Handles adding, removing, and referencing
 * attachments
 */
class AttachmentDelegate internal constructor(
    private val context: Context,
    private val toolHandler: AIToolHandler,
    private val workspaceMatches: suspend (String, String, String?) -> Boolean,
) {
    constructor(context: Context, toolHandler: AIToolHandler) : this(context, toolHandler, { id, path, env ->
        val chat = ChatHistoryManager.getInstance(context).getChatHistorySnapshot(id)
        chat != null && chat.workspace == path && chat.workspaceEnv == env
    })

    companion object {
        internal fun stagedAttachmentRoot(): java.io.File = OperitPaths.cleanOnExitDir()

        private const val TAG = "AttachmentDelegate"
        private const val OCR_INLINE_INSTRUCTION = "Do not read the file, answer the user\'s question directly based on the attachment content and the user\'s question."
        private const val PACKAGE_ATTACHMENT_PREFIX = "package_attach:"
        private const val WORKSPACE_MENTION_ATTACHMENT_PREFIX = "workspace_mention:"
        const val CONVERSATION_REF_ATTACHMENT_PREFIX = "conversation_ref:"
        const val CONVERSATION_REF_MIME_TYPE = "application/vnd.kiyori.conversation+text"
        private const val MAX_CONVERSATION_REF_CHARS = 16_000

        /** 以最终序列化长度计费。只缓存预算内的最近消息，避免为长会话复制整份正文。 */
        internal fun buildConversationReferenceContent(
            chatId: String,
            title: String,
            messages: List<ChatMessage>,
            maxChars: Int = MAX_CONVERSATION_REF_CHARS,
        ): String? {
            val safeId = AttachmentMarkupCodec.escapeAttribute(chatId)
            val safeTitle = AttachmentMarkupCodec.escapeAttribute(
                title.ifBlank { chatId }.take(256).trimEnd { it.isHighSurrogate() }
            )
            val prefix = "<referenced_conversation id=\"$safeId\" title=\"$safeTitle\" message_count=\""
            val suffix = "\n</referenced_conversation>"
            val entries = ArrayDeque<String>()
            var count = 0
            var used = 0
            var full = false
            for (msg in messages.asReversed()) {
                val role = when (msg.sender.trim().lowercase(Locale.ROOT)) {
                    "user" -> "User"
                    "ai", "assistant" -> "Assistant"
                    else -> continue
                }
                val body = ChatUtils.removeThinkingContent(msg.content)
                if (body.isBlank()) continue
                count++
                if (full) continue
                // 不允许引用中的伪标签结束外层引用或附件。
                val escaped = body.takeLast(maxChars.coerceAtLeast(0)).replace("<", "&lt;")
                val entry = "[$role]\n$escaped"
                if (entries.isNotEmpty() && used + 2 + entry.length > maxChars) {
                    full = true
                    continue
                }
                if (entries.isNotEmpty()) used += 2
                entries.addFirst(entry)
                used += entry.length
            }
            if (entries.isEmpty()) return null
            val header = "$prefix$count\">\n"
            val budget = maxChars - header.length - suffix.length
            while (true) {
                val omitted = count - entries.size
                val notice = if (omitted > 0) "[... $omitted earlier messages omitted ...]\n\n" else ""
                val remaining = budget - notice.length
                if (used <= remaining) return header + notice + entries.joinToString("\n\n") + suffix
                if (entries.size == 1) {
                    val latest = entries.first()
                    val label = latest.substringBefore('\n') + "\n…"
                    if (remaining <= label.length) return null
                    val tail = latest.takeLast(remaining - label.length).trimStart { it.isLowSurrogate() }
                    return header + notice + label + tail + suffix
                }
                used -= entries.removeFirst().length + 2
            }
        }
    }

    // State for attachments（CHAT-01：按 chatId 隔离草稿附件，与正文草稿同步切换投影）
    private val _attachments = MutableStateFlow<List<AttachmentInfo>>(emptyList())
    val attachments: StateFlow<List<AttachmentInfo>> = _attachments
    private val attachmentListLock = Any()
    private var activeDraftChatId: String? = null
    // 仅跟踪当前草稿正在读取的引用。换会话、移除或同名重选都会撤销旧任务的发布权。
    private val pendingWorkspaceMentions = mutableMapOf<String, Any>()
    private val attachmentsByChatId = mutableMapOf<String, List<AttachmentInfo>>()
    private val unboundDraftAttachments = mutableListOf<AttachmentInfo>()

    fun setActiveDraftChat(chatId: String?) {
        synchronized(attachmentListLock) {
            val previousChatId = activeDraftChatId
            if (previousChatId == chatId) {
                return
            }
            pendingWorkspaceMentions.clear()
            val currentList = _attachments.value
            if (previousChatId != null) {
                if (currentList.isEmpty()) attachmentsByChatId.remove(previousChatId)
                else attachmentsByChatId[previousChatId] = currentList
            } else {
                unboundDraftAttachments.clear()
                unboundDraftAttachments.addAll(currentList)
            }

            activeDraftChatId = chatId
            if (chatId == null) {
                _attachments.value = unboundDraftAttachments.toList()
                return
            }

            val saved = attachmentsByChatId[chatId]
            if (saved != null) {
                _attachments.value = saved
                return
            }

            if (previousChatId == null && unboundDraftAttachments.isNotEmpty()) {
                val migrated = unboundDraftAttachments.toList()
                unboundDraftAttachments.clear()
                attachmentsByChatId[chatId] = migrated
                _attachments.value = migrated
                return
            }

            _attachments.value = emptyList()
        }
    }

    fun getAttachmentsForChat(chatId: String?): List<AttachmentInfo> {
        synchronized(attachmentListLock) {
            if (chatId == null) return unboundDraftAttachments.toList()
            return if (activeDraftChatId == chatId) _attachments.value
            else attachmentsByChatId[chatId].orEmpty()
        }
    }

    fun clearDraftForChat(chatId: String) {
        synchronized(attachmentListLock) {
            attachmentsByChatId.remove(chatId)
            if (activeDraftChatId == chatId) {
                pendingWorkspaceMentions.clear()
                _attachments.value = emptyList()
            }
        }
    }

    fun clearAttachmentsForChat(chatId: String, expectedAttachments: List<AttachmentInfo>? = null): Boolean {
        synchronized(attachmentListLock) {
            val current = if (activeDraftChatId == chatId) _attachments.value else attachmentsByChatId[chatId].orEmpty()
            if (expectedAttachments != null && current != expectedAttachments) {
                return false
            }
            attachmentsByChatId.remove(chatId)
            if (activeDraftChatId == chatId) {
                pendingWorkspaceMentions.clear()
                _attachments.value = emptyList()
            }
            return true
        }
    }

    private fun updateListForChatLocked(
        targetChatId: String?,
        transform: (List<AttachmentInfo>) -> List<AttachmentInfo>,
    ): List<AttachmentInfo> {
        val effectiveChatId = targetChatId ?: activeDraftChatId
        val current = when {
            effectiveChatId == activeDraftChatId -> _attachments.value
            effectiveChatId != null -> attachmentsByChatId[effectiveChatId].orEmpty()
            else -> unboundDraftAttachments.toList()
        }
        val next = transform(current)
        if (effectiveChatId != null) {
            if (next.isEmpty()) attachmentsByChatId.remove(effectiveChatId)
            else attachmentsByChatId[effectiveChatId] = next
        } else {
            unboundDraftAttachments.clear()
            unboundDraftAttachments.addAll(next)
        }
        if (effectiveChatId == activeDraftChatId) {
            _attachments.value = next
        }
        return next
    }

    // Events
    private val _toastEvent = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val toastEvent: SharedFlow<String> = _toastEvent

    /** Adds multiple attachments in one shot (dedup by filePath) */
    fun addAttachments(attachments: List<AttachmentInfo>, targetChatId: String? = null): List<AttachmentInfo> {
        if (attachments.isEmpty()) return emptyList()
        synchronized(attachmentListLock) {
            var added: List<AttachmentInfo> = emptyList()
            updateListForChatLocked(targetChatId) { currentList ->
                val existingPaths = currentList.mapTo(mutableSetOf()) { it.filePath }
                val usedFileNames = currentList.mapTo(mutableSetOf()) { it.fileName }
                val toAdd =
                    attachments.mapNotNull { incoming ->
                        if (!existingPaths.add(incoming.filePath)) {
                            null
                        } else {
                            val uniqueFileName = uniqueAttachmentFileName(incoming.fileName, usedFileNames)
                            usedFileNames.add(uniqueFileName)
                            if (uniqueFileName == incoming.fileName) {
                                incoming
                            } else {
                                incoming.copy(fileName = uniqueFileName)
                            }
                        }
                    }
                added = toAdd
                if (toAdd.isNotEmpty()) currentList + toAdd else currentList
            }
            return added
        }
    }

    private fun appendAttachment(attachment: AttachmentInfo, targetChatId: String? = null): AttachmentInfo {
        synchronized(attachmentListLock) {
            lateinit var result: AttachmentInfo
            updateListForChatLocked(targetChatId) { currentList ->
                val usedFileNames = currentList.mapTo(mutableSetOf()) { it.fileName }
                val uniqueFileName = uniqueAttachmentFileName(attachment.fileName, usedFileNames)
                result =
                    if (uniqueFileName == attachment.fileName) {
                        attachment
                    } else {
                        attachment.copy(fileName = uniqueFileName)
                    }
                currentList + result
            }
            return result
        }
    }

    private fun replaceAttachmentByPath(attachment: AttachmentInfo, targetChatId: String? = null) {
        synchronized(attachmentListLock) {
            updateListForChatLocked(targetChatId) { currentList ->
                val filtered = currentList.filterNot { it.filePath == attachment.filePath }
                val usedFileNames = filtered.mapTo(mutableSetOf()) { it.fileName }
                val uniqueFileName = uniqueAttachmentFileName(attachment.fileName, usedFileNames)
                val attachmentToAdd =
                    if (uniqueFileName == attachment.fileName) {
                        attachment
                    } else {
                        attachment.copy(fileName = uniqueFileName)
                    }
                filtered + attachmentToAdd
            }
        }
    }

    private fun uniqueAttachmentFileName(fileName: String, usedFileNames: Set<String>): String {
        if (!usedFileNames.contains(fileName)) return fileName

        val dotIndex = fileName.lastIndexOf('.')
        val hasExtension = dotIndex > 0 && dotIndex < fileName.lastIndex
        val baseName = if (hasExtension) fileName.substring(0, dotIndex) else fileName
        val extension = if (hasExtension) fileName.substring(dotIndex) else ""

        var index = 2
        var candidate = "${baseName}_$index$extension"
        while (usedFileNames.contains(candidate)) {
            index += 1
            candidate = "${baseName}_$index$extension"
        }
        return candidate
    }

    /**
     * Inserts a reference to an attachment at the current cursor position in the user's message
     * @return the formatted reference string
     */
    fun createAttachmentReference(attachment: AttachmentInfo): String {
        // Generate XML reference for the attachment
        val attachmentRef = StringBuilder("<attachment ")
        attachmentRef.append("id=\"${AttachmentMarkupCodec.escapeAttribute(attachment.filePath)}\" ")
        attachmentRef.append("filename=\"${AttachmentMarkupCodec.escapeAttribute(attachment.fileName)}\" ")
        attachmentRef.append("type=\"${AttachmentMarkupCodec.escapeAttribute(attachment.mimeType)}\" ")

        // Add size property
        if (attachment.fileSize > 0) {
            attachmentRef.append("size=\"${attachment.fileSize}\" ")
        }

        // Add content property (if exists)
        if (attachment.content.isNotEmpty()) {
            attachmentRef.append("content=\"${AttachmentMarkupCodec.escapeAttribute(attachment.content)}\" ")
        }

        attachmentRef.append("/>")

        return attachmentRef.toString()
    }

    /** Handles a photo taken by the camera */
    suspend fun handleTakenPhoto(uri: Uri) =
            withContext(Dispatchers.IO) {
                try {
                    val fileName = "camera_${System.currentTimeMillis()}.jpg"
                    val tempFile = createTempFileFromUri(uri, fileName)

                    if (tempFile != null) {
                        AppLogger.d(TAG, "Successfully created temp file from camera URI: ${tempFile.absolutePath}")

                        val attachmentInfo =
                                AttachmentInfo(
                                        filePath = tempFile.absolutePath,
                                        fileName = fileName,
                                        mimeType = "image/jpeg",
                                        fileSize = tempFile.length()
                                )

                        val addedAttachment = appendAttachment(attachmentInfo)

                        _toastEvent.emit(context.getString(R.string.attachment_photo_added, addedAttachment.fileName))
                    } else {
                        AppLogger.e(TAG, "Failed to create temp file from camera URI")
                        _toastEvent.emit(context.getString(R.string.attachment_photo_process_failed))
                    }
                } catch (e: Exception) {
                    _toastEvent.emit(context.getString(R.string.attachment_photo_add_failed, e.message ?: ""))
                    AppLogger.e(TAG, "Error adding photo attachment", e)
                }
            }

    suspend fun attachPackage(packageName: String) =
            withContext(Dispatchers.IO) { attachPackageInternal(packageName) }

    /** Handles a file or image attachment selected by the user 确保在IO线程执行所有文件操作（CHAT-04：绑定目标草稿归属并清理失效临时文件） */
    suspend fun handleAttachment(
        filePath: String,
        targetChatId: String? = null,
        isChatStillValid: () -> Boolean = { true },
    ) =
            withContext(Dispatchers.IO) {
                var createdTempFile: File? = null
                try {
                    when {
                        filePath == "screen_capture" -> {
                            captureScreenContent()
                            return@withContext
                        }
                        filePath == "notifications_capture" -> {
                            captureNotifications()
                            return@withContext
                        }
                        filePath == "location_capture" -> {
                            captureLocation()
                            return@withContext
                        }
                        filePath.startsWith(PACKAGE_ATTACHMENT_PREFIX) -> {
                            attachPackageInternal(filePath.removePrefix(PACKAGE_ATTACHMENT_PREFIX).trim())
                            return@withContext
                        }
                    }

                    var sourceUri: Uri? = null
                    var fileName: String? = null
                    var mimeType: String? = null

                    if (filePath.startsWith("content://")) {
                        val uri = Uri.parse(filePath)
                        AppLogger.d(TAG, "Handling content URI: $uri")

                        sourceUri = uri
                        fileName = getFileNameFromUri(uri)
                        mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                    } else {
                        val localPath = if (filePath.startsWith("file://")) Uri.parse(filePath).path else filePath
                        if (localPath.isNullOrBlank()) {
                            _toastEvent.emit(context.getString(R.string.attachment_cannot_attach, filePath))
                            return@withContext
                        }

                        val file = java.io.File(localPath)
                        if (!file.exists()) {
                            _toastEvent.emit(context.getString(R.string.attachment_file_not_exist))
                            return@withContext
                        }

                        sourceUri = Uri.fromFile(file)
                        fileName = file.name
                        mimeType = getMimeTypeFromPath(localPath) ?: "application/octet-stream"
                    }

                    val resolvedUri = sourceUri
                    val resolvedFileName = fileName
                    val resolvedMimeType = mimeType
                    if (resolvedUri == null || resolvedFileName.isNullOrBlank() || resolvedMimeType.isNullOrBlank()) {
                        _toastEvent.emit(context.getString(R.string.attachment_cannot_attach, filePath))
                        return@withContext
                    }

                    AppLogger.d(TAG, "Copying attachment source to a local temporary file: $resolvedUri")
                    val tempFile = createTempFileFromUri(resolvedUri, resolvedFileName, resolvedMimeType)
                    createdTempFile = tempFile
                    if (tempFile == null || !tempFile.exists()) {
                        AppLogger.e(TAG, "Failed to create temp file from source: $resolvedUri")
                        _toastEvent.emit(context.getString(R.string.attachment_cannot_attach, resolvedFileName))
                        return@withContext
                    }

                    if (!isChatStillValid()) {
                        runCatching { tempFile.delete() }
                        return@withContext
                    }

                    val attachmentInfo =
                            AttachmentInfo(
                                    filePath = tempFile.absolutePath,
                                    fileName = resolvedFileName,
                                    mimeType = resolvedMimeType,
                                    fileSize = tempFile.length()
                            )
                    val addedAttachment = appendAttachment(attachmentInfo, targetChatId = targetChatId)
                    createdTempFile = null

                    val isForActiveChat = targetChatId == null || synchronized(attachmentListLock) { activeDraftChatId == targetChatId }
                    if (isForActiveChat) {
                        _toastEvent.emit(context.getString(R.string.attachment_added, addedAttachment.fileName))
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    createdTempFile?.let { runCatching { it.delete() } }
                    throw e
                } catch (e: Exception) {
                    createdTempFile?.let { runCatching { it.delete() } }
                    _toastEvent.emit(context.getString(R.string.attachment_add_failed, e.message ?: ""))
                    AppLogger.e(TAG, "Error adding attachment", e)
                }
            }

    suspend fun attachPastedText(text: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val externalDir = stagedAttachmentRoot()
                if (!externalDir.exists()) {
                    externalDir.mkdirs()
                }

                val noMediaFile = File(externalDir, ".nomedia")
                if (!noMediaFile.exists()) {
                    noMediaFile.createNewFile()
                }

                val textFile = File.createTempFile("pasted_text_", ".txt", externalDir)
                textFile.writeText(text, Charsets.UTF_8)

                val addedAttachment =
                    appendAttachment(
                        AttachmentInfo(
                            filePath = textFile.absolutePath,
                            fileName = textFile.name,
                            mimeType = "text/plain",
                            fileSize = textFile.length()
                        )
                    )
                _toastEvent.emit(
                    context.getString(R.string.chat_pasted_text_attached, addedAttachment.fileName)
                )
                true
            } catch (error: Exception) {
                AppLogger.e(TAG, "Error creating pasted text attachment", error)
                _toastEvent.emit(
                    context.getString(R.string.attachment_add_failed, error.message ?: "")
                )
                false
            }
        }

    /** 从URI创建临时文件 */
    private suspend fun createTempFileFromUri(
        uri: Uri,
        fileName: String,
        mimeTypeHint: String? = null,
    ): java.io.File? =
            withContext(Dispatchers.IO) {
                var tempFile: java.io.File? = null
                try {
                    val mimeType =
                        mimeTypeHint?.takeIf { it.isNotBlank() }
                            ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()
                    val fileExtension = AttachmentMarkupCodec.resolveFileExtension(fileName, mimeType)

                    // 使用 Kiyori 公共临时目录，确保文件工具可以读取附件。
                    val externalDir = stagedAttachmentRoot()

                    // 确保目录存在
                    if (!externalDir.exists()) {
                        externalDir.mkdirs()
                    }

                    // 确保.nomedia文件存在，防止媒体扫描
                    val noMediaFile = java.io.File(externalDir, ".nomedia")
                    if (!noMediaFile.exists()) {
                        noMediaFile.createNewFile()
                    }

                    val target = java.io.File.createTempFile("attachment_", ".$fileExtension", externalDir)
                    tempFile = target

                    val input = context.contentResolver.openInputStream(uri) ?: run {
                        target.delete()
                        return@withContext null
                    }
                    input.use { source ->
                        target.outputStream().use { output ->
                            copyAttachmentBounded(source, output, AttachmentMarkupCodec.MAX_ATTACHMENT_BYTES)
                        }
                    }

                    if (target.exists() && target.length() > 0) {
                        AppLogger.d(TAG, "Successfully created temp attachment file: ${target.absolutePath}")
                        return@withContext target
                    }

                    target.delete()
                    return@withContext null
                } catch (e: AttachmentTooLargeException) {
                    tempFile?.delete()
                    AppLogger.w(TAG, "Attachment exceeds size limit: ${e.message}")
                    throw e
                } catch (e: kotlinx.coroutines.CancellationException) {
                    tempFile?.delete()
                    throw e
                } catch (e: Exception) {
                    tempFile?.delete()
                    AppLogger.e(TAG, "Failed to create temp file", e)
                    return@withContext null
                }
            }

    private suspend fun attachPackageInternal(packageName: String) {
        if (packageName.isBlank()) {
            _toastEvent.emit(context.getString(R.string.attachment_package_failed, packageName))
            return
        }

        val packageManager = PackageManager.getInstance(context, toolHandler)
        val isStandardPackage =
            packageManager.getAvailablePackages().containsKey(packageName) &&
                !packageManager.isToolPkgContainer(packageName)
        val isSkillPackage =
            SkillRepository.getInstance(context.applicationContext).getAiVisibleSkillPackages().containsKey(packageName)
        val isMcpPackage = packageManager.getAvailableServerPackages().containsKey(packageName)

        if (!isStandardPackage && !isSkillPackage && !isMcpPackage) {
            _toastEvent.emit(context.getString(R.string.attachment_package_failed, packageName))
            return
        }

        if (isStandardPackage) {
            packageManager.enablePackage(packageName)
        }

        val packageContent = packageManager.usePackage(packageName)
        if (isPackageAttachmentError(packageName, packageContent)) {
            AppLogger.w(TAG, "添加包附件失败: $packageName, reason=$packageContent")
            _toastEvent.emit(context.getString(R.string.attachment_package_failed, packageName))
            return
        }

        val attachmentInfo =
            AttachmentInfo(
                filePath = packageAttachmentPath(packageName),
                fileName = packageAttachmentDisplayName(packageName),
                mimeType = "text/plain",
                fileSize = packageContent.length.toLong(),
                content = packageContent
            )
        replaceAttachmentByPath(attachmentInfo)
        _toastEvent.emit(context.getString(R.string.attachment_package_added, packageName))
    }

    fun removePackageAttachment(packageName: String) {
        val normalizedPackageName = packageName.trim()
        if (normalizedPackageName.isEmpty()) return

        removeAttachment(packageAttachmentPath(normalizedPackageName))
    }

    suspend fun attachWorkspaceMention(
        workspacePath: String,
        relativePath: String,
        workspaceEnv: String? = null,
    ) {
        val name = normalizeWorkspaceRelativePath(relativePath)
        if (workspacePath.isBlank() || name.isBlank()) return
        val path = workspaceMentionAttachmentPath(name)
        val ticket = Any()
        val chatId = synchronized(attachmentListLock) {
            val id = activeDraftChatId ?: return
            pendingWorkspaceMentions[path] = ticket
            id
        }
        try {
            val result = withContext(Dispatchers.IO) {
                if (!workspaceMatches(chatId, workspacePath, workspaceEnv)) return@withContext null
                val prepared = prepareWorkspaceMention(workspacePath, name, workspaceEnv, toolHandler::executeTool)
                if (workspaceMatches(chatId, workspacePath, workspaceEnv)) prepared else null
            } ?: return
            val coroutine = currentCoroutineContext()
            synchronized(attachmentListLock) {
                coroutine.ensureActive()
                if (activeDraftChatId != chatId || pendingWorkspaceMentions[path] !== ticket) return
                if (result is WorkspaceMention.Ready) {
                    replaceAttachmentByPath(
                        AttachmentInfo(path, name, result.mimeType, result.content.length.toLong(), result.content),
                        targetChatId = chatId,
                    )
                    return
                }
            }
            val message = if (result == WorkspaceMention.Missing) {
                context.getString(R.string.attachment_file_not_exist)
            } else context.getString(R.string.attachment_cannot_attach, name)
            _toastEvent.emit(message)
        } finally {
            synchronized(attachmentListLock) {
                if (pendingWorkspaceMentions[path] === ticket) pendingWorkspaceMentions.remove(path)
            }
        }
    }

    fun removeWorkspaceMentionAttachment(relativePath: String) {
        val normalizedRelativePath = normalizeWorkspaceRelativePath(relativePath)
        if (normalizedRelativePath.isEmpty()) return
        removeAttachment(workspaceMentionAttachmentPath(normalizedRelativePath))
    }

    private fun packageAttachmentPath(packageName: String): String {
        return "$PACKAGE_ATTACHMENT_PREFIX$packageName"
    }

    private fun packageAttachmentDisplayName(packageName: String): String {
        return "包: $packageName"
    }

    private fun workspaceMentionAttachmentPath(relativePath: String): String {
        return "$WORKSPACE_MENTION_ATTACHMENT_PREFIX$relativePath"
    }

    /**
     * Attaches a referenced conversation (from drag-and-drop or action sheet) as a structured
     * context chip so the AI can read its cleaned transcript when the user sends a message.
     */
    suspend fun attachConversationReference(
        chatId: String,
        title: String,
        messages: List<ChatMessage>,
        stillValid: () -> Boolean,
    ): Boolean {
        val cleanTitle = title.trim().ifBlank { chatId }
        val formatted = withContext(Dispatchers.Default) {
            buildConversationReferenceContent(chatId, cleanTitle, messages)
        }
        return attachFormattedConversationReference(
            chatId = chatId,
            title = cleanTitle,
            formatted = formatted,
            targetChatId = null,
            stillValid = stillValid,
        )
    }

    suspend fun attachFormattedConversationReference(
        chatId: String,
        title: String,
        formatted: String?,
        targetChatId: String? = null,
        stillValid: () -> Boolean,
    ): Boolean {
        val cleanTitle = title.trim().ifBlank { chatId }
        if (!stillValid()) return false
        if (formatted == null) {
            _toastEvent.emit(context.getString(R.string.chat_reference_empty))
            return false
        }
        val attachment = AttachmentInfo(
            filePath = "$CONVERSATION_REF_ATTACHMENT_PREFIX$chatId",
            fileName = cleanTitle,
            mimeType = CONVERSATION_REF_MIME_TYPE,
            fileSize = formatted.toByteArray(Charsets.UTF_8).size.toLong(),
            content = formatted,
        )
        replaceAttachmentByPath(attachment, targetChatId = targetChatId)
        _toastEvent.emit(context.getString(R.string.chat_reference_added, cleanTitle))
        return true
    }

    private fun normalizeWorkspaceRelativePath(relativePath: String): String {
        return relativePath.trim().replace('\\', '/').trim('/')
    }

    private fun isPackageAttachmentError(packageName: String, packageContent: String): Boolean {
        if (packageContent.isBlank()) {
            return true
        }
        return packageContent.startsWith("Package not found: ") ||
            packageContent.startsWith("Failed to load package data for: ") ||
            packageContent.startsWith("Missing required environment variables for package ") ||
            packageContent.startsWith("ToolPkg container '") ||
            packageContent.contains(" is inactive.") ||
            packageContent.startsWith("MCP server '") ||
            packageContent.startsWith("Cannot connect to MCP server") ||
            packageContent.startsWith("Cannot get MCP server configuration") ||
            packageContent == "Skill '$packageName' is set to not show to AI"
    }

    /** Removes an attachment by its file path */
    fun removeAttachment(filePath: String, targetChatId: String? = null) {
        synchronized(attachmentListLock) {
            if (targetChatId == null || targetChatId == activeDraftChatId) pendingWorkspaceMentions.remove(filePath)
            updateListForChatLocked(targetChatId) { current -> current.filter { it.filePath != filePath } }
        }
    }

    /** Clear all attachments */
    fun clearAttachments(targetChatId: String? = null) {
        synchronized(attachmentListLock) {
            if (targetChatId == null || targetChatId == activeDraftChatId) pendingWorkspaceMentions.clear()
            updateListForChatLocked(targetChatId) { emptyList() }
        }
    }

    /** Update attachments with a new list */
    fun updateAttachments(newAttachments: List<AttachmentInfo>, targetChatId: String? = null) {
        synchronized(attachmentListLock) {
            if (targetChatId == null || targetChatId == activeDraftChatId) pendingWorkspaceMentions.clear()
            updateListForChatLocked(targetChatId) { newAttachments }
        }
    }

    /**
     * Captures the current screen content and attaches it to the message Uses the get_page_info
     * AITool to retrieve UI structure 确保在IO线程中执行
     */
    suspend fun captureScreenContent(): Boolean =
            withContext(Dispatchers.IO) {
                try {
                    val screenshotTool = AITool(name = "capture_screenshot", parameters = emptyList())
                    val screenshotResult = toolHandler.executeTool(screenshotTool)
                    if (!screenshotResult.success) {
                        _toastEvent.emit(context.getString(R.string.attachment_screen_content_failed, screenshotResult.error ?: context.getString(R.string.attachment_screenshot_failed)))
                        return@withContext false
                    }

                    val screenshotPath = screenshotResult.result.toString().trim()
                    if (screenshotPath.isBlank()) {
                        _toastEvent.emit(context.getString(R.string.attachment_screen_content_failed, context.getString(R.string.attachment_screenshot_failed)))
                        return@withContext false
                    }

                    val imageOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(screenshotPath, imageOptions)
                    val screenshotWidth = imageOptions.outWidth
                    val screenshotHeight = imageOptions.outHeight
                    val positionInfo =
                        if (screenshotWidth > 0 && screenshotHeight > 0) {
                            context.getString(R.string.attachment_location_full_screen, screenshotWidth, screenshotHeight)
                        } else {
                            context.getString(R.string.attachment_location_full_screen_simple)
                        }

                    val ocrText = OCRUtils.recognizeText(
                        context = context,
                        uri = Uri.fromFile(File(screenshotPath)),
                        quality = OCRUtils.Quality.HIGH
                    ).trim()

                    if (ocrText.isBlank()) {
                        _toastEvent.emit(context.getString(R.string.attachment_no_screen_text))
                        return@withContext false
                    }

                    val captureId = "screen_ocr_${System.currentTimeMillis()}"
                    val content =
                        buildString {
                            append(context.getString(R.string.attachment_screen_content))
                            append(positionInfo)
                            append("\n\n")
                            append(ocrText)
                            append("\n\n")
                            append(OCR_INLINE_INSTRUCTION)
                        }
                    val attachmentInfo =
                        AttachmentInfo(
                            filePath = captureId,
                            fileName = "screen_content.txt",
                            mimeType = "text/plain",
                            fileSize = content.length.toLong(),
                            content = content
                        )

                    appendAttachment(attachmentInfo)

                    _toastEvent.emit(context.getString(R.string.attachment_screen_content_added))

                    // 清理临时截图文件
                    try {
                        File(screenshotPath).delete()
                    } catch (_: Exception) {}
                    true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _toastEvent.emit(context.getString(R.string.attachment_screen_content_failed, e.message ?: ""))
                    AppLogger.e(TAG, "Error capturing screen content", e)
                    false
                }
            }


    /** 获取设备当前通知并作为附件添加到消息 使用get_notifications AITool获取通知数据 确保在IO线程中执行 */
    suspend fun captureNotifications(limit: Int = 10): Boolean =
            withContext(Dispatchers.IO) {
                try {
                    // 创建工具参数
                    val toolParams =
                            listOf(
                                    ToolParameter("limit", limit.toString()),
                                    ToolParameter("include_ongoing", "true")
                            )

                    // 创建工具
                    val notificationsToolTask =
                            AITool(name = "get_notifications", parameters = toolParams)

                    // 执行工具
                    val result = toolHandler.executeTool(notificationsToolTask)

                    if (result.success) {
                        // 生成唯一ID
                        val captureId = "notifications_${System.currentTimeMillis()}"
                        val notificationsContent = result.result.toString()

                        // 创建附件信息
                        val attachmentInfo =
                                AttachmentInfo(
                                        filePath = captureId,
                                        fileName = "notifications.json",
                                        mimeType = "application/json",
                                        fileSize = notificationsContent.length.toLong(),
                                        content = notificationsContent
                                )

                        appendAttachment(attachmentInfo)

                        _toastEvent.emit(context.getString(R.string.attachment_notifications_added))
                        true
                    } else {
                        _toastEvent.emit(context.getString(R.string.attachment_notifications_failed, result.error ?: context.getString(R.string.attachment_unknown_error)))
                        false
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _toastEvent.emit(context.getString(R.string.attachment_notifications_failed, e.message ?: ""))
                    AppLogger.e(TAG, "Error capturing notifications", e)
                    false
                }
            }


    /** 获取设备当前位置并作为附件添加到消息 使用get_device_location AITool获取位置数据 确保在IO线程中执行 */
    suspend fun captureLocation(highAccuracy: Boolean = true): Boolean =
            withContext(Dispatchers.IO) {
                try {
                    // 创建工具参数
                    val toolParams =
                            listOf(
                                    ToolParameter("high_accuracy", highAccuracy.toString()),
                                    ToolParameter("timeout", "10") // 10秒超时
                            )

                    // 创建工具
                    val locationToolTask =
                            AITool(name = "get_device_location", parameters = toolParams)

                    // 执行工具
                    val result = toolHandler.executeTool(locationToolTask)

                    if (result.success) {
                        // 生成唯一ID
                        val captureId = "location_${System.currentTimeMillis()}"
                        val locationContent = result.result.toString()

                        // 创建附件信息
                        val attachmentInfo =
                                AttachmentInfo(
                                        filePath = captureId,
                                        fileName = "location.json",
                                        mimeType = "application/json",
                                        fileSize = locationContent.length.toLong(),
                                        content = locationContent
                                )

                        appendAttachment(attachmentInfo)

                        _toastEvent.emit(context.getString(R.string.attachment_location_added))
                        true
                    } else {
                        _toastEvent.emit(context.getString(R.string.attachment_location_failed, result.error ?: context.getString(R.string.attachment_unknown_error)))
                        false
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _toastEvent.emit(context.getString(R.string.attachment_location_failed, e.message ?: ""))
                    AppLogger.e(TAG, "Error capturing location", e)
                    false
                }
            }


    /** 获取当前时间并作为附件添加到消息 */
    suspend fun captureCurrentTime(): Boolean =
            withContext(Dispatchers.IO) {
                try {
                    val captureId = "time_${System.currentTimeMillis()}"
                    val timeText =
                        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

                    val content = context.getString(R.string.attachment_current_time, timeText)
                    val attachmentInfo =
                        AttachmentInfo(
                            filePath = captureId,
                            fileName = "time.txt",
                            mimeType = "text/plain",
                            fileSize = content.length.toLong(),
                            content = content
                        )

                    appendAttachment(attachmentInfo)

                    _toastEvent.emit(context.getString(R.string.attachment_time_added))
                    true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _toastEvent.emit(context.getString(R.string.attachment_time_failed, e.message ?: ""))
                    AppLogger.e(TAG, "Error capturing current time", e)
                    false
                }
            }


    /**
     * 捕获记忆文件夹并作为附件添加到消息
     * @param folderPaths 选中的记忆文件夹路径列表
     */
    suspend fun captureMemoryFolders(folderPaths: List<String>) =
            withContext(Dispatchers.IO) {
                try {
                    if (folderPaths.isEmpty()) {
                        _toastEvent.emit(context.getString(R.string.attachment_no_memory_folder))
                        return@withContext
                    }

                    // 生成唯一ID
                    val captureId = "memory_context_${System.currentTimeMillis()}"

                    // 构建XML格式的记忆上下文
                    val memoryContext = buildMemoryContextXml(folderPaths)

                    // 创建附件信息
                    val attachmentInfo =
                            AttachmentInfo(
                                    filePath = captureId,
                                    fileName = "memory_context.xml",
                                    mimeType = "application/xml",
                                    fileSize = memoryContext.length.toLong(),
                                    content = memoryContext
                            )

                    appendAttachment(attachmentInfo)

                    val folderCountText = if (folderPaths.size == 1) {
                        context.getString(R.string.attachment_memory_folder_added, folderPaths[0])
                    } else {
                        context.getString(R.string.attachment_memory_folders_added, folderPaths.size)
                    }
                    _toastEvent.emit(folderCountText)
                } catch (e: Exception) {
                    _toastEvent.emit(context.getString(R.string.attachment_memory_folder_failed, e.message ?: ""))
                    AppLogger.e(TAG, "Error capturing memory folders", e)
                }
            }

    /**
     * 构建记忆上下文XML字符串
     */
    private fun buildMemoryContextXml(folderPaths: List<String>): String {
        val foldersText = folderPaths.joinToString("\n") { "  - $it" }
        val examplePath = folderPaths.firstOrNull() ?: "some/folder/path"

        return """
<memory_context>
 <available_folders>
$foldersText
 </available_folders>
 <instruction>
- **CRITICAL**: To search within the folders listed above, you **MUST** use the `query_memory` tool and provide the `folder_path` parameter.
- The `folder_path` parameter's value **MUST** be one of the paths from the `<available_folders>` list.
- Autonomously decide whether a search is needed and what query to use based on the user's question.
- Example: `<tool name="query_memory"><param name="query">search query</param><param name="folder_path">$examplePath</param></tool>`
 </instruction>
</memory_context>""".trimIndent()
    }

    /** Get file name from content URI */
    private suspend fun getFileNameFromUri(uri: Uri): String =
            withContext(Dispatchers.IO) {
                val contentResolver = context.contentResolver
                var fileName = context.getString(R.string.attachment_unknown_file)

                try {
                    contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val displayNameIndex =
                                    cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (displayNameIndex != -1) {
                                fileName = cursor.getString(displayNameIndex)
                            }
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error getting file name from URI", e)
                }

                return@withContext fileName
            }

    /** Get MIME type from file path */
    private fun getMimeTypeFromPath(filePath: String): String? {
        val extension = filePath.substringAfterLast('.', "").lowercase()
        if (extension.isBlank()) return null
        return when (extension) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "txt" -> "text/plain"
            "json" -> "application/json"
            "xml" -> "application/xml"
            "pdf" -> "application/pdf"
            "doc", "docx" -> "application/msword"
            "xls", "xlsx" -> "application/vnd.ms-excel"
            "zip" -> "application/zip"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "ogg" -> "audio/ogg"
            "flac" -> "audio/flac"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "3gp" -> "video/3gpp"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
        }
    }
}
