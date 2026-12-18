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
    val unreadableDirCount: Int = 0,
) {
    val totalFileCount: Int
        get() = chatBackupFileCount + characterCardBackupFileCount + memoryBackupFileCount +
            modelConfigBackupFileCount + roomDbBackupFileCount
}

/**
 * 统一在 IO 线程只读扫描本地备份目录与近期 Room 数据库备份，不触发公开目录创建，避免阻塞主线程。
 */
internal suspend fun scanBackupDirectoryStats(context: Context): BackupDirectoryStats =
    withContext(Dispatchers.IO) {
        var unreadableCount = 0

        fun readDirFiles(dir: File): List<File> {
            if (!dir.exists() || !dir.isDirectory) return emptyList()
            val listed = dir.listFiles()
            if (listed == null) {
                unreadableCount++
                return emptyList()
            }
            return listed.toList()
        }

        val legacyFiles = readDirFiles(KiyoriBackupPaths.kiyoriRootPath())

        fun mergedFiles(newDir: File): List<File> {
            val newFiles = readDirFiles(newDir)
            return (newFiles + legacyFiles)
                .filter { it.isFile }
                .distinctBy { file -> runCatching { file.canonicalPath }.getOrElse { file.absolutePath } }
        }

        val chatFiles = mergedFiles(KiyoriBackupPaths.chatPath())
        val characterCardFiles = mergedFiles(KiyoriBackupPaths.characterCardsPath())
        val memoryFiles = mergedFiles(KiyoriBackupPaths.memoryPath())
        val modelConfigFiles = mergedFiles(KiyoriBackupPaths.modelConfigPath())
        val roomDir = KiyoriBackupPaths.roomDbPath()
        if (roomDir.exists() && roomDir.isDirectory && roomDir.listFiles() == null) {
            unreadableCount++
        }
        // 恢复管理器统一处理新旧目录去重和时间倒序。先统计完整集合，再截取展示项。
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
            unreadableDirCount = unreadableCount,
        )
    }
