package com.kiyori.feature.anime

import com.kiyori.runtime.browser.browser.WEB_SESSION_ANDROID_USER_AGENT
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import java.util.Locale

internal const val KAZUMI_RULE_API = 9
internal const val KAZUMI_RULE_REPOSITORY = "https://raw.githubusercontent.com/Predidit/KazumiRules/main/"
internal const val ANIME_USER_AGENT = WEB_SESSION_ANDROID_USER_AGENT

/** 与 Kazumi v2.4.7 对齐的规则仓库镜像选择；仅作用于官方仓库地址，自定义仓库直连目标地址。 */
internal enum class AnimeRulesMirror(val id: String, val label: String, val description: String) {
    GH_PROXY("gh_proxy", "gh-proxy", "默认镜像"),
    GHFAST("ghfast", "ghfast", "备用镜像"),
    GITCODE("gitcode", "GitCode", "国内镜像"),
    DIRECT("direct", "GitHub 直连", "跟随应用代理/直连");

    fun rewrite(url: String): String {
        if (!url.startsWith(KAZUMI_RULE_REPOSITORY)) return url
        return when (this) {
            DIRECT -> url
            GH_PROXY -> "https://gh-proxy.org/$url"
            GHFAST -> "https://ghfast.top/$url"
            GITCODE -> "https://raw.gitcode.com/gh_mirrors/ka/KazumiRules/raw/main/" +
                url.removePrefix(KAZUMI_RULE_REPOSITORY)
        }
    }

    companion object {
        fun fromId(id: String): AnimeRulesMirror =
            entries.firstOrNull { it.id == id } ?: GH_PROXY
    }
}

internal fun animeUrl(raw: String, base: String = ""): String {
    val uri = if (base.isEmpty()) URI(raw.trim()) else URI(base).resolve(raw.trim())
    require(uri.scheme in setOf("https", "http") && !uri.host.isNullOrEmpty() && uri.userInfo == null) { "需要有效的 HTTP(S) 地址" }
    return uri.toASCIIString()
}

internal fun JSONArray?.animeObjects(): List<JSONObject> = if (this == null) emptyList() else
    (0 until length()).map { getJSONObject(it) }

