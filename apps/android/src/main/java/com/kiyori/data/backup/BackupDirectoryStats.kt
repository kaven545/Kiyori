package com.kiyori.data.backup

import android.content.Context
import com.kiyori.platform.storage.KiyoriBackupPaths
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class BackupDirectoryStats(
    val chatBackupFileCount: Int = 0,
    val characterCardBackupFileCount: Int = 0,
    val memoryBackupFileCount: Int = 0,
    val modelConfigBackupFileCount: Int = 0,
    val roomDbBackupFileCount: Int = 0,
    val recentRoomDbBackups: List<File> = emptyList(),
    val latestRoomBackupTimeMillis: Long? = null,
) {
    val totalFileCount: Int
        get() = chatBackupFileCount + characterCardBackupFileCount + memoryBackupFileCount +
            modelConfigBackupFileCount + roomDbBackupFileCount
}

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
        // 恢复管理器统一处理新旧目录同名去重和时间倒序。先统计完整集合，再截取展示项。
        val roomDbFiles = RoomDatabaseRestoreManager.listRecentBackups(context, limit = Int.MAX_VALUE)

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
            roomDbBackupFileCount = roomDbFiles.size,
            recentRoomDbBackups = roomDbFiles.take(5),
            latestRoomBackupTimeMillis = roomDbFiles.firstOrNull()?.lastModified()?.takeIf { it > 0L },
        )
    }
