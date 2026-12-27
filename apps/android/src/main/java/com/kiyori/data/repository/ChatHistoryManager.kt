package com.kiyori.data.repository

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.withTransaction
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.converter.*
import com.ai.assistance.operit.data.converter.ChatBoxConverter
import com.ai.assistance.operit.data.converter.ChatFormat
import com.ai.assistance.operit.data.converter.ChatGPTConverter
import com.ai.assistance.operit.data.converter.ConversionException
import com.ai.assistance.operit.data.converter.ExportFormat
import com.ai.assistance.operit.data.converter.GenericJsonConverter
import com.ai.assistance.operit.data.converter.MarkdownConverter
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.CharacterCardChatStats
import com.ai.assistance.operit.data.model.CharacterGroupChatStats
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessageLocatorPreview
import com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus
import com.ai.assistance.operit.data.model.ConversationAuditVisibility
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.MessageVariantEntity
import com.ai.assistance.operit.data.model.OperitArchivedChat
import com.ai.assistance.operit.data.model.OperitArchivedConversationAudit
import com.ai.assistance.operit.data.model.OperitArchivedMessageVariant
import com.ai.assistance.operit.data.model.OperitChatArchive
import com.ai.assistance.operit.data.model.ProviderUsageAggregate
import com.ai.assistance.operit.data.model.WorkspaceRenameResult
import com.google.gson.GsonBuilder
import com.google.gson.internal.Streams
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.kiyori.data.audit.ConversationAuditEventRequest
import com.kiyori.data.audit.ConversationAuditPayloadInput
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.data.audit.ConversationMessageRevisionRequest
import com.kiyori.data.audit.toOperitArchivedChat
import com.kiyori.data.exporter.*
import com.kiyori.data.exporter.HtmlExporter
import com.kiyori.data.exporter.MarkdownExporter
import com.kiyori.data.exporter.TextExporter
import com.kiyori.platform.storage.KiyoriBackupPaths
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.runtime.chat.AssistantReplayEligibility
import com.kiyori.runtime.chat.AssistantReplayHistoryProjector
import com.kiyori.runtime.chat.AssistantReplayHistoryRepairPolicy
import com.kiyori.runtime.chat.AssistantReplayHistoryRepairReport
import com.kiyori.runtime.chat.ConversationCompactionCommitDecision
import com.kiyori.runtime.chat.ConversationCompactionCommitResult
import com.kiyori.runtime.chat.ConversationCompactionContract
import com.kiyori.runtime.chat.ConversationCompactionRejection
import com.kiyori.runtime.chat.ConversationCompactionRouteIdentity
import com.kiyori.runtime.chat.ConversationCompactionSnapshot
import com.kiyori.runtime.chat.ConversationCompactionUsage
import com.kiyori.runtime.chat.ConversationToolResultPruningReport
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject

// 仅保留这个DataStore用于存储当前聊天ID
private val Context.currentChatIdDataStore by preferencesDataStore(name = "current_chat_id")

data class ChatExportProgress(
    val isLongText: Boolean,
    val progress: Float,
    val processedCharacters: Long,
    val totalCharacters: Long,
)

data class ChatExportResult(
    val filePath: String,
    val chatCount: Int,
)

private fun chatExportAttributes(file: File): BasicFileAttributes {
    val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    check(attrs.isRegularFile) { "Chat export target is no longer a regular file" }
    return attrs
}

private class ChatExportCleanupException(cause: Throwable? = null) :
    IOException("Could not confirm chat export cleanup; an incomplete file may remain", cause)

internal suspend fun writeChatExportFile(
    requested: File,
    attributes: (File) -> BasicFileAttributes = ::chatExportAttributes,
    write: suspend (OutputStream) -> Unit,
): File {
    var candidate = requested
    var suffix = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        // 只有打开目标时的重名才换名。写入期间的异常不能触发重试或重放导出。
        val output = try {
            Files.newOutputStream(candidate.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        } catch (_: FileAlreadyExistsException) {
            suffix++
            val extension = requested.extension.let { if (it.isEmpty()) "" else ".$it" }
            candidate = File(requested.parentFile, "${requested.nameWithoutExtension}_$suffix$extension")
            continue
        }
        // CREATE_NEW 隔离并发导出。长度只能排除异常，不能证明路径归属或防止跨进程换名。
        var createdKey: Any? = null
        var written = 0L
        try {
            val counted = object : FilterOutputStream(output) {
                override fun write(b: Int) {
                    out.write(b)
                    written++
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    out.write(b, off, len)
                    written += len
                }
            }
            counted.use {
                val initial = attributes(candidate)
                check(initial.size() == 0L) { "Chat export target was replaced" }
                createdKey = initial.fileKey()
                currentCoroutineContext().ensureActive()
                write(it)
            }
            currentCoroutineContext().ensureActive()
            val finished = attributes(candidate)
            check(finished.fileKey() == createdKey && finished.size() == written) { "Chat export target was replaced" }
            return candidate
        } catch (failure: Throwable) {
            try {
                val current = attributes(candidate)
                if (createdKey != null && createdKey == current.fileKey() && written == current.size()) {
                    Files.deleteIfExists(candidate.toPath())
                } else {
                    failure.addSuppressed(ChatExportCleanupException())
                }
            } catch (cleanup: Exception) {
                failure.addSuppressed(ChatExportCleanupException(cleanup))
            }
            throw failure
        }
    }
}

internal fun selectChatHistoriesForExport(
    chatHistories: List<ChatHistory>,
    selectedChatIds: Set<String>?,
): List<ChatHistory> {
    // 通用聊天归档面向用户可见的主对话；完整子智能体谱系由原始数据库备份承载。
    // 不允许把子会话平铺成主对话导出，也不让它们出现在导出选择列表里。
    val exportable = chatHistories.filterNot { it.isSubagent }
    return if (selectedChatIds == null) {
        exportable
    } else {
        exportable.filter { it.id in selectedChatIds }
    }
}

internal class ChatExportProgressReporter(
    private val totalCharacters: Long,
    private val onProgress: ((ChatExportProgress) -> Unit)?,
    private val updateCharacterCount: Long = 256 * 1024L,
) {
    private var processedCharacters = 0L
    private var lastReportedCharacters = 0L
    private var hasReported = false

    init {
        require(totalCharacters >= 0L) { "Total character count must not be negative." }
        require(updateCharacterCount > 0L) { "Progress update interval must be positive." }
    }

    fun recordCharacters(characterCount: Long) {
        require(characterCount >= 0L) { "Written character count must not be negative." }
        processedCharacters += characterCount.coerceAtMost(totalCharacters - processedCharacters)
        report()
    }

    fun report(force: Boolean = false) {
        val changedCharacters = processedCharacters - lastReportedCharacters
        if (!force && changedCharacters < updateCharacterCount) {
            return
        }
        if (hasReported && processedCharacters == lastReportedCharacters) {
            return
        }

        lastReportedCharacters = processedCharacters
        hasReported = true
        val progress =
            if (totalCharacters == 0L) {
                1f
            } else {
                processedCharacters.toFloat() / totalCharacters.toFloat()
            }
        onProgress?.invoke(
            ChatExportProgress(
                isLongText = true,
                progress = progress.coerceIn(0f, 1f),
                processedCharacters = processedCharacters,
                totalCharacters = totalCharacters,
            )
        )
    }

    fun complete() {
        processedCharacters = totalCharacters
        report(force = true)
    }
}

class ChatHistoryManager private constructor(private val context: Context) {
    companion object {
        private const val TAG = "ChatHistoryManager"
        private const val LOCATOR_PREVIEW_CHAR_COUNT = 48
        private const val TEXT_EXPORT_STREAMING_THRESHOLD_CHARACTER_COUNT = 4_000_000L
        private const val TEXT_EXPORT_WRITER_BUFFER_SIZE = 64 * 1024
        private const val AUDIT_PACKAGE_MANIFEST_ENTRY = "manifest.json"
        private const val AUDIT_PACKAGE_CHAT_ENTRY = "chat.json"
        private const val AUDIT_PACKAGE_AUDIT_ENTRY = "audit.json"
        private const val MAX_AUDIT_PACKAGE_ENTRY_COUNT = 100_000
        private const val MAX_AUDIT_PACKAGE_ENTRY_BYTES = 256L * 1024L * 1024L
        private const val MAX_AUDIT_PACKAGE_TOTAL_BYTES = 512L * 1024L * 1024L

        @Volatile
        private var INSTANCE: ChatHistoryManager? = null

        @Volatile
        var onBeforeCascadeDeleteSubagents: (suspend (parentChatId: String, descendantIds: List<String>) -> Unit)? = null

        /** ACT-02 / ACT-03：仅在 Room 删除事务真实提交后回调，清理已删除会话的运行元数据与缓存。 */
        @Volatile
        var onAfterCascadeDeleteSubagents: ((deletedChatIds: Collection<String>) -> Unit)? = null


        fun getInstance(context: Context): ChatHistoryManager {
            return INSTANCE
                ?: synchronized(this) {
                    // 并发首次访问也必须共享同一个聊天仓储及其会话互斥锁。
                    INSTANCE?.let { return@synchronized it }
                    val instance = ChatHistoryManager(context.applicationContext)
                    INSTANCE = instance
                    instance
                }
        }
    }

