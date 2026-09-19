package com.ai.assistance.operit.ui.main.shell

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.fileManagerShortcutRoots
import com.ai.assistance.operit.util.AppLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 系统只提供可见媒体的归属，并不公开每个应用的完整保存目录。结果必须交给用户确认。 */
internal suspend fun discoverFileApplicationDirectories(context: Context, root: String, packageName: String): List<String> =
    withContext(Dispatchers.IO) {
        require(packageName.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))) { "应用包名无效" }
        val candidates = linkedSetOf("$root/Android/media/$packageName", "$root/Android/data/$packageName/files")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                context.contentResolver.query(MediaStore.Files.getContentUri("external_primary"),
                    arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
                    arrayOf(packageName), null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        currentCoroutineContext().ensureActive()
                        val relative = cursor.getString(0)?.trim('/') ?: continue
                        // 公共根目录往往由许多应用共享，不能因为一项媒体就把整个 Download 归给该应用。
                        if ('/' in relative && relative.split('/').none { it == "." || it == ".." })
                            candidates.add("$root/$relative")
                    }
                }
            } catch (failure: SecurityException) {
                AppLogger.w("FileApplicationDirectories", "媒体归属读取权限不足，保留目录选择", failure)
            } catch (failure: IllegalArgumentException) {
                AppLogger.w("FileApplicationDirectories", "设备媒体提供器不支持应用归属查询", failure)
            }
        }
        val readable = candidates.filter { File(it).let { file -> file.isDirectory && file.canRead() } }
        fileManagerShortcutRoots(root, readable).map { if (it.isEmpty()) root else "$root/$it" }
    }

/** 解析别名后仍必须位于内部存储；拒绝链接逃逸，存储时统一回到索引使用的根路径。 */
internal fun validateFileShortcutDirectories(root: String, paths: List<String>): List<String> {
    require(paths.isNotEmpty()) { "请至少选择一个文件保存目录" }
    val canonicalRoot = File(root).canonicalPath
    val canonical = paths.map { path ->
        require(com.ai.assistance.operit.data.preferences.validFileManagerStartPath(path)) { "请输入绝对目录路径，不使用 . 或 .." }
        val directory = File(path)
        require(directory.isDirectory && directory.canRead()) { "目录不存在或无法读取：$path" }
        directory.canonicalPath
    }
    return fileManagerShortcutRoots(canonicalRoot, canonical).map { if (it.isEmpty()) root else "$root/$it" }
}
