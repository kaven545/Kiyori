package com.kiyori.feature.anime

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.NodeList
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathConstants
import javax.xml.xpath.XPathFactory
import java.net.URLEncoder
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.utf8Size
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal val animeRuleParsingDispatcher = kotlinx.coroutines.Dispatchers.Default.limitedParallelism(
    (Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, 4))

internal const val ANIME_VERIFICATION_MAX_BYTES = 8 * 1024 * 1024

internal data class AnimeRuleRequest(
    val url: String, val method: String = "GET", val headers: Map<String, String> = emptyMap(),
    val bodyType: String = "none", val body: Any? = null,
    val includeCookies: Boolean = true,
    val isAnimeSource: Boolean = false,
)
internal sealed interface AnimeChallengeAction {
    data class Search(val keyword: String) : AnimeChallengeAction
    data class Chapters(val source: String) : AnimeChallengeAction
}

internal class AnimeCaptchaRequired(
    val rule: AnimeRule,
    val request: AnimeRuleRequest,
    val action: AnimeChallengeAction,
) :
    IllegalStateException("${rule.name} 需要验证，请打开验证页面完成后重试")

/** 只留在发起页内存。规则同名更新、重试、切换条目后，旧窗口均不能发布结果。 */
internal class AnimePendingChallenge(
    val challenge: AnimeCaptchaRequired,
    private val generation: Int,
    private val revision: Int,
    private val subjectId: Long? = null,
    val history: AnimeHistoryEntry? = null,
) {
    fun matches(rule: AnimeRule?, generation: Int, revision: Int, subjectId: Long? = null): Boolean =
        this.generation == generation && this.revision == revision && this.subjectId == subjectId &&
            rule?.raw == challenge.rule.raw

    fun reading(generation: Int) = AnimePendingChallenge(challenge, generation, revision, subjectId, history)

    // 页面状态只在调用方线程复查。旧代的解析失败也不能覆盖新来源的错误提示。
    suspend fun resumeIfCurrent(
        engine: AnimeRuleEngine, raw: String, current: (AnimePendingChallenge) -> Boolean,
    ): AnimeVerifiedResult? {
        currentCoroutineContext().ensureActive()
        if (!current(this)) return null
        val result = try {
            engine.resumeVerified(challenge, raw)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (current(this)) throw failure
            return null
        }
        currentCoroutineContext().ensureActive()
        return result.takeIf { current(this) }
    }
}

internal sealed interface AnimeVerifiedResult {
    data class Search(val items: List<AnimeSourceItem>) : AnimeVerifiedResult
    data class Chapters(val source: String, val roads: List<AnimeRoad>) : AnimeVerifiedResult
}

internal fun AnimeHistoryEntry.requireOriginalEpisode(roads: List<AnimeRoad>) {
    require(roads.getOrNull(road)?.episodes?.getOrNull(episode)?.name == episodeName) {
        "原线路或集数已变化，请重新选择"
    }
}

/**
 * 将 Kazumi 所用 Dart `xpath_selector` 的 CSS 风格属性谓词（*=、^=、$=、~=）
 * 转换为标准 XPath 1.0 函数，确保 TvTFun 等最新官方规则可在 JAXP 下稳定编译执行。
 */
private val kazumiAttrOpRegex =
    Regex("(@[A-Za-z_][A-Za-z0-9_.:-]*)\\s*([*^$~])=\\s*(['\"])((?:\\\\.|[^'\"])*)\\3")

internal fun normalizeKazumiXPath(expression: String): String {
    val trimmed = expression.trim()
    if (trimmed.isEmpty() || trimmed == "//") return "."
    if (!trimmed.contains("*=") && !trimmed.contains("^=") && !trimmed.contains("$=") && !trimmed.contains("~=")) {
        return trimmed
    }
    return kazumiAttrOpRegex.replace(trimmed) { match ->
        val attr = match.groupValues[1]
        val op = match.groupValues[2]
        val quote = match.groupValues[3]
        val value = match.groupValues[4]
        val quoted = "$quote$value$quote"
        when (op) {
            "*" -> "contains($attr,$quoted)"
            "^" -> "starts-with($attr,$quoted)"
            "$" -> "substring($attr,string-length($attr)-string-length($quoted)+1)=$quoted"
            "~" -> "contains(concat(' ',normalize-space($attr),' '),$quote $value $quote)"
            else -> match.value
        }
    }
}

