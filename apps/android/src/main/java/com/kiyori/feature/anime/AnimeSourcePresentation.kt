package com.kiyori.feature.anime

/** 首次有效结果的到达次序在请求owner中记录；重试与折叠不改变已经到达的顺序。 */
internal fun orderAnimeSourceRules(rules: List<AnimeRule>,arrival: List<String>): List<AnimeRule> =
    rules.sortedWith(compareBy<AnimeRule> { arrival.indexOf(it.key).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }
        .thenBy { rules.indexOf(it) })

internal fun animeSourceStatusLabel(status: String): String = when {
    status.startsWith("检索失败") -> "检索失败"
    else -> status
}
