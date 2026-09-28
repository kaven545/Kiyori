package com.ai.assistance.operit.core.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal enum class MusicSearchType(val label: String) {
    SONG("歌曲"), PLAYLIST("歌单"), ALBUM("专辑"), ARTIST("歌手");

    // LX 的专辑/歌手 SearchResultList 使用网易云接口，不伪装其他平台支持此能力。
    fun sources(): List<String> = if (this == ALBUM || this == ARTIST) listOf("wy") else MUSIC_SEARCH_SOURCES.keys.filter { it != "all" }
}

internal val MUSIC_SEARCH_SOURCES = linkedMapOf(
    "kw" to "酷我音乐", "kg" to "酷狗音乐", "tx" to "企鹅音乐",
    "wy" to "网易音乐", "mg" to "咪咕音乐", "all" to "聚合搜索",
)

internal data class MusicCatalogEntry(
    val id: String, val source: String, val type: MusicSearchType,
    val title: String, val subtitle: String = "", val cover: String = "",
) {
    val key get() = "$source:${type.name}:$id"
}

internal data class MusicCatalogPage(
    val tracks: List<MusicTrack> = emptyList(), val entries: List<MusicCatalogEntry> = emptyList(),
    val total: Int = 0, val hasMore: Boolean = false,
)

internal data class MusicSearchBatch(
    val tracks: List<MusicTrack>, val entries: List<MusicCatalogEntry>,
    val nextPages: Map<String, Int>, val exhausted: Set<String>, val failed: List<String>,
)

/** 每个平台独立推进页码。失败源保留原页，避免部分成功后重试跳过歌曲。 */
internal suspend fun searchMusicBatch(
    source: String, type: MusicSearchType, pages: Map<String, Int>, exhausted: Set<String>,
    fetch: suspend (String, Int) -> MusicCatalogPage,
): MusicSearchBatch = coroutineScope {
    val available = type.sources()
    require(source == "all" || source in available) { "当前平台不支持${type.label}搜索" }
    val targets = (if (source == "all") available else listOf(source)).filterNot { it in exhausted }
    val responses = targets.map { id -> async {
        id to try { Result.success(fetch(id, pages[id] ?: 1)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { Result.failure(failure) }
    } }.awaitAll()
    check(responses.isEmpty() || responses.any { it.second.isSuccess }) { "所选平台搜索失败，请检查网络或平台限制后重试" }
    val nextPages = pages.toMutableMap()
    val done = exhausted.toMutableSet()
    responses.forEach { (id, result) -> result.getOrNull()?.let { page ->
        val current = pages[id] ?: 1
        nextPages[id] = current + 1
        if (!page.hasMore || current >= 1000) done += id
    } }
    // 交错排列保持平台可见性，不按歌名去重误删不同版本。
    fun <T> interleave(lists: List<List<T>>): List<T> = buildList {
        repeat(lists.maxOfOrNull { it.size } ?: 0) { index -> lists.forEach { it.getOrNull(index)?.let(::add) } }
    }
    MusicSearchBatch(
        interleave(responses.mapNotNull { it.second.getOrNull()?.tracks }).distinctBy { it.key },
        interleave(responses.mapNotNull { it.second.getOrNull()?.entries }).distinctBy { it.key },
        nextPages, done, responses.filter { it.second.isFailure }.map { it.first },
    )
}