/** 与 Kazumi API 8 的受限 JSONPath 相同：字段、索引、通配和带引号字段；不执行脚本。 */
internal fun animeJsonPath(root: Any?, expression: String): List<Any?> {
    require(expression.startsWith('$')) { "JSONPath 必须以 $ 开头" }
    var nodes = listOf(root)
    var offset = 1
    while (offset < expression.length) {
        val token: String
        if (expression[offset] == '.') {
            val match = Regex("[A-Za-z0-9_\\$-]+").find(expression, offset + 1)
            require(match != null && match.range.first == offset + 1) { "不支持的 JSONPath：$expression" }
            token = match.value
            offset = match.range.last + 1
        } else {
            require(expression[offset] == '[') { "不支持的 JSONPath：$expression" }
            var quote: Char? = null
            var escaped = false
            var end = offset + 1
            while (end < expression.length) {
                val c = expression[end]
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (quote != null && c == quote) quote = null
                else if (quote == null && c in listOf('\'', '"')) quote = c
                else if (quote == null && c == ']') break
                end++
            }
            require(end < expression.length) { "JSONPath 缺少 ]" }
            token = expression.substring(offset + 1, end).trim()
            require(token == "*" || token.matches(Regex("\\d+")) ||
                (token.length >= 2 && token.first() == token.last() && token.first() in listOf('\'', '"'))) { "不支持的 JSONPath：$expression" }
            offset = end + 1
        }
        val property = if(token.firstOrNull() in listOf('\'', '"')) {
            JSONTokener(token).nextValue() as? String ?: error("JSONPath 字段名无效")
        } else token
        nodes = nodes.flatMap { node ->
            when {
                token == "*" && node is JSONArray -> (0 until node.length()).map { node.opt(it) }
                token == "*" && node is JSONObject -> node.keys().asSequence().map { node.opt(it) }.toList()
                token.firstOrNull() in listOf('\'', '"') && node is JSONObject -> listOf(node.opt(property))
                token.toIntOrNull() != null && node is JSONArray -> listOf(node.opt(token.toInt()))
                node is JSONObject -> listOf(node.opt(token))
                else -> emptyList()
            }.filter { it != null && it != JSONObject.NULL }
        }
    }
    return nodes
}
private fun pathText(node: Any?, path: String) = animeJsonPath(node, path).firstOrNull()?.toString()?.trim().orEmpty()
private fun animeXPath(expression: String): String = normalizeKazumiXPath(expression)
private fun nodeHref(node: Node?): String = when (node) {
    null -> ""
    is org.w3c.dom.Attr -> node.value.orEmpty().trim()
    else -> node.attributes?.getNamedItem("href")?.nodeValue.orEmpty().trim()
}
private fun isCloudflareChallengeHtml(raw: String): Boolean {
    if (raw.isBlank()) return false
    val lower = raw.lowercase()
    return lower.contains("cf-turnstile") ||
        lower.contains("challenge-platform") ||
        lower.contains("__cf_chl_") ||
        (lower.contains("cloudflare") && (lower.contains("just a moment") || lower.contains("checking your browser")))
}
internal fun validateAnimeRule(rule: AnimeRule) {
    val j = rule.json
    for(prefix in listOf("search","chapter")) {
        if(j.optString("${prefix}Mode","xpath") == "xpath") {
            val fields = if(prefix == "search") listOf("searchList","searchName","searchResult") else listOf("chapterRoads","chapterResult")
            fields.forEach { field -> val value = j.getString(field); XPathFactory.newInstance().newXPath().compile(animeXPath(value)) }
            if(prefix == "search") animeUrl(j.getString("searchURL").replace("@keyword","test"))
        } else {
            val config = j.getJSONObject("${prefix}ApiConfig")
            val request = config.getJSONObject("request")
            require(request.optString("method","GET").uppercase() in listOf("GET","POST")) { "规则只支持 GET/POST" }
            require(request.getString("url").isNotBlank()) { "请求地址不能为空" }
            require(request.optString("bodyType","none") in listOf("none","json","form")) { "不支持的 bodyType" }
            if(prefix == "search") {
                val sourceTemplate = config.optString("sourceTemplate").trim()
                if(sourceTemplate.isNotEmpty()) require(sourceTemplate.contains("@source")) { "详情页地址模板必须引用 @source" }
            }
            if(prefix == "chapter") {
                require(config.optString("format","nested") in listOf("nested","delimited")) { "不支持的章节格式" }
                config.optJSONObject("variables")?.let { vars -> vars.keys().forEach { animeJsonPath(JSONObject(),vars.getString(it)) } }
                if(config.optString("format","nested") == "nested") require(config.optString("episodeUrlPath","$.url").isNotBlank() || config.optJSONObject("episodePage") != null) { "剧集 URL 或页面模板不能为空" }
                config.optJSONObject("episodePage")?.let { require(it.getString("url").isNotBlank()) { "播放页地址模板不能为空" } }
                if(config.optString("format","nested") == "delimited") {
                    for((field,default) in listOf("roadSeparator" to "$$$","episodeSeparator" to "#","fieldSeparator" to "$")) {
                        require(config.optString(field,default).isNotEmpty()) { "章节分隔符不能为空" }
                    }
                }
            }
            val fields = if(prefix == "search") listOf("listPath" to "$.data[*]","namePath" to "$.name","sourcePath" to "$.url")
                else if(config.optString("format","nested") == "delimited") listOf("roadNamesPath" to "","roadEpisodesPath" to "")
                else listOf("roadsPath" to "$.data.roads[*]","roadNamePath" to "$.name","episodesPath" to "$.episodes[*]","episodeNamePath" to "$.name","episodeUrlPath" to "$.url")
            fields.forEach { (field,default) -> val path = config.optString(field,default)
                if(path.isNotBlank()) animeJsonPath(JSONObject(),path)
                else require(prefix == "chapter" && field in listOf("roadsPath","roadNamePath","episodeUrlPath")) { "$field 不能为空" }
            }
        }
    }
    j.optJSONObject("antiCrawlerConfig")?.takeIf { it.optBoolean("enabled") }?.let { config ->
        val detect = config.optString("captchaDetectValue")
        if(detect.isNotBlank()) when(config.optInt("captchaDetectType",1)) {
            1 -> XPathFactory.newInstance().newXPath().compile(animeXPath(detect))
            3 -> Regex(detect)
        }
        for(field in listOf("captchaImage","captchaButton")) config.optString(field).takeIf(String::isNotBlank)?.let {
            XPathFactory.newInstance().newXPath().compile(animeXPath(it))
        }
    }
}
private val templateVariable = Regex("(?<![A-Za-z0-9_])@([A-Za-z_][A-Za-z0-9_]*)")
internal fun animeTemplate(text: String, variables: Map<String, Any?>, encode: Boolean = false): String =
    templateVariable.replace(text) { match ->
        val name = match.groupValues[1]
        require(variables.containsKey(name)) { "缺少模板变量 @$name" }
        val value = variables[name]?.toString().orEmpty()
        if (encode) URLEncoder.encode(value, "UTF-8").replace("+", "%20") else value
    }
