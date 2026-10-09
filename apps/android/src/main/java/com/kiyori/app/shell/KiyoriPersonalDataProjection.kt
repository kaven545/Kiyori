package com.kiyori.app.shell

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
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