    // 单例生命周期内只由这一作用域持有预加载、共享流与当前选择观察。
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // 使用Room数据库
    private val database = AppDatabase.getDatabase(context)
    private val chatDao = database.chatDao()
    private val messageDao = database.messageDao()
    private val messageVariantDao = database.messageVariantDao()
    private val chatContentDao = database.chatContentDao()
    private val conversationAuditRepository = ConversationAuditRepository.from(context)
    private val operitArchiveJson =
        Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
            isLenient = true
        }

    private data class ImportCounters(
        var newCount: Int = 0,
        var updatedCount: Int = 0,
        var skippedCount: Int = 0,
    )

    private sealed interface StreamImportedChat {
        data class Archive(val chat: OperitArchivedChat) : StreamImportedChat

        data class Legacy(val history: ChatHistory) : StreamImportedChat
    }

    private fun hydrateMessages(
        messageEntities: List<MessageEntity>,
        variants: List<MessageVariantEntity>,
    ): List<ChatMessage> {
        val variantsByTimestamp = variants.groupBy { it.messageTimestamp }
        return messageEntities.map { messageEntity ->
            val baseMessage = messageEntity.toChatMessage()
            val messageVariants = variantsByTimestamp[messageEntity.timestamp].orEmpty()
            val variantCount = messageVariants.size + 1
            if (messageEntity.selectedVariantIndex == 0) {
                baseMessage.copy(
                    selectedVariantIndex = 0,
                    variantCount = variantCount,
                )
            } else {
                val selectedVariant =
                    messageVariants.first { it.variantIndex == messageEntity.selectedVariantIndex }
                selectedVariant.applyTo(baseMessage, variantCount)
            }
        }
    }

    private suspend fun hydrateMessages(
        chatId: String,
        messageEntities: List<MessageEntity>,
    ): List<ChatMessage> {
        if (messageEntities.isEmpty()) {
            return emptyList()
        }
        val visibleTimestamps = messageEntities.map { it.timestamp }
        val variants = chatContentDao.getVariantsForMessages(chatId, visibleTimestamps)
        return hydrateMessages(messageEntities, variants)
    }

    private suspend fun loadDisplayHistory(chatHistory: ChatHistory): ChatHistory {
        val messages = loadChatMessages(chatHistory.id)
        return chatHistory.copy(messages = messages)
    }

    private suspend fun loadDisplayHistories(chatHistories: List<ChatHistory>): List<ChatHistory> {
        val completeHistories = mutableListOf<ChatHistory>()
        for (chatHistory in chatHistories) {
            currentCoroutineContext().ensureActive()
            completeHistories.add(loadDisplayHistory(chatHistory))
        }
        return completeHistories
    }

    private suspend fun buildOperitArchivedChat(chatHistory: ChatHistory): OperitArchivedChat {
        conversationAuditRepository.reconstructLegacyAuditIfNeeded(chatHistory.id)
        val auditSnapshot =
            conversationAuditRepository.createExportSnapshot(
                chatId = chatHistory.id,
                sealReason = "CHAT_ARCHIVE_EXPORTED",
            )
        return auditSnapshot.toOperitArchivedChat(includeAudit = true)
    }

    private suspend fun exportOperitArchiveJsonStream(
        file: File,
        chatHistories: List<ChatHistory>,
    ): File {
        AppLogger.d(TAG, "开始流式导出 Operit 聊天记录，共 ${chatHistories.size} 个会话")
        val exported = writeChatExportFile(file) { output ->
            OutputStreamWriter(output, StandardCharsets.UTF_8).use { streamWriter ->
                BufferedWriter(streamWriter).use { writer ->
                    writer.append("{\n")
                    writer.append("  \"archiveType\": ")
                    writer.append(operitArchiveJson.encodeToString(OperitChatArchive.ARCHIVE_TYPE))
                    writer.append(",\n")
                    writer.append("  \"formatVersion\": ${OperitChatArchive.CURRENT_FORMAT_VERSION},\n")
                    writer.append("  \"exportedAt\": ${System.currentTimeMillis()},\n")
                    writer.append("  \"chats\": [")

                    chatHistories.forEachIndexed { index, chatHistory ->
                        currentCoroutineContext().ensureActive()
                        val archivedChat = buildOperitArchivedChat(chatHistory)
                        if (index == 0) {
                            writer.append('\n')
                        } else {
                            writer.append(",\n")
                        }
                        writer.append(operitArchiveJson.encodeToString(archivedChat))
                        writer.flush()
                        if ((index + 1) % 20 == 0 || index == chatHistories.lastIndex) {
                            AppLogger.d(
                                TAG,
                                "流式导出进度: ${index + 1}/${chatHistories.size}，chatId=${archivedChat.id}，messages=${archivedChat.messages.size}",
                            )
                        }
                    }

                    if (chatHistories.isNotEmpty()) {
                        writer.append('\n')
                    }
                    writer.append("  ]\n")
                    writer.append("}\n")
                }
            }
        }
        AppLogger.d(TAG, "流式导出 Operit 聊天记录完成，共 ${chatHistories.size} 个会话")
        return exported
    }

    private fun <T> decodeStreamElement(
        reader: JsonReader,
        decode: (String) -> T,
    ): T {
        val element = Streams.parse(reader)
        return decode(element.toString())
    }

    private suspend fun consumeImportedChat(
        imported: StreamImportedChat,
        existingIds: MutableSet<String>,
        counters: ImportCounters,
        importedIndex: Int,
    ) {
        currentCoroutineContext().ensureActive()
        when (imported) {
            is StreamImportedChat.Archive -> {
                val archivedChat = imported.chat
                if (archivedChat.messages.isEmpty()) {
                    counters.skippedCount++
                    AppLogger.w(TAG, "流式导入跳过空归档会话: index=$importedIndex, chatId=${archivedChat.id}")
                    return
                }

                val auditArchive = archivedChat.conversationAudit
                val existed = existingIds.contains(archivedChat.id)
                if (auditArchive != null) {
                    require(!existed) {
                        "带完整审计的 v3 对话不能覆盖同 ID 现有对话：${archivedChat.id}"
                    }
                    saveArchivedChat(archivedChat)
                    try {
                        conversationAuditRepository.importPortableAudit(
                            chatId = archivedChat.id,
                            archive = auditArchive,
                        )
                    } catch (error: Exception) {
                        // 审计导入失败时不能留下已经保存但审计不完整的对话。
                        withContext(NonCancellable) {
                            try {
                                chatDao.deleteChat(archivedChat.id)
                                conversationAuditRepository.cleanupUnreferencedPayloads()
                            } catch (cleanupError: Exception) {
                                if (cleanupError is CancellationException) throw cleanupError
                                error.addSuppressed(cleanupError)
                            }
                        }
                        throw error
                    }
                    counters.newCount++
                    existingIds.add(archivedChat.id)
                } else {
                    if (existed) {
                        counters.updatedCount++
                    } else {
                        counters.newCount++
                        existingIds.add(archivedChat.id)
                    }
                    saveArchivedChat(archivedChat)
                    conversationAuditRepository.reconstructLegacyAuditIfNeeded(archivedChat.id)
                }

                if (importedIndex % 20 == 0) {
                    AppLogger.d(
                        TAG,
                        "流式导入进度: index=$importedIndex, archive chatId=${archivedChat.id}, messages=${archivedChat.messages.size}, new=${counters.newCount}, updated=${counters.updatedCount}, skipped=${counters.skippedCount}",
                    )
                }
            }

            is StreamImportedChat.Legacy -> {
                val chatHistory = imported.history
                if (chatHistory.messages.isEmpty()) {
                    counters.skippedCount++
                    AppLogger.w(TAG, "流式导入跳过空会话: index=$importedIndex, chatId=${chatHistory.id}")
                    return
                }

                val existed = existingIds.contains(chatHistory.id)
                if (existed) {
                    counters.updatedCount++
                } else {
                    counters.newCount++
                    existingIds.add(chatHistory.id)
                }

                saveChatHistory(chatHistory)
                conversationAuditRepository.reconstructLegacyAuditIfNeeded(chatHistory.id)

                if (importedIndex % 20 == 0) {
                    AppLogger.d(
                        TAG,
                        "流式导入进度: index=$importedIndex, legacy chatId=${chatHistory.id}, messages=${chatHistory.messages.size}, new=${counters.newCount}, updated=${counters.updatedCount}, skipped=${counters.skippedCount}",
                    )
                }
            }
        }
    }

    private suspend fun importOperitChatHistoriesStream(
        inputStream: InputStream,
        existingIds: MutableSet<String>,
    ): ChatImportResult {
        val counters = ImportCounters()
        var importedIndex = 0
        var archiveType: String? = null
        var formatVersion: Int? = null

        inputStream.use { input ->
            InputStreamReader(input, StandardCharsets.UTF_8).use { streamReader ->
                JsonReader(streamReader).use { reader ->
                    reader.isLenient = true
                    when (reader.peek()) {
                        JsonToken.END_DOCUMENT -> {
                            throw Exception(context.getString(R.string.chat_history_imported_file_empty))
                        }

                        JsonToken.BEGIN_OBJECT -> {
                            AppLogger.d(TAG, "检测到 Operit 归档对象，开始流式导入")
                            reader.beginObject()
                            while (reader.hasNext()) {
                                currentCoroutineContext().ensureActive()
                                when (reader.nextName()) {
                                    "archiveType" -> {
                                        archiveType = reader.nextString()
                                        require(archiveType == OperitChatArchive.ARCHIVE_TYPE) {
                                            "不支持的聊天归档类型：$archiveType"
                                        }
                                    }

                                    "formatVersion" -> {
                                        formatVersion = reader.nextInt()
                                        require(formatVersion in 1..OperitChatArchive.CURRENT_FORMAT_VERSION) {
                                            "不支持的聊天归档版本：$formatVersion"
                                        }
                                    }

                                    "chats" -> {
                                        require(archiveType == OperitChatArchive.ARCHIVE_TYPE) {
                                            "聊天归档缺少有效 archiveType"
                                        }
                                        val resolvedFormatVersion =
                                            requireNotNull(formatVersion) {
                                                "聊天归档缺少 formatVersion"
                                            }
                                        reader.beginArray()
                                        while (reader.hasNext()) {
                                            currentCoroutineContext().ensureActive()
                                            importedIndex++
                                            val archivedChat =
                                                decodeStreamElement(reader) {
                                                    operitArchiveJson.decodeFromString<OperitArchivedChat>(it)
                                                }
                                            require(
                                                resolvedFormatVersion < 3 ||
                                                    archivedChat.conversationAudit != null
                                            ) {
                                                "聊天归档 v3 缺少完整审计：${archivedChat.id}"
                                            }
                                            consumeImportedChat(
                                                StreamImportedChat.Archive(archivedChat),
                                                existingIds,
                                                counters,
                                                importedIndex,
                                            )
                                        }
                                        reader.endArray()
                                    }

                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                            require(archiveType == OperitChatArchive.ARCHIVE_TYPE) {
                                "聊天归档缺少有效 archiveType"
                            }
                            requireNotNull(formatVersion) {
                                "聊天归档缺少 formatVersion"
                            }
                        }

                        JsonToken.BEGIN_ARRAY -> {
                            AppLogger.d(TAG, "检测到旧版聊天数组，开始流式导入")
                            reader.beginArray()
                            while (reader.hasNext()) {
                                currentCoroutineContext().ensureActive()
                                importedIndex++
                                val chatHistory =
                                    decodeStreamElement(reader) {
                                        operitArchiveJson.decodeFromString<ChatHistory>(it)
                                    }
                                consumeImportedChat(
                                    StreamImportedChat.Legacy(chatHistory),
                                    existingIds,
                                    counters,
                                    importedIndex,
                                )
                            }
                            reader.endArray()
                        }

                        else -> {
                            throw Exception(context.getString(R.string.chat_history_parse_backup_failed, "unexpected json token"))
                        }
                    }
                }

            }
        }
        AppLogger.d(
            TAG,
            "流式导入完成: total=$importedIndex, new=${counters.newCount}, updated=${counters.updatedCount}, skipped=${counters.skippedCount}",
        )
        return ChatImportResult(counters.newCount, counters.updatedCount, counters.skippedCount)
    }

    private suspend fun importConversationAuditPackageStream(
        inputStream: InputStream,
        existingIds: MutableSet<String>,
    ): ChatImportResult {
        var manifestBytes: ByteArray? = null
        var chatBytes: ByteArray? = null
        var auditBytes: ByteArray? = null
        val payloadEvidence = mutableMapOf<String, AuditPackagePayloadEvidence>()
        val seenEntries = mutableSetOf<String>()
        var entryCount = 0
        var totalUncompressedBytes = 0L

        inputStream.use { input ->
            BufferedInputStream(input).use { buffered ->
                ZipInputStream(buffered).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        currentCoroutineContext().ensureActive()
                        entryCount++
                        require(entryCount <= MAX_AUDIT_PACKAGE_ENTRY_COUNT) {
                            "对话审计包条目数量超过限制"
                        }
                        val entryName = entry.name
                        require(isSafeAuditPackageEntry(entryName)) {
                            "对话审计包包含不安全路径：$entryName"
                        }
                        require(seenEntries.add(entryName)) {
                            "对话审计包包含重复条目：$entryName"
                        }
                        if (!entry.isDirectory) {
                            val capture =
                                entryName == AUDIT_PACKAGE_MANIFEST_ENTRY ||
                                    entryName == AUDIT_PACKAGE_CHAT_ENTRY ||
                                    entryName == AUDIT_PACKAGE_AUDIT_ENTRY
                            val output = if (capture) ByteArrayOutputStream() else null
                            val payloadDigest =
                                if (entryName.startsWith("payloads/")) {
                                    MessageDigest.getInstance("SHA-256")
                                } else {
                                    null
                                }
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var entryBytes = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = zip.read(buffer)
                                if (read < 0) {
                                    break
                                }
                                entryBytes += read
                                totalUncompressedBytes += read
                                require(entryBytes <= MAX_AUDIT_PACKAGE_ENTRY_BYTES) {
                                    "对话审计包条目超过大小限制：$entryName"
                                }
                                require(totalUncompressedBytes <= MAX_AUDIT_PACKAGE_TOTAL_BYTES) {
                                    "对话审计包解压后总大小超过限制"
                                }
                                output?.write(buffer, 0, read)
                                payloadDigest?.update(buffer, 0, read)
                            }
                            val bytes = output?.toByteArray()
                            when (entryName) {
                                AUDIT_PACKAGE_MANIFEST_ENTRY -> manifestBytes = requireNotNull(bytes)
                                AUDIT_PACKAGE_CHAT_ENTRY -> chatBytes = requireNotNull(bytes)
                                AUDIT_PACKAGE_AUDIT_ENTRY -> auditBytes = requireNotNull(bytes)
                            }
                            if (payloadDigest != null) {
                                payloadEvidence[entryName] =
                                    AuditPackagePayloadEvidence(
                                        byteCount = entryBytes,
                                        sha256 =
                                            payloadDigest
                                                .digest()
                                                .joinToString("") { byte -> "%02x".format(byte) },
                                    )
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }

            }
        }
        val manifest =
            JSONObject(
                requireNotNull(manifestBytes) {
                    "对话审计包缺少 $AUDIT_PACKAGE_MANIFEST_ENTRY"
                }.toString(Charsets.UTF_8)
            )
        require(manifest.getString("archiveType") == "kiyori_conversation_audit") {
            "不支持的对话审计包类型"
        }
        require(manifest.getInt("formatVersion") == 1) {
            "不支持的对话审计包版本"
        }
        val archivedChat =
            operitArchiveJson.decodeFromString<OperitArchivedChat>(
                requireNotNull(chatBytes) {
                    "对话审计包缺少 $AUDIT_PACKAGE_CHAT_ENTRY"
                }.toString(Charsets.UTF_8)
            )
        require(archivedChat.conversationAudit == null) {
            "对话审计包 chat.json 不得重复嵌入审计正文"
        }
        val audit =
            operitArchiveJson.decodeFromString<OperitArchivedConversationAudit>(
                requireNotNull(auditBytes) {
                    "对话审计包缺少 $AUDIT_PACKAGE_AUDIT_ENTRY"
                }.toString(Charsets.UTF_8)
            )
        require(manifest.getString("chatId") == archivedChat.id) {
            "对话审计包 manifest 与聊天 ID 不一致"
        }
        require(audit.audit.chatId == archivedChat.id) {
            "对话审计包聊天与审计 ID 不一致"
        }
        val expectedPayloadEntries =
            audit.payloads.associate { payload ->
                val extension =
                    if (payload.encoding.equals("utf-8", ignoreCase = true)) {
                        "txt"
                    } else {
                        "bin"
                    }
                "payloads/${payload.payloadSha256}.$extension" to payload
            }
        require(payloadEvidence.keys == expectedPayloadEntries.keys) {
            "对话审计包 payload 条目集合与 audit.json 不一致"
        }
        payloadEvidence.forEach { (entryName, evidence) ->
            val payload = requireNotNull(expectedPayloadEntries[entryName])
            require(evidence.byteCount == payload.plainByteCount) {
                "对话审计包 payload 字节数不匹配：$entryName"
            }
            require(evidence.sha256 == payload.payloadSha256) {
                "对话审计包 payload 哈希不匹配：$entryName"
            }
        }
        val counters = ImportCounters()
        consumeImportedChat(
            imported =
                StreamImportedChat.Archive(
                    archivedChat.copy(conversationAudit = audit)
                ),
            existingIds = existingIds,
            counters = counters,
            importedIndex = 1,
        )
        return ChatImportResult(counters.newCount, counters.updatedCount, counters.skippedCount)
    }

    private fun isSafeAuditPackageEntry(entryName: String): Boolean {
        if (entryName.isBlank() || entryName.startsWith('/') || entryName.contains('\\')) {
            return false
        }
        return entryName.split('/').none { segment ->
            segment.isBlank() || segment == "." || segment == ".."
        }
    }

    private data class AuditPackagePayloadEvidence(
        val byteCount: Long,
        val sha256: String,
    )

    init {
        // 确保数据库被初始化
        AppLogger.d(TAG, "ChatHistoryManager初始化，预加载数据库")
        // 与共享流和当前选择观察共用单例作用域。
        managerScope.launch {
            try {
                // 预先尝试执行一个简单查询
                val chats = chatDao.getAllChats().first()
                AppLogger.d(TAG, "数据库预加载完成，现有聊天数：${chats.size}")
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "数据库预加载失败", e)
            }
        }
    }

    // 互斥锁用于同步操作
    private val globalMutex = Mutex()
    private val chatMutexes = ConcurrentHashMap<String, Mutex>()

    private fun chatMutex(chatId: String): Mutex {
        return chatMutexes.computeIfAbsent(chatId) { Mutex() }
    }

    // DataStore键
    private object PreferencesKeys {
        val CURRENT_CHAT_ID = stringPreferencesKey("current_chat_id")
    }

    // 辅助函数：将ChatEntity转换为ChatHistory
    private fun ChatEntity.toChatHistory(): ChatHistory {
        val createdAt = Instant.ofEpochMilli(this.createdAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()

        val updatedAt = Instant.ofEpochMilli(this.updatedAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()

        return ChatHistory(
            id = this.id,
            title = this.title,
            messages = emptyList(), // 关键改动：不加载完整消息，以提高侧边栏性能
            createdAt = createdAt,
            updatedAt = updatedAt,
            inputTokens = this.inputTokens,
            outputTokens = this.outputTokens,
            currentWindowSize = this.currentWindowSize,
            providerRequestCount = this.providerRequestCount,
            providerUsageRequestCount = this.providerUsageRequestCount,
            providerCacheMetricRequestCount = this.providerCacheMetricRequestCount,
            providerCacheMetricPromptTokens = this.providerCacheMetricPromptTokens,
            providerTotalInputTokens = this.providerTotalInputTokens,
            providerUncachedInputTokens = this.providerUncachedInputTokens,
            providerCacheReadTokens = this.providerCacheReadTokens,
            providerCacheWriteTokens = this.providerCacheWriteTokens,
            providerOutputTokens = this.providerOutputTokens,
            providerReasoningTokens = this.providerReasoningTokens,
            providerReasoningMetricRequestCount = this.providerReasoningMetricRequestCount,
            providerCacheWriteMetricRequestCount = this.providerCacheWriteMetricRequestCount,
            group = this.group, // 映射group字段
            displayOrder = this.displayOrder,
            workspace = this.workspace, // 映射workspace字段
            workspaceEnv = this.workspaceEnv, // 映射workspaceEnv字段
            parentChatId = this.parentChatId, // 映射parentChatId字段
            characterCardName = this.characterCardName, // 映射characterCardName字段
            characterGroupId = this.characterGroupId, // 映射characterGroupId字段
            locked = this.locked,
            pinned = this.pinned,
            archived = this.archived,
            archivedAt = this.archivedAt,
            planModeEnabled = this.planModeEnabled,
            subagentModeEnabled = this.subagentModeEnabled,
            isSubagent = this.isSubagent
        )
    }

    // 获取所有聊天历史（转换为UI层需要的ChatHistory对象）
    private val _chatHistoriesFlow: Flow<List<ChatHistory>> =
        // 使用原始的Flow方式，这样可以确保数据库变化时会自动刷新
        chatDao.getAllChats().map { chatEntities ->
            // AppLogger.d(TAG, "加载聊天列表，共 ${chatEntities.size} 个聊天")

            // 使用withContext将处理移至IO线程
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                chatEntities.map { it.toChatHistory() }
            }
        }

    // 转换为StateFlow以便共享
    val chatHistoriesFlow =
        _chatHistoriesFlow.stateIn(
            managerScope,
            SharingStarted.Lazily,
            emptyList()
        )

    /** Reads persisted metadata for a specific chat without subscribing to the UI cache. */
    suspend fun getChatHistorySnapshot(chatId: String): ChatHistory? =
        withContext(Dispatchers.IO) {
            chatDao.getChatById(chatId)?.toChatHistory()
        }

    suspend fun getTotalChatCount(): Int {
        return withContext(Dispatchers.IO) { chatDao.getTotalChatCount() }
    }

    suspend fun isWorkspaceEnvironmentBound(environment: String): Boolean =
        chatDao.isWorkspaceEnvironmentBound(environment)

    suspend fun getTotalMessageCount(): Int {
        return withContext(Dispatchers.IO) { messageDao.getTotalMessageCount() }
    }

    suspend fun getMessageCountsByChatId(): Map<String, Int> {
        return withContext(Dispatchers.IO) {
            try {
                messageDao.getMessageCountsByChatId().associate { it.chatId to it.count }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to get message counts by chatId", e)
                emptyMap()
            }
        }
    }

    // 角色卡聊天统计
    val characterCardStatsFlow: Flow<List<CharacterCardChatStats>> =
        chatDao.getCharacterCardChatStats()
    val characterGroupStatsFlow: Flow<List<CharacterGroupChatStats>> =
        chatDao.getCharacterGroupChatStats()

    /**
     * 根据角色卡过滤聊天历史
     * @param characterCardName 角色卡名称
     * @param isDefault 是否为默认角色卡
     * @return 过滤后的聊天历史Flow
     */
    fun getChatHistoriesByCharacterCard(
        characterCardName: String,
        isDefault: Boolean
    ): Flow<List<ChatHistory>> {
        val sourceFlow = if (isDefault) {
            // 默认角色卡：显示该角色卡名称的对话 + 所有characterCardName为null的对话
            chatDao.getChatsByCharacterCardOrNull(characterCardName)
        } else {
            // 非默认角色卡：只显示该角色卡名称的对话
            chatDao.getChatsByCharacterCard(characterCardName)
        }

        return sourceFlow.map { chatEntities ->
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                chatEntities.map { it.toChatHistory() }
            }
        }
    }

    private val currentSelectionObserver = CurrentChatSelectionObserver(
        managerScope,
    ) { context.currentChatIdDataStore.data.map { it[PreferencesKeys.CURRENT_CHAT_ID] } }
    val currentChatIdFlow = currentSelectionObserver.currentChatId
    val currentChatSelectionReadState = currentSelectionObserver.state

    fun retryCurrentChatSelection(expected: ChatSelectionReadState.Failed) =
        currentSelectionObserver.retry(expected)

    /**
     * 读取 DataStore 已持久化的当前会话 ID。
     *
     * 启动流程不能直接读取惰性 StateFlow 的初始 null，否则可能把尚未发出首个持久化值的
     * 既有安装误判为没有当前会话。
     */
    suspend fun readPersistedCurrentChatId(): String? =
        context.currentChatIdDataStore.data.first()[PreferencesKeys.CURRENT_CHAT_ID]

    private fun validateArchivedMessageVariants(
        message: ChatMessage,
        variants: List<OperitArchivedMessageVariant>,
    ) {
        if (variants.isEmpty()) {
            return
        }

        require(message.sender == "ai") {
            "Only AI messages can contain archived variants"
        }
        require(message.selectedVariantIndex >= 0) {
            "Selected variant index must not be negative for message ${message.timestamp}"
        }

        val variantIndices = variants.map { it.variantIndex }
        require(variantIndices.all { it > 0 }) {
            "Variant indices must be positive for message ${message.timestamp}"
        }
        require(variantIndices.distinct().size == variantIndices.size) {
            "Duplicate variant indices found for message ${message.timestamp}"
        }
        require(
            message.selectedVariantIndex == 0 ||
                variantIndices.contains(message.selectedVariantIndex),
        ) {
            "Selected variant ${message.selectedVariantIndex} is missing for message ${message.timestamp}"
        }
    }

    private suspend fun saveChatHistoryInternal(
        history: ChatHistory,
        variantsByTimestamp: Map<Long, List<OperitArchivedMessageVariant>> = emptyMap(),
    ) {
        chatMutex(history.id).withLock {
            try {
                // 创建聊天实体
                val chatEntity = ChatEntity.fromChatHistory(history)

                // 保存聊天实体
                chatDao.insertChat(chatEntity)

                // 先删除该聊天的所有现有消息
                messageDao.deleteAllMessagesForChat(chatEntity.id)
                messageVariantDao.deleteAllVariantsForChat(chatEntity.id)

                // 批量插入所有消息
                val messageEntities =
                    history.messages.mapIndexed { index, message ->
                        val archivedVariants =
                            variantsByTimestamp[message.timestamp]
                                .orEmpty()
                                .sortedBy { it.variantIndex }
                        if (archivedVariants.isNotEmpty()) {
                            validateArchivedMessageVariants(message, archivedVariants)
                        }
                        MessageEntity.fromChatMessage(
                            chatEntity.id,
                            if (archivedVariants.isEmpty()) {
                                message.copy(selectedVariantIndex = 0, variantCount = 1)
                            } else {
                                message.copy(variantCount = archivedVariants.size + 1)
                            },
                            index,
                        )
                    }
                messageDao.insertMessages(messageEntities)

                val variantEntities =
                    history.messages.flatMap { message ->
                        variantsByTimestamp[message.timestamp]
                            .orEmpty()
                            .sortedBy { it.variantIndex }
                            .map { variant ->
                                variant.toEntity(
                                    chatId = chatEntity.id,
                                    messageTimestamp = message.timestamp,
                                )
                            }
                    }
                if (variantEntities.isNotEmpty()) {
                    messageVariantDao.insertVariants(variantEntities)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                throw e
            }
        }
    }

    // 保存聊天历史
    suspend fun saveChatHistory(history: ChatHistory) {
        saveChatHistoryInternal(history)
    }

    private suspend fun saveArchivedChat(history: OperitArchivedChat) {
        val variantsByTimestamp =
            history.messages.associate { archivedMessage ->
                archivedMessage.baseMessage.timestamp to archivedMessage.variants
            }
        saveChatHistoryInternal(history.toChatHistory(), variantsByTimestamp)
    }

    /** 更新聊天锁定状态 */
    suspend fun updateChatLocked(chatId: String, locked: Boolean) {
        chatMutex(chatId).withLock {
            try {
                // UI 打开后对话仍可能被另一入口删除；零行更新不能冒充保存成功。
                check(chatDao.updateChatLocked(chatId, locked) == 1) { "Chat no longer exists" }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat locked state for chat $chatId", e)
                throw e
            }
        }
    }

    /** 更新聊天置顶状态 */
    suspend fun updateChatPinned(chatId: String, pinned: Boolean) {
        chatMutex(chatId).withLock {
            try {
                check(chatDao.updateChatPinned(chatId, pinned) == 1) { "Chat no longer exists" }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat pinned state for chat $chatId", e)
                throw e
            }
        }
    }

    /** 更新聊天归档状态（不破坏原分组与项目绑定，还原后即回原位） */
    suspend fun updateChatArchived(chatId: String, archived: Boolean) {
        chatMutex(chatId).withLock {
            try {
                val archivedAt = if (archived) System.currentTimeMillis() else null
                check(chatDao.updateChatArchived(chatId, archived, archivedAt) == 1) { "Chat no longer exists" }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat archived state for chat $chatId", e)
                throw e
            }
        }
    }

    /** 查询所有已归档且未锁定的对话 ID */
    suspend fun getArchivedUnlockedChatIds(): List<String> = withContext(Dispatchers.IO) {
        chatDao.getArchivedUnlockedChatIds()
    }

    /** 更新聊天原生只读计划模式开关 */
    suspend fun updateChatPlanMode(chatId: String, enabled: Boolean) {
        chatMutex(chatId).withLock {
            try {
                check(chatDao.updateChatPlanMode(chatId, enabled) == 1) { "Chat no longer exists" }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat plan mode for chat $chatId", e)
                throw e
            }
        }
    }

    private suspend fun persistMessageLocked(chatId: String, messageToPersist: ChatMessage): ChatMessage {
        val nextOrderIndex = (messageDao.getMaxOrderIndex(chatId) ?: -1) + 1
        val messageEntity =
            MessageEntity.fromChatMessage(
                chatId = chatId,
                message = messageToPersist,
                orderIndex = nextOrderIndex,
            )
        messageDao.insertMessage(messageEntity)

        chatDao.getChatById(chatId)?.let { chat ->
            chatDao.updateChatMetadata(
                chatId = chatId,
                title = chat.title,
                timestamp = System.currentTimeMillis(),
                inputTokens = chat.inputTokens,
                outputTokens = chat.outputTokens,
                currentWindowSize = chat.currentWindowSize
            )
        }

        return messageToPersist
    }

    private suspend fun resolveAnchoredMessageLocked(
        chatId: String,
        message: ChatMessage,
        beforeTimestamp: Long?,
        afterTimestamp: Long?,
    ): ChatMessage? {
        if (beforeTimestamp == null && afterTimestamp == null) {
            val hasAnyMessages = messageDao.existsAnyMessage(chatId)
            return if (hasAnyMessages) {
                AppLogger.w(TAG, "缺少插入锚点，拒绝在非空聊天中插入消息: chatId=$chatId")
                null
            } else {
                message
            }
        }

        val beforeMessage =
            when {
                beforeTimestamp != null -> chatContentDao.getMessageByTimestamp(chatId, beforeTimestamp)
                afterTimestamp != null ->
                    chatContentDao
                        .getMessagesForChatBeforeTimestampExclusiveDesc(
                            chatId,
                            afterTimestamp,
                            1,
                        ).firstOrNull()

                else -> null
            }
        val afterMessage =
            when {
                beforeTimestamp != null && afterTimestamp == null ->
                    chatContentDao
                        .getMessagesForChatAfterTimestampExclusiveAsc(
                            chatId,
                            beforeTimestamp,
                            1,
                        ).firstOrNull()
                afterTimestamp != null -> chatContentDao.getMessageByTimestamp(chatId, afterTimestamp)
                else -> null
            }

        if (beforeTimestamp != null && beforeMessage == null) {
            AppLogger.w(
                TAG,
                "插入消息失败，未找到前置锚点: chatId=$chatId, beforeTimestamp=$beforeTimestamp",
            )
            return null
        }
        if (afterTimestamp != null && afterMessage == null) {
            AppLogger.w(
                TAG,
                "插入消息失败，未找到后置锚点: chatId=$chatId, afterTimestamp=$afterTimestamp",
            )
            return null
        }

        val actualBeforeTimestamp = beforeMessage?.timestamp
        val actualAfterTimestamp = afterMessage?.timestamp

        if (
            actualBeforeTimestamp != null &&
            actualAfterTimestamp != null &&
            actualBeforeTimestamp >= actualAfterTimestamp
        ) {
            AppLogger.w(
                TAG,
                "插入消息失败，前后锚点顺序非法: chatId=$chatId, before=$actualBeforeTimestamp, after=$actualAfterTimestamp",
            )
            return null
        }

        return when {
            actualBeforeTimestamp != null && actualAfterTimestamp != null -> {
                if (actualAfterTimestamp - actualBeforeTimestamp <= 1L) {
                    AppLogger.w(
                        TAG,
                        "插入消息失败，前后锚点时间戳间隔不足: chatId=$chatId, before=$actualBeforeTimestamp, after=$actualAfterTimestamp",
                    )
                    null
                } else {
                    message.copy(
                        timestamp =
                            actualBeforeTimestamp +
                                (actualAfterTimestamp - actualBeforeTimestamp) / 2L,
                    )
                }
            }

            actualBeforeTimestamp != null -> {
                message.copy(timestamp = actualBeforeTimestamp + 1L)
            }

            actualAfterTimestamp != null -> {
                message.copy(timestamp = actualAfterTimestamp - 1L)
            }

            else -> message
        }
    }

    // 添加单条消息，并返回最终持久化的消息
    suspend fun addMessage(chatId: String, message: ChatMessage): ChatMessage {
        chatMutex(chatId).withLock {
            try {
                return persistMessageLocked(chatId, message)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to add message for chat $chatId", e)
                throw e
            }
        }
    }

    /**
     * 批量更新聊天记录的顺序和分组
     * @param updatedHistories 包含更新信息的ChatHistory列表
     */
    suspend fun updateChatOrderAndGroup(updatedHistories: List<ChatHistory>) {
        globalMutex.withLock {
            database.withTransaction {
                // Web兼容入口仍接受原列表协议；只写指定列，不能以旧整行快照覆盖并发元数据。
                updatedHistories.forEach { history ->
                    chatDao.updateChatOrderAndGroup(history.id, history.displayOrder, history.group)
                }
            }
        }
    }

    suspend fun moveChat(move: ChatOrderMove) {
        globalMutex.withLock {
            database.withTransaction {
                val original = chatDao.getAllChatsDirectly().map { it.toChatHistory(emptyList()) }
                val updated = applyChatOrderMove(original, move)
                val originalById = original.associateBy { it.id }
                updated.forEach { chat ->
                    val previous = originalById.getValue(chat.id)
                    if (chat.displayOrder != previous.displayOrder) {
                        chatDao.updateChatDisplayOrder(chat.id, chat.displayOrder)
                    }
                    if (chat.id == move.original.id) {
                        if (chat.group != previous.group) chatDao.updateChatGroup(chat.id, chat.group)
                        if (chat.characterCardName != previous.characterCardName || chat.characterGroupId != previous.characterGroupId) {
                            chatDao.updateChatCharacterBinding(chat.id, chat.characterCardName, chat.characterGroupId)
                        }
                    }
                }
            }
        }
    }

    suspend fun getChatGroupMembers(target: ChatGroupTarget): List<ChatGroupMember> =
        chatDao.getAllChatsDirectly()
            .filter { !it.isSubagent && target.matches(it.group, it.characterCardName, it.characterGroupId) }
            .map { ChatGroupMember(it.id, it.locked) }

    suspend fun renameChatGroup(target: ChatGroupTarget, newName: String) {
        require(newName.isNotBlank())
        globalMutex.withLock {
            database.withTransaction {
                val members = chatDao.getAllChatsDirectly()
                    .filter { target.matches(it.group, it.characterCardName, it.characterGroupId) }
                if (members.isEmpty()) throw ChatGroupChangedException()
                members.forEach { chat ->
                    chatDao.updateChatOrderAndGroup(chat.id, chat.displayOrder, newName.trim())
                }
            }
        }
    }

    /** 停止运行与切换选择在服务层完成；事务内再次比较，不能删除后来加入/解锁的成员。 */
    suspend fun deleteChatGroup(
        target: ChatGroupTarget,
        expected: List<ChatGroupMember>,
        deleteChats: Boolean,
    ): Set<String> = withContext(Dispatchers.IO) {
        globalMutex.withLock {
            com.kiyori.data.agent.subagentTreeMutationMutex.withLock {
                val sessionDao = database.subagentSessionDao()
                val initialMembers = chatDao.getAllChatsDirectly()
                    .filter { !it.isSubagent && target.matches(it.group, it.characterCardName, it.characterGroupId) }
                requireUnchangedChatGroup(expected, initialMembers.map { ChatGroupMember(it.id, it.locked) })
                if (deleteChats) {
                    for (chat in initialMembers) {
                        if (chat.locked) continue
                        val rootId = sessionDao.getByChildChatId(chat.id)?.rootChatId ?: chat.id
                        val descendants = com.kiyori.data.agent.collectDescendantSubagentIds(
                            chat.id,
                            sessionDao.getByRootChatId(rootId),
                        )
                        if (descendants.isEmpty()) continue
                        val hasLockedDescendant = descendants.any { chatDao.getChatById(it)?.locked == true }
                        if (!hasLockedDescendant) {
                            onBeforeCascadeDeleteSubagents?.invoke(chat.id, descendants)
                        }
                    }
                }
                val payloadHashes = mutableSetOf<String>()
                val deletedIds = database.withTransaction {
                    val members = chatDao.getAllChatsDirectly()
                        .filter { !it.isSubagent && target.matches(it.group, it.characterCardName, it.characterGroupId) }
                    requireUnchangedChatGroup(expected, members.map { ChatGroupMember(it.id, it.locked) })
                    buildSet {
                        members.forEach { chat ->
                            val rootId = sessionDao.getByChildChatId(chat.id)?.rootChatId ?: chat.id
                            val descendants = if (deleteChats && !chat.locked) {
                                com.kiyori.data.agent.collectDescendantSubagentIds(
                                    chat.id,
                                    sessionDao.getByRootChatId(rootId),
                                )
                            } else {
                                emptyList()
                            }
                            val hasLockedDescendant = descendants.any { chatDao.getChatById(it)?.locked == true }
                            if (deleteChats && !chat.locked && !hasLockedDescendant) {
                                for (descId in descendants.asReversed()) {
                                    val child = chatDao.getChatById(descId) ?: continue
                                    payloadHashes += conversationAuditRepository.getPayloadHashesForChat(descId)
                                    chatDao.deleteChat(descId)
                                    add(descId)
                                }
                                payloadHashes += conversationAuditRepository.getPayloadHashesForChat(chat.id)
                                chatDao.deleteChat(chat.id)
                                add(chat.id)
                            } else {
                                chatDao.updateChatOrderAndGroup(chat.id, chat.displayOrder, null)
                            }
                        }
                    }
                }
                if (deletedIds.isNotEmpty()) {
                    onAfterCascadeDeleteSubagents?.invoke(deletedIds)
                    try {
                        conversationAuditRepository.cleanupUnreferencedPayloads(payloadHashes)
                        context.currentChatIdDataStore.edit { preferences ->
                            if (preferences[PreferencesKeys.CURRENT_CHAT_ID] in deletedIds) {
                                preferences.remove(PreferencesKeys.CURRENT_CHAT_ID)
                            }
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        if (failure is CancellationException) throw failure
                        throw ChatGroupCleanupException(deletedIds, failure.javaClass.simpleName)
                    }
                }
                deletedIds
            }
        }
    }

    /**
     * 重命名分组
     * @param oldName 旧的分组名称
     * @param newName 新的分组名称
     * @param characterCardName 角色卡名称，如果为null则更新所有同名分组
     */
    suspend fun updateGroupName(oldName: String, newName: String, characterCardName: String?) {
        globalMutex.withLock {
            try {
                if (characterCardName != null) {
                    // 只更新指定角色卡下的分组（使用 SQL 批量操作）
                    chatDao.updateGroupNameForCharacter(oldName, newName, characterCardName)
                } else {
                    // 更新所有同名分组
                    chatDao.updateGroupName(oldName, newName)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(
                    TAG,
                    "Failed to rename group from $oldName to $newName (character: $characterCardName)",
                    e
                )
                throw e
            }
        }
    }

    /**
     * 删除分组
     * @param groupName 要删除的分组名称
     * @param deleteChats 是否同时删除分组下的聊天记录
     * @param characterCardName 角色卡名称，如果为null则删除所有同名分组
     */
    suspend fun deleteGroup(groupName: String, deleteChats: Boolean, characterCardName: String?) {
        globalMutex.withLock {
            try {
                if (!deleteChats) {
                    if (characterCardName != null) {
                        chatDao.removeGroupFromChatsForCharacter(groupName, characterCardName)
                    } else {
                        chatDao.removeGroupFromChats(groupName)
                    }
                    return@withLock
                }
                com.kiyori.data.agent.subagentTreeMutationMutex.withLock {
                    val sessionDao = database.subagentSessionDao()
                    fun matches(chat: ChatEntity): Boolean =
                        !chat.isSubagent &&
                            chat.group == groupName &&
                            (characterCardName == null || chat.characterCardName == characterCardName)

                    val members = chatDao.getAllChatsDirectly().filter(::matches)
                    for (chat in members) {
                        if (chat.locked) continue
                        val rootId = sessionDao.getByChildChatId(chat.id)?.rootChatId ?: chat.id
                        val descendants = com.kiyori.data.agent.collectDescendantSubagentIds(
                            chat.id,
                            sessionDao.getByRootChatId(rootId),
                        )
                        if (descendants.isNotEmpty() && descendants.none { chatDao.getChatById(it)?.locked == true }) {
                            onBeforeCascadeDeleteSubagents?.invoke(chat.id, descendants)
                        }
                    }
                    val payloadHashes = mutableSetOf<String>()
                    val deletedIds = mutableSetOf<String>()
                    database.withTransaction {
                        for (chat in chatDao.getAllChatsDirectly().filter(::matches)) {
                            val rootId = sessionDao.getByChildChatId(chat.id)?.rootChatId ?: chat.id
                            val descendants = if (!chat.locked) {
                                com.kiyori.data.agent.collectDescendantSubagentIds(
                                    chat.id,
                                    sessionDao.getByRootChatId(rootId),
                                )
                            } else {
                                emptyList()
                            }
                            val hasLockedDescendant = descendants.any { chatDao.getChatById(it)?.locked == true }
                            if (!chat.locked && !hasLockedDescendant) {
                                for (descId in descendants.asReversed()) {
                                    if (chatDao.getChatById(descId) == null) continue
                                    payloadHashes += conversationAuditRepository.getPayloadHashesForChat(descId)
                                    chatDao.deleteChat(descId)
                                    deletedIds += descId
                                }
                                payloadHashes += conversationAuditRepository.getPayloadHashesForChat(chat.id)
                                chatDao.deleteChat(chat.id)
                                deletedIds += chat.id
                            } else {
                                chatDao.updateChatOrderAndGroup(chat.id, chat.displayOrder, null)
                            }
                        }
                    }
                    if (deletedIds.isNotEmpty()) {
                        onAfterCascadeDeleteSubagents?.invoke(deletedIds)
                        conversationAuditRepository.cleanupUnreferencedPayloads(payloadHashes)
                        context.currentChatIdDataStore.edit { preferences ->
                            if (preferences[PreferencesKeys.CURRENT_CHAT_ID] in deletedIds) {
                                preferences.remove(PreferencesKeys.CURRENT_CHAT_ID)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(
                    TAG,
                    "Failed to delete group $groupName (deleteChats: $deleteChats, character: $characterCardName)",
                    e
                )
                throw e
            }
        }
    }

    /**
     * 删除单条消息.
     * @param chatId 聊天ID
     * @param timestamp 消息时间戳
     */
    suspend fun deleteMessage(chatId: String, timestamp: Long) {
        chatMutex(chatId).withLock {
            try {
                AppLogger.d(TAG, "正在从数据库删除消息. ChatId: $chatId, Timestamp: $timestamp")
                val message = chatContentDao.getMessageByTimestamp(chatId, timestamp)
                val variants = chatContentDao.getVariantsForMessage(chatId, timestamp)
                if (message != null) {
                    conversationAuditRepository.mutateAndAppendEvent(
                        ConversationAuditEventRequest(
                            chatId = chatId,
                            category = "DELETION",
                            eventType = "MESSAGE_DELETED",
                            actor = "USER",
                            summary = "消息已从当前对话投影删除",
                            messageTimestamp = timestamp,
                            variantIndex = message.selectedVariantIndex,
                            visibility =
                                com.ai.assistance.operit.data.model.ConversationAuditVisibility.TOMBSTONE,
                            payloads =
                                buildList {
                                    add(
                                        ConversationAuditPayloadInput.text(
                                            label = "message",
                                            role = message.sender,
                                            value = message.content,
                                        )
                                    )
                                    variants.forEach { variant ->
                                        add(
                                            ConversationAuditPayloadInput.text(
                                                label = "variant_${variant.variantIndex}",
                                                role = "ai",
                                                value = variant.content,
                                            )
                                        )
                                    }
                                },
                        )
                    ) {
                        messageVariantDao.deleteVariantsForMessage(chatId, timestamp)
                        messageDao.deleteMessageByTimestamp(chatId, timestamp)
                    }
                } else {
                    messageVariantDao.deleteVariantsForMessage(chatId, timestamp)
                    messageDao.deleteMessageByTimestamp(chatId, timestamp)
                }
                AppLogger.d(TAG, "消息从数据库删除成功.")

                // Update chat metadata
                chatDao.getChatById(chatId)?.let { chat ->
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = chat.inputTokens,
                        outputTokens = chat.outputTokens,
                        currentWindowSize = chat.currentWindowSize
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to delete message with timestamp $timestamp for chat $chatId", e)
                throw e
            }
        }
    }

    suspend fun deleteMessageVariant(
        chatId: String,
        messageTimestamp: Long,
        variantIndex: Int,
    ) {
        chatMutex(chatId).withLock {
            try {
                val baseMessage =
                    chatContentDao.getMessageByTimestamp(chatId, messageTimestamp)
                        ?: throw IllegalArgumentException(
                            "Message $messageTimestamp does not exist in chat $chatId",
                        )
                if (baseMessage.sender != "ai") {
                    throw IllegalArgumentException("Only AI messages can delete variants")
                }

                val variants =
                    chatContentDao.getVariantsForMessage(chatId, messageTimestamp)
                        .sortedBy { it.variantIndex }
                if (variants.isEmpty()) {
                    throw IllegalStateException("Message $messageTimestamp has no deletable variants")
                }
                val deletedContent =
                    if (variantIndex == 0) {
                        baseMessage.content
                    } else {
                        variants.firstOrNull { variant -> variant.variantIndex == variantIndex }
                            ?.content
                            ?: throw IllegalArgumentException(
                                "Variant $variantIndex does not exist for message $messageTimestamp",
                            )
                    }
                conversationAuditRepository.mutateAndAppendEvent(
                    ConversationAuditEventRequest(
                        chatId = chatId,
                        category = "VARIANT",
                        eventType = "VARIANT_DELETED",
                        actor = "USER",
                        summary = "AI 回答 variant $variantIndex 已从当前投影删除",
                        messageTimestamp = messageTimestamp,
                        variantIndex = variantIndex,
                        visibility =
                            com.ai.assistance.operit.data.model.ConversationAuditVisibility.TOMBSTONE,
                        payloads =
                            listOf(
                                ConversationAuditPayloadInput.text(
                                    label = "deleted_variant",
                                    role = "ai",
                                    value = deletedContent,
                                )
                            ),
                    )
                ) {

                if (variantIndex == 0) {
                    val replacementVariant =
                        variants.firstOrNull()
                            ?: throw IllegalStateException(
                                "Message $messageTimestamp has no replacement variant",
                            )
                    // 晋升首个候选变体为 base 行时，必须逐字段转移全部 12 项供应商用量与计时指标，
                    // 避免 MessageTokenStatistics 继续读取已删除旧版本的残留供应商统计。
                    val promotedBaseMessage = replacementVariant.promoteToBaseEntity(baseMessage)
                    messageDao.updateMessage(promotedBaseMessage)
                    messageVariantDao.deleteVariant(
                        chatId = chatId,
                        messageTimestamp = messageTimestamp,
                        variantIndex = replacementVariant.variantIndex,
                    )
                    variants
                        .asSequence()
                        .filter { it.variantIndex > replacementVariant.variantIndex }
                        .forEach { variant ->
                            messageVariantDao.updateVariant(
                                variant.copy(variantIndex = variant.variantIndex - 1),
                            )
                        }
                } else {
                    val targetVariant =
                        variants.firstOrNull { it.variantIndex == variantIndex }
                            ?: throw IllegalArgumentException(
                                "Variant $variantIndex does not exist for message $messageTimestamp",
                            )
                    messageVariantDao.deleteVariant(
                        chatId = chatId,
                        messageTimestamp = messageTimestamp,
                        variantIndex = targetVariant.variantIndex,
                    )
                    variants
                        .asSequence()
                        .filter { it.variantIndex > targetVariant.variantIndex }
                        .forEach { variant ->
                            messageVariantDao.updateVariant(
                                variant.copy(variantIndex = variant.variantIndex - 1),
                            )
                        }
                    val newSelectedVariantIndex =
                        when {
                            variants.any { it.variantIndex > targetVariant.variantIndex } -> targetVariant.variantIndex
                            else -> (targetVariant.variantIndex - 1).coerceAtLeast(0)
                        }
                    messageDao.updateSelectedVariantIndex(
                        chatId = chatId,
                        timestamp = messageTimestamp,
                        selectedVariantIndex = newSelectedVariantIndex,
                    )
                }

                chatDao.getChatById(chatId)?.let { chat ->
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = chat.inputTokens,
                        outputTokens = chat.outputTokens,
                        currentWindowSize = chat.currentWindowSize,
                    )
                }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(
                    TAG,
                    "Failed to delete variant $variantIndex for message $messageTimestamp in chat $chatId",
                    e,
                )
                throw e
            }
        }
    }

    // 更新现有消息
    suspend fun updateMessage(chatId: String, message: ChatMessage) {
        chatMutex(chatId).withLock {
            try {
                // 找到相应的消息实体
                val existingMessage =
                    chatContentDao.getMessageByTimestamp(chatId, message.timestamp)

                if (existingMessage != null) {
                    if (message.selectedVariantIndex > 0) {
                        val existingVariant =
                            chatContentDao.getVariantForMessage(
                                chatId,
                                message.timestamp,
                                message.selectedVariantIndex,
                            ) ?: throw IllegalStateException(
                                "Missing variant ${message.selectedVariantIndex} for message ${message.timestamp}",
                            )
                        messageVariantDao.updateVariant(
                            MessageVariantEntity.fromChatMessage(
                                chatId = chatId,
                                messageTimestamp = message.timestamp,
                                variantIndex = message.selectedVariantIndex,
                                message = message,
                                variantId = existingVariant.variantId,
                            )
                        )
                        messageDao.updateSelectedVariantIndex(
                            chatId,
                            message.timestamp,
                            message.selectedVariantIndex,
                        )
                        chatDao.getChatById(chatId)?.let { chat ->
                            chatDao.updateChatMetadata(
                                chatId = chatId,
                                title = chat.title,
                                timestamp = System.currentTimeMillis(),
                                inputTokens = chat.inputTokens,
                                outputTokens = chat.outputTokens,
                                currentWindowSize = chat.currentWindowSize
                            )
                        }
                        return@withLock
                    }

                    val shouldUpdateChatMetadata =
                        message.contentStream == null ||
                            (existingMessage.content.isEmpty() && message.content.isNotEmpty())
                    val updatedMessageEntity =
                        MessageEntity.fromChatMessage(
                            chatId = chatId,
                            message = message,
                            orderIndex = existingMessage.orderIndex,
                            messageId = existingMessage.messageId
                        )
                    messageDao.updateMessage(updatedMessageEntity)

                    if (shouldUpdateChatMetadata) {
                        // 更新聊天元数据时间戳
                        val chat = chatDao.getChatById(chatId)
                        if (chat != null) {
                            chatDao.updateChatMetadata(
                                chatId = chatId,
                                title = chat.title,
                                timestamp = System.currentTimeMillis(),
                                inputTokens = chat.inputTokens,
                                outputTokens = chat.outputTokens,
                                currentWindowSize = chat.currentWindowSize
                            )
                        }
                    }
                } else {
                    // 如果找不到现有消息，则插入新消息（避免在同一互斥锁下递归调用 addMessage）
                    val nextOrderIndex = (messageDao.getMaxOrderIndex(chatId) ?: -1) + 1
                    val messageEntity = MessageEntity.fromChatMessage(
                        chatId = chatId,
                        message = message,
                        orderIndex = nextOrderIndex,
                    )
                    messageDao.insertMessage(messageEntity)

                    // 更新聊天元数据
                    val chat = chatDao.getChatById(chatId)
                    if (chat != null) {
                        chatDao.updateChatMetadata(
                            chatId = chatId,
                            title = chat.title,
                            timestamp = System.currentTimeMillis(),
                            inputTokens = chat.inputTokens,
                            outputTokens = chat.outputTokens,
                            currentWindowSize = chat.currentWindowSize
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                throw e
            }
        }
    }

    /**
     * Canonicalizes complete parallel results and repairs history that remains unreplayable at the
     * boundary. The original provider stream remains in the append-only audit payloads.
     */
    suspend fun repairAssistantReplayHistory(
        chatId: String,
    ): AssistantReplayHistoryRepairReport {
        // 恢复边界不能使用会把数据库异常转换为空历史的普通读取入口；否则修复失败后仍会
        // 继续提交下一轮请求，并再次把原始协议缺口暴露给 Provider。
        val messages = loadRuntimeChatMessagesForCompaction(chatId)
        val excludedMessages = AssistantReplayHistoryRepairPolicy.excludedMessages(messages)
        val projectedCandidates =
            messages.filter { message ->
                message.sender == "ai" &&
                    AssistantReplayHistoryProjector.project(message.content).changed
            }
        if (projectedCandidates.isEmpty() && excludedMessages.isEmpty()) {
            return AssistantReplayHistoryRepairReport(
                inspectedMessageCount = messages.size,
                candidateCount = 0,
                repairedMessageCount = 0,
                removedCharacterCount = 0,
                reorderedTransactionCount = 0,
            )
        }

        val plannedRepairs =
            AssistantReplayHistoryRepairPolicy.plan(
                messages = messages,
            )
        if (plannedRepairs.isEmpty() && excludedMessages.isEmpty()) {
            return AssistantReplayHistoryRepairReport(
                inspectedMessageCount = messages.size,
                candidateCount = projectedCandidates.size + excludedMessages.size,
                repairedMessageCount = 0,
                removedCharacterCount = 0,
                reorderedTransactionCount = 0,
            )
        }

        var repairedMessageCount = 0
        var removedCharacterCount = 0
        var reorderedTransactionCount = 0
        chatMutex(chatId).withLock {
            excludedMessages.forEach { message ->
                val currentMessage =
                    chatContentDao.getMessageByTimestamp(chatId, message.timestamp)
                        ?: return@forEach
                if (
                    currentMessage.sender != "ai" ||
                        currentMessage.content != message.content ||
                        currentMessage.selectedVariantIndex != 0 ||
                        chatContentDao.getVariantsForMessage(chatId, message.timestamp).isNotEmpty() ||
                        AssistantReplayHistoryProjector.eligibility(currentMessage.content) !=
                            AssistantReplayEligibility.NONE
                ) {
                    return@forEach
                }
                val exclusionProjection =
                    AssistantReplayHistoryProjector.project(currentMessage.content)
                val exclusionFailureCode =
                    when {
                        currentMessage.content.isBlank() -> "ASSISTANT_REPLAY_EMPTY"
                        exclusionProjection.reason != null -> exclusionProjection.reason.name
                        else -> "ASSISTANT_REPLAY_NON_CONTENT"
                    }
                conversationAuditRepository.mutateAndAppendEvent(
                    ConversationAuditEventRequest(
                        chatId = chatId,
                        category = "RECOVERY",
                        eventType = "ASSISTANT_REPLAY_HISTORY_EXCLUDED",
                        actor = "KIYORI",
                        summary = "已从当前对话投影移除不可重放的 assistant 消息",
                        messageTimestamp = message.timestamp,
                        variantIndex = 0,
                        visibility = ConversationAuditVisibility.TOMBSTONE,
                        terminalState = "EXCLUDED",
                        completeness = ConversationAuditCompletenessStatus.PARTIAL,
                        failureCode = exclusionFailureCode,
                        payloads =
                            listOf(
                                ConversationAuditPayloadInput.text(
                                    label = "excluded_message",
                                    role = "assistant",
                                    value = currentMessage.content,
                                )
                            ),
                    )
                ) {
                    messageDao.deleteMessageByTimestamp(chatId, message.timestamp)
                }
                repairedMessageCount += 1
                removedCharacterCount += currentMessage.content.length
            }
            plannedRepairs.forEach { repair ->
                val message = repair.message
                val currentContent =
                    if (message.selectedVariantIndex == 0) {
                        chatContentDao.getMessageByTimestamp(chatId, message.timestamp)?.content
                    } else {
                        chatContentDao.getVariantForMessage(
                            chatId,
                            message.timestamp,
                            message.selectedVariantIndex,
                        )?.content
                    }
                if (currentContent == null || currentContent != message.content) {
                    return@forEach
                }
                val projection = AssistantReplayHistoryProjector.project(currentContent)
                if (!projection.changed) {
                    return@forEach
                }
                val canonicalizationOnly = !projection.truncated
                val now = System.currentTimeMillis()
                conversationAuditRepository.reviseMessage(
                    ConversationMessageRevisionRequest(
                        chatId = chatId,
                        messageTimestamp = message.timestamp,
                        variantIndex = message.selectedVariantIndex,
                        newContent = projection.content,
                        source = "ASSISTANT_REPLAY_HISTORY_REPAIR",
                        summary =
                            if (canonicalizationOnly) {
                                "已规范化完整工具事务的模型重放表示"
                            } else {
                                "已从模型重放投影移除未闭合的工具事务后缀"
                            },
                        category = "RECOVERY",
                        eventType = "ASSISTANT_REPLAY_HISTORY_REPAIRED",
                        actor = "KIYORI",
                        terminalState = "REPAIRED",
                        completeness =
                            if (canonicalizationOnly) {
                                ConversationAuditCompletenessStatus.COMPLETE
                            } else {
                                ConversationAuditCompletenessStatus.PARTIAL
                            },
                        failureCode = if (canonicalizationOnly) null else projection.reason?.name,
                        occurredAt = now,
                        sealReason = "ASSISTANT_REPLAY_HISTORY_REPAIRED",
                        additionalPayloads =
                            listOf(
                                ConversationAuditPayloadInput.text(
                                    label = "repair_diagnostics",
                                    role = "metadata",
                                    value =
                                        JSONObject()
                                            .put("reason", projection.reason?.name)
                                            .put("truncationIndex", projection.truncationIndex)
                                            .put(
                                                "pendingToolCallCount",
                                                projection.pendingToolCallCount,
                                            )
                                            .put(
                                                "removedCharacterCount",
                                                projection.removedCharacterCount,
                                            )
                                            .put(
                                                "reorderedTransactionCount",
                                                projection.reorderedTransactionCount,
                                            )
                                            .toString(),
                                    mediaType = "application/json",
                                ),
                            ),
                    )
                )
                repairedMessageCount += 1
                removedCharacterCount += projection.removedCharacterCount
                reorderedTransactionCount += projection.reorderedTransactionCount
            }
        }
        return AssistantReplayHistoryRepairReport(
            inspectedMessageCount = messages.size,
            candidateCount =
                (projectedCandidates.map { it.timestamp } +
                    excludedMessages.map { it.timestamp }).distinct().size,
            repairedMessageCount = repairedMessageCount,
            removedCharacterCount = removedCharacterCount,
            reorderedTransactionCount = reorderedTransactionCount,
        )
    }

    suspend fun recordConversationCompactionRequested(
        snapshot: ConversationCompactionSnapshot,
    ) {
        conversationAuditRepository.appendEvent(
            ConversationAuditEventRequest(
                chatId = snapshot.chatId,
                category = "COMPACTION",
                eventType = "COMPACTION_REQUESTED",
                actor = "KIYORI",
                summary =
                    "已请求压缩 ${snapshot.sourceMessageCount} 条运行态消息，范围 " +
                        "${snapshot.rangeStartTimestamp}..${snapshot.rangeEndTimestamp}",
                messageTimestamp = snapshot.rangeEndTimestamp,
                terminalState = "REQUESTED",
                payloads =
                    listOf(
                        ConversationAuditPayloadInput.text(
                            label = "compaction_request",
                            role = "metadata",
                            value = buildCompactionMetadata(snapshot).toString(),
                            mediaType = "application/json",
                        )
                    ),
            )
        )
    }

    suspend fun recordConversationCompactionGenerated(
        snapshot: ConversationCompactionSnapshot,
        summaryMessage: ChatMessage,
        usage: ConversationCompactionUsage,
        pruningReport: ConversationToolResultPruningReport,
    ) {
        conversationAuditRepository.appendEvent(
            ConversationAuditEventRequest(
                chatId = snapshot.chatId,
                category = "COMPACTION",
                eventType = "COMPACTION_GENERATED",
                actor = "KIYORI",
                summary =
                    "压缩摘要已生成，等待提交前重新验证范围、工具事务和主聊天路由",
                messageTimestamp = snapshot.rangeEndTimestamp,
                terminalState = "GENERATED",
                payloads =
                    listOf(
                        ConversationAuditPayloadInput.text(
                            label = "summary",
                            role = "summary",
                            value = summaryMessage.content,
                        ),
                        ConversationAuditPayloadInput.text(
                            label = "compaction_generation",
                            role = "metadata",
                            value =
                                buildCompactionMetadata(
                                    snapshot = snapshot,
                                    usage = usage,
                                    pruningReport = pruningReport,
                                ).toString(),
                            mediaType = "application/json",
                        ),
                    ),
            )
        )
    }

    suspend fun commitConversationCompaction(
        snapshot: ConversationCompactionSnapshot,
        summaryMessage: ChatMessage,
        usage: ConversationCompactionUsage,
        pruningReport: ConversationToolResultPruningReport,
        currentRouteIdentity: ConversationCompactionRouteIdentity,
    ): ConversationCompactionCommitResult {
        val safeSummaryMessage =
            summaryMessage.copy(
                sender = "summary",
                content =
                    ConversationCompactionContract.requireSafeSummaryCheckpoint(
                        summaryMessage.content
                    ),
            )
        return withContext(Dispatchers.IO) {
            chatMutex(snapshot.chatId).withLock {
                val currentRange =
                    hydrateMessages(
                        snapshot.chatId,
                        chatContentDao.getMessagesForChatWindowAsc(
                            chatId = snapshot.chatId,
                            startTimestampInclusive = snapshot.rangeStartTimestamp,
                            endTimestampInclusive = snapshot.rangeEndTimestamp,
                        ),
                    )
                val currentAfterAnchor =
                    hydrateMessages(
                        snapshot.chatId,
                        chatContentDao.getMessagesForChatAfterTimestampExclusiveAsc(
                            chatId = snapshot.chatId,
                            afterTimestampExclusive = snapshot.rangeEndTimestamp,
                            limit = 1,
                        ),
                    ).firstOrNull()
                val decision =
                    ConversationCompactionContract.validateCommit(
                        snapshot = snapshot,
                        chatId = snapshot.chatId,
                        currentRangeMessages = currentRange,
                        currentAfterAnchor = currentAfterAnchor,
                        currentRouteIdentity = currentRouteIdentity,
                    )
                if (decision is ConversationCompactionCommitDecision.Reject) {
                    recordConversationCompactionRejected(
                        snapshot = snapshot,
                        decision = decision,
                        usage = usage,
                        pruningReport = pruningReport,
                    )
                    return@withLock ConversationCompactionCommitResult(decision = decision)
                }

                val allowed = decision as ConversationCompactionCommitDecision.Allow
                val messageToPersist =
                    resolveAnchoredMessageLocked(
                        chatId = snapshot.chatId,
                        message = safeSummaryMessage,
                        beforeTimestamp = snapshot.beforeAnchorTimestamp,
                        afterTimestamp = allowed.afterAnchorTimestamp,
                    )
                if (messageToPersist == null) {
                    val rejected =
                        ConversationCompactionCommitDecision.Reject(
                            reason = ConversationCompactionRejection.BOUNDARY_INVALID,
                            detail = "Summary timestamp could not be allocated between current anchors",
                        )
                    recordConversationCompactionRejected(
                        snapshot = snapshot,
                        decision = rejected,
                        usage = usage,
                        pruningReport = pruningReport,
                    )
                    return@withLock ConversationCompactionCommitResult(decision = rejected)
                }

                val oldTokenEstimate =
                    currentRange.fold(0L) { total, message ->
                        total + ChatUtils.estimateTokenCount(message.content).toLong()
                    }
                val newTokenEstimate =
                    ChatUtils.estimateTokenCount(messageToPersist.content).toLong()
                val auditResult =
                    conversationAuditRepository.mutateAndAppendEvent(
                        ConversationAuditEventRequest(
                            chatId = snapshot.chatId,
                            category = "COMPACTION",
                            eventType = "COMPACTION_COMMITTED",
                            actor = "KIYORI",
                            summary =
                                "压缩摘要已提交；完整历史保留，下一次运行态请求从新 summary 开始",
                            messageTimestamp = messageToPersist.timestamp,
                            terminalState = "COMMITTED",
                            payloads =
                                listOf(
                                    ConversationAuditPayloadInput.text(
                                        label = "summary",
                                        role = "summary",
                                        value = messageToPersist.content,
                                    ),
                                    ConversationAuditPayloadInput.text(
                                        label = "compaction_commit",
                                        role = "metadata",
                                        value =
                                            buildCompactionMetadata(
                                                 snapshot = snapshot,
                                                 usage = usage,
                                                 pruningReport = pruningReport,
                                                 oldTokenEstimate = oldTokenEstimate,
                                                newTokenEstimate = newTokenEstimate,
                                                persistedTimestamp = messageToPersist.timestamp,
                                            ).toString(),
                                        mediaType = "application/json",
                                    ),
                                ),
                        )
                    ) {
                        persistMessageLocked(snapshot.chatId, messageToPersist)
                    }
                ConversationCompactionCommitResult(
                    decision = decision,
                    persistedSummaryMessage = auditResult.value,
                )
            }
        }
    }

    private suspend fun recordConversationCompactionRejected(
        snapshot: ConversationCompactionSnapshot,
        decision: ConversationCompactionCommitDecision.Reject,
        usage: ConversationCompactionUsage,
        pruningReport: ConversationToolResultPruningReport,
    ) {
        conversationAuditRepository.appendEvent(
            ConversationAuditEventRequest(
                chatId = snapshot.chatId,
                category = "COMPACTION",
                eventType = "COMPACTION_REJECTED",
                actor = "KIYORI",
                summary = "压缩摘要未提交：${decision.reason.name}",
                messageTimestamp = snapshot.rangeEndTimestamp,
                terminalState = "REJECTED",
                failureCode = decision.reason.name,
                payloads =
                    listOf(
                        ConversationAuditPayloadInput.text(
                            label = "compaction_rejection",
                            role = "metadata",
                            value =
                                buildCompactionMetadata(
                                    snapshot = snapshot,
                                    usage = usage,
                                    pruningReport = pruningReport,
                                    rejection = decision,
                                ).toString(),
                            mediaType = "application/json",
                        )
                    ),
            )
        )
    }

    private fun buildCompactionMetadata(
        snapshot: ConversationCompactionSnapshot,
        usage: ConversationCompactionUsage? = null,
        pruningReport: ConversationToolResultPruningReport? = null,
        oldTokenEstimate: Long? = null,
        newTokenEstimate: Long? = null,
        persistedTimestamp: Long? = null,
        rejection: ConversationCompactionCommitDecision.Reject? = null,
    ): JSONObject {
        return JSONObject().apply {
            put("range_start_timestamp", snapshot.rangeStartTimestamp)
            put("range_end_timestamp", snapshot.rangeEndTimestamp)
            put("before_anchor_timestamp", snapshot.beforeAnchorTimestamp)
            put("after_anchor_timestamp", snapshot.afterAnchorTimestamp ?: JSONObject.NULL)
            put("range_digest", snapshot.rangeDigest)
            put("source_message_count", snapshot.sourceMessageCount)
            put(
                "route",
                JSONObject().apply {
                    put("config_id", snapshot.routeIdentity.configId)
                    put("model_index", snapshot.routeIdentity.modelIndex)
                    put("provider_type_id", snapshot.routeIdentity.providerTypeId)
                    put("protocol", snapshot.routeIdentity.protocol.name)
                    put("model_name", snapshot.routeIdentity.modelName)
                }
            )
            usage?.let {
                put(
                    "summary_usage",
                    JSONObject().apply {
                        put("provider_model", it.providerModel)
                        put("input_tokens", it.inputTokens)
                        put("cache_read_tokens", it.cacheReadTokens)
                        put("output_tokens", it.outputTokens)
                    }
                )
            }
            pruningReport?.let {
                put(
                    "tool_result_pruning",
                    JSONObject().apply {
                        put("inspected_result_count", it.inspectedResultCount)
                        put("pruned_result_count", it.prunedResultCount)
                        put("original_payload_chars", it.originalPayloadChars)
                        put("projected_payload_chars", it.projectedPayloadChars)
                        put("omitted_payload_chars", it.omittedPayloadChars)
                    }
                )
            }
            oldTokenEstimate?.let { put("old_heuristic_token_estimate", it) }
            newTokenEstimate?.let { put("new_heuristic_token_estimate", it) }
            persistedTimestamp?.let { put("persisted_summary_timestamp", it) }
            rejection?.let {
                put("rejection_reason", it.reason.name)
                put("rejection_detail", it.detail)
            }
        }
    }

    suspend fun reviseMessage(
        chatId: String,
        message: ChatMessage,
        expectedContent: String? = null,
    ) {
        chatMutex(chatId).withLock {
            conversationAuditRepository.reviseMessage(
                ConversationMessageRevisionRequest(
                    chatId = chatId,
                    messageTimestamp = message.timestamp,
                    variantIndex = message.selectedVariantIndex,
                    newContent = message.content,
                    expectedContent = expectedContent,
                )
            )
        }
    }

    suspend fun setMessageFavorite(chatId: String, timestamp: Long, isFavorite: Boolean) {
        chatMutex(chatId).withLock {
            try {
                val existingMessage =
                    chatContentDao.getMessageByTimestamp(chatId, timestamp) ?: return@withLock
                if (existingMessage.isFavorite == isFavorite) {
                    return@withLock
                }
                messageDao.updateMessageFavorite(chatId, timestamp, isFavorite)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(
                    TAG,
                    "Failed to update favorite state for message $timestamp in chat $chatId",
                    e,
                )
                throw e
            }
        }
    }

    suspend fun addMessageVariant(
        chatId: String,
        messageTimestamp: Long,
        message: ChatMessage,
    ): ChatMessage {
        return chatMutex(chatId).withLock {
            val baseMessage =
                chatContentDao.getMessageByTimestamp(chatId, messageTimestamp)
                    ?: throw IllegalArgumentException("Message $messageTimestamp does not exist in chat $chatId")
            if (baseMessage.sender != "ai") {
                throw IllegalArgumentException("Only AI messages can have regenerated variants")
            }
            val nextVariantIndex =
                chatContentDao.getVariantsForMessage(chatId, messageTimestamp).size + 1
            val variantEntity =
                MessageVariantEntity.fromChatMessage(
                    chatId = chatId,
                    messageTimestamp = messageTimestamp,
                    variantIndex = nextVariantIndex,
                    message = message.copy(selectedVariantIndex = nextVariantIndex, variantCount = nextVariantIndex),
                )
            conversationAuditRepository.mutateAndAppendEvent(
                ConversationAuditEventRequest(
                    chatId = chatId,
                    category = "VARIANT",
                    eventType = "VARIANT_CREATED",
                    actor = "KIYORI",
                    summary = "已保存重新生成的 AI 回答 variant $nextVariantIndex",
                    messageTimestamp = messageTimestamp,
                    variantIndex = nextVariantIndex,
                    terminalState = "COMPLETED",
                    payloads =
                        listOf(
                            ConversationAuditPayloadInput.text(
                                label = "variant_content",
                                role = "ai",
                                value = variantEntity.content,
                            ),
                            ConversationAuditPayloadInput.text(
                                label = "variant_metadata",
                                role = "metadata",
                                value =
                                    JSONObject()
                                        .put("provider", variantEntity.provider)
                                        .put("modelName", variantEntity.modelName)
                                        .put("inputTokens", variantEntity.inputTokens)
                                        .put("outputTokens", variantEntity.outputTokens)
                                        .put(
                                            "cachedInputTokens",
                                            variantEntity.cachedInputTokens,
                                        )
                                        .put("sentAt", variantEntity.sentAt)
                                        .put("completedAt", variantEntity.completedAt)
                                        .toString(),
                                mediaType = "application/json",
                            ),
                        ),
                )
            ) {
                messageVariantDao.insertVariant(variantEntity)
                messageDao.updateSelectedVariantIndex(chatId, messageTimestamp, nextVariantIndex)
                chatDao.getChatById(chatId)?.let { chat ->
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = chat.inputTokens,
                        outputTokens = chat.outputTokens,
                        currentWindowSize = chat.currentWindowSize
                    )
                }
            }
            // 审计事务提交后才返回不可变快照；Hook 使用真实基底的时间戳、收藏和角色，
            // 不能再读一次当前选中变体，否则并发切换会让事件描述另一条消息。
            variantEntity.applyTo(baseMessage.toChatMessage(), nextVariantIndex)
        }
    }

    suspend fun selectMessageVariant(
        chatId: String,
        messageTimestamp: Long,
        selectedVariantIndex: Int,
    ) {
        chatMutex(chatId).withLock {
            val message =
                chatContentDao.getMessageByTimestamp(chatId, messageTimestamp)
                    ?: throw IllegalArgumentException(
                        "Message $messageTimestamp does not exist in chat $chatId"
                    )
            if (selectedVariantIndex > 0) {
                chatContentDao.getVariantForMessage(
                    chatId,
                    messageTimestamp,
                    selectedVariantIndex,
                )
                    ?: throw IllegalArgumentException(
                        "Variant $selectedVariantIndex does not exist for message $messageTimestamp",
                    )
            }
            conversationAuditRepository.mutateAndAppendEvent(
                ConversationAuditEventRequest(
                    chatId = chatId,
                    category = "VARIANT",
                    eventType = "VARIANT_SELECTED",
                    actor = "USER",
                    summary =
                        "AI 回答 variant 从 ${message.selectedVariantIndex} 切换为 " +
                            selectedVariantIndex,
                    messageTimestamp = messageTimestamp,
                    variantIndex = selectedVariantIndex,
                )
            ) {
                messageDao.updateSelectedVariantIndex(
                    chatId,
                    messageTimestamp,
                    selectedVariantIndex,
                )
            }
        }
    }

    /**
     * 从数据库中删除指定时间戳之后的所有消息。 这需要您在MessageDao中添加相应的@Query。
     *
     * 示例:
     * ```
     * @Query("DELETE FROM messages WHERE chatId = :chatId AND timestamp >= :timestamp")
     * suspend fun deleteMessagesFrom(chatId: String, timestamp: Long)
     * ```
     */
    suspend fun deleteMessagesFrom(chatId: String, timestamp: Long) {
        chatMutex(chatId).withLock {
            try {
                AppLogger.d(TAG, "正在从数据库删除消息. ChatId: $chatId, Timestamp >=: $timestamp")
                val messages = chatContentDao.getMessagesForChatFromTimestampAsc(chatId, timestamp)
                val variants =
                    if (messages.isEmpty()) {
                        emptyList()
                    } else {
                        chatContentDao.getVariantsForMessages(
                            chatId,
                            messages.map { message -> message.timestamp },
                        )
                    }
                conversationAuditRepository.mutateAndAppendEvent(
                    ConversationAuditEventRequest(
                        chatId = chatId,
                        category = "DELETION",
                        eventType = "MESSAGES_ROLLED_BACK",
                        actor = "USER",
                        summary = "从时间戳 $timestamp 起的 ${messages.size} 条消息已回滚",
                        messageTimestamp = timestamp,
                        visibility =
                            com.ai.assistance.operit.data.model.ConversationAuditVisibility.TOMBSTONE,
                        payloads =
                            buildList {
                                messages.forEach { message ->
                                    add(
                                        ConversationAuditPayloadInput.text(
                                            label = "message_${message.timestamp}",
                                            role = message.sender,
                                            value = message.content,
                                        )
                                    )
                                }
                                variants.forEach { variant ->
                                    add(
                                        ConversationAuditPayloadInput.text(
                                            label =
                                                "variant_${variant.messageTimestamp}_" +
                                                    variant.variantIndex,
                                            role = "ai",
                                            value = variant.content,
                                        )
                                    )
                                }
                            },
                    )
                ) {
                    messageVariantDao.deleteVariantsFrom(chatId, timestamp)
                    messageDao.deleteMessagesFrom(chatId, timestamp)
                }
                AppLogger.d(TAG, "后续消息从数据库删除成功.")
                // 更新聊天元数据时间戳
                chatDao.getChatById(chatId)?.let { chat ->
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = chat.inputTokens,
                        outputTokens = chat.outputTokens,
                        currentWindowSize = chat.currentWindowSize
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "从 $timestamp 开始为聊天 $chatId 删除消息失败", e)
                throw e
            }
        }
    }

    /**
     * 清除一个聊天中的所有消息，但保留聊天本身。
     *
     * 这需要您在MessageDao中添加相应的@Query。
     * ```
     * @Query("DELETE FROM messages WHERE chatId = :chatId")
     * suspend fun deleteAllMessagesForChat(chatId: String)
     * ```
     */
    suspend fun clearChatMessages(chatId: String) {
        chatMutex(chatId).withLock {
            try {
                val messages = chatContentDao.getMessagesForChat(chatId)
                val variants = chatContentDao.getVariantsForChat(chatId)
                conversationAuditRepository.mutateAndAppendEvent(
                    ConversationAuditEventRequest(
                        chatId = chatId,
                        category = "DELETION",
                        eventType = "MESSAGES_ROLLED_BACK",
                        actor = "USER",
                        summary = "当前对话的 ${messages.size} 条消息已全部清空",
                        visibility =
                            com.ai.assistance.operit.data.model.ConversationAuditVisibility.TOMBSTONE,
                        payloads =
                            buildList {
                                messages.forEach { message ->
                                    add(
                                        ConversationAuditPayloadInput.text(
                                            label = "message_${message.timestamp}",
                                            role = message.sender,
                                            value = message.content,
                                        )
                                    )
                                }
                                variants.forEach { variant ->
                                    add(
                                        ConversationAuditPayloadInput.text(
                                            label =
                                                "variant_${variant.messageTimestamp}_" +
                                                    variant.variantIndex,
                                            role = "ai",
                                            value = variant.content,
                                        )
                                    )
                                }
                            },
                    )
                ) {
                    messageVariantDao.deleteAllVariantsForChat(chatId)
                    messageDao.deleteAllMessagesForChat(chatId)
                }
                // 更新聊天元数据
                chatDao.getChatById(chatId)?.let { chat ->
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = 0,
                        outputTokens = 0,
                        currentWindowSize = 0
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "为聊天 $chatId 清除消息失败", e)
                throw e
            }
        }
    }

    /** 历史编辑在同一事务中比较原值并提交，不能出现标题成功而绑定失败的半次保存。 */
    suspend fun editChatMetadata(
        chatId: String,
        original: ChatMetadataSnapshot,
        edited: ChatMetadataSnapshot,
    ): ChatMetadataSnapshot = chatMutex(chatId).withLock {
        database.withTransaction {
            val chat = chatDao.getChatById(chatId) ?: throw ChatMetadataConflictException()
            val current = ChatMetadataSnapshot(chat.title, chat.characterCardName, chat.characterGroupId)
            val merged = mergeChatMetadataEdit(current, original, edited)
            if (merged.title != current.title) chatDao.updateChatTitle(chatId, merged.title)
            if (merged.characterCardName != current.characterCardName ||
                merged.characterGroupId != current.characterGroupId
            ) {
                chatDao.updateChatCharacterBinding(chatId, merged.characterCardName, merged.characterGroupId)
            }
            merged
        }
    }

    // 更新聊天标题
    suspend fun updateChatTitle(chatId: String, title: String) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatTitle(chatId, title)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat title for chat $chatId", e)
                throw e
            }
        }
    }

    // 更新聊天绑定的角色卡
    suspend fun updateChatCharacterCardName(chatId: String, characterCardName: String?) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatCharacterCardName(chatId, characterCardName)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat character card for chat $chatId", e)
                throw e
            }
        }
    }

    // 更新聊天的token计数
    suspend fun updateChatTokenCounts(
        chatId: String,
        inputTokens: Int,
        outputTokens: Int,
        currentWindowSize: Int,
        providerUsage: ProviderUsageAggregate,
    ) {
        chatMutex(chatId).withLock {
            try {
                val chat = chatDao.getChatById(chatId)
                if (chat != null) {
                    chatDao.updateChatUsageStatistics(
                        chatId = chatId,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = inputTokens,
                        outputTokens = outputTokens,
                        currentWindowSize = currentWindowSize,
                        providerRequestCount = providerUsage.requestCount,
                        providerUsageRequestCount = providerUsage.providerUsageRequestCount,
                        providerCacheMetricRequestCount =
                            providerUsage.providerCacheMetricRequestCount,
                        providerCacheMetricPromptTokens =
                            providerUsage.providerCacheMetricPromptTokens,
                        providerTotalInputTokens = providerUsage.providerTotalInputTokens,
                        providerUncachedInputTokens =
                            providerUsage.providerUncachedInputTokens,
                        providerCacheReadTokens = providerUsage.providerCacheReadTokens,
                        providerCacheWriteTokens = providerUsage.providerCacheWriteTokens,
                        providerOutputTokens = providerUsage.providerOutputTokens,
                        providerReasoningTokens = providerUsage.providerReasoningTokens,
                        providerReasoningMetricRequestCount = providerUsage.providerReasoningMetricRequestCount,
                        providerCacheWriteMetricRequestCount = providerUsage.providerCacheWriteMetricRequestCount,
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                throw e
            }
        }
    }

    // 设置当前聊天ID
    suspend fun compareAndSetCurrentChatId(expectedId: String?, chatId: String?): Boolean {
        var selected = false
        context.currentChatIdDataStore.edit { preferences ->
            if (preferences[PreferencesKeys.CURRENT_CHAT_ID] == expectedId) {
                if (chatId == null) preferences.remove(PreferencesKeys.CURRENT_CHAT_ID)
                else preferences[PreferencesKeys.CURRENT_CHAT_ID] = chatId
                selected = true
            }
        }
        return selected
    }

    suspend fun setCurrentChatId(chatId: String) {
        context.currentChatIdDataStore.edit { preferences ->
            preferences[PreferencesKeys.CURRENT_CHAT_ID] = chatId
        }
    }

    // 清除当前聊天ID
    suspend fun clearCurrentChatId() {
        context.currentChatIdDataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.CURRENT_CHAT_ID)
        }
    }

    // 检查聊天是否存在
    suspend fun chatExists(chatId: String): Boolean {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            // 读取失败或取消不能被当作聊天不存在并清掉当前选择。
            chatDao.getChatById(chatId) != null
        }
    }

    suspend fun isSubagentChat(chatId: String): Boolean {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            chatDao.getChatById(chatId)?.isSubagent == true
        }
    }

    /** BRIDGE-04：返回整棵子智能体树不可删除的精确原因（null 表示当前可删）。 */
    suspend fun inspectChatDeletionBlockReason(chatId: String): String? {
        return withContext(Dispatchers.IO) {
            val chat = chatDao.getChatById(chatId) ?: return@withContext "not_found"
            if (chat.locked) return@withContext "chat_locked"
            val sessionDao = database.subagentSessionDao()
            val self = sessionDao.getByChildChatId(chatId)
            val rootId = self?.rootChatId ?: chatId
            val descendantIds = com.kiyori.data.agent.collectDescendantSubagentIds(
                chatId,
                sessionDao.getByRootChatId(rootId),
            )
            for (descId in descendantIds) {
                if (chatDao.getChatById(descId)?.locked == true) {
                    return@withContext "descendant_locked"
                }
            }
            null
        }
    }

    suspend fun canDeleteChatHistory(chatId: String): Boolean {
        return inspectChatDeletionBlockReason(chatId) == null
    }

    // 删除聊天历史：任何后代被锁定时整棵树拒绝删除；否则先取消在途执行，再由深到浅原子删除。
    suspend fun deleteChatHistory(chatId: String): Boolean = withContext(Dispatchers.IO) {
        com.kiyori.data.agent.subagentTreeMutationMutex.withLock {
            chatMutex(chatId).withLock {
                val sessionDao = database.subagentSessionDao()
                val self = sessionDao.getByChildChatId(chatId)
                val rootId = self?.rootChatId ?: chatId
                val descendantIds = com.kiyori.data.agent.collectDescendantSubagentIds(
                    chatId,
                    sessionDao.getByRootChatId(rootId),
                )
                val preflightIds = listOf(chatId) + descendantIds
                var locked = false
                for (id in preflightIds) {
                    val row = chatDao.getChatById(id)
                    if (row == null && id == chatId) return@withLock false
                    if (row?.locked == true) {
                        locked = true
                        break
                    }
                }
                if (locked) return@withLock false
                if (self != null || descendantIds.isNotEmpty()) {
                    onBeforeCascadeDeleteSubagents?.invoke(chatId, descendantIds)
                }
                var payloadHashes: List<String> = emptyList()
                val deletedIds = mutableListOf<String>()
                completeChatDeletion(
                    delete = {
                        database.withTransaction {
                            // 锁定检查、后代快照与删除必须同一事务提交，不能留下无根隐藏会话。
                            val chat = chatDao.getChatById(chatId)
                            if (chat == null || chat.locked) return@withTransaction false
                            val latestSelf = sessionDao.getByChildChatId(chatId)
                            val latestRootId = latestSelf?.rootChatId ?: chatId
                            val freshDescendants = com.kiyori.data.agent.collectDescendantSubagentIds(
                                chatId,
                                sessionDao.getByRootChatId(latestRootId),
                            )
                            for (id in listOf(chatId) + freshDescendants) {
                                if (chatDao.getChatById(id)?.locked == true) return@withTransaction false
                            }
                            val hashes = mutableListOf<String>()
                            for (descId in freshDescendants.asReversed()) {
                                val child = chatDao.getChatById(descId) ?: continue
                                hashes += conversationAuditRepository.getPayloadHashesForChat(descId)
                                chatDao.deleteChat(descId)
                                deletedIds += descId
                            }
                            hashes += conversationAuditRepository.getPayloadHashesForChat(chatId)
                            chatDao.deleteChat(chatId)
                            deletedIds += chatId
                            payloadHashes = hashes.distinct()
                            true
                        }
                    },
                    afterDelete = {
                        if (deletedIds.isNotEmpty()) {
                            onAfterCascadeDeleteSubagents?.invoke(deletedIds)
                        }
                        conversationAuditRepository.cleanupUnreferencedPayloads(payloadHashes)
                        val deletedSet = deletedIds.toSet()
                        context.currentChatIdDataStore.edit { preferences ->
                            if (preferences[PreferencesKeys.CURRENT_CHAT_ID] in deletedSet) {
                                preferences.remove(PreferencesKeys.CURRENT_CHAT_ID)
                            }
                        }
                    }
                )
            }
        }
    }

    /**
     * 原子创建子智能体托管对话与谱系记录，不切换当前前台活跃对话。
     *
     * 锁序铁律：不得在外层先开 `database.withTransaction` 再调用 `conversationAuditRepository`，
     * 否则会与并发子智能体的 `payloadLifecycleLock -> database.withTransaction` 形成确定性 AB-BA 死锁。
     * 此处仅在 `mutateAndAppendEvent` 内部开启唯一 Room 事务并批量插入 Fork 消息。
     */
    suspend fun createSubagentChat(
        parentChatId: String,
        rootChatId: String,
        depth: Int,
        taskLabel: String,
        agentName: String? = null,
        mode: com.kiyori.data.agent.SubagentMode = com.kiyori.data.agent.SubagentMode.CONTINUABLE,
        spawnType: com.kiyori.data.agent.SubagentSpawnType = com.kiyori.data.agent.SubagentSpawnType.FRESH,
        readOnlyTools: Boolean = false,
        permissionProfile: com.kiyori.data.agent.SubagentPermissionProfile =
            com.kiyori.data.agent.SubagentPermissionProfile.READ_ONLY,
        approvalMode: com.kiyori.data.agent.SubagentApprovalMode =
            com.kiyori.data.agent.SubagentApprovalMode.INHERIT,
        allowedToolsJson: String? = null,
        deniedToolsJson: String? = null,
        assignedModelConfigId: String? = null,
        assignedModelIndex: Int? = null,
        assignedModelLabel: String? = null,
        allowDelegation: Boolean = false,
        forkMessages: List<ChatMessage> = emptyList(),
        forkFromMessageTimestamp: Long? = null,
        sourceEventId: String? = null,
    ): com.kiyori.data.agent.SubagentSessionEntity = withContext(Dispatchers.IO) {
        com.kiyori.data.agent.subagentTreeMutationMutex.withLock {
            chatMutex(parentChatId).withLock {
                val parentChat = chatDao.getChatById(parentChatId)
                    ?: throw IllegalArgumentException("Parent chat not found: $parentChatId")
                if (rootChatId != parentChatId && chatDao.getChatById(rootChatId) == null) {
                    throw IllegalArgumentException("Root chat not found: $rootChatId")
                }
                val now = System.currentTimeMillis()
                val childChatId = java.util.UUID.randomUUID().toString()
                val cleanTaskLabel = taskLabel.trim().take(com.kiyori.data.agent.SUBAGENT_TASK_LABEL_LIMIT)
                    .ifBlank { "子智能体任务" }
                val effectiveProfile = if (readOnlyTools) {
                    permissionProfile.intersect(com.kiyori.data.agent.SubagentPermissionProfile.READ_ONLY)
                } else {
                    permissionProfile
                }
                val childChat = ChatEntity(
                    id = childChatId,
                    title = cleanTaskLabel,
                    createdAt = now,
                    updatedAt = now,
                    displayOrder = -now,
                    workspace = parentChat.workspace,
                    workspaceEnv = parentChat.workspaceEnv,
                    characterCardName = parentChat.characterCardName,
                    characterGroupId = parentChat.characterGroupId,
                    planModeEnabled = false,
                    subagentModeEnabled = allowDelegation,
                    isSubagent = true,
                )
                val sessionEntity = com.kiyori.data.agent.SubagentSessionEntity(
                    childChatId = childChatId,
                    parentChatId = parentChatId,
                    rootChatId = rootChatId,
                    depth = depth,
                    mode = mode.wire,
                    spawnType = spawnType.wire,
                    taskLabel = cleanTaskLabel,
                    agentName = agentName?.trim()?.take(com.kiyori.data.agent.SUBAGENT_NAME_LIMIT)?.takeIf { it.isNotEmpty() },
                    status = com.kiyori.data.agent.SubagentRunStatus.IDLE.wire,
                    readOnlyTools = effectiveProfile.isReadOnlyOrLower,
                    permissionProfile = effectiveProfile.wire,
                    approvalMode = approvalMode.wire,
                    allowedToolsJson = allowedToolsJson,
                    deniedToolsJson = deniedToolsJson,
                    assignedModelConfigId = assignedModelConfigId,
                    assignedModelIndex = assignedModelIndex,
                    assignedModelLabel = assignedModelLabel,
                    forkFromMessageTimestamp = forkFromMessageTimestamp,
                    createdAt = now,
                    updatedAt = now,
                )
                val forkEntities = if (forkMessages.isNotEmpty()) {
                    val baseTs = now - forkMessages.size.toLong()
                    forkMessages.mapIndexed { index, msg ->
                        val ts = (msg.timestamp.takeIf { it > 0L } ?: (baseTs + index))
                        MessageEntity.fromChatMessage(
                            chatId = childChatId,
                            // Fork 是自包含的扁平历史快照：归一化变体元数据，避免引用未复制的父变体行。
                            message = msg.copy(
                                timestamp = ts,
                                contentStream = null,
                                selectedVariantIndex = 0,
                                variantCount = 1,
                                isVariantPreview = false,
                            ),
                            orderIndex = index,
                        )
                    }
                } else {
                    emptyList()
                }
                conversationAuditRepository.mutateAndAppendEvent(
                    ConversationAuditEventRequest(
                        chatId = childChatId,
                        category = "SESSION",
                        eventType = if (spawnType == com.kiyori.data.agent.SubagentSpawnType.FORK) {
                            "SUBAGENT_FORKED"
                        } else {
                            "SUBAGENT_CREATED"
                        },
                        actor = "KIYORI",
                        summary = "子智能体已创建：$cleanTaskLabel (parent=$parentChatId, depth=$depth, profile=${effectiveProfile.wire})",
                        sourceChatId = parentChatId,
                        sourceEventId = sourceEventId,
                        occurredAt = now,
                    )
                ) {
                    chatDao.insertChat(childChat)
                    database.subagentSessionDao().upsert(sessionEntity)
                    if (forkEntities.isNotEmpty()) {
                        messageDao.insertMessages(forkEntities)
                    }
                }
                sessionEntity
            }
        }
    }

    // 创建新对话
    suspend fun createNewChat(
        group: String? = null,
        inheritGroupFromChatId: String? = null,
        characterCardName: String? = null,
        characterGroupId: String? = null,
        setAsCurrentChat: Boolean = true,
        projectId: String? = null,
    ): ChatHistory {
        val dateTime = LocalDateTime.now()
        val formattedTime =
            "${dateTime.hour}:${
                dateTime.minute.toString().padStart(2, '0')
            }:${dateTime.second.toString().padStart(2, '0')}"

        val localizedContext = LocaleUtils.getLocalizedContext(context)

        val finalGroup = com.kiyori.data.model.resolveNewChatHistoryGroup(
            explicitGroup = group,
            inheritedGroup = if (group == null && inheritGroupFromChatId != null) {
                chatDao.getChatById(inheritGroupFromChatId)?.group
            } else null,
        )

        // 计划模式开关跟随上次对话：优先继承来源对话或当前激活对话的开关，其次回退持久化偏好
        val sourcePlanChatId = inheritGroupFromChatId ?: runCatching { currentChatIdFlow.first() }.getOrNull()
        val inheritedPlanMode = sourcePlanChatId
            ?.takeIf { it.isNotBlank() }
            ?.let { chatDao.getChatById(it)?.planModeEnabled }
            ?: runCatching {
                com.ai.assistance.operit.data.preferences.ApiPreferences
                    .getInstance(context.applicationContext)
                    .getLastPlanModeEnabled()
            }.getOrDefault(false)

        val inheritedSubagentMode = sourcePlanChatId
            ?.takeIf { it.isNotBlank() }
            ?.let { chatDao.getChatById(it)?.subagentModeEnabled }
            ?: runCatching {
                com.ai.assistance.operit.data.preferences.ApiPreferences
                    .getInstance(context.applicationContext)
                    .getLastSubagentModeEnabled()
            }.getOrDefault(false)

        // 项目下新建对话自动派生项目主目录为当前活动目录与运行环境，消除二次选择。
        val initialProjectPrimaryFolder = projectId?.let { pid ->
            database.agentProjectDao().getFolders(pid).firstOrNull()?.path
        }
        val initialWorkspaceEnv = initialProjectPrimaryFolder?.let {
            com.kiyori.platform.storage.WorkspaceEnvironment.inferForPath(it)
        }

        val newHistory =
            ChatHistory(
                title = "${localizedContext.getString(R.string.new_conversation)} $formattedTime",
                messages = listOf<ChatMessage>(),
                inputTokens = 0,
                outputTokens = 0,
                group = finalGroup,
                workspace = initialProjectPrimaryFolder,
                workspaceEnv = initialWorkspaceEnv,
                characterCardName = characterCardName, // 使用传入的角色卡名称，如果为null则不绑定
                characterGroupId = characterGroupId, // 绑定群组角色卡ID（可选）
                planModeEnabled = inheritedPlanMode,
                subagentModeEnabled = inheritedSubagentMode,
            )

        val chatEntity = ChatEntity.fromChatHistory(newHistory)
        conversationAuditRepository.mutateAndAppendEvent(
            ConversationAuditEventRequest(
                chatId = newHistory.id,
                category = "SESSION",
                eventType = "CHAT_CREATED",
                actor = "KIYORI",
                summary = "已创建空对话",
                occurredAt =
                    newHistory
                        .createdAt
                        .atZone(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli(),
            )
        ) {
            val projects = projectId?.let { com.kiyori.data.agent.AgentProjectRepository(database) }
            chatDao.insertChat(chatEntity)
            // 与创建和审计同事务，确保项目归属不会留下游离会话。
            if (projectId != null) checkNotNull(projects).linkInTransaction(newHistory.id, projectId)
        }

        // 设置为当前聊天
        if (setAsCurrentChat) {
            setCurrentChatId(newHistory.id)
        }

        return newHistory
    }

    internal suspend fun deleteUnboundWorkspaces(selectedPaths: Set<String>): UnboundWorkspaceDeletionResult =
        database.withTransaction {
            // UI 列表可能尚未收到最新绑定。持有 Room 的写入事务期间读取并处理目标，
            // 防止一次已提交的绑定在读取和删除目录之间被忽略。
            val boundPaths = chatDao.getAllChatsDirectly().mapNotNull { it.workspace }
            withContext(Dispatchers.IO) {
                deleteUnboundWorkspaceDirectories(
                    selectedPaths = selectedPaths,
                    workspaceRoots = com.kiyori.platform.storage.ManagedWorkspaceRoots.resolve(context),
                    boundPaths = boundPaths,
                )
            }
        }

    /** 更新聊天工作区 */
    suspend fun updateChatWorkspace(chatId: String, workspace: String?, workspaceEnv: String?, expectedWorkspace: String? = null, expectedEnvironment: String? = null) {
        chatMutex(chatId).withLock {
            try {
                val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
                // 数据库原子比较打开界面时的绑定，防止覆盖其他入口的新选择或已删除聊天。
                // 兼容历史库中可能残留 "android" 文本记录的情况。
                val updatedRows = chatDao.updateChatWorkspace(chatId, workspace, normalizedEnv, expectedWorkspace, expectedEnvironment)
                val finalUpdated = if (updatedRows == 0 && expectedEnvironment != null &&
                    com.kiyori.platform.storage.WorkspaceEnvironment.isAndroidLocal(expectedEnvironment)
                ) {
                    chatDao.updateChatWorkspace(chatId, workspace, normalizedEnv, expectedWorkspace, null)
                } else {
                    updatedRows
                }
                check(finalUpdated == 1) {
                    context.getString(R.string.workspace_binding_changed)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat workspace for chat $chatId", e)
                throw e
            }
        }
    }

    suspend fun renameManagedWorkspace(
        chatId: String,
        newWorkspaceName: String
    ): WorkspaceRenameResult {
        chatMutex(chatId).withLock {
            val trimmedName = newWorkspaceName.trim()
            if (trimmedName.isEmpty()) {
                throw IllegalArgumentException(context.getString(R.string.workspace_rename_name_empty))
            }
            if (
                trimmedName == "." ||
                trimmedName == ".." ||
                trimmedName.contains('/') ||
                trimmedName.contains('\\')
            ) {
                throw IllegalArgumentException(context.getString(R.string.workspace_rename_name_invalid))
            }

            val chat = chatDao.getChatById(chatId)
                ?: throw IllegalStateException(context.getString(R.string.workspace_rename_chat_missing))
            val workspacePath = chat.workspace
                ?: throw IllegalStateException(context.getString(R.string.chat_not_bound_to_workspace))
            if (!com.kiyori.platform.storage.WorkspaceEnvironment.isAndroidLocal(chat.workspaceEnv)) {
                throw IllegalStateException(
                    context.getString(R.string.workspace_rename_only_managed_supported)
                )
            }

            val sourceDir = File(workspacePath).canonicalFile
            if (!sourceDir.exists() || !sourceDir.isDirectory) {
                throw IllegalStateException(context.getString(R.string.workspace_directory_invalid))
            }
            val workspaceRoot = sourceDir.parentFile?.takeIf { parent ->
                parent in com.kiyori.platform.storage.ManagedWorkspaceRoots.resolve(context)
            }
            if (workspaceRoot == null) {
                throw IllegalStateException(
                    context.getString(R.string.workspace_rename_only_managed_supported)
                )
            }

            val targetDir = File(workspaceRoot, trimmedName).canonicalFile
            if (targetDir.parentFile?.canonicalFile != workspaceRoot) {
                throw IllegalArgumentException(context.getString(R.string.workspace_rename_name_invalid))
            }
            if (targetDir != sourceDir && targetDir.exists()) {
                throw IllegalArgumentException(context.getString(R.string.workspace_rename_name_exists))
            }

            database.withTransaction {
                val current = chatDao.getChatById(chatId)
                check(current?.workspace == workspacePath && current.workspaceEnv == chat.workspaceEnv) {
                    context.getString(R.string.workspace_binding_changed)
                }
                if (targetDir != sourceDir && !sourceDir.renameTo(targetDir)) {
                    throw IOException(context.getString(R.string.workspace_rename_failed))
                }
                chatDao.updateChatTitleAndWorkspace(
                    chatId = chatId,
                    title = trimmedName,
                    workspace = targetDir.absolutePath,
                    workspaceEnv = chat.workspaceEnv
                )
            }

            return WorkspaceRenameResult(
                workspacePath = targetDir.absolutePath,
                workspaceEnv = chat.workspaceEnv,
                workspaceName = trimmedName
            )
        }
    }

    // 更新聊天分组
    suspend fun updateChatGroup(chatId: String, group: String?) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatGroup(chatId, group)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat group for chat $chatId", e)
                throw e
            }
        }
    }

    suspend fun getChatTitle(chatId: String): String? {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                chatDao.getChatById(chatId)?.title
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to get chat title for chat $chatId", e)
                null
            }
        }
    }

    // 直接加载聊天消息
    suspend fun loadChatMessages(chatId: String): List<ChatMessage> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                // AppLogger.d(TAG, "直接从数据库加载聊天 $chatId 的消息")
                val messageEntities = chatContentDao.getMessagesForChat(chatId)
                // AppLogger.d(TAG, "聊天 $chatId 共加载 ${messages.size} 条消息")
                hydrateMessages(chatId, messageEntities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "加载聊天消息失败", e)
                emptyList()
            }
        }
    }

    /**
     * CHAT-13：按时间倒序分页构建历史对话引用正文，避免全量加载万条历史与变体常驻内存；
     * 显式向上传播数据库读取异常，由调用方区分“读取失败”与“确实无可引用内容”。
     */
    suspend fun buildConversationReferencePaged(
        chatId: String,
        title: String,
        maxChars: Int = 16_000,
        pageSize: Int = 128,
    ): String? = withContext(Dispatchers.IO) {
        val safeId = com.kiyori.platform.services.core.AttachmentMarkupCodec.escapeAttribute(chatId)
        val safeTitle = com.kiyori.platform.services.core.AttachmentMarkupCodec.escapeAttribute(
            title.ifBlank { chatId }.take(256).trimEnd { it.isHighSurrogate() }
        )
        val prefix = "<referenced_conversation id=\"$safeId\" title=\"$safeTitle\" message_count=\""
        val suffix = "\n</referenced_conversation>"
        val entries = ArrayDeque<String>()
        var count = 0
        var used = 0
        var full = false
        var cursorTimestamp: Long? = null
        val normalizedPageSize = pageSize.coerceIn(16, 512)

        while (true) {
            val pageEntities = if (cursorTimestamp == null) {
                chatContentDao.getMessagesForChatDesc(chatId, normalizedPageSize)
            } else {
                chatContentDao.getMessagesForChatBeforeTimestampExclusiveDesc(
                    chatId = chatId,
                    beforeTimestampExclusive = cursorTimestamp,
                    limit = normalizedPageSize,
                )
            }
            if (pageEntities.isEmpty()) break
            val hydrated = hydrateMessages(chatId, pageEntities)
            for (msg in hydrated) {
                val role = when (msg.sender.trim().lowercase(java.util.Locale.ROOT)) {
                    "user" -> "User"
                    "ai", "assistant" -> "Assistant"
                    else -> continue
                }
                val body = com.kiyori.platform.util.ChatUtils.removeThinkingContent(msg.content)
                if (body.isBlank()) continue
                count++
                if (full) continue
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
            val oldestInPage = pageEntities.last().timestamp
            if (pageEntities.size < normalizedPageSize || oldestInPage == cursorTimestamp) break
            cursorTimestamp = oldestInPage
        }

        if (entries.isEmpty()) return@withContext null
        val header = "$prefix$count\">\n"
        val budget = maxChars - header.length - suffix.length
        while (entries.isNotEmpty()) {
            val omitted = count - entries.size
            val notice = if (omitted > 0) "[... $omitted earlier messages omitted ...]\n\n" else ""
            val remaining = budget - notice.length
            if (used <= remaining) return@withContext header + notice + entries.joinToString("\n\n") + suffix
            if (entries.size == 1) {
                val latest = entries.first()
                val label = latest.substringBefore('\n') + "\n…"
                if (remaining <= label.length) return@withContext null
                val tail = latest.takeLast(remaining - label.length).trimStart { it.isLowSurrogate() }
                return@withContext header + notice + label + tail + suffix
            }
            used -= entries.removeFirst().length + 2
        }
        null
    }

    suspend fun loadChatMessages(
        chatId: String,
        order: String? = null,
        limit: Int? = null
    ): List<ChatMessage> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                val normalizedOrder = order?.trim()?.lowercase()
                val effectiveLimit = limit?.coerceAtLeast(1)

                val messageEntities = when (normalizedOrder) {
                    "desc" -> {
                        if (effectiveLimit != null) {
                            chatContentDao.getMessagesForChatDesc(chatId, effectiveLimit)
                        } else {
                            chatContentDao.getMessagesForChat(chatId).asReversed()
                        }
                    }

                    else -> {
                        if (effectiveLimit != null) {
                            chatContentDao.getMessagesForChatAsc(chatId, effectiveLimit)
                        } else {
                            chatContentDao.getMessagesForChat(chatId)
                        }
                    }
                }

                hydrateMessages(chatId, messageEntities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "加载聊天消息失败", e)
                emptyList()
            }
        }
    }

    suspend fun loadChatMessagesRange(
        chatId: String,
        order: String? = null,
        start: Int,
        end: Int,
    ): List<ChatMessage> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                loadChatMessagesRangeStrict(chatId, order, start, end)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "按区间加载聊天消息失败", e)
                emptyList()
            }
        }
    }

    /** EXT-10：严格保留数据库与变体加载异常，避免工具将读取失败误当成成功的空历史。 */
    suspend fun loadChatMessagesStrict(
        chatId: String,
        order: String? = null,
        limit: Int? = null,
    ): List<ChatMessage> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val normalizedOrder = order?.trim()?.lowercase()
        val effectiveLimit = limit?.coerceAtLeast(1)
        val messageEntities = when (normalizedOrder) {
            "desc" -> {
                if (effectiveLimit != null) {
                    chatContentDao.getMessagesForChatDesc(chatId, effectiveLimit)
                } else {
                    chatContentDao.getMessagesForChat(chatId).asReversed()
                }
            }
            else -> {
                if (effectiveLimit != null) {
                    chatContentDao.getMessagesForChatAsc(chatId, effectiveLimit)
                } else {
                    chatContentDao.getMessagesForChat(chatId)
                }
            }
        }
        hydrateMessages(chatId, messageEntities)
    }

    /** EXT-10 / EXT-11：严格保留异常并使用 Long 校验区间跨度防算术溢出。 */
    suspend fun loadChatMessagesRangeStrict(
        chatId: String,
        order: String? = null,
        start: Int,
        end: Int,
    ): List<ChatMessage> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        require(start >= 0 && end >= start) { "Range requires 0 <= start <= end" }
        val spanLong = end.toLong() - start.toLong() + 1L
        require(spanLong in 1L..200L) { "Range span ($spanLong) exceeds maximum page size 200" }
        val normalizedOrder = order?.trim()?.lowercase()
        val limit = spanLong.toInt()
        val messageEntities = when (normalizedOrder) {
            "desc" -> chatContentDao.getMessagesForChatDescRange(chatId, start, limit)
            else -> chatContentDao.getMessagesForChatAscRange(chatId, start, limit)
        }
        hydrateMessages(chatId, messageEntities)
    }

    /** SUB-03：按消息时间戳精确读取单条已结算消息，避免全表扫描与跨回合错读；数据库异常直接抛出。 */
    suspend fun loadMessageByTimestampStrict(
        chatId: String,
        timestamp: Long,
    ): ChatMessage? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val entity = chatContentDao.getMessageByTimestamp(chatId, timestamp) ?: return@withContext null
        hydrateMessages(chatId, listOf(entity)).firstOrNull()
    }

    /** SUB-03：仅在兼容旧记录未保存消息时间戳时倒序有界查找最新 AI 消息，不扫描整段历史。 */
    suspend fun loadLatestAiMessageStrict(
        chatId: String,
        scanLimit: Int = 24,
    ): ChatMessage? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val recent = chatContentDao.getMessagesForChatDesc(chatId, scanLimit.coerceAtLeast(1))
        val target = recent.firstOrNull { it.sender == "ai" } ?: return@withContext null
        hydrateMessages(chatId, listOf(target)).firstOrNull()
    }

    /** 搜索包含特定关键词的聊天ID列表 */
    suspend fun searchChatIdsByContent(query: String): Set<String> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            if (query.isBlank()) {
                return@withContext emptySet()
            }
            val escapedQuery =
                query
                    .trim()
                    .replace("\\", "\\\\")
                    .replace("%", "\\%")
                    .replace("_", "\\_")

            val chatIds = messageDao.searchChatIdsByContent(escapedQuery)
            chatIds.toSet()
        }
    }

    /**
     * 创建对话分支
     * @param parentChatId 父对话ID
     * @param upToMessageTimestamp 复制消息到指定时间戳（包含该时间戳的消息）
     * @return 新创建的分支对话
     */
    suspend fun createBranch(
        parentChatId: String,
        upToMessageTimestamp: Long? = null
    ): ChatHistory {
        return globalMutex.withLock {
            try {
                // 获取父对话
                val parentChat = chatDao.getChatById(parentChatId)
                    ?: throw IllegalArgumentException(context.getString(R.string.chat_history_parent_not_exist, parentChatId))

                val branchEntity =
                    ChatEntity(
                        title = parentChat.title,
                        inputTokens = parentChat.inputTokens,
                        outputTokens = parentChat.outputTokens,
                        currentWindowSize = parentChat.currentWindowSize,
                        group = parentChat.group,
                        workspace = parentChat.workspace,
                        workspaceEnv = parentChat.workspaceEnv,
                        parentChatId = parentChatId.takeUnless { parentChat.isSubagent },
                        characterCardName = parentChat.characterCardName,
                        characterGroupId = parentChat.characterGroupId,
                        locked = false,
                        pinned = false,
                        planModeEnabled = parentChat.planModeEnabled,
                        subagentModeEnabled = parentChat.subagentModeEnabled,
                    )

                chatDao.insertChat(branchEntity)
                var parentBranchEvent:
                    com.ai.assistance.operit.data.model.ConversationAuditEventEntity? = null
                val copiedMessageCount =
                    try {
                        val messageCount =
                            messageDao.countMessagesForChatUpToTimestamp(
                                parentChatId,
                                upToMessageTimestamp,
                            )
                        if (messageCount > 0) {
                            messageDao.copyMessagesToChat(
                                sourceChatId = parentChatId,
                                targetChatId = branchEntity.id,
                                upToTimestampInclusive = upToMessageTimestamp,
                            )
                            messageVariantDao.copyVariantsToChat(
                                sourceChatId = parentChatId,
                                targetChatId = branchEntity.id,
                                upToTimestampInclusive = upToMessageTimestamp,
                            )
                        }
                        conversationAuditRepository.inheritAuditForBranch(
                            sourceChatId = parentChatId,
                            targetChatId = branchEntity.id,
                            upToMessageTimestampInclusive = upToMessageTimestamp,
                            createdAt = branchEntity.createdAt,
                        )
                        conversationAuditRepository.seal(
                            branchEntity.id,
                            reason = "BRANCH_CREATED",
                        )
                        parentBranchEvent =
                            conversationAuditRepository.appendEvent(
                                ConversationAuditEventRequest(
                                    chatId = parentChatId,
                                    category = "BRANCH",
                                    eventType = "BRANCH_CREATED",
                                    actor = "USER",
                                    summary = "已创建分支对话 ${branchEntity.id}",
                                    sourceChatId = parentChatId,
                                    payloads =
                                        listOf(
                                            ConversationAuditPayloadInput.text(
                                                label = "branch",
                                                role = "metadata",
                                                value =
                                                    """
                                                    {
                                                      "targetChatId": "${branchEntity.id}",
                                                      "upToMessageTimestampInclusive": ${
                                                        upToMessageTimestamp ?: "null"
                                                    }
                                                    }
                                                    """.trimIndent(),
                                                mediaType = "application/json",
                                            )
                                        ),
                                )
                            )
                        conversationAuditRepository.seal(
                            parentChatId,
                            reason = "BRANCH_CREATED",
                        )
                        messageCount
                    } catch (error: Exception) {
                        withContext(NonCancellable) {
                            try {
                                chatDao.deleteChat(branchEntity.id)
                                conversationAuditRepository.cleanupUnreferencedPayloads()
                            } catch (cleanupError: Exception) {
                                if (cleanupError is CancellationException) throw cleanupError
                                error.addSuppressed(cleanupError)
                            }
                            parentBranchEvent?.let { createdEvent ->
                                try {
                                    conversationAuditRepository.appendEvent(
                                        ConversationAuditEventRequest(
                                            chatId = parentChatId,
                                            category = "BRANCH",
                                            eventType = "BRANCH_CREATION_ABORTED",
                                            actor = "KIYORI",
                                            summary =
                                                "分支 ${branchEntity.id} 创建未完成，已删除目标对话",
                                            sourceChatId = parentChatId,
                                            sourceEventId = createdEvent.eventId,
                                            visibility =
                                                com.ai.assistance.operit.data.model.ConversationAuditVisibility.TOMBSTONE,
                                            terminalState = "FAILED",
                                            payloads =
                                                listOf(
                                                    ConversationAuditPayloadInput.text(
                                                        label = "branch_abort",
                                                        role = "metadata",
                                                        value =
                                                            JSONObject()
                                                                .put("targetChatId", branchEntity.id)
                                                                .put(
                                                                    "failureType",
                                                                    error.javaClass.name,
                                                                )
                                                                .toString(),
                                                        mediaType = "application/json",
                                                    )
                                                ),
                                        )
                                    )
                                    conversationAuditRepository.seal(
                                        parentChatId,
                                        reason = "BRANCH_CREATION_ABORTED",
                                    )
                                } catch (compensationError: Exception) {
                                    if (compensationError is CancellationException) throw compensationError
                                    error.addSuppressed(compensationError)
                                }
                            }
                        }
                        throw error
                    }

                val branchHistory = branchEntity.toChatHistory(emptyList())

                // 设置为当前聊天
                setCurrentChatId(branchHistory.id)

                AppLogger.d(
                    TAG,
                    "创建分支对话: ${branchHistory.id}, 父对话: $parentChatId, 消息数: $copiedMessageCount"
                )
                branchHistory
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "创建分支对话失败", e)
                throw e
            }
        }
    }

    /**
     * 获取指定对话的所有分支
     * @param parentChatId 父对话ID
     * @return 分支对话列表
     */
    suspend fun getBranches(parentChatId: String): List<ChatHistory> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                val branchEntities = chatDao.getBranchesByParentId(parentChatId)
                branchEntities.map { entity ->
                    val createdAt = Instant.ofEpochMilli(entity.createdAt)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDateTime()
                    val updatedAt = Instant.ofEpochMilli(entity.updatedAt)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDateTime()

                    ChatHistory(
                        id = entity.id,
                        title = entity.title,
                        messages = emptyList(), // 不加载消息以提高性能
                        createdAt = createdAt,
                        updatedAt = updatedAt,
                        inputTokens = entity.inputTokens,
                        outputTokens = entity.outputTokens,
                        currentWindowSize = entity.currentWindowSize,
                        providerRequestCount = entity.providerRequestCount,
                        providerUsageRequestCount = entity.providerUsageRequestCount,
                        providerCacheMetricRequestCount =
                            entity.providerCacheMetricRequestCount,
                        providerCacheMetricPromptTokens =
                            entity.providerCacheMetricPromptTokens,
                        providerTotalInputTokens = entity.providerTotalInputTokens,
                        providerUncachedInputTokens = entity.providerUncachedInputTokens,
                        providerCacheReadTokens = entity.providerCacheReadTokens,
                        providerCacheWriteTokens = entity.providerCacheWriteTokens,
                        providerOutputTokens = entity.providerOutputTokens,
                        providerReasoningTokens = entity.providerReasoningTokens,
                        providerReasoningMetricRequestCount = entity.providerReasoningMetricRequestCount,
                        providerCacheWriteMetricRequestCount = entity.providerCacheWriteMetricRequestCount,
                        group = entity.group,
                        displayOrder = entity.displayOrder,
                        workspace = entity.workspace,
                        parentChatId = entity.parentChatId,
                        characterCardName = entity.characterCardName,
                        characterGroupId = entity.characterGroupId,
                        locked = entity.locked,
                        pinned = entity.pinned,
                        planModeEnabled = entity.planModeEnabled,
                        subagentModeEnabled = entity.subagentModeEnabled,
                        isSubagent = entity.isSubagent,
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "获取分支对话失败: $parentChatId", e)
                emptyList()
            }
        }
    }

    /**
     * 获取指定对话的所有分支（Flow版本）
     * @param parentChatId 父对话ID
     * @return 分支对话Flow
     */
    fun getBranchesFlow(parentChatId: String): Flow<List<ChatHistory>> {
        return chatDao.getBranchesByParentIdFlow(parentChatId).map { branchEntities ->
            branchEntities.map { entity ->
                val createdAt = Instant.ofEpochMilli(entity.createdAt)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime()
                val updatedAt = Instant.ofEpochMilli(entity.updatedAt)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime()

                ChatHistory(
                    id = entity.id,
                    title = entity.title,
                    messages = emptyList(), // 不加载消息以提高性能
                    createdAt = createdAt,
                    updatedAt = updatedAt,
                    inputTokens = entity.inputTokens,
                    outputTokens = entity.outputTokens,
                    currentWindowSize = entity.currentWindowSize,
                    providerRequestCount = entity.providerRequestCount,
                    providerUsageRequestCount = entity.providerUsageRequestCount,
                    providerCacheMetricRequestCount =
                        entity.providerCacheMetricRequestCount,
                    providerCacheMetricPromptTokens =
                        entity.providerCacheMetricPromptTokens,
                    providerTotalInputTokens = entity.providerTotalInputTokens,
                    providerUncachedInputTokens = entity.providerUncachedInputTokens,
                    providerCacheReadTokens = entity.providerCacheReadTokens,
                    providerCacheWriteTokens = entity.providerCacheWriteTokens,
                    providerOutputTokens = entity.providerOutputTokens,
                    providerReasoningTokens = entity.providerReasoningTokens,
                    providerReasoningMetricRequestCount = entity.providerReasoningMetricRequestCount,
                    providerCacheWriteMetricRequestCount = entity.providerCacheWriteMetricRequestCount,
                    group = entity.group,
                    displayOrder = entity.displayOrder,
                    workspace = entity.workspace,
                    parentChatId = entity.parentChatId,
                    characterCardName = entity.characterCardName,
                    characterGroupId = entity.characterGroupId,
                    locked = entity.locked,
                    pinned = entity.pinned,
                    planModeEnabled = entity.planModeEnabled,
                    subagentModeEnabled = entity.subagentModeEnabled,
                    isSubagent = entity.isSubagent,
                )
            }
        }
    }

    /**
     * 导出所有聊天记录到「下载/Kiyori」目录（默认 JSON 格式）
     * @return 生成的文件绝对路径，失败时返回null
     */
    suspend fun exportChatHistoriesToDownloads(): String? =
        exportChatHistoriesToDownloads(ExportFormat.JSON)

    /**
     * 导出所有聊天记录到「下载/Kiyori」目录（支持多种格式）
     * @param format 导出格式
     * @return 生成的文件绝对路径，失败时返回null
     */
    suspend fun exportChatHistoriesToDownloads(format: ExportFormat): String? =
        exportChatHistoriesToDownloads(format, null)

    suspend fun exportChatHistoriesToDownloads(
        format: ExportFormat,
        onProgress: ((ChatExportProgress) -> Unit)?,
    ): String? = exportChatHistoriesToDownloadsInternal(null, format, onProgress)?.filePath

    suspend fun exportChatHistoriesToDownloads(
        selectedChatIds: Set<String>,
        format: ExportFormat,
        onProgress: ((ChatExportProgress) -> Unit)?,
    ): ChatExportResult? {
        require(selectedChatIds.isNotEmpty()) { "At least one chat must be selected for export." }
        return exportChatHistoriesToDownloadsInternal(selectedChatIds, format, onProgress)
    }

    private suspend fun exportChatHistoriesToDownloadsInternal(
        selectedChatIds: Set<String>?,
        format: ExportFormat,
        onProgress: ((ChatExportProgress) -> Unit)?,
    ): ChatExportResult? =
        withContext(Dispatchers.IO) {
            try {
                // 直接从 Room 读取快照，避免惰性 StateFlow 尚未发出首帧时误读初始空列表。
                val allChatHistories = chatDao.getAllChats().first().map { it.toChatHistory() }
                val chatHistoriesBasic =
                    selectChatHistoriesForExport(allChatHistories, selectedChatIds)
                if (chatHistoriesBasic.isEmpty()) {
                    AppLogger.w(TAG, "所选聊天记录已不存在，取消导出")
                    return@withContext null
                }
                val exportedChatIds = chatHistoriesBasic.map { it.id }.toSet()
                val isTextExportFormat = format == ExportFormat.HTML || format == ExportFormat.TXT
                val textCharacterCountsByChat =
                    if (isTextExportFormat) {
                        chatContentDao.getSelectedContentCharacterCountsByChat().filter {
                            it.chatId in exportedChatIds
                        }
                    } else {
                        emptyList()
                    }
                val totalTextCharacters = textCharacterCountsByChat.sumOf { it.contentCharacterCount }
                val useStreamingTextExport =
                    isTextExportFormat &&
                        totalTextCharacters >= TEXT_EXPORT_STREAMING_THRESHOLD_CHARACTER_COUNT

                if (useStreamingTextExport) {
                    onProgress?.invoke(
                        ChatExportProgress(
                            isLongText = true,
                            progress = 0f,
                            processedCharacters = 0L,
                            totalCharacters = totalTextCharacters,
                        )
                    )
                }

                val exportDir = KiyoriBackupPaths.chatDir()

                val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault())
                val timestamp = dateFormat.format(Date())

                val exportFile = when (format) {
                    ExportFormat.MARKDOWN -> {
                        val completeHistories = loadDisplayHistories(chatHistoriesBasic)
                        val zipFile = File(exportDir, "chat_backup_$timestamp.zip")
                        val usedNames = HashSet<String>()
                        writeChatExportFile(zipFile) { output ->
                            BufferedOutputStream(output).use { buffered ->
                                ZipOutputStream(buffered).use { zos ->
                                    for (history in completeHistories) {
                                        currentCoroutineContext().ensureActive()
                                        val content = MarkdownExporter.exportSingle(context, history)
                                        // 处理文件名中的非法字符
                                        var safeTitle = history.title.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                        // 避免文件名过长
                                        if (safeTitle.length > 50) {
                                            safeTitle = safeTitle.substring(0, 50)
                                        }
                                        safeTitle = safeTitle.trim()
                                
                                        // 确保文件名唯一
                                        var baseName = "$safeTitle.md"
                                        var counter = 1
                                        while (usedNames.contains(baseName)) {
                                            baseName = "$safeTitle ($counter).md"
                                            counter++
                                        }
                                        usedNames.add(baseName)

                                        zos.putNextEntry(ZipEntry(baseName))
                                        zos.write(content.toByteArray())
                                        zos.closeEntry()
                                    }
                                }
                            }
                        }
                    }

                    ExportFormat.JSON, ExportFormat.CSV ->
                        exportOperitArchiveJsonStream(File(exportDir, "chat_backup_$timestamp.json"), chatHistoriesBasic)

                    ExportFormat.HTML, ExportFormat.TXT -> {
                        val extension = if (format == ExportFormat.HTML) "html" else "txt"
                        val file = File(exportDir, "chat_backup_$timestamp.$extension")
                        if (useStreamingTextExport) {
                            exportLongTextHistories(
                                file = file,
                                format = format,
                                chatHistories = chatHistoriesBasic,
                                totalMessageCount = messageDao.getMessageCountsByChatId()
                                    .filter { it.chatId in exportedChatIds }
                                    .sumOf { it.count },
                                totalTextCharacters = totalTextCharacters,
                                onProgress = onProgress,
                            )
                        } else {
                            val completeHistories = loadDisplayHistories(chatHistoriesBasic)
                            val text = if (format == ExportFormat.HTML) {
                                HtmlExporter.exportMultiple(context, completeHistories)
                            } else {
                                TextExporter.exportMultiple(context, completeHistories)
                            }
                            writeChatExportFile(file) { output ->
                                output.writer(StandardCharsets.UTF_8).use { it.write(text) }
                            }
                        }
                    }
                }

                ChatExportResult(
                    filePath = exportFile.absolutePath,
                    chatCount = chatHistoriesBasic.size,
                )
            } catch (e: Exception) {
                if (e.suppressed.any { it is ChatExportCleanupException }) {
                    AppLogger.w(TAG, "无法确认聊天导出文件已清理，备份目录可能留有未完成的文件")
                }
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "导出聊天记录失败", e)
                null
            }
        }

    private suspend fun exportLongTextHistories(
        file: File,
        format: ExportFormat,
        chatHistories: List<ChatHistory>,
        totalMessageCount: Int,
        totalTextCharacters: Long,
        onProgress: ((ChatExportProgress) -> Unit)?,
    ): File {
        check(format == ExportFormat.HTML || format == ExportFormat.TXT)

        val progressReporter = ChatExportProgressReporter(totalTextCharacters, onProgress)
        progressReporter.report(force = true)

        val exportContext = currentCoroutineContext()
        return writeChatExportFile(file) { output ->
            OutputStreamWriter(output, StandardCharsets.UTF_8).use { streamWriter ->
                BufferedWriter(streamWriter, TEXT_EXPORT_WRITER_BUFFER_SIZE).use { writer ->
                    when (format) {
                        ExportFormat.HTML ->
                            HtmlExporter.writeMultipleHeader(
                                context = context,
                                chatHistories = chatHistories,
                                totalMessageCount = totalMessageCount,
                                writer = writer,
                            )

                        ExportFormat.TXT ->
                            TextExporter.writeMultipleHeader(
                                context = context,
                                chatHistories = chatHistories,
                                totalMessageCount = totalMessageCount,
                                writer = writer,
                            )

                        ExportFormat.JSON, ExportFormat.MARKDOWN, ExportFormat.CSV -> check(false)
                    }

                    chatHistories.forEachIndexed { index, chatHistoryBasic ->
                        currentCoroutineContext().ensureActive()
                        when (format) {
                            ExportFormat.HTML -> HtmlExporter.writeConversationSeparator(writer, index)
                            ExportFormat.TXT -> TextExporter.writeConversationSeparator(writer, index)
                            ExportFormat.JSON, ExportFormat.MARKDOWN, ExportFormat.CSV -> check(false)
                        }

                        val completeHistory = loadDisplayHistory(chatHistoryBasic)
                        val onContentCharactersWritten: (Long) -> Unit = { characterCount ->
                            exportContext.ensureActive()
                            progressReporter.recordCharacters(characterCount)
                        }
                        when (format) {
                            ExportFormat.HTML ->
                                HtmlExporter.writeConversationToWriter(
                                    context = context,
                                    writer = writer,
                                    chatHistory = completeHistory,
                                    onContentCharactersWritten = onContentCharactersWritten,
                                )

                            ExportFormat.TXT ->
                                TextExporter.writeSingleToWriter(
                                    context = context,
                                    chatHistory = completeHistory,
                                    writer = writer,
                                    onContentCharactersWritten = onContentCharactersWritten,
                                )

                            ExportFormat.JSON, ExportFormat.MARKDOWN, ExportFormat.CSV -> check(false)
                        }
                        writer.flush()
                        progressReporter.report(force = true)
                        yield()
                    }

                    when (format) {
                        ExportFormat.HTML -> HtmlExporter.writeMultipleFooter(context, writer)
                        ExportFormat.TXT -> TextExporter.writeMultipleFooter(context, writer)
                        ExportFormat.JSON, ExportFormat.MARKDOWN, ExportFormat.CSV -> check(false)
                    }
                }

                progressReporter.complete()
            }
        }
    }

    /**
     * 从指定URI导入聊天记录（指定格式）
     * @param uri 备份文件URI
     * @param format 指定的格式
     * @return 导入结果统计
     */
    suspend fun importChatHistoriesFromUri(uri: Uri, format: ChatFormat): ChatImportResult =
        withContext(Dispatchers.IO) {
            try {
                val chatHistories = mutableListOf<ChatHistory>()
                var isZipProcessed = false

                // 如果是 Markdown 格式，尝试作为 Zip 处理
                if (format == ChatFormat.MARKDOWN) {
                    try {
                        context.contentResolver.openInputStream(uri)?.use { fis ->
                            // 尝试作为 Zip 读取
                            // 注意：ZipInputStream 可能会消耗流，如果不是 Zip，后续重读需要重新 openInputStream
                            ZipInputStream(fis).use { zipStream ->
                                var entry = zipStream.nextEntry
                                if (entry != null) {
                                    // 确实是 Zip 文件
                                    do {
                                        if (!entry.isDirectory && entry.name.lowercase().endsWith(".md")) {
                                            val buffer = ByteArrayOutputStream()
                                            val data = ByteArray(4096)
                                            var count: Int
                                            while (zipStream.read(data).also { count = it } != -1) {
                                                currentCoroutineContext().ensureActive()
                                                buffer.write(data, 0, count)
                                            }
                                            val content = buffer.toString("UTF-8")
                                            if (content.isNotBlank()) {
                                                chatHistories.addAll(convertToOperitFormat(content, ChatFormat.MARKDOWN))
                                            }
                                        }
                                        zipStream.closeEntry()
                                        entry = zipStream.nextEntry
                                    } while (entry != null)
                                    isZipProcessed = true
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        AppLogger.w(TAG, "尝试解析 Zip 失败，将尝试作为普通文件读取: ${e.message}")
                    }
                }

                if (!isZipProcessed) {
                    AppLogger.d(TAG, "使用指定格式导入: $format")
                    if (format == ChatFormat.KIYORI_AUDIT) {
                        val existingIds = chatHistoriesFlow.first().map { it.id }.toMutableSet()
                        val inputStream =
                            context.contentResolver.openInputStream(uri)
                                ?: return@withContext ChatImportResult(0, 0, 0)
                        inputStream.use { stream ->
                            AppLogger.d(TAG, "开始导入 Kiyori 对话审计包: uri=$uri")
                            return@withContext importConversationAuditPackageStream(
                                stream,
                                existingIds,
                            )
                        }
                    } else if (format == ChatFormat.OPERIT) {
                        val existingIds = chatHistoriesFlow.first().map { it.id }.toMutableSet()
                        val inputStream =
                            context.contentResolver.openInputStream(uri)
                                ?: return@withContext ChatImportResult(0, 0, 0)
                        inputStream.use { stream ->
                            AppLogger.d(TAG, "开始流式导入 Operit JSON: uri=$uri")
                            return@withContext importOperitChatHistoriesStream(stream, existingIds)
                        }
                    } else {
                        val inputStream = context.contentResolver.openInputStream(uri)
                            ?: return@withContext ChatImportResult(0, 0, 0)
                        val content = inputStream.use { input -> input.bufferedReader().use { it.readText() } }

                        if (content.isBlank()) {
                            throw Exception(context.getString(R.string.chat_history_imported_file_empty))
                        }

                        // 转换为 ChatHistory 列表
                        chatHistories.addAll(convertToOperitFormat(content, format))
                    }
                }

                if (chatHistories.isEmpty()) {
                    return@withContext ChatImportResult(0, 0, 0)
                }

                // 保存导入的对话
                val existingIds = chatHistoriesFlow.first().map { it.id }.toMutableSet()

                var newCount = 0
                var updatedCount = 0
                var skippedCount = 0

                for (chatHistory in chatHistories) {
                    currentCoroutineContext().ensureActive()
                    if (chatHistory.messages.isEmpty()) {
                        skippedCount++
                        continue
                    }

                    if (existingIds.contains(chatHistory.id)) {
                        updatedCount++
                    } else {
                        newCount++
                        existingIds.add(chatHistory.id)
                    }

                    saveChatHistory(chatHistory)
                }

                AppLogger.d(TAG, "导入完成: 新增=$newCount, 更新=$updatedCount, 跳过=$skippedCount")
                ChatImportResult(newCount, updatedCount, skippedCount)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "导入聊天记录失败", e)
                throw e
            }
        }

    private fun parseLegacyOperitChatHistories(content: String): List<ChatHistory> {
        try {
            return operitArchiveJson.decodeFromString<List<ChatHistory>>(content)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val gson =
                GsonBuilder()
                    .setDateFormat("yyyy-MM-dd'T'HH:mm:ss")
                    .create()
            val type = object : TypeToken<List<ChatHistory>>() {}.type
            return gson.fromJson<List<ChatHistory>>(content, type)
        }
    }

    private fun convertToOperitFormat(content: String, format: ChatFormat): List<ChatHistory> {
        return try {
            when (format) {
                ChatFormat.KIYORI_AUDIT -> {
                    throw ConversionException("Kiyori 对话审计包必须通过 ZIP 导入器读取")
                }

                ChatFormat.OPERIT -> {
                    parseLegacyOperitChatHistories(content)
                }
                
                ChatFormat.CHATGPT -> {
                    AppLogger.d(TAG, "使用 ChatGPT 转换器")
                    ChatGPTConverter().convert(content)
                }
                
                ChatFormat.CHATBOX -> {
                    AppLogger.d(TAG, "使用 ChatBox 转换器")
                    ChatBoxConverter(context).convert(content)
                }
                
                ChatFormat.MARKDOWN -> {
                    AppLogger.d(TAG, "使用 Markdown 转换器")
                    MarkdownConverter(context).convert(content)
                }
                
                ChatFormat.GENERIC_JSON -> {
                    AppLogger.d(TAG, "使用通用 JSON 转换器")
                    GenericJsonConverter().convert(content)
                }
                
                ChatFormat.CLAUDE -> {
                    // Claude 格式暂不支持，回退到通用 JSON
                    AppLogger.d(TAG, "Claude 格式回退到通用 JSON 转换器")
                    GenericJsonConverter().convert(content)
                }
                
                else -> {
                    throw ConversionException(context.getString(R.string.chat_history_unsupported_format, format))
                }
            }
        } catch (e: ConversionException) {
            throw Exception(context.getString(R.string.chat_history_convert_format_failed, e.message ?: ""), e)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw Exception(context.getString(R.string.chat_history_parse_backup_failed, e.message ?: ""), e)
        }
    }

    /**
     * 清理绑定已删除角色卡的对话（将characterCardName设为null）
     * @param characterCardName 已删除的角色卡名称
     */
    suspend fun clearCharacterCardBinding(characterCardName: String) {
        try {
            withContext(Dispatchers.IO) {
                chatDao.clearCharacterCardBinding(characterCardName)
                AppLogger.d(TAG, "已清理绑定角色卡 '$characterCardName' 的对话")
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "清理角色卡绑定失败: $characterCardName", e)
        }
    }

    /**
     * 将指定角色卡或未绑定的对话转移到新的角色卡
     * @return 受影响的对话数量
     */
    suspend fun reassignChatsToCharacterCard(
            sourceCharacterCardName: String?,
            targetCharacterCardName: String
    ): Int {
        return withContext(Dispatchers.IO) {
            try {
                val updated = if (sourceCharacterCardName == null) {
                    chatDao.assignCharacterCardToUnbound(targetCharacterCardName)
                } else {
                    chatDao.renameCharacterCardBinding(sourceCharacterCardName, targetCharacterCardName)
                }
                AppLogger.d(
                        TAG,
                        "角色卡聊天重分配: ${sourceCharacterCardName ?: "未绑定"} -> $targetCharacterCardName, 更新 $updated 条记录"
                )
                updated
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(
                        TAG,
                        "重命名角色卡绑定失败: ${sourceCharacterCardName ?: "未绑定"} -> $targetCharacterCardName",
                        e
                )
                throw e
            }
        }
    }

    suspend fun hasUserMessage(chatId: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                messageDao.existsUserMessage(chatId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "检查聊天是否存在用户消息失败", e)
                false
            }
        }
    }

    suspend fun loadRuntimeChatMessages(chatId: String): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            try {
                val latestSummaryTimestamp = messageDao.getLatestSummaryTimestamp(chatId)
                val messageEntities =
                    if (latestSummaryTimestamp != null) {
                        chatContentDao.getMessagesForChatFromTimestampAsc(
                            chatId,
                            latestSummaryTimestamp,
                        )
                    } else {
                        chatContentDao.getMessagesForChat(chatId)
                    }
                hydrateMessages(chatId, messageEntities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "加载运行态聊天消息失败", e)
                emptyList()
            }
        }
    }

    suspend fun loadRuntimeChatMessagesForCompaction(chatId: String): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            val latestSummaryTimestamp = messageDao.getLatestSummaryTimestamp(chatId)
            val messageEntities =
                if (latestSummaryTimestamp != null) {
                    chatContentDao.getMessagesForChatFromTimestampAsc(
                        chatId,
                        latestSummaryTimestamp,
                    )
                } else {
                    chatContentDao.getMessagesForChat(chatId)
                }
            hydrateMessages(chatId, messageEntities)
        }
    }

    suspend fun loadMessagesForCompactionInsertion(
        chatId: String,
        beforeTimestampExclusive: Long? = null,
        upToTimestampInclusive: Long? = null,
    ): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            val latestSummaryTimestamp =
                when {
                    beforeTimestampExclusive != null ->
                        messageDao.getLatestSummaryTimestampBefore(
                            chatId,
                            beforeTimestampExclusive,
                        )
                    upToTimestampInclusive != null ->
                        messageDao.getLatestSummaryTimestampUpTo(
                            chatId,
                            upToTimestampInclusive,
                        )
                    else -> messageDao.getLatestSummaryTimestamp(chatId)
                }
            hydrateMessages(
                chatId,
                chatContentDao.getMessagesForChatInRangeAsc(
                    chatId = chatId,
                    afterTimestampExclusive = latestSummaryTimestamp,
                    beforeTimestampExclusive = beforeTimestampExclusive,
                    upToTimestampInclusive = upToTimestampInclusive,
                ),
            )
        }
    }

    suspend fun getMessagePredecessorTimestamp(chatId: String, targetTimestamp: Long): Long? =
        messageDao.getPredecessorTimestamp(chatId, targetTimestamp)

    suspend fun loadRuntimeChatMessagesUpTo(
        chatId: String,
        upToTimestampInclusive: Long
    ): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            val latestSummaryTimestamp =
                messageDao.getLatestSummaryTimestampUpTo(chatId, upToTimestampInclusive)
            val messageEntities =
                if (latestSummaryTimestamp != null) {
                    chatContentDao.getMessagesForChatWindowAsc(
                        chatId = chatId,
                        startTimestampInclusive = latestSummaryTimestamp,
                        endTimestampInclusive = upToTimestampInclusive
                    )
                } else {
                    chatContentDao.getMessagesForChatInRangeAsc(
                        chatId = chatId,
                        afterTimestampExclusive = null,
                        beforeTimestampExclusive = null,
                        upToTimestampInclusive = upToTimestampInclusive
                    )
                }
            hydrateMessages(chatId, messageEntities)
        }
    }

    // Navigation projects visible text only. Paged history and the HTTP protocol retain their own indexes.
    suspend fun loadVisibleLocatorPreviews(chatId: String, query: String): List<ChatMessageLocatorPreview> =
        withContext(Dispatchers.Default) {
            val previews = mutableListOf<ChatMessageLocatorPreview>()
            val chunk = 32768
            var afterTime: Long? = null
            var afterId = 0L
            var index = 0
            while (true) {
                val page = messageDao.locatorPage(chatId, afterTime, afterId, chunk)
                for (source in page) {
                    kotlinx.coroutines.yield()
                    val position = index++
                    afterTime = source.timestamp
                    afterId = source.messageId
                    val hidden = source.sender == "user" && source.displayMode == "HIDDEN_PLACEHOLDER"
                    if (hidden && query.isNotEmpty()) continue
                    // SUBSTR offsets count Unicode code points. Read a long message from one snapshot.
                    val body = if (source.size <= chunk) source.body else database.withTransaction {
                        buildString {
                            for (start in 1..source.size step chunk) {
                                append(checkNotNull(messageDao.locatorChunk(chatId, source.messageId, start, chunk)))
                            }
                        }
                    }
                    val text = if (hidden) "" else locatorText(source.sender, body, query) ?: continue
                    previews += ChatMessageLocatorPreview(
                        messageIndex = position, timestamp = source.timestamp, sender = source.sender,
                        previewContent = text, contentLength = text.length, displayMode = source.displayMode,
                        isFavorite = source.isFavorite,
                    )
                }
                if (page.size < 32) break
            }
            previews
        }

    suspend fun loadChatMessageLocatorPreviews(
        chatId: String,
        query: String = "",
    ): List<ChatMessageLocatorPreview> {
        return withContext(Dispatchers.IO) {
            try {
                val normalizedQuery = query.trim()
                if (normalizedQuery.isBlank()) {
                    messageDao.getLocatorPreviewsForChat(chatId, LOCATOR_PREVIEW_CHAR_COUNT)
                } else {
                    messageDao.searchLocatorPreviewsForChat(
                        chatId = chatId,
                        query = normalizedQuery,
                        previewCharCount = LOCATOR_PREVIEW_CHAR_COUNT,
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "加载聊天定位轻量预览失败", e)
                emptyList()
            }
        }
    }

    suspend fun loadChatMessagesFromTimestamp(
        chatId: String,
        startTimestampInclusive: Long,
    ): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            try {
                val messageEntities =
                    chatContentDao.getMessagesForChatFromTimestampAsc(
                        chatId,
                        startTimestampInclusive,
                    )
                hydrateMessages(chatId, messageEntities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "按起始时间加载聊天消息失败", e)
                emptyList()
            }
        }
    }

    suspend fun loadChatMessagesWindow(
        chatId: String,
        startTimestampInclusive: Long,
        endTimestampInclusive: Long,
    ): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            try {
                val messageEntities =
                    chatContentDao.getMessagesForChatWindowAsc(
                        chatId = chatId,
                        startTimestampInclusive = startTimestampInclusive,
                        endTimestampInclusive = endTimestampInclusive,
                    )
                hydrateMessages(chatId, messageEntities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "按时间窗口加载聊天消息失败", e)
                emptyList()
            }
        }
    }

    /** BRIDGE-10：严格分页读取，底层数据库异常直接抛出而不伪装成空页。 */
    suspend fun loadChatMessagesAscAfterStrict(
        chatId: String,
        afterTimestampExclusive: Long,
        limit: Int,
    ): List<ChatMessage> = withContext(Dispatchers.IO) {
        val messageEntities =
            chatContentDao.getMessagesForChatAfterTimestampExclusiveAsc(
                chatId,
                afterTimestampExclusive,
                limit,
            )
        hydrateMessages(chatId, messageEntities)
    }

    /** BRIDGE-10：严格向前分页读取，底层数据库异常直接抛出而不伪装成“没有更早消息”。 */
    suspend fun loadOlderChatMessagesStrict(
        chatId: String,
        beforeTimestampExclusive: Long,
        limit: Int,
    ): List<ChatMessage> = withContext(Dispatchers.IO) {
        val messageEntities =
            chatContentDao
                .getMessagesForChatBeforeTimestampExclusiveDesc(
                    chatId,
                    beforeTimestampExclusive,
                    limit,
                ).asReversed()
        hydrateMessages(chatId, messageEntities)
    }

    /** BRIDGE-10：严格倒序分页读取，底层数据库异常直接抛出。 */
    suspend fun loadChatMessagesDescStrict(
        chatId: String,
        limit: Int,
        beforeTimestampExclusive: Long? = null,
    ): List<ChatMessage> = withContext(Dispatchers.IO) {
        val messageEntities =
            if (beforeTimestampExclusive != null) {
                chatContentDao.getMessagesForChatBeforeTimestampExclusiveDesc(
                    chatId,
                    beforeTimestampExclusive,
                    limit,
                )
            } else {
                chatContentDao.getMessagesForChatDesc(chatId, limit)
            }
        hydrateMessages(chatId, messageEntities)
    }

    suspend fun loadChatMessagesAscAfter(
        chatId: String,
        afterTimestampExclusive: Long,
        limit: Int,
    ): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            try {
                val messageEntities =
                    chatContentDao.getMessagesForChatAfterTimestampExclusiveAsc(
                        chatId,
                        afterTimestampExclusive,
                        limit,
                    )
                hydrateMessages(chatId, messageEntities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "按起始时间后分页加载聊天消息失败", e)
                emptyList()
            }
        }
    }

    suspend fun loadOlderChatMessages(
        chatId: String,
        beforeTimestampExclusive: Long,
        limit: Int,
    ): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            try {
                val messageEntities =
                    chatContentDao
                        .getMessagesForChatBeforeTimestampExclusiveDesc(
                            chatId,
                            beforeTimestampExclusive,
                            limit,
                        ).asReversed()
                hydrateMessages(chatId, messageEntities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "加载更早聊天消息失败", e)
                emptyList()
            }
        }
    }

    suspend fun hasMessagesBefore(
        chatId: String,
        beforeTimestampExclusive: Long,
    ): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                messageDao.existsMessagesBeforeTimestamp(chatId, beforeTimestampExclusive)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "检查是否存在更早聊天消息失败", e)
                false
            }
        }
    }

    suspend fun hasMessagesAfter(
        chatId: String,
        afterTimestampExclusive: Long,
    ): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                messageDao.existsMessagesAfterTimestamp(chatId, afterTimestampExclusive)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "检查是否存在更新聊天消息失败", e)
                false
            }
        }
    }

    suspend fun loadChatMessagesDesc(
        chatId: String,
        limit: Int,
        beforeTimestampExclusive: Long? = null,
    ): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            try {
                val messageEntities =
                    if (beforeTimestampExclusive != null) {
                        chatContentDao.getMessagesForChatBeforeTimestampExclusiveDesc(
                            chatId,
                            beforeTimestampExclusive,
                            limit,
                        )
                    } else {
                        chatContentDao.getMessagesForChatDesc(chatId, limit)
                    }
                hydrateMessages(chatId, messageEntities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "按倒序分页加载聊天消息失败", e)
                emptyList()
            }
        }
    }

    suspend fun loadChatMessagesDescUpTo(
        chatId: String,
        maxTimestampInclusive: Long,
        limit: Int,
    ): List<ChatMessage> {
        return withContext(Dispatchers.IO) {
            try {
                val messageEntities =
                    chatContentDao.getMessagesForChatBeforeTimestampDesc(
                        chatId,
                        maxTimestampInclusive,
                        limit,
                    )
                hydrateMessages(chatId, messageEntities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "按截止时间倒序分页加载聊天消息失败", e)
                emptyList()
            }
        }
    }

    /**
     * 将指定角色群组下的对话转移到新的角色群组
     * @return 受影响的对话数量
     */
    suspend fun reassignChatsToCharacterGroup(
        sourceCharacterGroupId: String?,
        targetCharacterGroupId: String
    ): Int {
        return withContext(Dispatchers.IO) {
            try {
                val updated = if (sourceCharacterGroupId == null) {
                    chatDao.assignCharacterGroupToUnbound(targetCharacterGroupId)
                } else {
                    chatDao.renameCharacterGroupBinding(sourceCharacterGroupId, targetCharacterGroupId)
                }
                AppLogger.d(
                    TAG,
                    "角色群组聊天重分配: ${sourceCharacterGroupId ?: "未绑定"} -> $targetCharacterGroupId, 更新 $updated 条记录"
                )
                updated
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(
                    TAG,
                    "重命名角色群组绑定失败: ${sourceCharacterGroupId ?: "未绑定"} -> $targetCharacterGroupId",
                    e
                )
                throw e
            }
        }
    }

    // 更新聊天绑定的群组角色卡
    suspend fun updateChatCharacterGroupId(chatId: String, characterGroupId: String?) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatCharacterGroupId(chatId, characterGroupId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat character group for chat $chatId", e)
                throw e
            }
        }
    }

    // 同时更新聊天绑定的角色卡与群组
    suspend fun updateChatCharacterBinding(
        chatId: String,
        characterCardName: String?,
        characterGroupId: String?
    ) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatCharacterBinding(chatId, characterCardName, characterGroupId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to update chat character binding for chat $chatId", e)
                throw e
            }
        }
    }

    /**
     * 清理绑定已删除角色群组的对话（将characterGroupId设为null）
     * @return 受影响的对话数量
     */
    suspend fun clearCharacterGroupBinding(characterGroupId: String): Int {
        return withContext(Dispatchers.IO) {
            try {
                val updated = chatDao.clearCharacterGroupBinding(characterGroupId)
                AppLogger.d(TAG, "已清理绑定角色群组 '$characterGroupId' 的对话: $updated")
                updated
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "清理角色群组绑定失败: $characterGroupId", e)
                throw e
            }
        }
    }

    /**
     * 批量删除绑定到缺失角色卡（或未绑定）的未锁定对话
     * @return 实际删除的对话数量
     */
    suspend fun deleteChatsByCharacterCardBinding(sourceCharacterCardName: String?): Int {
        return withContext(Dispatchers.IO) {
            try {
                val currentChatId = currentChatIdFlow.first()
                val deletedIds = mutableSetOf<String>()
                com.kiyori.data.agent.subagentTreeMutationMutex.withLock {
                    val sessionDao = database.subagentSessionDao()
                    fun matches(chat: ChatEntity): Boolean {
                        if (chat.isSubagent || chat.locked) return false
                        return if (sourceCharacterCardName == null) {
                            chat.characterCardName == null && chat.characterGroupId == null
                        } else {
                            chat.characterCardName == sourceCharacterCardName
                        }
                    }
                    val candidates = chatDao.getAllChatsDirectly().filter(::matches)
                    for (chat in candidates) {
                        val rootId = sessionDao.getByChildChatId(chat.id)?.rootChatId ?: chat.id
                        val descendants = com.kiyori.data.agent.collectDescendantSubagentIds(
                            chat.id,
                            sessionDao.getByRootChatId(rootId),
                        )
                        if (descendants.isNotEmpty() && descendants.none { chatDao.getChatById(it)?.locked == true }) {
                            onBeforeCascadeDeleteSubagents?.invoke(chat.id, descendants)
                        }
                    }
                    val payloadHashes = mutableSetOf<String>()
                    database.withTransaction {
                        for (chat in chatDao.getAllChatsDirectly().filter(::matches)) {
                            val rootId = sessionDao.getByChildChatId(chat.id)?.rootChatId ?: chat.id
                            val descendants = com.kiyori.data.agent.collectDescendantSubagentIds(
                                chat.id,
                                sessionDao.getByRootChatId(rootId),
                            )
                            if (descendants.any { chatDao.getChatById(it)?.locked == true }) continue
                            for (descId in descendants.asReversed()) {
                                if (chatDao.getChatById(descId) == null) continue
                                payloadHashes += conversationAuditRepository.getPayloadHashesForChat(descId)
                                chatDao.deleteChat(descId)
                                deletedIds += descId
                            }
                            payloadHashes += conversationAuditRepository.getPayloadHashesForChat(chat.id)
                            chatDao.deleteChat(chat.id)
                            deletedIds += chat.id
                        }
                    }
                    if (deletedIds.isNotEmpty()) {
                        onAfterCascadeDeleteSubagents?.invoke(deletedIds)
                        conversationAuditRepository.cleanupUnreferencedPayloads(payloadHashes)
                    }
                }

                if (currentChatId != null && currentChatId in deletedIds) {
                    context.currentChatIdDataStore.edit { preferences ->
                        preferences.remove(PreferencesKeys.CURRENT_CHAT_ID)
                    }
                }

                AppLogger.d(
                    TAG,
                    "删除缺失角色卡残留对话: ${sourceCharacterCardName ?: "未绑定"}, 删除 ${deletedIds.size} 条"
                )
                deletedIds.size
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "删除缺失角色卡残留对话失败: ${sourceCharacterCardName ?: "未绑定"}", e)
                throw e
            }
        }
    }

    /**
     * 批量为特定聊天更新角色卡绑定
     * @return 受影响的对话数量
     */
    suspend fun assignCharacterCardToChats(
        chatIds: List<String>,
        targetCharacterCardName: String?
    ): Int {
        if (chatIds.isEmpty()) {
            return 0
        }
        return withContext(Dispatchers.IO) {
            try {
                chatDao.updateCharacterCardForChats(chatIds, targetCharacterCardName)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "批量更新聊天角色卡失败: $targetCharacterCardName, chatIds=$chatIds", e)
                throw e
            }
        }
    }

    /**
     * 批量为特定聊天更新角色群组绑定
     * @return 受影响的对话数量
     */
    suspend fun assignCharacterGroupToChats(
        chatIds: List<String>,
        targetCharacterGroupId: String?
    ): Int {
        if (chatIds.isEmpty()) {
            return 0
        }
        return withContext(Dispatchers.IO) {
            try {
                chatDao.updateCharacterGroupForChats(chatIds, targetCharacterGroupId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "批量更新聊天角色群组失败: $targetCharacterGroupId, chatIds=$chatIds", e)
                throw e
            }
        }
    }

    /**
     * 批量为特定聊天移除角色群组绑定
     * @return 受影响的对话数量
     */
    suspend fun clearCharacterGroupBindingForChats(
        chatIds: List<String>
    ): Int {
        if (chatIds.isEmpty()) {
            return 0
        }
        return withContext(Dispatchers.IO) {
            try {
                chatDao.clearCharacterGroupForChats(chatIds)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "批量清理聊天角色群组失败: chatIds=$chatIds", e)
                throw e
            }
        }
    }

    /**
     * 批量为特定聊天更新分组
     * @return 受影响的对话数量
     */
    suspend fun assignGroupToChats(
        chatIds: List<String>,
        groupName: String?
    ): Int {
        if (chatIds.isEmpty()) {
            return 0
        }
        return withContext(Dispatchers.IO) {
            try {
                chatDao.updateGroupForChats(chatIds, groupName)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "批量更新聊天分组失败: $groupName, chatIds=$chatIds", e)
                throw e
            }
        }
    }

    /**
     * 批量重命名对话中绑定的角色卡名称
     * @return 受影响的对话数量
     */
    suspend fun renameCharacterCardInChats(oldName: String, newName: String): Int {
        return withContext(Dispatchers.IO) {
            try {
                chatDao.renameCharacterCardBinding(oldName, newName)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "批量重命名对话绑定角色卡失败: $oldName -> $newName", e)
                throw e
            }
        }
    }

    /**
     * 批量重命名消息中的角色名称
     * @return 受影响的消息数量
     */
    suspend fun renameRoleNameInMessages(oldName: String, newName: String): Int {
        return withContext(Dispatchers.IO) {
            try {
                messageDao.renameRoleName(oldName, newName)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "批量重命名消息中的角色名失败: $oldName -> $newName", e)
                throw e
            }
        }
    }
}

data class ChatImportResult(
    val new: Int,
    val updated: Int,
    val skipped: Int
) {
    val total: Int
        get() = new + updated
}
