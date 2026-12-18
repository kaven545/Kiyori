package com.kiyori.platform.storage

import java.io.File

/**
 * 备份领域的稳定命名投影。
 *
 * 该对象不拥有目录常量或创建逻辑；全部计算继续由 [KiyoriPaths] 唯一完成。
 */
object KiyoriBackupPaths {

    fun kiyoriRootDir(): File = KiyoriPaths.kiyoriRootDir()

    fun kiyoriRootPath(): File = KiyoriPaths.kiyoriRootPath()

    fun backupRootDir(): File = KiyoriPaths.backupRootDir()

    fun backupRootPath(): File = KiyoriPaths.backupRootPath()

    fun rawSnapshotDir(): File = KiyoriPaths.rawSnapshotDir()

    fun rawSnapshotPath(): File = KiyoriPaths.rawSnapshotPath()

    fun roomDbDir(): File = KiyoriPaths.roomDbDir()

    fun roomDbPath(): File = KiyoriPaths.roomDbPath()

    fun chatDir(): File = KiyoriPaths.chatDir()

    fun chatPath(): File = KiyoriPaths.chatPath()

    fun memoryDir(): File = KiyoriPaths.memoryDir()

    fun memoryPath(): File = KiyoriPaths.memoryPath()

    fun modelConfigDir(): File = KiyoriPaths.modelConfigDir()

    fun modelConfigPath(): File = KiyoriPaths.modelConfigPath()

    fun characterCardsDir(): File = KiyoriPaths.characterCardsDir()

    fun characterCardsPath(): File = KiyoriPaths.characterCardsPath()
}
