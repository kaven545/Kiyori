package io.legado.app.embedded

import android.content.Context
import android.content.Intent

/**
 * 宿主平台能力入口；阅读库不反向依赖宿主模块，也不复制 Kiyori 的权限、文件、AI 对话或 TTS 所有者。
 */
internal object ReaderHost {
    fun filesIntent(context: Context): Intent = Intent().setClassName(
        context.packageName,
        "com.kiyori.feature.reading.ReaderHostFilesActivity",
    )

    fun permissionsIntent(context: Context): Intent = Intent().setClassName(
        context.packageName,
        "com.kiyori.feature.reading.ReaderHostSettingsActivity",
    )

    fun aiChatIntent(
        context: Context,
        bookName: String? = null,
        bookAuthor: String? = null,
        chapterTitle: String? = null,
        chapterIndex: Int? = null,
        selectedText: String? = null,
        openModelConfig: Boolean = false,
    ): Intent = Intent().setClassName(
        context.packageName,
        "com.kiyori.feature.reading.ReaderHostAiChatActivity",
    ).apply {
        bookName?.takeIf { it.isNotBlank() }?.let { putExtra("book_name", it) }
        bookAuthor?.takeIf { it.isNotBlank() }?.let { putExtra("book_author", it) }
        chapterTitle?.takeIf { it.isNotBlank() }?.let { putExtra("chapter_title", it) }
        chapterIndex?.let { putExtra("chapter_index", it) }
        selectedText?.takeIf { it.isNotBlank() }?.let { putExtra("selected_text", it) }
        if (openModelConfig) putExtra("open_model_config", true)
    }

    fun ttsSettingsIntent(
        context: Context,
        openRelayWorkbench: Boolean = false,
    ): Intent = Intent().setClassName(
        context.packageName,
        "com.kiyori.feature.reading.ReaderHostTtsSettingsActivity",
    ).apply {
        putExtra("initial_mode", if (openRelayWorkbench) "relay" else "settings")
    }

    const val LOG_SOURCE_READER = "reader"
    const val LOG_SOURCE_READER_CRASH = "reader_crash"

    /**
     * 指向宿主统一日志中心的可选直达 Intent；调用方应先经 [resolveLogCenterIntent] 确认宿主已注册，
     * 未注册时留在阅读本地日志面板，避免崩溃或形成主设置与阅读设置的循环跳转。
     */
    fun logCenterIntent(
        context: Context,
        source: String = LOG_SOURCE_READER,
    ): Intent = Intent().setClassName(
        context.packageName,
        "com.kiyori.feature.reading.ReaderHostLogCenterActivity",
    ).apply {
        putExtra("log_source", source)
    }

    fun resolveLogCenterIntent(
        context: Context,
        source: String = LOG_SOURCE_READER,
    ): Intent? {
        val intent = logCenterIntent(context, source)
        return intent.takeIf { it.resolveActivity(context.packageManager) != null }
    }
}
