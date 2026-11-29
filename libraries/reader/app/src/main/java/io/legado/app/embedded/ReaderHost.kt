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
}
