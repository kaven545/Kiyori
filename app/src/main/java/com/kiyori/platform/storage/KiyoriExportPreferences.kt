package com.kiyori.platform.storage

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import java.io.File
import java.io.IOException

/** 用户主动导出的位置；下载和 AI 产物仍由各自所有者管理，不移动旧文件。 */
object KiyoriExportPreferences {
    private fun preferences(context: Context) = context.getSharedPreferences("kiyori_export_storage", Context.MODE_PRIVATE)
    fun defaultRoot(): String = File(KiyoriPaths.downloadsDir(), "${KiyoriPaths.KIYORI_DIR_NAME}/exports").absolutePath
    fun root(context: Context): String = normalize(preferences(context).getString("root", null).orEmpty())
    fun savedInput(context: Context): String = preferences(context).getString("root", null) ?: defaultRoot()

    internal fun normalize(input: String, downloads: String = KiyoriPaths.downloadsDir().absolutePath): String {
        val candidate = input.ifBlank { "$downloads/${KiyoriPaths.KIYORI_DIR_NAME}/exports" }.trim().trimEnd('/')
        require(candidate.startsWith("$downloads/") && candidate.split('/').none { it == "." || it == ".." } &&
            candidate.none { it.isISOControl() || it in "\\:*?\"<>|" }) {
            "导出目录必须是 $downloads 下的专用绝对目录，不含上级跳转或保留字符"
        }
        return candidate
    }

    @Synchronized fun save(context: Context, input: String) {
        val normalized = normalize(input)
        val prefs = preferences(context)
        persistRoot(prefs, normalized)
    }

    internal fun persistRoot(prefs: SharedPreferences, normalized: String) {
        val previous = prefs.getString("root", null)
        if (!prefs.edit().putString("root", normalized).commit()) {
            // commit 失败仍可能更新内存值；恢复结果必须单独确认，不能把第二次写失败报成已恢复。
            val restored = prefs.edit().putString("root", previous).commit()
            throw IOException(if (restored) "导出路径保存失败，已恢复原配置"
                else "导出路径保存和原配置恢复均失败，磁盘状态未确认，请重新检查导出设置")
        }
    }

    fun directory(context: Context, category: String? = null): File {
        require(category == null || category.matches(Regex("[a-z0-9-]+")))
        val root = File(root(context))
        val directory = if (category == null) root else File(root, category)
        check(directory.isDirectory || directory.mkdirs()) { "无法创建导出目录：$directory" }
        return directory
    }

    fun projection(context: Context, location: KiyoriPublicLocation): KiyoriPublicPathProjection {
        val original = KiyoriPaths.publicProjection(location)
        if (!location.name.startsWith("EXPORT_")) return original
        val relative = File(root(context)).relativeTo(Environment.getExternalStorageDirectory()).invariantSeparatorsPath
        return original.copy(relativePath = "$relative/${original.relativePath.substringAfterLast('/')}")
    }
}
