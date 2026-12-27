package com.kiyori.runtime.player

import org.json.JSONException
import org.json.JSONObject

private const val MAX_SHIELD_ENTRIES = 4000
private const val MAX_SHIELD_CHARS = 4000

internal data class PlayerShieldEntry(val updated: Long, val deleted: Boolean) {
    init { require(updated >= 0) { "弹幕屏蔽规则的更新时间无效" } }
}

private fun checkShieldCount(size: Int) {
    require(size <= MAX_SHIELD_ENTRIES) { "弹幕屏蔽同步记录超过 $MAX_SHIELD_ENTRIES 条（含删除记录）" }
}

// 删除记录占用同步键，但不占用有效词文本。按投影时的换行计数，超限前不拼接大字符串。
internal fun validatePlayerShieldEntries(entries: Map<String, PlayerShieldEntry>) {
    checkShieldCount(entries.size)
    var length = 0
    for ((word, entry) in entries) {
        // 设置按行拆分并移除首尾空白。不能让回读凭空增加键，也不能改名覆盖已有删除记录。
        require(word.length in 1..MAX_SHIELD_CHARS && word == word.trim() && '\n' !in word && '\r' !in word) {
            "弹幕屏蔽同步记录中的规则无效"
        }
        if (!entry.deleted) {
            if (length != 0) length++
            length += word.length
            require(length <= MAX_SHIELD_CHARS) { "合并后的屏蔽词超过 $MAX_SHIELD_CHARS 字符" }
        }
    }
}

internal fun decodePlayerShieldEntries(raw: String): Map<String, PlayerShieldEntry> = try {
    val json = JSONObject(raw)
    checkShieldCount(json.length())
    json.keys().asSequence().associateWith { word ->
        val item = json.getJSONObject(word)
        PlayerShieldEntry(item.getLong("updated"), item.getBoolean("deleted"))
    }.also(::validatePlayerShieldEntries)
} catch (_: JSONException) {
    throw IllegalArgumentException("弹幕屏蔽同步记录格式无效")
}

internal fun encodePlayerShieldEntries(entries: Map<String, PlayerShieldEntry>): String {
    validatePlayerShieldEntries(entries)
    return JSONObject(entries.mapValues { (_, entry) ->
        JSONObject().put("updated", entry.updated).put("deleted", entry.deleted)
    }).toString()
}

internal fun mergePlayerShieldEntries(
    local: Map<String, PlayerShieldEntry>,
    remote: Map<String, PlayerShieldEntry>,
): Map<String, PlayerShieldEntry> {
    validatePlayerShieldEntries(local)
    validatePlayerShieldEntries(remote)
    return (local.keys + remote.keys).associateWith { word ->
        listOfNotNull(local[word], remote[word]).maxWith(compareBy({ it.updated }, { it.deleted }))
    }.also(::validatePlayerShieldEntries)
}

internal fun projectPlayerShieldWords(entries: Map<String, PlayerShieldEntry>): String {
    validatePlayerShieldEntries(entries)
    return entries.filterValues { !it.deleted }.keys.sorted().joinToString("\n")
}