internal data class AnimeSubject(
    val id: Long, val name: String, val originalName: String = "", val cover: String = "",
    val summary: String = "", val score: Double = 0.0, val rank: Int = 0,
    val date: String = "", val weekday: Int = 0, val episodes: Int = 0,
    val information: String = "",val tags: List<String> = emptyList(),val aliases: List<String> = emptyList(),
    val sourceRule: String = "",val sourceUrl: String = "",
    val ratingCount: Int = 0,
) {
    val isSourceSubject: Boolean get() = sourceRule.isNotBlank() && sourceUrl.isNotBlank()
    fun json() = JSONObject().put("id", id).put("name_cn", name).put("name", originalName).put("summary", summary)
        .put("images", JSONObject().put("large", cover)).put("rating", JSONObject().put("score", score).put("rank", rank).put("total",ratingCount))
        .put("date", date).put("air_weekday", weekday).put("eps", episodes).put("information",information)
        .put("tags",JSONArray(tags.map { JSONObject().put("name",it) })).put("aliases",JSONArray(aliases))
        .apply { if(isSourceSubject) { put("sourceRule",sourceRule); put("sourceUrl",sourceUrl) } }
    companion object {
        fun parse(j: JSONObject): AnimeSubject {
            val original = j.optString("name")
            val rating = j.optJSONObject("rating")
            val sourceRule = j.optString("sourceRule"); val sourceUrl = j.optString("sourceUrl")
            val id = j.getLong("id")
            if(sourceRule.isNotBlank() || sourceUrl.isNotBlank()) {
                require(sourceRule.isNotBlank() && sourceUrl.isNotBlank() && id < 0 && id == animeSourceSubjectId(sourceRule,sourceUrl)) { "无效的来源条目身份" }
                require(sourceUrl.length <= 8192 && sourceUrl.none { it.isISOControl() }) { "无效的来源条目引用" }
            } else require(id > 0) { "无效的 Bangumi 条目 ID" }
            val date = j.optString("date").ifBlank { j.optString("air_date") }.ifBlank { j.optJSONObject("airtime")?.optString("date").orEmpty() }.ifBlank {
                Regex("(\\d{4})年(\\d{1,2})月(\\d{1,2})日").find(j.optString("info"))?.destructured?.let { (year,month,day) ->
                    runCatching { java.time.LocalDate.of(year.toInt(),month.toInt(),day.toInt()).toString() }.getOrDefault("")
                }.orEmpty()
            }
            val weekday = j.optInt("air_weekday").takeIf { it in 1..7 }
                ?: runCatching { java.time.LocalDate.parse(date).dayOfWeek.value }.getOrDefault(0)
            val information = j.optString("information").ifBlank { j.optJSONArray("infobox").animeObjects().joinToString("\n") { field ->
                val value = field.opt("value")
                "${field.optString("key")}：" + if(value is JSONArray) value.animeObjects().joinToString("、") { it.optString("v") } else value?.toString().orEmpty()
            } }
            return AnimeSubject(id, j.optString("name_cn").ifBlank { j.optString("nameCN") }.ifBlank { original }, original,
                j.optJSONObject("images")?.let { it.optString("large").ifBlank { it.optString("common") } }.orEmpty(),
                j.optString("summary"), rating?.optDouble("score", 0.0) ?: 0.0, rating?.optInt("rank") ?: 0,
                date,weekday,j.optInt("eps"),information,
                j.optJSONArray("tags").animeObjects().map { it.optString("name") }.filter(String::isNotBlank),
                buildList {
                    j.optJSONArray("aliases")?.let { a -> for(i in 0 until a.length()) add(a.getString(i)) }
                    j.optJSONArray("infobox").animeObjects().filter { it.optString("key") == "别名" }.forEach { field ->
                        val value = field.opt("value")
                        if(value is JSONArray) addAll(value.animeObjects().map { it.optString("v") }) else if(value is String) add(value)
                    }
                }.filter(String::isNotBlank).distinct(),sourceRule,sourceUrl,rating?.optInt("total",0)?.coerceAtLeast(0) ?: 0)
        }
    }
}
internal data class AnimeSearchPage(val subjects: List<AnimeSubject>,val total: Int,val nextOffset: Int)
internal data class AnimeEpisodeInfo(val id: Long, val number: Double, val title: String, val summary: String)
internal data class AnimeEpisodeComment(val id: Long,val user: String,val content: String,val created: Long,val replies: List<AnimeEpisodeComment> = emptyList())
internal fun parseAnimeEpisodeComments(raw: String): List<AnimeEpisodeComment> {
    fun parse(item: JSONObject,replies: Boolean): AnimeEpisodeComment = AnimeEpisodeComment(item.getLong("id"),
        item.optJSONObject("user")?.optString("nickname").orEmpty(),item.optString("content"),item.optLong("createdAt"),
        if(replies) item.optJSONArray("replies").animeObjects().map { parse(it,false) } else emptyList())
    return JSONArray(raw).animeObjects().map { parse(it,true) }
}
internal data class AnimeInformationItem(val title: String,val description: String,val image: String = "",val id: Long = 0)
internal data class AnimeSourceItem(val name: String, val source: String, val ruleKey: String = "")
/** 负数属于来源条目命名空间，正数仍严格表示真实 Bangumi ID。 */
internal fun animeSourceSubjectId(rule: String,url: String): Long {
    val hash = java.security.MessageDigest.getInstance("SHA-256").digest("$rule\u0000$url".toByteArray(Charsets.UTF_8))
    return java.nio.ByteBuffer.wrap(hash).long.or(Long.MIN_VALUE)
}
internal fun AnimeSourceItem.subject(rule: AnimeRule) = AnimeSubject(animeSourceSubjectId(rule.key,source),name,sourceRule = rule.key,sourceUrl = source)
internal data class AnimeEpisode(val name: String, val url: String)
internal data class AnimeRoad(val name: String, val episodes: List<AnimeEpisode>)
internal data class AnimeReview(val score: Int = 0,val comment: String = "",val tags: List<String> = emptyList(),val private: Boolean = false) {
    init {
        require(score in 0..10 && comment.length <= 380 && tags.size <= 10 && tags.all { it.isNotBlank() && it.length <= 30 }) { "评分、吐槽或标签超出限制" }
    }
    fun json() = JSONObject().put("rate",score).put("comment",comment).put("tags",JSONArray(tags)).put("private",private)
    companion object {
        fun parse(j: JSONObject) = AnimeReview(j.optInt("rate"),j.optString("comment"),
            j.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),j.optBoolean("private"))
    }
}
internal data class AnimeLibraryEntry(val subject: AnimeSubject, val status: String, val updated: Long,val review: AnimeReview? = null) {
    fun json() = JSONObject().put("subject", subject.json()).put("status", status).put("updated", updated).apply { review?.let { put("review",it.json()) } }
}