private fun renderValue(value: Any?, variables: Map<String, Any?>): Any? = when (value) {
    is String -> if (value.matches(Regex("@[A-Za-z_][A-Za-z0-9_]*"))) {
        val key = value.drop(1); require(variables.containsKey(key)) { "缺少模板变量 @$key" }; variables[key]
    } else animeTemplate(value, variables)
    is JSONObject -> JSONObject().also { out -> value.keys().forEach { out.put(it, renderValue(value.get(it), variables)) } }
    is JSONArray -> JSONArray().also { out -> for (i in 0 until value.length()) out.put(renderValue(value.get(i), variables)) }
    else -> value
}
private fun renderMap(j: JSONObject?, vars: Map<String, Any?>): Map<String, String> =
    j?.keys()?.asSequence()?.associate { animeTemplate(it, vars) to renderValue(j.get(it), vars).toString() }.orEmpty()

internal class AnimeRuleEngine(private val fetch: suspend (AnimeRuleRequest) -> String) {
    fun searchRequest(rule: AnimeRule, keyword: String): AnimeRuleRequest {
        val j = rule.json
        if (j.optString("searchMode", "xpath") == "api")
            return apiRequest(rule, j.getJSONObject("searchApiConfig").getJSONObject("request"), mapOf("keyword" to keyword))
        val url = animeUrl(j.getString("searchURL").replace("@keyword", URLEncoder.encode(keyword, "UTF-8")))
        if (!j.optBoolean("usePost")) return AnimeRuleRequest(url, headers = rule.requestHeaders, isAnimeSource = true)
        val u = okhttp3.HttpUrl.Companion.run { url.toHttpUrl() }
        val body = JSONObject()
        for (i in 0 until u.querySize) body.put(u.queryParameterName(i), u.queryParameterValue(i).orEmpty())
        return AnimeRuleRequest(u.newBuilder().query(null).build().toString(), "POST", rule.requestHeaders, "form", body, isAnimeSource = true)
    }
    private fun apiRequest(rule: AnimeRule, config: JSONObject, vars: Map<String, Any?>): AnimeRuleRequest {
        val method = config.optString("method", "GET").uppercase()
        require(method in setOf("GET", "POST")) { "API 仅支持 GET/POST" }
        val rendered = animeUrl(animeTemplate(config.getString("url"), vars, true))
        val u = okhttp3.HttpUrl.Companion.run { rendered.toHttpUrl() }.newBuilder()
        renderMap(config.optJSONObject("query"), vars).forEach { (k,v) -> u.addQueryParameter(k,v) }
        val bodyType = config.optString("bodyType", "none")
        require(bodyType in listOf("none", "json", "form")) { "不支持的 bodyType：$bodyType" }
        val mergedHeaders = linkedMapOf<String, String>().apply {
            putAll(rule.requestHeaders)
            renderMap(config.optJSONObject("headers"), vars).forEach { (k, v) ->
                keys.filter { it.equals(k, true) }.forEach(::remove)
                put(k, v)
            }
        }
        return AnimeRuleRequest(u.build().toString(), method, mergedHeaders,
            bodyType, renderValue(config.opt("body"), vars), isAnimeSource = true)
    }
    private fun matchesCaptchaResponse(rule: AnimeRule, raw: String): Boolean {
        val captcha = rule.json.optJSONObject("antiCrawlerConfig")
        if (captcha?.optBoolean("enabled") == true) {
            val queries = mutableMapOf<String, javax.xml.xpath.XPathExpression>()
            val root by lazy { html(raw) }
            val detect = captcha.optString("captchaDetectValue")
            val matched = if (detect.isNotEmpty()) when (captcha.optInt("captchaDetectType", 1)) {
                2 -> raw.contains(detect)
                3 -> Regex(detect, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).containsMatchIn(raw)
                else -> xpath(root, detect, queries).isNotEmpty()
            } else listOf("captchaImage", "captchaButton").any { field ->
                captcha.optString(field).let { it.isNotBlank() && xpath(root, it, queries).isNotEmpty() }
            }
            if (matched) return true
        }
        return isCloudflareChallengeHtml(raw)
    }
    private suspend fun fetchForAction(
        rule: AnimeRule,
        request: AnimeRuleRequest,
        action: AnimeChallengeAction,
    ): String {
        return try {
            fetch(request)
        } catch (e: AnimeHttpException) {
            currentCoroutineContext().ensureActive()
            // 普通拒绝保留原错误，不自动重发请求。
            if (e.cfMitigated || (e.code in setOf(403, 429, 503) && withContext(animeRuleParsingDispatcher) {
                    matchesCaptchaResponse(rule, e.bodySnippet)
                })) {
                throw AnimeCaptchaRequired(rule, request, action)
            }
            throw e
        }
    }
    suspend fun search(rule: AnimeRule, keyword: String): List<AnimeSourceItem> {
        val request = withContext(animeRuleParsingDispatcher) { searchRequest(rule, keyword) }
        val raw = fetchForAction(rule, request, AnimeChallengeAction.Search(keyword))
        // 网络挂起后会恢复调用者线程；DOM/XPath 不能跟着回到 Compose 主线程。
        return withContext(animeRuleParsingDispatcher) {
            ensureActive()
            parseSearch(rule, raw, request, keyword)
        }
    }
    fun parseSearch(
        rule: AnimeRule, raw: String, request: AnimeRuleRequest = searchRequest(rule, ""), keyword: String = "",
        verifiedJson: Any? = null,
    ): List<AnimeSourceItem> {
        val queries = mutableMapOf<String, javax.xml.xpath.XPathExpression>()
        fun xpath(node: Node, expression: String) = xpath(node, expression, queries)
        val j = rule.json
        if (j.optString("searchMode", "xpath") == "api") {
            val c = j.getJSONObject("searchApiConfig")
            val sourceTemplate = c.optString("sourceTemplate").trim()
            val root = verifiedJson ?: JSONTokener(raw).nextValue()
            return animeJsonPath(root, c.optString("listPath", "$.data[*]")).mapNotNull { node ->
                val name = pathText(node, c.optString("namePath", "$.name"))
                val rawSrc = pathText(node, c.optString("sourcePath", "$.url"))
                if (name.isEmpty() || rawSrc.isEmpty()) null else {
                    // Kazumi API 9: 纯文本替换 @source，允许 /GV@source 或 /id/@source.html 等前缀衔接。
                    val src = if (sourceTemplate.isEmpty()) rawSrc
                    else sourceTemplate.replace("@source", URLEncoder.encode(rawSrc, "UTF-8").replace("+", "%20"))
                    AnimeSourceItem(name, src)
                }
            }.distinctBy { it.source to it.name }
        }
        if (matchesCaptchaResponse(rule, raw)) throw AnimeCaptchaRequired(rule, request, AnimeChallengeAction.Search(keyword))
        val root = html(raw)
        return xpath(root, j.getString("searchList")).mapNotNull { node ->
            val name = xpath(node, j.getString("searchName")).firstOrNull()?.textContent?.trim().orEmpty()
            val result = xpath(node, j.getString("searchResult")).firstOrNull()
            val src = nodeHref(result)
            if (name.isEmpty() || src.isEmpty()) null else AnimeSourceItem(name, src)
        }.distinctBy { it.source to it.name }
    }
    fun chapterRequest(rule: AnimeRule,source: String): AnimeRuleRequest {
        val j = rule.json
        return if(j.optString("chapterMode", "xpath") == "api")
            apiRequest(rule, j.getJSONObject("chapterApiConfig").getJSONObject("request"), mapOf("source" to source))
        else AnimeRuleRequest(animeUrl(source, rule.base), headers = rule.requestHeaders, isAnimeSource = true)
    }
    suspend fun chapters(rule: AnimeRule, source: String): List<AnimeRoad> {
        val request = withContext(animeRuleParsingDispatcher) { chapterRequest(rule, source) }
        val action = AnimeChallengeAction.Chapters(source)
        val raw = fetchForAction(rule, request, action)
        return withContext(animeRuleParsingDispatcher) {
            ensureActive()
            parseChapters(rule, raw, source)
        }
    }

