package com.ai.assistance.operit.core.player

import java.text.Collator
import java.util.Locale

internal enum class MusicListOrder(val label: String) {
    ORIGINAL("原顺序"), TITLE("歌曲名称"), ARTIST("歌手名称"), ALBUM("专辑名称"), DURATION("歌曲时长"),
}

/** 搜索/排序仅投影；不得因浏览改变收藏、历史或当前播放队列。 */
internal fun projectMusicTracks(tracks: List<MusicTrack>, query: String, order: MusicListOrder): List<MusicTrack> {
    val term = query.trim()
    val filtered = if (term.isEmpty()) tracks else tracks.filter { track ->
        listOf(track.title, track.artist, track.album).any { it.contains(term, ignoreCase = true) }
    }
    if (order == MusicListOrder.ORIGINAL) return filtered
    if (order == MusicListOrder.DURATION) return filtered.sortedBy { it.duration.takeIf { seconds -> seconds > 0 } ?: Double.MAX_VALUE }
    val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)
    return filtered.sortedWith { left, right ->
        fun value(track: MusicTrack) = when (order) {
            MusicListOrder.ARTIST -> track.artist
            MusicListOrder.ALBUM -> track.album
            else -> track.title
        }
        collator.compare(value(left), value(right))
    }
}

/** 批量添加在发布新列表前完整检查，满额时保留原顺序与所有旧记录。 */
internal fun mergeMusicTracks(existing: List<MusicTrack>, incoming: List<MusicTrack>, limit: Int = 2000): List<MusicTrack> {
    val merged = (incoming + existing).distinctBy { it.key }
    require(merged.size <= limit) { "列表最多容纳 $limit 首歌曲，请减少选择或先移除部分歌曲" }
    return merged
}

internal fun positionMusicTracks(tracks: List<MusicTrack>, keys: Set<String>, atEnd: Boolean): List<MusicTrack> {
    val (selected, remaining) = tracks.partition { it.key in keys }
    return if (atEnd) remaining + selected else selected + remaining
}

/** 以位置计算新索引，不能按 URL 查找：同一曲目可在队列中出现多次。 */
internal fun moveMusicQueueItem(state: MusicPlaybackState, from: Int, to: Int): MusicPlaybackState {
    require(from in state.queue.indices && to in state.queue.indices)
    if (from == to) return state
    val moved = state.queue.toMutableList().apply { add(to, removeAt(from)) }
    val current = when {
        state.index == from -> to
        from < state.index && to >= state.index -> state.index - 1
        from > state.index && to <= state.index -> state.index + 1
        else -> state.index
    }
    return state.copy(queue = moved, index = current)
}
