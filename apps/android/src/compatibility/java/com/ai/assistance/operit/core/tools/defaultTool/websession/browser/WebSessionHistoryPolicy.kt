package com.ai.assistance.operit.core.tools.defaultTool.websession.browser

import com.kiyori.runtime.browser.browser.BookmarkAddress
import com.kiyori.runtime.browser.browser.BrowserRecordOrder
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
internal enum class WebSessionHistoryCategory {
    WEB,
    VIDEO,
    MUSIC,
    NOVEL,
    OTHER,
}

@Serializable
internal enum class WebSessionHistoryMediaOrigin {
    ONLINE,
    LOCAL,
}

internal enum class WebSessionHistoryFilter(
    val category: WebSessionHistoryCategory?,
) {
    ALL(null),
    WEB(WebSessionHistoryCategory.WEB),
    VIDEO(WebSessionHistoryCategory.VIDEO),
    MUSIC(WebSessionHistoryCategory.MUSIC),
    NOVEL(WebSessionHistoryCategory.NOVEL),
    OTHER(WebSessionHistoryCategory.OTHER),
}

internal enum class WebSessionHistoryDeleteRange(
    private val durationMillis: Long?,
) {
    PAST_HOUR(60L * 60L * 1_000L),
    PAST_DAY(24L * 60L * 60L * 1_000L),
    PAST_WEEK(7L * 24L * 60L * 60L * 1_000L),
    ALL_TIME(null),
    ;

    fun cutoffTimeMillis(nowMillis: Long): Long? =
        durationMillis?.let { duration -> BrowserRecordOrder.cutoff(nowMillis, duration) }
}

internal enum class WebSessionHistoryActionKind {
    WEB_PAGE,
    VIDEO,
}

internal data class WebSessionHistoryEntryKey(
    val url: String,
    val category: WebSessionHistoryCategory,
    val visitedAt: Long,
)

internal fun WebSessionHistoryEntry.actionKind(): WebSessionHistoryActionKind? =
    when (category) {
        WebSessionHistoryCategory.WEB -> WebSessionHistoryActionKind.WEB_PAGE
        WebSessionHistoryCategory.VIDEO -> WebSessionHistoryActionKind.VIDEO
        WebSessionHistoryCategory.MUSIC,
        WebSessionHistoryCategory.NOVEL,
        WebSessionHistoryCategory.OTHER,
        -> null
    }

internal fun WebSessionHistoryEntry.entryKey(): WebSessionHistoryEntryKey =
    WebSessionHistoryEntryKey(
        url = url,
        category = category,
        visitedAt = visitedAt,
    )

internal fun WebSessionHistoryEntry.validSourcePageUrl(): String? =
    sourcePageUrl
        .takeIf { actionKind() == WebSessionHistoryActionKind.VIDEO }
        ?.let { BookmarkAddress.normalize(it.trim(), false) }

internal fun filterWebSessionHistoryEntries(
    entries: List<WebSessionHistoryEntry>,
    filter: WebSessionHistoryFilter,
    query: String,
    checkActive: () -> Unit = {},
): List<WebSessionHistoryEntry> {
    val normalizedQuery = query.trim()
    var inspected = 0
    return entries
        .asSequence()
        .onEach { if (++inspected % 256 == 0) checkActive() }
        .filter { entry -> filter.category == null || entry.category == filter.category }
        .filter { entry ->
            normalizedQuery.isBlank() ||
                entry.title.contains(normalizedQuery, ignoreCase = true) ||
                entry.url.contains(normalizedQuery, ignoreCase = true) ||
                entry.sourcePageUrl.contains(normalizedQuery, ignoreCase = true)
        }
        .sortedWith { left, right ->
            if (++inspected % 1024 == 0) checkActive()
            right.visitedAt.compareTo(left.visitedAt)
        }
        .toList()
}

internal fun shouldDeleteWebSessionHistoryEntry(
    entry: WebSessionHistoryEntry,
    category: WebSessionHistoryCategory?,
    cutoffTimeMillis: Long?,
): Boolean =
    (category == null || entry.category == category) &&
        (cutoffTimeMillis == null || entry.visitedAt >= cutoffTimeMillis)

/** 范围删除和单项删除共用稳定身份，筛选结果之外、确认期间新增或重访的记录不进入目标。 */
internal fun historyDeletionKeys(
    visible: List<WebSessionHistoryEntry>,
    category: WebSessionHistoryCategory?,
    range: WebSessionHistoryDeleteRange,
    now: Long,
): Set<WebSessionHistoryEntryKey> {
    val cutoff = range.cutoffTimeMillis(now)
    return visible.asSequence()
        .filter { shouldDeleteWebSessionHistoryEntry(it, category, cutoff) }
        .map { it.entryKey() }
        .toCollection(linkedSetOf())
}

internal fun updateWebSessionHistoryTitle(
    current: List<WebSessionHistoryEntry>,
    url: String,
    title: String,
): List<WebSessionHistoryEntry> {
    val trimmed = title.trim()
    if (trimmed.isBlank() || trimmed == url) return current
    val index = current.indexOfFirst { it.category == WebSessionHistoryCategory.WEB && it.url == url }
    if (index < 0 || current[index].title == trimmed) return current
    return current.toMutableList().apply { this[index] = current[index].copy(title = trimmed) }
}

internal fun removeWebSessionHistoryEntries(
    entries: List<WebSessionHistoryEntry>,
    entryKeys: Set<WebSessionHistoryEntryKey>,
): List<WebSessionHistoryEntry> {
    if (entryKeys.isEmpty()) return entries
    return entries.filterNot { entry -> entry.entryKey() in entryKeys }
}

internal fun resolveWebSessionHistoryMediaOrigin(uri: String): WebSessionHistoryMediaOrigin {
    val scheme = uri.trim().substringBefore(':').lowercase(Locale.ROOT)
    require(scheme.isNotBlank()) { "History media URI scheme is blank" }
    return when (scheme) {
        "content", "file" -> WebSessionHistoryMediaOrigin.LOCAL
        else -> WebSessionHistoryMediaOrigin.ONLINE
    }
}
