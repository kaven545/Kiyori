package com.kiyori.platform.bilibili

import android.content.Context
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

internal const val BANGUMI_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/** 只向固定官方 API 发送产品账号；CDN 播放不携带账号 Cookie。 */
internal class BangumiApi(
    private val cookie: suspend () -> String,
    private val client: OkHttpClient = OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).callTimeout(20, TimeUnit.SECONDS).build(),
) {
    private val keyMutex = Mutex()
    private var key = ""
    private var keyTime = 0L
    private var buvid = ""

    suspend fun resolveLink(text: String): BangumiReference {
        return parseBangumiReference(expandLink(text)) ?: throw BangumiException("该链接不是番剧，请输入 ss / ep 链接")
    }

    suspend fun expandLink(text: String): String {
        val shortHosts = setOf("b23.tv", "bili2233.cn", "acg.tv")
        val shortWithScheme =
            Regex("https?://(?:b23\\.tv|bili2233\\.cn|acg\\.tv)/[A-Za-z0-9_-]+", RegexOption.IGNORE_CASE)
                .find(text)
                ?.value
        val short =
            shortWithScheme ?: Regex(
                "(?:^|[\\s【】\\[\\]()（）:：])((?:b23\\.tv|bili2233\\.cn|acg\\.tv)/[A-Za-z0-9_-]+)",
                RegexOption.IGNORE_CASE,
            ).find(text)?.groupValues?.get(1)?.let { "https://$it" }
        if (short == null) return text.trim()
        // 短链先展开，避免随机短码碰巧含 ep/ss 号；全程不发送产品账号 Cookie。
        var url = short.toHttpUrl()
        repeat(4) {
            if (url.host !in shortHosts) return url.toString()
            val next = suspendCancellableCoroutine<HttpUrl> { continuation ->
                val call = client.newCall(Request.Builder().url(url).header("User-Agent", BANGUMI_UA).build())
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) continuation.resumeWithException(BangumiException("短链展开失败，请重试"))
                    }
                    override fun onResponse(call: Call, response: Response) {
                        val result = runCatching { response.use {
                            if (it.code !in setOf(301, 302, 303, 307, 308)) throw BangumiException("短链未返回有效的跳转地址")
                            val target = it.header("Location")?.let(url::resolve) ?: throw BangumiException("短链跳转地址无效")
                            val isTrustedBiliHost =
                                target.host in shortHosts || target.host == "bilibili.com" || target.host.endsWith(".bilibili.com")
                            if (target.scheme !in setOf("https", "http") || !isTrustedBiliHost ||
                                target.username.isNotEmpty() || target.password.isNotEmpty() || target.port !in setOf(80, 443)) throw BangumiException("短链跳转到不支持的网站")
                            target
                        } }
                        if (continuation.isActive) result.fold({ continuation.resume(it) }, { continuation.resumeWithException(it) })
                    }
                })
            }
            url = next
        }
        throw BangumiException("短链跳转次数过多")
    }

    suspend fun recommend(page: Int): BangumiPage = indexPage(mapOf(
        "st" to "1", "order" to "3", "sort" to "0", "season_type" to "1", "type" to "1", "pagesize" to "20", "page" to "$page",
    ) + listOf("season_version", "spoken_language_type", "area", "is_finish", "copyright", "season_status", "season_month", "year", "style_id")
        .associateWith { "-1" })

    suspend fun index(page: Int, filters: Map<String, String>) = indexPage(filters + mapOf(
        "season_type" to "1", "type" to "0", "pagesize" to "21", "page" to "$page"))
    private suspend fun indexPage(params: Map<String, String>): BangumiPage {
        val data = get("/pgc/season/index/result", params).getJSONObject("data")
        return BangumiPage(data.optJSONArray("list").objects().map(::parseBangumiCard).filter { it.id > 0 }, data.optInt("has_next") != 0)
    }
    suspend fun conditions(): List<BangumiFilter> {
        val data = get("/pgc/season/index/condition", mapOf("season_type" to "1", "type" to "0")).getJSONObject("data")
        return listOf(BangumiFilter("order", "排序", data.optJSONArray("order").objects().map { it.text("field") to it.text("name") })) +
            data.optJSONArray("filter").objects().map { filter -> BangumiFilter(filter.text("field"), filter.text("name"),
                filter.optJSONArray("values").objects().map { it.text("keyword") to it.text("name") }.filter { it.first.isNotBlank() }) }
    }
    suspend fun search(keyword: String, page: Int): BangumiPage {
        require(keyword.isNotBlank())
        val data = signed("/x/web-interface/wbi/search/type", mapOf("search_type" to "media_bangumi", "keyword" to keyword,
            "page" to "$page", "page_size" to "20", "platform" to "pc")).getJSONObject("data")
        return BangumiPage(data.optJSONArray("result").objects().map(::parseBangumiCard).filter { it.id > 0 }, page * 20 < data.optInt("numResults"))
    }
    suspend fun season(id: Long, episode: Boolean = false): BangumiSeason {
        require(id > 0)
        return parseBangumiSeason(get("/pgc/view/web/season", mapOf((if (episode) "ep_id" else "season_id") to "$id")).getJSONObject("result"))
    }
    suspend fun timeline(): List<BangumiDay> {
        val days = listOf(1, 4).flatMap { type ->
            get("/pgc/web/timeline", mapOf("types" to "$type", "before" to "6", "after" to "6")).optJSONArray("result").objects().map { day ->
                BangumiDay(day.text("date"), day.optInt("day_of_week"), day.optInt("is_today") == 1,
                    day.optJSONArray("episodes").objects().map { ep -> parseBangumiCard(ep).copy(
                        subtitle = ep.text("pub_index"), corner = ep.text("pub_time"),
                        badge = if (ep.optInt("follow") == 1) "已追番" else "", episodeId = ep.optLong("episode_id")) })
            }
        }
        return days.groupBy { it.date }.values.map { group -> group.first().copy(today = group.any { it.today },
            items = group.flatMap { it.items }.distinctBy { it.id to it.episodeId }) }
    }
    suspend fun playback(ep: BangumiEpisode, qn: Int = 80): BangumiPlayback {
        val result = signed("/pgc/player/web/v2/playurl", mapOf("ep_id" to "${ep.id}", "cid" to "${ep.cid}",
            "qn" to "$qn", "fnval" to "4048", "fnver" to "0", "fourk" to "1", "web_location" to "1315873"))
            .getJSONObject("result")
        return parseBangumiPlayback(result.optJSONObject("video_info") ?: throw BangumiException("此番剧当前不可播放，请检查账号权限或地区限制"))
    }
    internal suspend fun signed(path: String, params: Map<String, String>): JSONObject {
        val mixin = keyMutex.withLock {
            val now = System.currentTimeMillis() / 1000
            if (key.isBlank() || now < keyTime || now - keyTime >= 21600 || (now + 28800) / 86400 != (keyTime + 28800) / 86400) {
                val img = get("/x/web-interface/nav", allowLoggedOut = true).getJSONObject("data").getJSONObject("wbi_img")
                key = bangumiMixinKey(img.getString("img_url"), img.getString("sub_url"))
                keyTime = now
            }
            if (buvid.isBlank()) {
                val data = get("/x/frontend/finger/spi").getJSONObject("data")
                val value = data.getString("b_3")
                if (!value.matches(Regex("[A-Za-z0-9-]{1,128}"))) throw BangumiException("无法获取有效的浏览会话")
                buvid = value
            }
            key
        }
        return get(path, bangumiWbiParameters(params, mixin, System.currentTimeMillis() / 1000))
    }
    internal suspend fun get(path: String, params: Map<String, String> = emptyMap(), allowLoggedOut: Boolean = false): JSONObject {
        require(path.startsWith('/') && !path.contains('?') && !path.contains('#'))
        val url = "https://api.bilibili.com$path".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> url.addQueryParameter(k, v) }
        val accountCookie = cookie()
        val header = bangumiRequestCookie(accountCookie, buvid)
        val request = Request.Builder().url(url.build()).header("User-Agent", BANGUMI_UA).header("Referer", "https://www.bilibili.com/")
            .apply { if (header.isNotEmpty()) header("Cookie", header) }.build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(BangumiException("网络请求失败，请检查网络或应用代理"))
                }
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use {
                        if (!it.isSuccessful) throw BangumiException("哔哩哔哩请求失败（HTTP ${it.code}）")
                        val source = it.body.source()
                        if (source.request(4_194_305)) throw BangumiException("服务响应超过大小限制")
                        val json = JSONObject(source.readUtf8())
                        when (val code = json.getInt("code")) {
                            0 -> Unit
                            -101 -> if (!allowLoggedOut) throw BangumiException("登录已失效，请在设置 → 我的账号重新登录")
                            -352, -412 -> throw BangumiException("哔哩哔哩要求验证或暂时限制了请求，请在浏览器完成验证后重试")
                            else -> throw BangumiException("哔哩哔哩返回错误（$code），请检查账号权限、地区限制或稍后重试", apiCode = code)
                        }
                        json
                    } }
                    if (continuation.isActive) result.fold({ continuation.resume(it) }, {
                        continuation.resumeWithException(if (it is BangumiException) it else BangumiException("服务响应无法解析"))
                    })
                }
            })
        }
    }

    /** 字幕由 API 返回的白名单 CDN 提供，禁止附带产品 Cookie 或跟随重定向。 */
    suspend fun subtitleBody(raw: String): JSONObject = JSONObject(publicResourceText(raw))

    suspend fun danmaku(cid: Long): String {
        require(cid > 0)
        return publicResourceText("https://comment.bilibili.com/$cid.xml").also {
            if (!it.trimStart().startsWith("<?xml") && !it.trimStart().startsWith("<i>"))
                throw BangumiException("弹幕响应不是有效的 XML 快照")
        }
    }

    private suspend fun publicResourceText(raw: String): String {
        val url = bangumiCover(raw).toHttpUrl()
        require(url.scheme == "https" && url.username.isEmpty() && url.password.isEmpty() && url.port == 443 &&
            listOf("hdslb.com", "bilibili.com").any { url.host == it || url.host.endsWith(".$it") })
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(Request.Builder().url(url).header("User-Agent", BANGUMI_UA).build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(BangumiException("附加资源下载失败，请重试"))
                }
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use {
                        if (!it.isSuccessful) throw BangumiException("附加资源请求失败（HTTP ${it.code}）")
                        val source = it.body.source()
                        if (source.request(4_194_305)) throw BangumiException("附加资源超过 4 MB 大小限制")
                        decodeBiliPublicResource(source.readByteArray(), it.header("Content-Encoding").orEmpty())
                    } }
                    if (continuation.isActive) result.fold({ continuation.resume(it) }, {
                        continuation.resumeWithException(if (it is BangumiException) it else BangumiException("附加资源下载或解析失败"))
                    })
                }
            })
        }
    }
    companion object {
        @Volatile private var instance: BangumiApi? = null
        fun getInstance(context: Context): BangumiApi = instance ?: synchronized(this) {
            val repository = BilibiliAccountRepository.getInstance(context.applicationContext)
            instance ?: BangumiApi({ repository.credentialForNativeRequest()?.header.orEmpty() })
                .also { instance = it }
        }
    }
}