    /** 只解析用户确认的同页内容，不经 fetch、换源或播放。DOM 与编译查询仍按单次调用创建。 */
    suspend fun resumeVerified(challenge: AnimeCaptchaRequired, raw: String): AnimeVerifiedResult =
        withContext(animeRuleParsingDispatcher) {
            ensureActive()
            require(raw.length <= ANIME_VERIFICATION_MAX_BYTES && raw.utf8Size() <= ANIME_VERIFICATION_MAX_BYTES) {
                "验证页面超过 8 MiB 限制"
            }
            val rule = challenge.rule
            val action = challenge.action
            val mode = if (action is AnimeChallengeAction.Search) rule.searchMode else rule.chapterMode
            val verifiedJson = if (mode == "api") {
                val mismatch = "验证结果不是规则需要的 JSON 数据"
                val prefix = raw.firstOrNull { !it.isWhitespace() }
                require(prefix == '{' || prefix == '[') { mismatch }
                try {
                    val reader = JSONTokener(raw)
                    val root = reader.nextValue()
                    require((root is JSONObject || root is JSONArray) && reader.nextClean().code == 0) { mismatch }
                    root
                } catch (_: org.json.JSONException) {
                    // 解析异常可能包含原始响应片段，不交给 UI 与日志。
                    throw IllegalArgumentException(mismatch)
                }
            } else {
                require(raw.firstOrNull { !it.isWhitespace() } == '<') { "验证结果不是规则需要的网页" }
                null
            }
            ensureActive()
            val result = when (action) {
                is AnimeChallengeAction.Search -> {
                    val items = try {
                        parseSearch(rule, raw, challenge.request, action.keyword, verifiedJson)
                    } catch (_: AnimeCaptchaRequired) {
                        error("站点仍要求验证，请重新选择来源")
                    }
                    require(items.isNotEmpty()) { "验证页未匹配到搜索结果，请重新检索" }
                    val key = rule.key
                    AnimeVerifiedResult.Search(items.map { it.copy(ruleKey = key) })
                }
                is AnimeChallengeAction.Chapters -> {
                    check(mode != "xpath" || !matchesCaptchaResponse(rule, raw)) { "站点仍要求验证，请重新选择来源" }
                    val roads = parseChapters(rule, raw, action.source, verifiedJson)
                    require(roads.any { it.episodes.isNotEmpty() }) { "验证页没有可用线路或剧集" }
                    AnimeVerifiedResult.Chapters(action.source, roads)
                }
            }
            ensureActive()
            result
        }

