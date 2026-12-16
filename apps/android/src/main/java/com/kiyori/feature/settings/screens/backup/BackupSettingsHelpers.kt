package com.kiyori.feature.settings.screens.backup

import android.content.Context
import android.net.Uri
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ImportStrategy
import com.ai.assistance.operit.data.model.MemoryImportResult
import com.kiyori.data.backup.RoomDatabaseRestoreManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.platform.storage.KiyoriBackupPaths
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal data class BackupDirectoryStats(
    val chatBackupFileCount: Int = 0,
    val characterCardBackupFileCount: Int = 0,
    val memoryBackupFileCount: Int = 0,
    val modelConfigBackupFileCount: Int = 0,
    val roomDbBackupFileCount: Int = 0,
    val recentRoomDbBackups: List<File> = emptyList(),
)

internal data class DeleteAllChatsResult(
    val deletedCount: Int,
    val skippedLockedCount: Int,
)

/**
 * 统一在 IO 线程扫描本地备份目录与近期 Room 数据库备份，避免阻塞主线程。
 */
internal suspend fun scanBackupDirectoryStats(context: Context): BackupDirectoryStats =
    withContext(Dispatchers.IO) {
        val legacyFiles = KiyoriBackupPaths.kiyoriRootDir().listFiles()?.toList() ?: emptyList()

        fun mergedFiles(newDir: File): List<File> {
            val newFiles = newDir.listFiles()?.toList() ?: emptyList()
            return (newFiles + legacyFiles)
                .filter { it.isFile }
                .distinctBy { it.name }
        }

        val chatFiles = mergedFiles(KiyoriBackupPaths.chatDir())
        val characterCardFiles = mergedFiles(KiyoriBackupPaths.characterCardsDir())
        val memoryFiles = mergedFiles(KiyoriBackupPaths.memoryDir())
        val modelConfigFiles = mergedFiles(KiyoriBackupPaths.modelConfigDir())
        val roomDbFiles = mergedFiles(KiyoriBackupPaths.roomDbPath())

        BackupDirectoryStats(
            chatBackupFileCount =
                chatFiles.count { file ->
                    (file.name.startsWith("chat_backup_") && file.extension == "json") ||
                        (file.name.startsWith("chat_export_") && file.extension in listOf("json", "md", "html", "txt"))
                },
            characterCardBackupFileCount =
                characterCardFiles.count { file ->
                    file.name.startsWith("character_cards_backup_") && file.extension == "json"
                },
            memoryBackupFileCount =
                memoryFiles.count { file ->
                    file.name.startsWith("memory_backup_") && file.extension == "json"
                },
            modelConfigBackupFileCount =
                modelConfigFiles.count { file ->
                    file.name.startsWith("model_config_backup_") && file.extension == "json"
                },
            roomDbBackupFileCount =
                roomDbFiles.count { file ->
                    RoomDatabaseRestoreManager.isRoomDatabaseBackupFile(file.name)
                },
            recentRoomDbBackups = RoomDatabaseRestoreManager.listRecentBackups(context, limit = 5),
        )
    }

internal suspend fun loadMemoryStats(repo: MemoryRepository): Pair<Int, Int> =
    withContext(Dispatchers.IO) {
        val memories = repo.searchMemories("")
        val memoryCount = memories.count { !it.isDocumentNode }
        val linkCount = repo.getMemoryGraph().edges.size
        memoryCount to linkCount
    }

internal suspend fun readTextFromUri(context: Context, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    }

internal suspend fun exportModelConfigsToBackupFile(modelConfigManager: ModelConfigManager): File =
    withContext(Dispatchers.IO) {
        val jsonContent = modelConfigManager.exportAllConfigs()
        val exportDir = KiyoriBackupPaths.modelConfigDir().apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date())
        val exportFile = File(exportDir, "model_config_backup_$timestamp.json")
        exportFile.writeText(jsonContent, Charsets.UTF_8)
        exportFile
    }

internal suspend fun deleteAllChatHistories(context: Context): DeleteAllChatsResult =
    withContext(Dispatchers.IO) {
        val chatHistoryManager = ChatHistoryManager.getInstance(context)
        val chatHistories = chatHistoryManager.chatHistoriesFlow.first().filterNot { it.isSubagent }
        var deletedCount = 0
        var skippedLockedCount = 0

        for (chatHistory in chatHistories) {
            if (chatHistoryManager.deleteChatHistory(chatHistory.id)) {
                deletedCount++
            } else {
                skippedLockedCount++
            }
        }

        DeleteAllChatsResult(
            deletedCount = deletedCount,
            skippedLockedCount = skippedLockedCount,
        )
    }

internal suspend fun exportMemoriesToBackupFile(memoryRepository: MemoryRepository): File =
    withContext(Dispatchers.IO) {
        val jsonString = memoryRepository.exportMemoriesToJson()
        val exportDir = KiyoriBackupPaths.memoryDir().apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date())
        val exportFile = File(exportDir, "memory_backup_$timestamp.json")
        exportFile.writeText(jsonString, Charsets.UTF_8)
        exportFile
    }

internal suspend fun importMemoriesFromUri(
    context: Context,
    memoryRepository: MemoryRepository,
    uri: Uri,
    strategy: ImportStrategy,
): MemoryImportResult =
    withContext(Dispatchers.IO) {
        val jsonString =
            context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } ?: throw IllegalStateException(context.getString(R.string.backup_open_file_failed))

        if (jsonString.isBlank()) {
            throw IllegalStateException(context.getString(R.string.backup_import_file_empty))
        }

        memoryRepository.importMemoriesFromJson(jsonString, strategy)
    }