internal fun bangumiRequestCookie(account: String, anonymousBuvid: String): String {
    // 同名 Cookie 会使 API 与浏览器会话身份不一致；保留导入的账号会话标识。
    val hasBuvid = account.split(';').any { it.substringBefore('=').trim() == "buvid3" }
    return listOf(account, if (!hasBuvid && anonymousBuvid.isNotBlank()) "buvid3=$anonymousBuvid" else "")
        .filter(String::isNotBlank).joinToString("; ")
}

internal fun bangumiMixinKey(image: String, sub: String): String {
    val source = image.substringAfterLast('/').substringBefore('.') + sub.substringAfterLast('/').substringBefore('.')
    if (source.length != 64) throw BangumiException("WBI 密钥无效")
    val order = intArrayOf(46,47,18,2,53,8,23,32,15,50,10,31,58,3,45,35,27,43,5,49,33,9,42,19,29,28,14,39,12,38,41,13)
    return order.map { source[it] }.joinToString("")
}
internal fun bangumiWbiParameters(params: Map<String, String>, key: String, seconds: Long): Map<String, String> {
    val clean = (params + ("wts" to "$seconds")).mapValues { it.value.replace(Regex("[!'()*]"), "") }.toSortedMap()
    fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%7E", "~")
    val query = clean.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
    val hash = MessageDigest.getInstance("MD5").digest((query + key).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    return clean + ("w_rid" to hash)
}
