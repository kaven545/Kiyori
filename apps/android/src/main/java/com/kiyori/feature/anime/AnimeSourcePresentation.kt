package com.kiyori.feature.anime

/** 首次有效结果的到达次序在请求owner中记录；重试与折叠不改变已经到达的顺序。 */
internal fun orderAnimeSourceRules(rules: List<AnimeRule>,arrival: List<String>): List<AnimeRule> {
    val priorities = arrival.withIndex().associate { it.value to it.index }
    return rules.withIndex().sortedWith(compareBy<IndexedValue<AnimeRule>> { priorities[it.value.key] ?: Int.MAX_VALUE }
        .thenBy { it.index }).map { it.value }
}

internal fun animeSourceStatusLabel(status: String): String = when {
    status.startsWith("检索失败") -> "检索失败"
    else -> status
}
