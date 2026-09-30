package com.ai.assistance.operit.core.player

import org.json.JSONArray
import org.json.JSONObject

internal const val MUSIC_SNAPSHOT_MAX_BYTES = 8 * 1024 * 1024

/** 写入前按 UTF-8 字节计量并预留 GCM IV/tag；超限不得替换仍可读取的旧快照。 */
internal fun encodeMusicSnapshot(state: MusicPlaybackState): ByteArray {
    require(state.queue.none { it.isVideoListening }) { "听视频现场不能写入音乐恢复记录" }
    val json = JSONObject().put("version", 1).put("index", state.index)
        .put("position", state.positionSeconds).put("volume", state.volume)
        .put("repeat", state.repeat.name).put("ended", state.ended).put("queue", JSONArray().apply {
            state.queue.forEach { item -> put(JSONObject().put("uri", item.uri)
                .put("title", item.title).put("artist", item.artist)
                .put("source", item.originalSource).put("type", item.originalSourceType)) }
        })
    return json.toString().toByteArray(Charsets.UTF_8).also {
        require(it.size <= MUSIC_SNAPSHOT_MAX_BYTES - 28) { "音乐恢复记录已达容量上限" }
    }
}