    fun parseChapters(rule: AnimeRule, raw: String, source: String, verifiedJson: Any? = null): List<AnimeRoad> {
        val queries = mutableMapOf<String, javax.xml.xpath.XPathExpression>()
        fun xpath(node: Node, expression: String) = xpath(node, expression, queries)
        val j = rule.json
        if (j.optString("chapterMode", "xpath") != "api") return xpath(html(raw), j.getString("chapterRoads")).mapIndexedNotNull { i, road ->
            val episodes = xpath(road, j.getString("chapterResult")).mapIndexedNotNull { epIndex, ep ->
                val href = nodeHref(ep)
                if (href.isBlank()) null else AnimeEpisode(ep.textContent.replace(Regex("\\s+"), "").ifBlank { "第${epIndex+1}集" }, animeUrl(href, animeUrl(source,rule.base)))
            }
            if (episodes.isEmpty()) null else AnimeRoad("播放线路${i+1}", episodes)
        }
        val c = j.getJSONObject("chapterApiConfig")
        val root = verifiedJson ?: JSONTokener(raw).nextValue()
        val vars = mutableMapOf<String, Any?>("source" to source)
        c.optJSONObject("variables")?.let { captures -> captures.keys().forEach { key ->
            vars[key] = animeJsonPath(root, captures.getString(key)).firstOrNull() ?: error("章节变量 $key 未匹配")
        } }
        fun episodeUrl(rawUrl: String, ri: Int, ei: Int): String {
            val page = c.optJSONObject("episodePage") ?: return animeUrl(rawUrl, rule.base)
            val v = vars + mapOf("episodeUrl" to rawUrl, "roadIndex" to ri, "roadNumber" to ri+1, "episodeIndex" to ei, "episodeNumber" to ei+1)
            val url = animeUrl(animeTemplate(page.getString("url"), v, true), rule.base)
            val u = okhttp3.HttpUrl.Companion.run { url.toHttpUrl() }.newBuilder()
            renderMap(page.optJSONObject("query"), v).forEach { (k,value) -> u.setQueryParameter(k, value) }
            return u.build().toString()
        }
        if (c.optString("format", "nested") == "delimited") {
            val rs = c.optString("roadSeparator", "$$$")
            val es = c.optString("episodeSeparator", "#")
            val fs = c.optString("fieldSeparator", "$")
            require(rs.isNotEmpty() && es.isNotEmpty() && fs.isNotEmpty()) { "章节分隔符不能为空" }
            val names = pathText(root, c.getString("roadNamesPath")).split(rs)
            val groups = pathText(root, c.getString("roadEpisodesPath"))
            if (groups.isEmpty()) return emptyList()
            return groups.split(rs).mapIndexedNotNull { ri, group ->
                val eps = group.split(es).mapIndexedNotNull { ei, entry ->
                    val split = entry.indexOf(fs)
                    if (split < 0) null else AnimeEpisode(entry.substring(0, split).trim().ifBlank { "第${ei+1}集" },
                        episodeUrl(entry.substring(split+fs.length).trim(),ri,ei))
                }
                if (eps.isEmpty()) null else AnimeRoad(names.getOrNull(ri)?.trim().orEmpty().ifBlank { "播放线路${ri+1}" }, eps)
            }
        }
        val roadPath = c.optString("roadsPath", "$.data.roads[*]")
        val roads = if (roadPath.isBlank()) listOf(root) else animeJsonPath(root, roadPath)
        return roads.mapIndexedNotNull { ri, road ->
            val eps = animeJsonPath(road, c.optString("episodesPath", "$.episodes[*]")).mapIndexedNotNull { ei, ep ->
                val path = c.optString("episodeUrlPath", "$.url")
                val rawUrl = if(path.isBlank()) "" else pathText(ep,path)
                if(rawUrl.isBlank() && c.optJSONObject("episodePage") == null) return@mapIndexedNotNull null
                AnimeEpisode(pathText(ep, c.optString("episodeNamePath", "$.name")).ifBlank { "第${ei+1}集" },
                    episodeUrl(rawUrl,ri,ei))
            }
            val namePath = c.optString("roadNamePath", "$.name")
            if (eps.isEmpty()) null else AnimeRoad((if(namePath.isBlank()) "" else pathText(road,namePath)).ifBlank { "播放线路${ri+1}" },eps)
        }
    }
    private fun html(raw: String): Node = jsoupToW3CDocument(Jsoup.parse(raw))
    private fun xpath(node: Node, expression: String, queries: MutableMap<String, javax.xml.xpath.XPathExpression>): List<Node> {
        // xpath_selector 3.0.2 的空表达式与裸 // 没有 selector step，返回当前节点。
        // 官方 XY 的 searchResult 为空，取 searchList 当前 a；aafun 用 // 表示单线路。
        // 不改写原 JSON，也不能扩成全部后代而造成串线或重复剧集。
        if(expression.isBlank() || expression.trim() == "//") return listOf(if(node is Document) node.documentElement else node)
        // Dart xpath_selector 的 // 与 /（含联合表达式 | 后的每个分支，如 ezdmw 的 /self::*）均相对当前节点；
        // JAXP 中要显式加 .，否则会越过线路边界或从文档根求值。
        val normalized = animeXPath(expression)
        val query = normalizeRelativeXPath(normalized, node is Document)
        // 同一个列表不为每个结果反复建立工厂和编译表达式；缓存只属于本次解析，线程间不共享 JAXP 对象。
        val compiled = queries.getOrPut(query) { XPathFactory.newInstance().newXPath().compile(query) }
        val nodes = compiled.evaluate(node, XPathConstants.NODESET) as NodeList
        return (0 until nodes.length).map(nodes::item)
    }
}

