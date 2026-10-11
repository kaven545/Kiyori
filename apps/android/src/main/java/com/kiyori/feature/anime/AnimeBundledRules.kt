package com.kiyori.feature.anime

import android.content.res.AssetManager
import org.json.JSONObject
import java.security.MessageDigest

internal const val ANIME_BUNDLED_RULE_PATH = "anime/kazumi-rules"

/** 固定完整快照；运行时无需连网导入，不以精选 index.json 代替仓库全部来源。 */
internal fun readBundledAnimeRules(assets: AssetManager): List<AnimeRule> {
    val snapshot = JSONObject(assets.open("$ANIME_BUNDLED_RULE_PATH/snapshot.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
    val rules = snapshot.getJSONArray("rules").animeObjects().map { entry ->
        val file = entry.getString("file")
        require(file.matches(Regex("[A-Za-z0-9_-]+\\.json"))) { "内置规则文件名无效" }
        val bytes = assets.open("$ANIME_BUNDLED_RULE_PATH/$file").use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(digest == entry.getString("sha256")) { "内置规则摘要不匹配：$file" }
        AnimeRule.parse(JSONObject(bytes.toString(Charsets.UTF_8))).also { require(it.name == entry.getString("name")) }
    }
    require(rules.map { it.key }.distinct().size == rules.size) { "内置规则名称重复" }
    return rules
}

/** 内置仅填补缺项；用户编辑、禁用、排序和明确删除事实优先。 */
internal fun withBundledAnimeRules(state: AnimeLibraryState,bundled: List<AnimeRule>): AnimeLibraryState {
    val keys = state.rules.map { it.key }.toSet()
    val additions = bundled.filter { it.key !in keys && it.key !in state.deletedRules }
    require(state.rules.size + additions.size <= 500) { "加入内置来源后规则数量超过 500 条限制" }
    return state.copy(rules = state.rules + additions)
}
