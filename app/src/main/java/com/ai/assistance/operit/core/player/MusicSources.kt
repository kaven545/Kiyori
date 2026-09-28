package com.ai.assistance.operit.core.player

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** 持久化与状态发布是同一提交；页面退出不能停在磁盘与内存之间。 */
internal suspend fun commitMusicSourceChange(persist: suspend () -> Unit, publish: () -> Unit) = withContext(NonCancellable) {
    try { persist() }
    catch (_: Exception) { throw MusicSourceException(MusicSourceFailure.STORAGE) }
    publish()
}

/** 链接和脚本均可能包含凭据，只进入 MusicLibraryStore 的加密文档。 */
internal data class MusicSource(
    val id: String,
    val name: String,
    val script: String,
    val capabilities: String,
    val url: String = "",
    val version: String = "",
    val author: String = "",
    val description: String = "",
    val importedAt: Long = 0,
    val updatedAt: Long = 0,
) {
    fun json() = JSONObject().put("id", id).put("name", name).put("script", script)
        .put("capabilities", JSONObject(capabilities)).put("url", url).put("version", version)
        .put("author", author).put("description", description).put("importedAt", importedAt).put("updatedAt", updatedAt)
    val fingerprint: String get() = MessageDigest.getInstance("SHA-256").digest(script.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    companion object {
        fun create(script: String, capabilities: JSONObject, url: String = "", previous: MusicSource? = null): MusicSource {
            fun field(key: String, limit: Int = 120) = Regex("(?m)^\\s*\\*?\\s*@$key[ \\t]+([^\\r\\n]+)")
                .find(script)?.groupValues?.get(1)?.trim()?.take(limit).orEmpty()
            val now = System.currentTimeMillis()
            return MusicSource(previous?.id ?: UUID.randomUUID().toString(), field("name").ifBlank { "自定义 LX 音源" },
                script, capabilities.toString(), url, field("version"), field("author"), field("description", 1000),
                previous?.importedAt ?: now, now)
        }
        fun fromJson(j: JSONObject) = MusicSource(j.getString("id"), j.getString("name"), j.getString("script"),
            j.getJSONObject("capabilities").toString(), j.optString("url"), j.optString("version"), j.optString("author"),
            j.optString("description"), j.optLong("importedAt"), j.optLong("updatedAt"))
    }
}

internal data class MusicSourceLibrary(val items: List<MusicSource>, val activeId: String) {
    fun writeTo(document: JSONObject): JSONObject = document.put("sources", JSONArray(items.map { it.json() }))
        .put("activeSourceId", activeId).also {
            listOf("script", "sourceName", "sourceEnabled", "capabilities").forEach(it::remove)
        }
    companion object {
        fun read(document: JSONObject): MusicSourceLibrary {
            val array = document.optJSONArray("sources")
            if (array != null) {
                val items = List(array.length()) { MusicSource.fromJson(array.getJSONObject(it)) }
                require(items.size <= 20 && items.map { it.id }.distinct().size == items.size)
                val active = document.optString("activeSourceId")
                require(active.isEmpty() || items.any { it.id == active })
                return MusicSourceLibrary(items, active)
            }
            val script = document.optString("script")
            if (script.isBlank()) return MusicSourceLibrary(emptyList(), "")
            val item = MusicSource.create(script, document.optJSONObject("capabilities") ?: JSONObject())
                .copy(id = "legacy", name = document.optString("sourceName").ifBlank { "自定义 LX 音源" }, importedAt = 0, updatedAt = 0)
            return MusicSourceLibrary(listOf(item), if (document.optBoolean("sourceEnabled")) item.id else "")
        }
    }
}