internal data class AnimeAliasEntry(val values: List<String>,val updated: Long) {
    init { require(updated >= 0 && values.size <= 100 && values.all { it.isNotBlank() && it.length <= 200 }) { "别名最多 100 条，每条 200 字符" } }
    fun json() = JSONObject().put("values",JSONArray(values)).put("updated",updated)
    companion object {
        fun parse(j: JSONObject) = AnimeAliasEntry(j.getJSONArray("values").let { a -> (0 until a.length()).map { a.getString(it) } },j.getLong("updated"))
    }
}
internal fun AnimeLibraryState.subjectAliases(subject: AnimeSubject): List<String> = aliases[subject.id]?.values
    ?: (listOf(subject.name,subject.originalName) + subject.aliases).filter(String::isNotBlank).distinct()
internal fun AnimeLibraryState.searchSubject(subject: AnimeSubject) = subject.copy(aliases = subjectAliases(subject))

internal data class AnimeCollectionPreferences(val filter: String = "在看",val sort: String = "最近变更",val listLayout: Boolean = false) {
    init { require(filter in collectionFilters && sort in collectionSorts) { "无效的追番显示设置" } }
    fun json() = JSONObject().put("filter",filter).put("sort",sort).put("listLayout",listLayout)
    companion object {
        fun parse(j: JSONObject) = AnimeCollectionPreferences(j.getString("filter"),j.getString("sort"),j.getBoolean("listLayout"))
    }
}

internal fun AnimeSubject.matchesAnimeQuery(query: String): Boolean {
    val names = (listOf(name,originalName) + aliases).joinToString("\n").lowercase(java.util.Locale.ROOT)
    return query.trim().lowercase(java.util.Locale.ROOT).split(Regex("\\s+")).all(names::contains)
}
internal data class AnimeHistoryEntry(
    val subject: AnimeSubject, val rule: String, val source: String, val road: Int, val episode: Int,
    val episodeName: String, val position: Double = 0.0, val duration: Double = 0.0, val updated: Long = 0,
) {
    val identity: String get() = "$rule\u0000${subject.id}\u0000$source\u0000$road\u0000$episode"
    fun json() = JSONObject().put("subject", subject.json()).put("rule", rule).put("source", source)
        .put("road", road).put("episode", episode).put("episodeName", episodeName)
        .put("position", position).put("duration", duration).put("updated", updated)
    companion object {
        fun parse(j: JSONObject) = AnimeHistoryEntry(AnimeSubject.parse(j.getJSONObject("subject")), j.getString("rule"),
            j.getString("source"), j.getInt("road"), j.getInt("episode"), j.getString("episodeName"),
            j.optDouble("position", 0.0).also { require(it.isFinite() && it >= 0) },
            j.optDouble("duration", 0.0).also { require(it.isFinite() && it >= 0) }, j.getLong("updated"))
    }
}

