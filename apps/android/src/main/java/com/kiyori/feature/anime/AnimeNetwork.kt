package com.kiyori.feature.anime

import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class AnimeHttpException(
    val code: Int,
    message: String,
    val bodySnippet: String = "",
    val cfMitigated: Boolean = false,
) : IllegalStateException(message)

internal data class AnimeBatchUpdateResult(
    val updatedRules: List<AnimeRule>,
    val upToDateCount: Int,
    val notInCatalogCount: Int,
    val failures: List<String>,
)

internal fun animeNetworkFailureReason(error: IOException): String {
    val causes = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
    return when {
        causes.any { it is java.security.cert.CertificateException || it is javax.net.ssl.SSLPeerUnverifiedException } -> "TLS 证书校验失败"
        causes.any { it is java.net.SocketTimeoutException || it is java.io.InterruptedIOException } -> "连接超时"
        causes.any { it is java.net.UnknownHostException } -> "域名无法解析"
        error is javax.net.ssl.SSLHandshakeException && causes.any { it is java.io.EOFException } ->
            "TLS 握手连接被关闭，也可能由代理出站失败导致"
        error is javax.net.ssl.SSLException -> "TLS/SSL 握手失败"
        error is java.net.ConnectException -> "无法建立连接"
        else -> "网络连接失败"
    }
}

