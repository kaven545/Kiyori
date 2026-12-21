package com.kiyori.app.ai.shell

import android.content.ActivityNotFoundException
import android.content.Context
import android.widget.Toast
import com.ai.assistance.operit.R
import com.kiyori.integration.imagegeneration.NightmareLauncher
import com.kiyori.integration.reading.ReaderLauncher
import io.legado.app.ui.config.ConfigTag

/** External activities own their back stacks. Launch in place so a return never pushes Settings again. */
internal enum class ToolSettingsDestination(
    val id: String,
    val title: Int,
    val description: Int,
    val aliases: String,
    private val readerTag: String? = null,
) {
    ENGINE("anima.engine", R.string.ks_engine, R.string.ks_engine_ex,
        "Nightmare 采样 加速 生成偏好 图片生成设置 sampling acceleration generation cache"),
    READER("reading.settings", R.string.ks_reader, R.string.ks_reader_ex,
        "阅读设置与书源管理 Legado 小说 漫画 书架 听书 翻译 reader settings translation"),
    SOURCES("reading.sources", R.string.ks_sources, R.string.ks_sources_ex,
        "书源管理 校验 导入书源 规则 Legado book sources import check"),
    TEXT("reading.text", R.string.ks_text, R.string.ks_text_ex,
        "阅读排版 翻页 正文 字体 reader font page layout", ConfigTag.READ_CONFIG),
    DOWNLOAD("reading.download", R.string.ks_cache, R.string.ks_cache_ex,
        "离线阅读 下载 缓存 reader download cache", ConfigTag.DOWNLOAD_CACHE_CONFIG),
    BACKUP("reading.backup", R.string.ks_books_backup, R.string.ks_books_backup_ex,
        "阅读备份 书架 恢复 reader backup restore", ConfigTag.BACKUP_CONFIG),
    ADVANCED("reading.advanced", R.string.ks_advanced, R.string.ks_advanced_ex,
        "阅读日志 诊断 reader diagnostics log advanced", ConfigTag.OTHER_CONFIG);

    fun open(context: Context) {
        try {
            when (this) {
                ENGINE -> NightmareLauncher.openSettings(context)
                SOURCES -> ReaderLauncher.openBookSources(context)
                else -> ReaderLauncher.openSettings(context, readerTag)
            }
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.ks_unavailable, Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.ks_unavailable, Toast.LENGTH_LONG).show()
        }
    }
}
