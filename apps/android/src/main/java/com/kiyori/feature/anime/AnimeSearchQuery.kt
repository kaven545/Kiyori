package com.kiyori.feature.anime

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/** Kazumi 的高级检索 token 投影为 API 条件；无效范围明确报错，不发送失效筛选。 */
internal data class AnimeSearchQuery(val keyword: String,val id: Long?,val sort: String,val filter: JSONObject,val weekdays: Set<Int>)

internal fun parseAnimeSearchQuery(input: String,tag: String,sort: String,year: Int,minRating: Int,weekday: Int): AnimeSearchQuery {
    val tokens = Regex("(?i)(?:^|\\s)(id|tag|sort|season|date|rank|score|weekday|nsfw):([^\\s]+)")
    val values = tokens.findAll(input).groupBy({ it.groupValues[1].lowercase(Locale.ROOT) },{ it.groupValues[2] })
    val keyword = input.replace(tokens," ").trim().replace(Regex("\\s+")," ")
    val id = values["id"]?.last()?.toLongOrNull()?.also { require(it > 0) { "无效条目 ID" } }
    require(values["id"] == null || id != null) { "无效条目 ID" }
    val order = values["sort"]?.last()?.lowercase(Locale.ROOT) ?: sort
    require(order in listOf("heat","match","rank","score")) { "排序支持 heat、match、rank、score" }
    val nsfw = values["nsfw"]?.last()?.lowercase(Locale.ROOT)?.let {
        require(it in listOf("true","false")) { "nsfw 需要 true 或 false" }; it == "true"
    } ?: true
    val filter = JSONObject().put("type",JSONArray(listOf(2))).put("nsfw",nsfw)
    val tags = (values["tag"].orEmpty() + listOf(tag)).filter(String::isNotBlank).distinct()
    if(tags.isNotEmpty()) filter.put("tag",JSONArray(tags))
    val date = values["date"]?.last()
    val season = values["season"]?.last()
    val dates = when {
        date != null -> {
            val parts = date.split("..")
            require(parts.size == 2) { "日期格式为 date:2026-01-01..2026-04-01" }
            val start = LocalDate.parse(parts[0]); val end = LocalDate.parse(parts[1]); require(start < end) { "日期范围必须递增" }
            listOf(">=$start","<$end")
        }
        season != null -> {
            val match = Regex("(?i)^(\\d{4})Q([1-4])$").matchEntire(season) ?: error("季度格式为 season:2026Q1")
            // Kazumi 向前扩一月，覆盖跨月首播；Q1 起点为上一年十二月。
            val start = LocalDate.of(match.groupValues[1].toInt(),(match.groupValues[2].toInt()-1)*3+1,1).minusMonths(1)
            listOf(">=$start","<${start.plusMonths(3)}")
        }
        year > 0 -> listOf(">=$year-01-01","<${year+1}-01-01")
        else -> emptyList()
    }
    if(dates.isNotEmpty()) filter.put("air_date",JSONArray(dates))
    fun range(value: String,score: Boolean): List<String> {
        val parts = value.split("..")
        require(parts.size == 2 && parts.any(String::isNotEmpty)) { "范围格式为 min..max，可省略一侧" }
        val numbers = parts.map { p -> if(p.isEmpty()) null else p.toDoubleOrNull().also { require(it != null && it.isFinite()) { "范围需要有效数字" } } }
        numbers.filterNotNull().forEach { n -> require(if(score) n in 0.0..10.0 else n >= 1 && n % 1.0 == 0.0) { "评分范围为 0–10，排名需要正整数" } }
        require(numbers[0] == null || numbers[1] == null || numbers[0]!! <= numbers[1]!!) { "范围必须递增" }
        return listOfNotNull(parts[0].takeIf(String::isNotEmpty)?.let { ">=$it" },parts[1].takeIf(String::isNotEmpty)?.let { "<=$it" })
    }
    values["rank"]?.last()?.let { filter.put("rank",JSONArray(range(it,false))) }
    val ratings = values["score"]?.last()?.let { range(it,true) } ?: if(minRating > 0) listOf(">=$minRating") else emptyList()
    if(ratings.isNotEmpty()) filter.put("rating",JSONArray(ratings))
    val days = values["weekday"]?.last()?.split(',')?.map { it.toIntOrNull().also { n -> require(n in 1..7) { "星期范围为 1–7" } }!! }?.toSet()
        ?: if(weekday in 1..7) setOf(weekday) else emptySet()
    return AnimeSearchQuery(keyword,id,order,filter,days)
}
