package com.ai.assistance.operit.core.player

import android.content.Context
import android.net.Uri
import com.kiyori.platform.bilibili.BangumiApi
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.util.concurrent.TimeUnit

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
    private val client by lazy {
        OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(25, TimeUnit.SECONDS).build()
    }

    fun open(request: PlayerMediaRequest) {
        close()
        cid = request.bilibiliCid
        mutable.value = PlayerCompanionState(requestId = request.requestId)
        if (cid != null && PlayerSettingsStore.getInstance(context).current.danmaku.enabled) loadBilibili()
    }

    fun close() { revision++; job?.cancel(); job = null; cid = null; mutable.value = PlayerCompanionState() }
    fun clear() { revision++; job?.cancel(); mutable.value = mutable.value.copy(entries = emptyList(), source = "", error = null, loading = false) }
    fun setDelay(value: Double) { require(value.isFinite() && value in -600.0..600.0); mutable.value = mutable.value.copy(delaySeconds = value) }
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
            .addQueryParameter("anime", keyword.trim()).build()
        launch {
            val json = JSONObject(fetch(base.toString()))
            require(json.optBoolean("success", true)) { "弹幕搜索失败" }
            val animes = json.optJSONArray("animes")
            val episodes = buildList {
                if (animes != null) for (i in 0 until animes.length()) {
                    val anime = animes.getJSONObject(i)
                    val list = anime.optJSONArray("episodes") ?: continue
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
            .addQueryParameter("withRelated", "true").build()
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
        val call = client.newCall(Request.Builder().url(validatedUrl(raw)).build())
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
