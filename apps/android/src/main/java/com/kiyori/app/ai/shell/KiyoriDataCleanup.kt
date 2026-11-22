package com.kiyori.app.ai.shell

import java.io.File

/** 负一屏“清理”页可清除的数据类别；顺序即页面展示顺序。 */
internal enum class KiyoriCleanupCategory(
    val title: String,
    /** 默认勾选只包含可再生成或低风险的痕迹；登录状态与密码需要用户主动勾选。 */
    val selectedByDefault: Boolean,
    /** 清除后无法从应用内恢复、且会影响账号使用的类别，确认弹窗需要额外警示。 */
    val sensitive: Boolean,
) {
    CACHE("缓存", selectedByDefault = true, sensitive = false),
    WEB_HISTORY("网页浏览历史", selectedByDefault = true, sensitive = false),
    MINI_APP_HISTORY("小程序历史记录", selectedByDefault = true, sensitive = false),
    SEARCH_HISTORY("搜索记录", selectedByDefault = true, sensitive = false),
    COOKIES("Cookie 与登录状态", selectedByDefault = false, sensitive = true),
    PASSWORDS("网页账号密码", selectedByDefault = false, sensitive = true),
}

internal val kiyoriDefaultCleanupSelection: Set<KiyoriCleanupCategory> =
    KiyoriCleanupCategory.entries.filterTo(linkedSetOf()) { it.selectedByDefault }

/** 单个类别的清理结果；失败只记录可展示的原因，不携带异常详情。 */
internal data class KiyoriCleanupOutcome(
    val category: KiyoriCleanupCategory,
    val succeeded: Boolean,
    val detail: String? = null,
)

internal fun summarizeKiyoriCleanup(outcomes: List<KiyoriCleanupOutcome>): String {
    val done = outcomes.filter { it.succeeded }
    val failed = outcomes.filterNot { it.succeeded }
    return buildString {
        if (done.isNotEmpty()) {
            append("已清理：")
            append(done.joinToString("、") { outcome -> outcome.detail?.let { "${outcome.category.title}（$it）" } ?: outcome.category.title })
        }
        if (failed.isNotEmpty()) {
            if (isNotEmpty()) append("；")
            append("未完成：")
            append(failed.joinToString("、") { outcome -> outcome.detail?.let { "${outcome.category.title}（$it）" } ?: outcome.category.title })
        }
    }.ifEmpty { "没有需要清理的内容" }
}

/**
 * 应用缓存的扫描与删除规则。
 *
 * - [protectedNames] 是缓存根下由模块自行管理的目录（ToolPkg 构建/缓存事务、WebView 运行目录），
 *   在这里删除会破坏正在进行的事务或 Chromium 的磁盘缓存索引；WebView 缓存改由 `WebView.clearCache` 清除。
 * - [recentWindowMillis] 内修改过的条目视为正在使用（拍照、分享、上传、预览等临时文件），
 *   不删除；否则正在进行的操作会读到半途消失的文件。
 */
internal class KiyoriCacheSweeper(
    private val protectedNames: Set<String> = setOf(KIYORI_MODULE_CACHE_DIR_NAME, WEBVIEW_CACHE_DIR_NAME),
    private val recentWindowMillis: Long = KIYORI_CACHE_RECENT_WINDOW_MILLIS,
) {
    /** WebView 缓存虽不由文件删除，但会经 `clearCache` 释放，所以计入；模块目录不会被清理，不计入。 */
    fun measure(roots: List<File>): Long =
        roots.sumOf { root ->
            root.listFiles()?.filterNot { it.name == KIYORI_MODULE_CACHE_DIR_NAME }?.sumOf(::sizeOf) ?: 0L
        }

    /** 返回释放的字节数。根目录本身保留，只清除其中的条目。 */
    fun sweep(roots: List<File>, nowMillis: Long): Long {
        var freed = 0L
        roots.forEach { root ->
            root.listFiles()?.forEach { child ->
                if (child.name !in protectedNames) freed += sweepEntry(child, nowMillis)
            }
        }
        return freed
    }

    private fun sweepEntry(entry: File, nowMillis: Long): Long {
        // 不跟随符号链接，避免清理到缓存目录之外的目标。
        if (java.nio.file.Files.isSymbolicLink(entry.toPath())) {
            entry.delete()
            return 0L
        }
        if (entry.isDirectory) {
            // 先记录目录自身是否新近使用：删除子项会把目录修改时间刷新为当前时刻。
            val recentDirectory = isRecent(entry, nowMillis)
            var freed = 0L
            entry.listFiles()?.forEach { freed += sweepEntry(it, nowMillis) }
            // 只有清空的目录才删除；仍含使用中文件或刚创建的目录保留。
            if (!recentDirectory && entry.listFiles()?.isEmpty() == true) entry.delete()
            return freed
        }
        if (isRecent(entry, nowMillis)) return 0L
        val length = entry.length()
        return if (entry.delete()) length else 0L
    }

    private fun isRecent(entry: File, nowMillis: Long): Boolean =
        nowMillis - entry.lastModified() in 0 until recentWindowMillis

    private fun sizeOf(file: File): Long {
        if (!file.exists() || java.nio.file.Files.isSymbolicLink(file.toPath())) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf(::sizeOf) ?: 0L
    }
}

/** 与 `KiyoriPaths` 的私有目录名一致：ToolPkg 缓存、构建事务与 cleanOnExit 均由各自 owner 回收。 */
internal const val KIYORI_MODULE_CACHE_DIR_NAME = "Kiyori"
internal const val WEBVIEW_CACHE_DIR_NAME = "WebView"
internal const val KIYORI_CACHE_RECENT_WINDOW_MILLIS = 5 * 60 * 1000L