private val threadLocalDomBuilder = ThreadLocal.withInitial<DocumentBuilder> {
    DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
    }.newDocumentBuilder()
}

/**
 * 将 Jsoup HTML 文档直接转换为 W3C DOM，避免调用 Jsoup `W3CDom.fromJsoup`：
 * Android 系统的 Apache Harmony `DocumentImpl.setUserData()` 会因 `NodeImpl.document == null`
 * 抛出 NullPointerException，导致全部 XPath 番剧源在真机崩溃。
 */
internal fun jsoupToW3CDocument(
    jsoupDoc: org.jsoup.nodes.Document,
    documentFactory: () -> Document = { requireNotNull(threadLocalDomBuilder.get()).newDocument() },
): Document {
    val doc = documentFactory()
    val rootEl = jsoupDoc.children().firstOrNull() ?: return doc
    appendJsoupElement(doc, doc, rootEl)
    return doc
}

private fun appendJsoupElement(doc: Document, parent: Node, source: org.jsoup.nodes.Element) {
    val tag = sanitizeXmlName(source.tagName()) ?: return
    val element: Element = try {
        doc.createElement(tag)
    } catch (_: Exception) {
        return
    }
    for (attr in source.attributes()) {
        val key = sanitizeXmlName(attr.key) ?: continue
        try {
            element.setAttribute(key, stripInvalidXmlChars(attr.value))
        } catch (_: Exception) {
            // 忽略畸形网页中的非法 XML 属性名（如 Vue/Alpine 的 @click、:class 等）
        }
    }
    parent.appendChild(element)
    for (child in source.childNodes()) {
        when (child) {
            is org.jsoup.nodes.Element -> appendJsoupElement(doc, element, child)
            is org.jsoup.nodes.TextNode -> {
                val text = stripInvalidXmlChars(child.wholeText)
                if (text.isNotEmpty()) element.appendChild(doc.createTextNode(text))
            }
            is org.jsoup.nodes.DataNode -> {
                val text = stripInvalidXmlChars(child.wholeData)
                if (text.isNotEmpty()) element.appendChild(doc.createTextNode(text))
            }
        }
    }
}

