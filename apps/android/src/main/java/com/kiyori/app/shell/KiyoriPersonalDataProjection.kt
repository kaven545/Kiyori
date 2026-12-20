package com.kiyori.app.shell

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntryKey
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.entryKey
import com.kiyori.feature.documents.RecentDocument
import com.kiyori.runtime.player.MusicTrack
import java.util.Base64

/** 只投影 owner 的记录；内部键用于 UI 身份，不作为可执行 URL，也不写回浏览器资料库。 */
internal data class KiyoriPersonalDataProjection(
    val entries: List<WebSessionHistoryEntry>,
    val documents: Map<String, RecentDocument>,
    val music: Map<String, MusicTrack>,
    val descriptions: Map<String, String>,
)

/** 文档和音乐没有访问时间。保留确认时的真实记录，在各自的 owner 操作前检查进度和元信息。 */
internal data class KiyoriPersonalRemoval(
    val browser: Set<WebSessionHistoryEntryKey>,
    val documents: List<RecentDocument>,
    val tracks: List<MusicTrack>,
) {
    fun matches(currentDocuments: List<RecentDocument>, currentTracks: List<MusicTrack>): Boolean =
        (documents.isEmpty() || currentDocuments.toHashSet().containsAll(documents)) &&
            (tracks.isEmpty() || currentTracks.toHashSet().containsAll(tracks))
}

internal fun KiyoriPersonalDataProjection.removal(keys: Set<WebSessionHistoryEntryKey>): KiyoriPersonalRemoval {
    val selected = entries.filter { it.entryKey() in keys }
    val browser = linkedSetOf<WebSessionHistoryEntryKey>()
    val docs = mutableListOf<RecentDocument>()
    val tracks = mutableListOf<MusicTrack>()
    for (entry in selected) {
        when (entry.category) {
            WebSessionHistoryCategory.WEB, WebSessionHistoryCategory.VIDEO -> browser.add(entry.entryKey())
            WebSessionHistoryCategory.NOVEL -> docs.add(documents.getValue(entry.url))
            WebSessionHistoryCategory.MUSIC -> tracks.add(music.getValue(entry.url))
            else -> error("不支持的历史记录类别")
        }
    }
    check(browser.size + docs.size + tracks.size == keys.size) { "所选记录已变化，请重新选择" }
    return KiyoriPersonalRemoval(browser, docs, tracks)
}

internal fun projectKiyoriPersonalData(
    web: List<WebSessionHistoryEntry>, documents: List<RecentDocument>, tracks: List<MusicTrack>,
    favoritesOnly: Boolean,
): KiyoriPersonalDataProjection {
    fun key(prefix: String, value: String) = "kiyori-data:$prefix:" +
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
    val docs = documents.filter { if (favoritesOnly) it.favorite else !it.historyRemoved }
        .associateBy { key("document", "${it.environment?.length ?: -1}:${it.environment.orEmpty()}${it.source}") }
    val music = tracks.associateBy { key("music", it.key) }
    val descriptions = docs.mapValues { (_, doc) -> doc.source } +
        music.mapValues { (_, track) -> listOf(track.artist, track.album, track.localUri.takeIf { it.isNotBlank() } ?: track.source)
            .filter(String::isNotBlank).joinToString(" · ") }
    val browser = if (favoritesOnly) emptyList() else web.filter { it.category == WebSessionHistoryCategory.WEB || it.category == WebSessionHistoryCategory.VIDEO }
    return KiyoriPersonalDataProjection(browser + docs.map { (id, doc) ->
        WebSessionHistoryEntry(id, doc.name, 0, WebSessionHistoryCategory.NOVEL)
    } + music.map { (id, track) -> WebSessionHistoryEntry(id, track.title, 0, WebSessionHistoryCategory.MUSIC) }, docs, music, descriptions)
}