internal class AnimeNetwork(
    private val client: OkHttpClient = defaultServiceClient,
    private val bangumiAccess: () -> AnimeBangumiAccess = { AnimeBangumiAccess.DIRECT },
    private val rulesMirror: () -> AnimeRulesMirror = { AnimeRulesMirror.DIRECT },
    private val sourceClient: OkHttpClient = if (client === defaultServiceClient) defaultSourceClient else client,
) {
    constructor(client: OkHttpClient, bangumiAccess: () -> AnimeBangumiAccess) :
        this(client = client, bangumiAccess = bangumiAccess, rulesMirror = { AnimeRulesMirror.DIRECT })
    private val noRedirectServiceClient: OkHttpClient by lazy {
        client.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }
    private val noRedirectSourceClient: OkHttpClient by lazy {
        sourceClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }

    /** 解析出的地址必须返回媒体正文，不能把站点错误页或仅有后缀的失败请求当成可播放。 */
    suspend fun verifyMedia(url: String,headers: Map<String,String>): String? = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url(animeUrl(url)).apply { headers.forEach { (k,v) -> header(k,v) } }
            .header("Range","bytes=0-1023").build()
        val credentialed = headers.keys.any { it.equals("Cookie",true) || it.equals("Authorization",true) || it.equals("apikey",true) }
        val selected = if (credentialed) noRedirectSourceClient else sourceClient
        val call = selected.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call,e: IOException) { if(continuation.isActive) continuation.resumeWithException(e) }
            override fun onResponse(call: Call,response: Response) {
                val result = runCatching { response.use {
                    check(it.isSuccessful) { "媒体返回 HTTP ${it.code}" }
                    val body = it.body
                    val source=body.source(); source.request(512)
                    val sample=source.readByteArray(minOf(source.buffer.size,1024))
                    val mime=body.contentType()?.toString().orEmpty()
                    val text=sample.toString(Charsets.UTF_8).trimStart('\uFEFF',' ','\r','\n')
                    require(!text.startsWith("<!DOCTYPE html",true) && !text.startsWith("<html",true)) { "地址返回网页而非媒体" }
                    require(text.startsWith("#EXTM3U") || (text.startsWith("<?xml") || text.startsWith("<MPD")) && text.contains("MPD") ||
                        sample.size >= 8 && sample.copyOfRange(4,8).toString(Charsets.US_ASCII) in listOf("ftyp","styp") ||
                        sample.size >= 4 && sample.take(4).map { b -> b.toInt() and 255 } == listOf(0x1a,0x45,0xdf,0xa3) ||
                        mime.startsWith("video/") || mime.startsWith("audio/")) { "地址未返回媒体，可能需要站点验证" }
                    mime.takeIf(String::isNotBlank)
                } }
                if(continuation.isActive) result.fold({ continuation.resume(it) },{ continuation.resumeWithException(it) })
            }
        })
    }
    suspend fun request(spec: AnimeRuleRequest): String {
        val credentialed = animeBangumiHasCredentials(spec.headers)
        val request = Request.Builder().url(animeBangumiUrl(animeUrl(spec.url).toHttpUrl(), bangumiAccess(), credentialed))
            .header("User-Agent", ANIME_USER_AGENT)
        spec.headers.forEach { (k,v) -> request.header(k,v) }
        if(spec.method != "GET") {
            val body = if(spec.bodyType == "form") FormBody.Builder().apply {
                val j = spec.body as? JSONObject ?: error("表单 body 必须是对象")
                j.keys().forEach { key -> add(key,j.opt(key)?.toString().orEmpty()) }
            }.build() else if(spec.bodyType == "json") spec.body?.toString().orEmpty()
                .toRequestBody("application/json; charset=utf-8".toMediaType()) else ByteArray(0).toRequestBody(null)
            request.method(spec.method,body)
        }
        return execute(request.build(), useSourceClient = spec.isAnimeSource)
    }
    suspend fun execute(request: Request, useSourceClient: Boolean = false): String = suspendCancellableCoroutine { continuation ->
        // 带账号/站点 Cookie 的请求禁止自动重定向，防止自定义 Cookie 越过来源边界。
        val credentialed = request.header("Authorization") != null || request.header("Cookie") != null || request.header("apikey") != null
        val selected = when {
            useSourceClient && credentialed -> noRedirectSourceClient
            useSourceClient -> sourceClient
            credentialed -> noRedirectServiceClient
            else -> client
        }
        val call = selected.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                val reason = animeNetworkFailureReason(e)
                if(continuation.isActive) continuation.resumeWithException(IOException("番剧网络请求失败（$reason），请检查网络代理的命中策略组与节点，或在浏览器打开官网", e))
            }
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use {
                    if (!it.isSuccessful) {
                        val cfMitigated = it.header("cf-mitigated").equals("challenge", ignoreCase = true)
                        val snippet = runCatching {
                            val src = it.body.source()
                            src.request(512L * 1024)
                            val cap = minOf(src.buffer.size, 512L * 1024)
                            src.readByteArray(cap).toString(it.body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
                        }.getOrDefault("")
                        throw AnimeHttpException(it.code, "番剧服务返回 HTTP ${it.code}", snippet, cfMitigated)
                    }
                    val body = it.body
                    val source = body.source()
                    require(!source.request(8L * 1024 * 1024 + 1)) { "响应超过 8 MB 限制" }
                    // 尊重站点 charset；GBK 规则网站不能按 UTF-8 破坏条目名称。
                    source.readByteArray().toString(body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8).also { text ->
                        if (request.url.host == "api.bgmapi.com" && text.trimStart().startsWith('{')) {
                            val result = JSONObject(text)
                            check(result.optInt("code") == 0 && (result.isNull("error") || result.opt("error") == false)) {
                                "Bangumi 镜像返回接口错误，请重试或在存储设置中选择原站直连"
                            }
                        }
                    }
                } }
                if(continuation.isActive) result.fold({ continuation.resume(it) }, { continuation.resumeWithException(it) })
            }
        })
    }
    suspend fun get(url: String) = request(AnimeRuleRequest(url))
    suspend fun search(keyword: String, tag: String = "", offset: Int = 0, sort: String = "heat",year: Int = 0,minRating: Int = 0,weekday: Int = 0,
        tags: List<String> = emptyList(),months: Set<Int> = emptySet(),weekdays: Set<Int> = emptySet()): AnimeSearchPage {
        require(months.all { it in 1..12 }) { "月份需要1月至12月" }
        require(weekdays.all { it in 1..7 }) { "星期需要周一到周日" }
        val query = parseAnimeSearchQuery(keyword,tag,sort,year,minRating,weekday)
        val combinedTags = ((query.filter.optJSONArray("tag")?.let { a -> (0 until a.length()).map(a::getString) } ?: emptyList()) + tags).filter(String::isNotBlank).distinct()
        if(combinedTags.isNotEmpty()) query.filter.put("tag",JSONArray(combinedTags))
        val selectedWeekdays = query.weekdays + weekdays
        // API 日期条件是且关系；多月份先请求包围区间，再按各月并集投影，不能发送空交集。
        if(year > 0 && months.isNotEmpty()) query.filter.put("air_date",JSONArray(listOf(">=${java.time.LocalDate.of(year,months.min(),1)}","<${java.time.LocalDate.of(year,months.max(),1).plusMonths(1)}")))
        query.id?.let { return AnimeSearchPage(listOf(subject(it)),1,1) }
        val body = JSONObject().put("keyword",query.keyword).put("sort",query.sort).put("filter",query.filter)
        val j = JSONObject(request(AnimeRuleRequest("https://api.bgm.tv/v0/search/subjects?limit=24&offset=$offset",
            "POST", mapOf("User-Agent" to "Kiyori/0.1.0 (https://github.com/Kiyori-CN/Kiyori)"), "json",body)))
        val raw = j.optJSONArray("data").animeObjects()
        // v0 搜索忽略 air_weekday；按 Kazumi 的首播日期投影星期，并保留原始分页偏移。
        // 全部年份时按每页真实首播月份投影，未知日期不冒充某月份；偏移始终按原始响应推进。
        val subjects = raw.map(AnimeSubject::parse).filter {
            (selectedWeekdays.isEmpty() || it.weekday in selectedWeekdays) && (months.isEmpty() || runCatching {
                val date = java.time.LocalDate.parse(it.date)
                date.monthValue in months && (year == 0 || date.year == year)
            }.getOrDefault(false))
        }
        return AnimeSearchPage(subjects,j.optInt("total"),if(raw.isEmpty()) j.optInt("total") else offset + raw.size)
    }
    suspend fun trends(offset: Int = 0): AnimeSearchPage {
        val j = JSONObject(get("https://next.bgm.tv/p1/trending/subjects?type=2&limit=24&offset=$offset"))
        val raw = j.optJSONArray("data").animeObjects()
        val total = j.optInt("total",if(raw.size < 24) offset + raw.size else Int.MAX_VALUE)
        return AnimeSearchPage(raw.map { AnimeSubject.parse(it.getJSONObject("subject")) },total,if(raw.isEmpty()) total else offset + raw.size)
    }
    suspend fun calendar(): Map<Int,List<AnimeSubject>> {
        if (bangumiAccess() == AnimeBangumiAccess.MIRROR) {
            val days = JSONArray(get("https://api.bgmapi.com/calendar")).animeObjects()
            return (1..7).associateWith { day -> days.firstOrNull { it.optJSONObject("weekday")?.optInt("id") == day }
                ?.optJSONArray("items").animeObjects().map { AnimeSubject.parse(it).copy(weekday = day) } }
        }
        val json = JSONObject(get("https://next.bgm.tv/p1/calendar"))
        return (1..7).associateWith { day -> json.optJSONArray(day.toString()).animeObjects()
            .map { AnimeSubject.parse(it.getJSONObject("subject")).copy(weekday = day) } }
    }
    suspend fun seasonCalendar(year: Int,quarter: Int): Map<Int,List<AnimeSubject>> {
        require(quarter in 1..4)
        val start = java.time.LocalDate.of(year,(quarter-1)*3+1,1)
        val filter = JSONObject().put("type",org.json.JSONArray(listOf(2))).put("nsfw",false)
            .put("air_date",JSONArray(listOf(">=$start","<${start.plusMonths(3)}")))
        val body = JSONObject().put("keyword","").put("sort","rank").put("filter",filter)
        val subjects = mutableListOf<AnimeSubject>(); var offset = 0
        do {
            val j = JSONObject(request(AnimeRuleRequest("https://api.bgm.tv/v0/search/subjects?limit=100&offset=$offset","POST",bodyType = "json",body = body)))
            val list = j.optJSONArray("data").animeObjects(); subjects += list.map(AnimeSubject::parse)
            offset += list.size; if(list.isEmpty()) break
        } while(offset < j.optInt("total"))
        return subjects.groupBy { subject ->
            if(subject.weekday in 1..7) subject.weekday else runCatching { java.time.LocalDate.parse(subject.date).dayOfWeek.value }.getOrDefault(0)
        }
    }
    suspend fun subject(id: Long) = AnimeSubject.parse(JSONObject(get("https://api.bgm.tv/v0/subjects/$id")))
    suspend fun episode(id: Long): AnimeEpisodeInfo {
        val j = JSONObject(get("https://api.bgm.tv/v0/episodes/$id"))
        return AnimeEpisodeInfo(j.getLong("id"),j.optDouble("sort"),j.optString("name_cn").ifBlank { j.optString("name") },j.optString("desc"))
    }
    suspend fun episodeComments(id: Long) = parseAnimeEpisodeComments(get("https://next.bgm.tv/p1/episodes/$id/comments"))
    suspend fun episodes(id: Long): List<AnimeEpisodeInfo> {
        val result = mutableListOf<AnimeEpisodeInfo>()
        var offset = 0
        do {
            val j = JSONObject(get("https://api.bgm.tv/v0/episodes?subject_id=$id&type=0&limit=100&offset=$offset"))
            val page = j.optJSONArray("data").animeObjects()
            result += page.map { AnimeEpisodeInfo(it.getLong("id"),it.optDouble("sort"),
                it.optString("name_cn").ifBlank { it.optString("name") },it.optString("desc")) }
            offset += page.size
            if(page.isEmpty()) break
        } while(offset < j.optInt("total"))
        return result
    }
    suspend fun related(id: Long): List<AnimeSubject> = JSONArray(get("https://api.bgm.tv/v0/subjects/$id/subjects"))
        .animeObjects().filter { it.optInt("type") == 2 }.map(AnimeSubject::parse)
    suspend fun staff(id: Long): List<AnimeInformationItem> = JSONArray(get("https://api.bgm.tv/v0/subjects/$id/persons")).animeObjects().map {
        AnimeInformationItem(it.optString("name"),it.optString("relation"),it.optJSONObject("images")?.optString("small").orEmpty())
    }
    suspend fun characters(id: Long): List<AnimeInformationItem> = JSONArray(get("https://api.bgm.tv/v0/subjects/$id/characters")).animeObjects().map {
        AnimeInformationItem(it.optString("name"),it.optString("relation") + it.optJSONArray("actors").animeObjects().joinToString("、",prefix = " · ") { actor -> actor.optString("name") },
            it.optJSONObject("images")?.optString("small").orEmpty(),it.getLong("id"))
    }
    suspend fun character(id: Long): AnimeInformationItem {
        val j = JSONObject(get("https://api.bgm.tv/v0/characters/$id"))
        return AnimeInformationItem(j.getString("name"),j.optString("summary"),j.optJSONObject("images")?.optString("large").orEmpty(),id)
    }
    suspend fun characterComments(id: Long): List<AnimeInformationItem> =
        JSONArray(get("https://next.bgm.tv/p1/characters/$id/comments")).animeObjects().map { item ->
            val user = item.optJSONObject("user")
            AnimeInformationItem(user?.optString("nickname").orEmpty(),item.optString("content"),id = item.getLong("id"))
        }
    suspend fun comments(id: Long,offset: Int): List<AnimeInformationItem> {
        val j = JSONObject(get("https://next.bgm.tv/p1/subjects/$id/comments?limit=20&offset=$offset"))
        return j.optJSONArray("data").animeObjects().map { item ->
            val user = item.optJSONObject("user")
            AnimeInformationItem(user?.optString("nickname").orEmpty(),item.optString("comment").ifBlank { item.optString("content") })
        }
    }
    suspend fun catalog(repository: String): List<JSONObject> {
        val rawUrl = animeUrl("index.json", normalizedRepository(repository))
        val effectiveUrl = rulesMirror().rewrite(rawUrl)
        val array = JSONArray(get(effectiveUrl))
        val entries = mutableListOf<JSONObject>()
        val seen = linkedSetOf<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            val version = item.opt("version")?.toString()?.trim().orEmpty()
            if (name.isBlank() || version.isBlank()) continue
            val validVersion = runCatching { isAnimeRuleNewer(version, version); true }.getOrDefault(false)
            if (!validVersion) continue
            require(seen.add(name.lowercase())) { "仓库目录包含重复名称：$name" }
            entries += item
        }
        require(entries.size <= 500) { "仓库目录过大" }
        if (array.length() > 0 && entries.isEmpty()) error("仓库目录不包含有效规则条目")
        return entries
    }
    suspend fun repositoryRule(repository: String, name: String): AnimeRule {
        val rawUrl = normalizedRepository(repository).toHttpUrl().newBuilder().addPathSegment("$name.json").build().toString()
        val effectiveUrl = rulesMirror().rewrite(rawUrl)
        return try {
            AnimeRule.parse(JSONObject(get(effectiveUrl))).also {
                require(it.name.equals(name, true)) { "仓库返回的规则名称与请求不一致" }
            }
        } catch (e: AnimeHttpException) {
            if (e.code == 404) throw AnimeHttpException(404, "仓库中未找到规则「$name」（可能已下架或为本地自定义规则）")
            throw e
        }
    }
    /** 参考 Kazumi PluginsController：先拉取 index.json 对比版本，再 4 路并发仅下载真正有更新的规则。 */
    suspend fun updateAllRules(repository: String, installed: List<AnimeRule>): AnimeBatchUpdateResult {
        val catalogEntries = catalog(repository)
        val catalogByKey = catalogEntries.associateBy { it.getString("name").trim().lowercase() }
        var upToDate = 0
        var notInCatalog = 0
        val candidates = mutableListOf<Pair<AnimeRule, String>>()
        for (rule in installed) {
            val remote = catalogByKey[rule.key]
            if (remote == null) {
                notInCatalog++
                continue
            }
            val remoteVersion = remote.opt("version")?.toString()?.trim().orEmpty()
            val shouldUpdate = runCatching { isAnimeRuleNewer(rule.version, remoteVersion) }.getOrDefault(rule.version != remoteVersion)
            if (!shouldUpdate) {
                upToDate++
            } else {
                candidates += rule to remote.getString("name").trim()
            }
        }
        if (candidates.isEmpty()) {
            return AnimeBatchUpdateResult(emptyList(), upToDate, notInCatalog, emptyList())
        }
        val semaphore = Semaphore(4)
        val results = coroutineScope {
            candidates.map { (local, catalogName) ->
                async {
                    semaphore.withPermit {
                        try {
                            val next = repositoryRule(repository, catalogName)
                            if (isAnimeRuleNewer(local.version, next.version)) {
                                Result.success(next)
                            } else {
                                Result.success(null)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure<AnimeRule?>(IllegalStateException("${local.name}：${e.message ?: "下载失败"}", e))
                        }
                    }
                }
            }.awaitAll()
        }
        val updated = mutableListOf<AnimeRule>()
        val failures = mutableListOf<String>()
        results.forEach { res ->
            res.fold(
                onSuccess = { rule -> if (rule != null) updated += rule else upToDate++ },
                onFailure = { err -> failures += err.message ?: "未知错误" },
            )
        }
        return AnimeBatchUpdateResult(updated, upToDate, notInCatalog, failures)
    }

    companion object {
        // 进程级共享 OkHttpClient，复用连接池与调度器；
        // 元数据/仓库走 APP_SERVICES，番剧源站与媒体探针走 BROWSER（同步共享浏览器站点直连策略与 Mihomo 规则模式）。
        internal val defaultServiceClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)
                .retryOnConnectionFailure(false)
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
        }
        internal val defaultSourceClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .applyKiyoriNetworkProxy(KiyoriNetworkModule.BROWSER)
                .retryOnConnectionFailure(false)
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
        }
        internal val sharedSource: AnimeNetwork by lazy { AnimeNetwork() }
    }
}
internal fun normalizedRepository(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return KAZUMI_RULE_REPOSITORY
    val url = animeUrl(trimmed).toHttpUrl()
    require(url.query == null && url.fragment == null) { "规则仓库地址不能包含查询或片段" }
    require(!url.host.equals("github.com", ignoreCase = true)) { "请使用 raw 文件地址，不要使用 GitHub 仓库网页地址" }
    val segments = url.encodedPathSegments.toMutableList()
    while (segments.isNotEmpty() && segments.last().isEmpty()) segments.removeAt(segments.lastIndex)
    if (segments.lastOrNull().equals("index.json", ignoreCase = true)) {
        segments.removeAt(segments.lastIndex)
    }
    val path = if (segments.isEmpty()) "/" else "/${segments.joinToString("/")}/"
    val portSuffix = if ((url.scheme == "https" && url.port == 443) || (url.scheme == "http" && url.port == 80)) "" else ":${url.port}"
    return "${url.scheme}://${url.host}$portSuffix$path"
}