private fun isXmlNameStartChar(c: Char): Boolean =
    c in 'A'..'Z' || c in 'a'..'z' || c == '_' || c.code >= 0xC0

private fun isXmlNameChar(c: Char): Boolean =
    isXmlNameStartChar(c) || c in '0'..'9' || c == '-' || c == '.'

private fun sanitizeXmlName(raw: String): String? {
    if (raw.isEmpty()) return null
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || !isXmlNameStartChar(trimmed[0])) return null
    var allValid = true
    for (i in 1 until trimmed.length) {
        if (!isXmlNameChar(trimmed[i])) {
            allValid = false
            break
        }
    }
    if (allValid) return trimmed
    val sb = StringBuilder(trimmed.length)
    sb.append(trimmed[0])
    for (i in 1 until trimmed.length) {
        val c = trimmed[i]
        if (isXmlNameChar(c)) sb.append(c)
    }
    return sb.toString().takeIf { it.isNotEmpty() }
}

private fun stripInvalidXmlChars(raw: String): String {
    var clean = true
    for (c in raw) {
        val code = c.code
        if ((code < 0x20 && code != 0x09 && code != 0x0A && code != 0x0D) || code == 0xFFFE || code == 0xFFFF) {
            clean = false
            break
        }
    }
    if (clean) return raw
    val sb = StringBuilder(raw.length)
    for (c in raw) {
        val code = c.code
        if ((code >= 0x20 || code == 0x09 || code == 0x0A || code == 0x0D) && code != 0xFFFE && code != 0xFFFF) {
            sb.append(c)
        }
    }
    return sb.toString()
}

/** 对非 Document 上下文节点，将顶层联合表达式 `|` 各分支的前导 `/`、`//` 规范为相对路径 `./`、`.//`。 */
internal fun normalizeRelativeXPath(expression: String, isDocument: Boolean): String {
    if (isDocument) return expression
    val parts = mutableListOf<String>()
    var start = 0
    var quote: Char? = null
    var bracketDepth = 0
    var parenDepth = 0
    for (i in expression.indices) {
        val c = expression[i]
        if (quote != null) {
            if (c == quote) quote = null
            continue
        }
        when (c) {
            '\'', '"' -> quote = c
            '[' -> bracketDepth++
            ']' -> if (bracketDepth > 0) bracketDepth--
            '(' -> parenDepth++
            ')' -> if (parenDepth > 0) parenDepth--
            '|' -> if (bracketDepth == 0 && parenDepth == 0) {
                parts += expression.substring(start, i)
                start = i + 1
            }
        }
    }
    parts += expression.substring(start)
    return parts.joinToString(" | ") { branch ->
        val trimmed = branch.trim()
        when {
            trimmed.startsWith("//") -> ".$trimmed"
            trimmed.startsWith("/") -> ".$trimmed"
            else -> trimmed
        }
    }
}