/** 原始 JSON 是规则唯一事实：未启用的 API 配置和未来可识别字段也必须无损往返。 */
internal class AnimeRule private constructor(val raw: String) {
    val json: JSONObject get() = JSONObject(raw)
    val name: String get() = json.getString("name").trim()
    val key: String get() = name.lowercase(Locale.ROOT)
    val version: String get() = json.optString("version")
    val base: String get() = json.getString("baseURL")
    val host: String get() = runCatching { URI(base).host.orEmpty() }.getOrDefault("")
    val apiVersion: Int get() = json.optString("api", "1").toIntOrNull() ?: 1
    val searchMode: String get() = json.optString("searchMode", "xpath")
    val chapterMode: String get() = json.optString("chapterMode", "xpath")
    val adBlocker: Boolean get() = json.optBoolean("adBlocker", false)
    val antiCrawlerEnabled: Boolean get() = json.optJSONObject("antiCrawlerConfig")?.optBoolean("enabled") == true
    val isDeprecated: Boolean get() = json.optBoolean("deprecated", false)
    val headers: Map<String, String> get() = buildMap {
        put("User-Agent", json.optString("userAgent").ifBlank { ANIME_USER_AGENT })
        json.optString("referer").takeIf(String::isNotBlank)?.let { put("Referer", it) }
    }
    /** 站点抓取请求头：缺省补齐来源 Referer 与中文 Accept-Language，避免站点返回 403 或空列表。 */
    val requestHeaders: Map<String, String> get() = buildMap {
        put("User-Agent", json.optString("userAgent").ifBlank { ANIME_USER_AGENT })
        put("Referer", json.optString("referer").ifBlank { "${base.trimEnd('/')}/" })
        put("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
    }
    companion object {
        fun parse(j: JSONObject): AnimeRule {
            require(j.optString("name").isNotBlank()) { "规则名称不能为空" }
            val api = j.optString("api", "1").toIntOrNull() ?: error("规则 API 必须为整数")
            require(api in 1..KAZUMI_RULE_API) { "规则 API $api 不受支持（支持 1–$KAZUMI_RULE_API）" }
            animeUrl(j.getString("baseURL"))
            for (prefix in listOf("search", "chapter")) {
                val mode = j.optString("${prefix}Mode", "xpath")
                require(mode in listOf("xpath", "api")) { "不支持的规则模式：$mode" }
                if (mode == "api") require(j.has("${prefix}ApiConfig")) { "缺少 ${prefix}ApiConfig" }
            }
            val rule = AnimeRule(j.toString())
            validateAnimeRule(rule)
            return rule
        }
    }
}
internal data class AnimeRuleImport(val rules: List<AnimeRule>, val failures: List<String>, val duplicates: Int)
internal fun isAnimeRuleNewer(local: String,remote: String): Boolean {
    fun segments(value: String) = value.split('.').map { it.toLongOrNull().also { n -> require(n != null && n >= 0) { "规则版本必须为点分非负整数" } }!! }
    val current = segments(local); val next = segments(remote)
    for(i in 0 until maxOf(current.size,next.size)) {
        val comparison = (next.getOrNull(i) ?: 0).compareTo(current.getOrNull(i) ?: 0)
        if(comparison != 0) return comparison > 0
    }
    return false
}
private fun decodeAnimeShare(value: String): JSONObject {
    require(Regex("(?i)^kazumi:(?://)?").containsMatchIn(value.trim())) { "不是 Kazumi 分享链接" }
    val payload = value.trim().replaceFirst(Regex("(?i)^kazumi:(?://)?"), "")
    val prefix = Regex("^[A-Za-z0-9+/_=%\\-\\s]+").find(payload)?.value.orEmpty().trimEnd()
    val candidates = listOf(prefix) + Regex("\\s+").findAll(prefix).toList().asReversed().map { prefix.substring(0,it.range.first).trimEnd() }
    var error: Exception? = null
    for(candidate in candidates.distinct()) try {
        val normalized = URLDecoder.decode(candidate.replace("+", "%2B"), "UTF-8")
            .replace(Regex("\\s+"), "").replace('-', '+').replace('_', '/')
        val decoded = Base64.getDecoder().decode(normalized)
        return JSONObject(Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(decoded)).toString())
    } catch(e: Exception) { if(error == null) error = e }
    throw IllegalArgumentException("分享链接解码失败",error)
}

internal fun importAnimeRules(input: String): AnimeRuleImport {
    require(input.toByteArray(Charsets.UTF_8).size <= 4 * 1024 * 1024) { "规则文件超过 4 MB" }
    val rules = linkedMapOf<String, AnimeRule>()
    val failures = mutableListOf<String>()
    var duplicates = 0
    fun parse(value: Any, index: Int) {
        try {
            val j = when (value) {
                is JSONObject -> value
                is String -> decodeAnimeShare(value)
                else -> error("规则必须是 JSON 对象或 kazumi:// 分享链接")
            }
            val rule = AnimeRule.parse(j)
            if (rules.put(rule.key, rule) != null) duplicates++
        } catch (e: Exception) { failures += "第 $index 条：${e.message}" }
    }
    val text = input.trim().removePrefix("\uFEFF")
    when {
        text.startsWith("{") -> try { parse(JSONObject(text), 1) } catch (e: Exception) { failures += "JSON 无效：${e.message}" }
        text.startsWith("[") -> try {
            val a = JSONArray(text)
            for (i in 0 until a.length()) parse(a.get(i), i + 1)
        } catch (e: Exception) { failures += "JSON 无效：${e.message}" }
        else -> {
            val matches = Regex("(?i)kazumi:(?://)?").findAll(text).toList()
            matches.forEachIndexed { i, match -> parse(text.substring(match.range.first,matches.getOrNull(i+1)?.range?.first ?: text.length),i+1) }
            if (matches.isEmpty()) failures += "未找到 JSON 或 kazumi:// 规则链接"
        }
    }
    return AnimeRuleImport(rules.values.toList(), failures, duplicates)
}
