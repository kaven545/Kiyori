package com.kiyori.runtime.player

import android.content.Context
import android.net.Uri
import com.kiyori.platform.bilibili.BangumiApi
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal data class PlayerCompanionState(
    val requestId: String? = null,
    val source: String = "",
    val entries: List<PlayerDanmakuEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val delaySeconds: Double = 0.0,
    val episodes: List<PlayerDanmakuEpisode> = emptyList(),
)

/** PlayerSession 持有的附加资源生命周期，不创建另一个播放会话。 */
internal class PlayerCompanions(private val context: Context, private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(PlayerCompanionState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var revision = 0L
    private var cid: Long? = null
    private var anime: Pair<Long,Int>? = null
    private val client by lazy {
        OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(25, TimeUnit.SECONDS).build()
    }

    fun open(request: PlayerMediaRequest) {
        close()
        cid = request.bilibiliCid
        anime = request.animeSubjectId?.let { subject -> request.animeEpisodeNumber?.let { subject to it } }
        mutable.value = PlayerCompanionState(requestId = request.requestId)
        if (cid != null && PlayerSettingsStore.getInstance(context).current.danmaku.enabled) loadBilibili()
        if (anime != null && PlayerSettingsStore.getInstance(context).current.danmaku.enabled) loadAnime()
    }

    fun close() { revision++; job?.cancel(); job = null; cid = null; anime = null; mutable.value = PlayerCompanionState() }
    fun loadAnime(refresh: Boolean = false) {
        val (subject,number) = anime ?: return
        val settings = PlayerSettingsStore.getInstance(context).current.danmaku
        val server = settings.server.ifBlank { "https://api.dandanplay.net" }
        load("弹弹Play · 第${number}集") {
            val cache = java.io.File(context.cacheDir,"player-anime-danmaku").apply { mkdirs() }
            val identity = "$server\u0000$subject\u0000$number\u0000${settings.chConvert}"
            val name = java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }
            val file = java.io.File(cache,"$name.json")
            if(file.isFile && !refresh) {
                require(file.length() <= 16*1024*1024) { "弹幕缓存超过大小限制" }
                parsePlayerDanmaku(file.readText(Charsets.UTF_8))
            } else {
                val mapping = JSONObject(fetch(validatedUrl(server).newBuilder().addPathSegments("api/v2/bangumi/bgmtv/$subject").build().toString()))
                val id = resolvePlayerAnimeDanmakuEpisode(mapping,number)
                val raw = fetch(validatedUrl(server).newBuilder().addPathSegments("api/v2/comment/$id")
                    .addQueryParameter("withRelated","true").addQueryParameter("chConvert",settings.chConvert.toString()).build().toString())
                val entries = parsePlayerDanmaku(raw)
                // 缓存只保留数据，播放和手动选择仍归本 owner；以原身份和转换模式隔离。
                val temporary = java.io.File(cache,"$name-${java.util.UUID.randomUUID()}.tmp")
                try { temporary.writeText(raw,Charsets.UTF_8); check(temporary.renameTo(file)) { "弹幕缓存保存失败" } }
                finally { temporary.delete() }
                val files = cache.listFiles().orEmpty().filter { it.extension == "json" }.sortedByDescending { it.lastModified() }
                var total = 0L
                files.forEachIndexed { index,cached -> total += cached.length(); if(index >= 100 || total > 128L*1024*1024) cached.delete() }
                entries
            }
        }
    }
    fun clear() { revision++; job?.cancel(); mutable.value = mutable.value.copy(entries = emptyList(), source = "", error = null, loading = false) }
    fun setDelay(value: Double) { require(value.isFinite() && value in -600.0..600.0); mutable.value = mutable.value.copy(delaySeconds = value) }
    fun addLocal(text: String,seconds: Double,color: Int = 0xffffff) {
        require(text.isNotBlank() && text.length <= 100 && seconds.isFinite() && seconds >= 0) { "弹幕需要 1–100 字符及有效播放位置" }
        val current = mutable.value
        require(current.requestId != null && current.entries.size < 200_000) { "当前无法添加弹幕" }
        mutable.value = current.copy(entries = (current.entries + PlayerDanmakuEntry(seconds,4,color,text.trim())).sortedBy { it.seconds })
    }
    fun loadBilibili() {
        val id = cid ?: return
        load("哔哩哔哩原声弹幕") { parsePlayerDanmaku(BangumiApi.getInstance(context).danmaku(id)) }
    }

    fun importFile(requestId: String, uri: Uri, name: String) {
        if (mutable.value.requestId != requestId) return
        load(name) {
            val bytes = requireNotNull(context.contentResolver.openInputStream(uri)) { "无法打开弹幕文件" }.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    ensureActiveCoroutine()
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= 16 * 1024 * 1024) { "弹幕文件超过 16 MB 限制" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            parsePlayerDanmaku(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
        }
    }

    fun loadUrl(url: String) = load("网络弹幕") { parsePlayerDanmaku(fetch(url)) }
    suspend fun subtitleText(url: String): String = fetch(url)

    fun search(server: String, keyword: String) {
        require(keyword.isNotBlank())
        val base = validatedUrl(server).newBuilder().addPathSegments("api/v2/search/episodes")
            .addQueryParameter("anime", keyword.trim()).addQueryParameter("v2","true").build()
        launch {
            val json = JSONObject(fetch(base.toString()))
            require(json.optBoolean("success", true)) { "弹幕搜索失败" }
            val animes = json.optJSONArray("animes")
            val episodes = buildList {
                require((animes?.length() ?: 0) <= 500) { "搜索结果过多，请使用更准确的名称" }
                if (animes != null) for (i in 0 until animes.length()) {
                    val anime = animes.getJSONObject(i)
                    val animeId = anime.optLong("animeId")
                    val full = if(animeId > 0) JSONObject(fetch(validatedUrl(server).newBuilder().addPathSegments("api/v2/bangumi/$animeId").build().toString())) else null
                    require(full?.optBoolean("success",true) != false) { "完整弹幕剧集列表读取失败" }
                    val list = if(full != null) requireNotNull(full.optJSONObject("bangumi")?.optJSONArray("episodes")) { "服务缺少完整剧集列表" } else anime.optJSONArray("episodes") ?: continue
                    for (j in 0 until list.length()) {
                        val ep = list.getJSONObject(j)
                        val id = ep.optLong("episodeId")
                        require(size < 2000) { "搜索结果过多，请使用更准确的名称" }
                        if (id > 0) add(PlayerDanmakuEpisode(id, "${anime.optString("animeTitle")} · ${ep.optString("episodeTitle")}"))
                    }
                }
            }
            mutable.value.copy(episodes = episodes, loading = false, error = if (episodes.isEmpty()) "没有找到匹配剧集" else null)
        }
    }

    fun loadEpisode(server: String, episode: PlayerDanmakuEpisode) = load(episode.title) {
        val url = validatedUrl(server).newBuilder().addPathSegments("api/v2/comment/${episode.id}")
            .addQueryParameter("withRelated", "true").addQueryParameter("chConvert",PlayerSettingsStore.getInstance(context).current.danmaku.chConvert.toString()).build()
        parsePlayerDanmaku(fetch(url.toString()))
    }

    private fun load(source: String, operation: suspend () -> List<PlayerDanmakuEntry>) = launch {
        val entries = operation()
        mutable.value.copy(source = source, entries = entries, loading = false,
            error = if (entries.isEmpty()) "该来源没有可显示的普通弹幕" else null)
    }

    private fun launch(operation: suspend () -> PlayerCompanionState) {
        job?.cancel()
        val token = ++revision
        mutable.value = mutable.value.copy(loading = true, error = null)
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { operation() }
                if (token == revision) mutable.value = result.copy(delaySeconds = mutable.value.delaySeconds)
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (token == revision) mutable.value = mutable.value.copy(loading = false,
                    error = if (error is IllegalArgumentException) error.message else "弹幕读取失败，请检查文件、服务地址或网络后重试")
            }
        }
    }

    private suspend fun fetch(raw: String): String {
        val url = validatedUrl(raw)
        val request = Request.Builder().url(url)
        if(url.host == "api.dandanplay.net") {
            val credentials = requireNotNull(PlayerSettingsStore.getInstance(context).danmakuCredentials()) { "弹弹Play 官方服务需要本应用的 AppId / AppSecret，请在弹幕来源保存，或配置兼容服务器" }
            val timestamp = System.currentTimeMillis()/1000
            request.header("X-AppId",credentials.first).header("X-Timestamp",timestamp.toString())
                .header("X-Signature",playerDanmakuSignature(credentials.first,credentials.second,url.encodedPath,timestamp))
        }
        val call = client.newCall(request.build())
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    if (continuation.isActive) continuation.resumeWith(Result.failure(e))
                }
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val result = runCatching { response.use {
                        require(it.isSuccessful) { "弹幕服务请求失败（HTTP ${it.code}）" }
                        val body = requireNotNull(it.body)
                        require(!body.source().request(16L * 1024 * 1024 + 1)) { "弹幕响应超过 16 MB 限制" }
                        body.string()
                    } }
                    if (continuation.isActive) continuation.resumeWith(result)
                }
            })
        }
    }

    private fun validatedUrl(raw: String) = raw.trim().toHttpUrl().also {
        require(it.isHttps && it.username.isEmpty() && it.password.isEmpty()) { "请输入不含账号密码的 HTTPS 地址" }
    }
    private suspend fun ensureActiveCoroutine() = currentCoroutineContext().ensureActive()
}
