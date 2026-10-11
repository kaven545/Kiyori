package com.kiyori.runtime.player

import org.json.JSONObject

internal data class PlayerShieldEntry(val updated: Long,val deleted: Boolean) {
    init { require(updated >= 0) }
}
internal fun decodePlayerShieldEntries(raw: String): Map<String,PlayerShieldEntry> {
    val json = JSONObject(raw)
    require(json.length() <= 4000) { "弹幕屏蔽同步条目过多" }
    return json.keys().asSequence().associateWith { word ->
        require(word.isNotBlank() && word.length <= 4000 && !word.contains('\n'))
        val item = json.getJSONObject(word); PlayerShieldEntry(item.getLong("updated"),item.getBoolean("deleted"))
    }
}
internal fun encodePlayerShieldEntries(entries: Map<String,PlayerShieldEntry>): String = JSONObject(entries.mapValues { (_,entry) ->
    JSONObject().put("updated",entry.updated).put("deleted",entry.deleted)
}).toString()
internal fun mergePlayerShieldEntries(local: Map<String,PlayerShieldEntry>,remote: Map<String,PlayerShieldEntry>): Map<String,PlayerShieldEntry> =
    (local.keys + remote.keys).associateWith { word -> listOfNotNull(local[word],remote[word]).maxWith(compareBy({ it.updated },{ it.deleted })) }

internal fun projectPlayerShieldWords(entries: Map<String,PlayerShieldEntry>): String = entries.filterValues { !it.deleted }.keys.sorted().joinToString("\n")
    .also { require(it.length <= 4000) { "合并后的屏蔽词超过 4000 字符" } }
