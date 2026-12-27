package com.kiyori.feature.anime

import android.content.Context
import android.webkit.WebView
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserWindowCreationReason
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.player.*
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.coroutines.resume
import okhttp3.HttpUrl.Companion.toHttpUrl

internal data class AnimeResolvedMedia(
    val url: String,val headers: Map<String,String>,val mime: String? = null,
    val cookieScopeUrl: String? = null,val sourcePageUrl: String? = null,
)
internal fun animeMediaHeaders(rule: Map<String,String>,captured: Map<String,String>): Map<String,String> =
    rule.toMutableMap().apply {
        captured.forEach { (name,value) ->
            keys.filter { it.equals(name,true) }.forEach(::remove)
            put(name,value)
        }
    }

/** 解析窗口仍注册到共享 Browser Runtime；结束/取消只销毁自己创建的窗口。 */
internal class AnimeBrowserResolver(private val context: Context) {
    private val mutex = Mutex()
    suspend fun create(rule: AnimeRule,url: String,post: AnimeRuleRequest? = null,hidden: Boolean = false): StandardBrowserSessionTools.WebSession = withContext(Dispatchers.Main.immediate) {
        val tools = StandardBrowserSessionTools.getSharedInstance(context)
        val id = "anime-${UUID.randomUUID()}"
        val session = tools.createSessionOnMain(context,id,"番剧 · ${rule.name}",rule.headers["User-Agent"],
            WebSessionProfile.NORMAL,creationReason = BrowserWindowCreationReason.MANUAL_NEW_WINDOW)
        session.transientMediaResolver = hidden
        StandardBrowserSessionTools.sessions[id] = session
        tools.addSessionOrder(id)
        try {
            if(post?.method == "POST" && post.bodyType == "form") {
                // POST 不经过 navigateSessionOnMain 的远程 URL 代理门禁；发包前必须等待 WebView ProxyController 就绪。
                KiyoriNetworkProxyManager.getInstance(context).awaitStartupReconciliation()
                tools.navigateSessionOnMain(session,"about:blank")
                val form = post.body as org.json.JSONObject
                val encoded = form.keys().asSequence().joinToString("&") { key ->
                    java.net.URLEncoder.encode(key,"UTF-8") + "=" + java.net.URLEncoder.encode(form.get(key).toString(),"UTF-8")
                }
                session.webView.postUrl(animeUrl(url,rule.base),encoded.toByteArray(Charsets.UTF_8))
            } else tools.navigateSessionOnMain(session,animeUrl(url,rule.base),rule.headers)
            session
        } catch(e: Exception) {
            tools.closeSession(id)
            throw e
        }
    }
    suspend fun close(session: StandardBrowserSessionTools.WebSession) = withContext(Dispatchers.Main.immediate) {
        StandardBrowserSessionTools.getSharedInstance(context).closeSession(session.id)
        Unit
    }
    suspend fun resolve(rule: AnimeRule,url: String): AnimeResolvedMedia = mutex.withLock {
        val normalized = animeUrl(url,rule.base)
        if(isAnimeDirectMedia(normalized)) return@withLock direct(rule,normalized)
        val network = AnimeNetwork.sharedSource
        val session = create(rule,normalized,hidden = true)
        var hiddenHost: android.widget.FrameLayout? = null
        try {
            // 若用户尚未打开过主浏览器就从工具箱直接播放，先等待唯一 Mihomo 与进程级 WebView ProxyController 协调完成，
            // 确保隐藏嗅探会话的请求完整走规则模式，避免 30 秒倒计时被代理冷启动吞掉或直接静默直连。
            KiyoriNetworkProxyManager.getInstance(context).awaitStartupReconciliation()
            withContext(Dispatchers.Main.immediate) {
                val activity = com.kiyori.platform.lifecycle.KiyoriActivityLifecycle.getCurrentActivity()
                    ?: error("需要前台页面解析此播放来源")
                val root = activity.window.decorView as android.view.ViewGroup
                // WebView必须附着真实窗口才能稳定运行iframe和媒体脚本，隐藏挂载不创建系统悬浮入口。
                hiddenHost = android.widget.FrameLayout(activity).also { host ->
                    host.alpha = 0f; host.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    root.addView(host,android.view.ViewGroup.LayoutParams(1,1))
                    host.addView(session.webView,android.view.ViewGroup.LayoutParams(640,360))
                }
            }
            withTimeout(30_000) {
                // URL相同但验证后的Cookie/请求头不同，仍是新的候选；慢/坏候选不能阻塞网页继续解析。
                val inspected = mutableSetOf<Pair<String,Map<String,String>>>()
                val pending = mutableListOf<Deferred<AnimeResolvedMedia?>>()
                val permits = kotlinx.coroutines.sync.Semaphore(4)
                val visited = mutableSetOf(normalized)
                suspend fun submit(media: AnimeResolvedMedia) {
                    if(inspected.size >= 64 || !inspected.add(media.url to media.headers)) return
                    pending += async {
                        permits.acquire()
                        try {
                            withTimeoutOrNull(6_000) {
                                try { media.copy(mime = network.verifyMedia(media.url,media.headers) ?: media.mime) }
                                catch(e: CancellationException) { throw e }
                                // 异常正文可能含签名URL，不向日志传播请求凭据。
                                catch(e: Exception) { KiyoriLogger.w("AnimeResolver","候选媒体验证失败：${e.javaClass.simpleName}"); null }
                            }
                        } finally { permits.release() }
                    }
                }
                while(true) {
                    pending.filter { it.isCompleted }.forEach { candidate ->
                        candidate.await()?.let { media -> pending.forEach { it.cancel() }; return@withTimeout media }
                    }
                    pending.removeAll { it.isCompleted }
                    val found = withContext(Dispatchers.Main.immediate) {
                        check(!session.hasSslError) { "播放页证书验证失败" }
                        synchronized(session.mediaCandidates) {
                            session.mediaCandidates.filter { it.isActionableVideo && it.documentToken == session.credentialDocumentToken }
                        }
                    }
                    found.forEach { submit(AnimeResolvedMedia(it.url,
                        animeMediaHeaders(rule.headers,it.requestHeaders),it.displayMimeType,it.cookieScopeUrl,it.pageUrl)) }
                    // 观察页面 Performance Resource Timing，补捉在 XHR/fetch 中动态拉取但尚未进入 DOM 的直链/HLS。
                    val perfUrls = withContext(Dispatchers.Main.immediate) { performanceMediaUrls(session) }
                    perfUrls.forEach { submit(direct(rule, it, session.currentUrl)) }
                    // iframe播放器依赖可见布局和顶级上下文；仅沿播放页iframe继续解析，保留原页Referer。
                    val dom = withContext(Dispatchers.Main.immediate) { mediaHtml(session) }
                    animePlayerPageMediaCandidates(dom,session.currentUrl).forEach { submit(direct(rule,it,session.currentUrl)) }
                    val frame = animePlayerFrames(dom,session.currentUrl).firstOrNull { it !in visited }
                    if(frame != null && visited.size < 8) {
                        visited += frame
                        withContext(Dispatchers.Main.immediate) {
                            StandardBrowserSessionTools.getSharedInstance(context).navigateSessionOnMain(session,frame,
                                rule.headers + mapOf("Referer" to session.currentUrl))
                        }
                    }
                    if(rule.json.optBoolean("useLegacyParser")) {
                        val iframeUrls = withContext(Dispatchers.Main.immediate) { suspendCancellableCoroutine<List<String>> { continuation ->
                            session.webView.evaluateJavascript("JSON.stringify(Array.from(document.querySelectorAll('iframe')).map(x=>x.src))") { value ->
                                if(continuation.isActive) {
                                    val urls = runCatching {
                                        val decoded = org.json.JSONTokener(value).nextValue().toString()
                                        val array = org.json.JSONArray(decoded)
                                        (0 until array.length()).map { array.getString(it) }
                                    }.getOrDefault(emptyList())
                                    continuation.resume(urls)
                                }
                            }
                        } }
                        iframeUrls.firstNotNullOfOrNull(::animeLegacyMediaUrl)?.let {
                            submit(direct(rule,it,normalized))
                        }
                    }
                    delay(500)
                }
                @Suppress("UNREACHABLE_CODE") error("未发现视频")
            }
        } catch(e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw IllegalStateException("播放页 30 秒内未发现可用视频，可打开本集网页完成验证或手动嗅探",e)
        }
        finally { withContext(NonCancellable + Dispatchers.Main.immediate) {
            hiddenHost?.removeView(session.webView)
            hiddenHost?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
            close(session)
        } }
    }
    private suspend fun direct(rule: AnimeRule,url: String,page: String? = null): AnimeResolvedMedia =
        AnimeResolvedMedia(url,buildBrowserMediaCandidateHeaders(
            observedHeaders = rule.headers + if(page != null && rule.headers.keys.none { it.equals("Referer",true) }) mapOf("Referer" to page) else emptyMap(),
            appliedUserAgent = rule.headers.getValue("User-Agent"),cookie = cookies(url)),cookieScopeUrl = url,sourcePageUrl = page)
    suspend fun cookies(url: String): String = withContext(Dispatchers.Main.immediate) {
        android.webkit.CookieManager.getInstance().getCookie(url).orEmpty()
    }
    private suspend fun mediaHtml(session: StandardBrowserSessionTools.WebSession): String = withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation -> session.webView.evaluateJavascript("document.documentElement.outerHTML") { value ->
            if(continuation.isActive) try {
                continuation.resume(org.json.JSONTokener(value).nextValue().toString())
            } catch(e: Exception) { continuation.resumeWith(Result.failure(e)) }
        } }
    }
    // 只给验证窗口加同页返回上限；媒体解析仍读取原 DOM。JSON 响应只取明确标注的正文。
    suspend fun html(session: StandardBrowserSessionTools.WebSession): String {
        val script = """
        (function() {
            if (!document.documentElement) return null;
            var json = /^(application\/json|application\/[^;]+\+json)$/i.test(document.contentType);
            var text = json && document.body ? document.body.textContent : document.documentElement.outerHTML;
            if (text.length > $ANIME_VERIFICATION_MAX_BYTES ||
                new Blob([text]).size > $ANIME_VERIFICATION_MAX_BYTES) return false;
            return text;
        })()
        """.trimIndent()
        val encoded = withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<String?> { continuation ->
                session.webView.evaluateJavascript(script) { value ->
                    if (continuation.isActive) continuation.resume(value)
                }
            }
        }
        return withContext(animeRuleParsingDispatcher) {
            check(encoded != "false") { "验证页面超过 8 MiB 限制" }
            require(encoded != null && encoded.startsWith('"')) { "无法读取当前站点页面" }
            org.json.JSONTokener(encoded).nextValue() as String
        }
    }
    private suspend fun performanceMediaUrls(session: StandardBrowserSessionTools.WebSession): List<String> =
        suspendCancellableCoroutine { continuation ->
            session.webView.evaluateJavascript(
                "JSON.stringify((window.performance&&performance.getEntriesByType?performance.getEntriesByType('resource').map(function(e){return e.name;}):[]))"
            ) { value ->
                if (continuation.isActive) {
                    val urls = runCatching {
                        val decoded = org.json.JSONTokener(value).nextValue().toString()
                        val array = org.json.JSONArray(decoded)
                        (0 until array.length()).map { array.getString(it) }
                            .filter { raw -> runCatching { animeUrl(raw); isAnimeDirectMedia(raw) }.getOrDefault(false) }
                    }.getOrDefault(emptyList())
                    continuation.resume(urls)
                }
            }
        }
}
internal fun isAnimeDirectMedia(url: String): Boolean = java.net.URI(url).path.orEmpty()
    .lowercase().let { it.endsWith(".m3u8") || it.endsWith(".mp4") || it.endsWith(".mkv") || it.endsWith(".webm") || it.endsWith(".mpd") }

/** 只观察 PlayerSession 的实际播放事实；Activity 覆盖番剧 UI 后仍能保存进度。 */
internal class AnimePlayback private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val player = PlayerSession.getInstance(context)
    private val repository = AnimeRepository.getInstance(context)
    val resolver = AnimeBrowserResolver(context)
    private val identities = mutableMapOf<String,AnimeHistoryEntry>()
    private val resumed = mutableSetOf<String>()
    fun currentIdentity(): AnimeHistoryEntry? = player.state.value.request?.requestId?.let { identities[it] }
    fun selectEpisode(index: Int): Boolean {
        val current = currentIdentity() ?: return false
        val target = player.queueItems().indexOfFirst { request -> identities[request.requestId]?.let { entry ->
            entry.subject.id == current.subject.id && entry.rule == current.rule && entry.source == current.source && entry.road == current.road && entry.episode == index
        } == true }
        if(target < 0) return false
        player.playQueueItem(target); return true
    }
    init {
        scope.launch {
            var lastRequest = ""
            var lastPosition = -1.0
            var lastPaused = false
            var lastActual: Pair<String,AnimeHistoryEntry>? = null
            suspend fun save(entry: AnimeHistoryEntry) {
                try { repository.history(entry) }
                catch(e: CancellationException) { throw e }
                catch(e: Exception) { KiyoriLogger.e("AnimePlayback","保存番剧进度失败",e) }
            }
            player.state.collect { state ->
                val request = state.request
                // 切集/关闭前补写最后一次真实进度，避免不足 5 秒的尾段被节流丢失。
                lastActual?.takeIf { it.first != request?.requestId }?.let { save(it.second); lastActual = null }
                val identity = request?.requestId?.let { identities[it] }
                if(identity != null && !state.loading && !state.seeking && state.pendingSeekTargetSeconds == null && state.error == null && state.durationSeconds > 0) {
                    if(resumed.add(request.requestId) && identity.position > 0 && identity.position < state.durationSeconds - 10) {
                        player.seekTo(identity.position)
                        return@collect
                    }
                    val actual = identity.copy(position = state.positionSeconds,duration = state.durationSeconds)
                    lastActual = request.requestId to actual
                    if(lastRequest != request.requestId || kotlin.math.abs(lastPosition-state.positionSeconds) >= 5 || state.paused != lastPaused) {
                        lastRequest = request.requestId; lastPosition = state.positionSeconds
                        lastPaused = state.paused
                        save(actual)
                    }
                }
            }
        }
    }
    suspend fun play(subject: AnimeSubject,rule: AnimeRule,source: String,roadIndex: Int,road: AnimeRoad,index: Int,resume: Double = 0.0) {
        require(index in road.episodes.indices)
        val group = UUID.randomUUID().toString()
        val pending = mutableMapOf<String,AnimeHistoryEntry>()
        val queue = road.episodes.mapIndexed { ei,ep ->
            val id = "anime-$group-$ei"
            pending[id] = AnimeHistoryEntry(subject,rule.key,source,roadIndex,ei,ep.name,if(ei == index) resume else 0.0)
            val base = PlayerMediaRequest(id,ep.url,"${subject.name} · ${ep.name}",source = PlayerMediaSource.ANIME,
                headers = rule.headers,persistPlaybackHistory = false,originalSource = ep.url,originalSourceType = "kazumi",filterHlsAds = rule.json.optBoolean("adBlocker"),
                animeSubjectId = subject.id.takeIf { !subject.isSourceSubject },animeEpisodeNumber = (ei+1).takeIf { !subject.isSourceSubject })
            base.copy(resolveForPlayback = {
                val media = resolver.resolve(rule,ep.url)
                base.copy(uri = media.url,headers = media.headers,downloadMimeType = media.mime,
                    cookieScopeUrl = media.cookieScopeUrl,sourcePageUrl = media.sourcePageUrl)
            })
        }.toMutableList()
        val initialResolver = requireNotNull(queue[index].resolveForPlayback)
        queue[index] = initialResolver.invoke().copy(resolveForPlayback = initialResolver)
        withContext(Dispatchers.Main.immediate) {
            identities.clear(); identities.putAll(pending); resumed.clear()
            player.openQueue(queue,index,PlayerPresentation.FULLSCREEN_PLAYER)
            player.requestFullscreenActivityLaunchWhenReady()
        }
    }
    suspend fun download(subject: AnimeSubject,rule: AnimeRule,source: String,roadIndex: Int,road: AnimeRoad,index: Int): String {
        val episode = road.episodes[index]
        val media = resolver.resolve(rule,episode.url)
        val id = withContext(Dispatchers.IO) {
            val safe = "${subject.name}_${episode.name}".replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"),"_").take(180)
            val hls = java.net.URI(media.url).path.orEmpty().endsWith(".m3u8",true)
            BrowserDownloadManager.getInstance(context).startHttpDownload("anime:${subject.id}",media.url,
                "$safe.${if(hls) "m3u8" else "mp4"}",media.mime,media.headers,filterM3u8Ads = rule.json.optBoolean("adBlocker")).id
        }
        // 创建任务之后即使页面取消也保存集数身份，不能留下成功下载却无法归属的任务。
        withContext(NonCancellable) { repository.associateDownload(id,AnimeHistoryEntry(subject,rule.key,source,roadIndex,index,episode.name)) }
        return id
    }
    suspend fun playDownload(taskId: String) {
        val state = repository.state.value
        val identity = requireNotNull(state.downloads[taskId]) { "此旧下载没有集数关联，可使用打开文件" }
        val manager = BrowserDownloadManager.getInstance(context)
        val initialUri = requireNotNull(manager.completedDownloadUri(taskId)) { "下载未完成或离线文件已不存在" }
        val group = state.downloads.filter { (_,entry) -> entry.subject.id == identity.subject.id && entry.rule == identity.rule &&
            entry.source == identity.source && entry.road == identity.road }.entries
            .sortedWith(compareBy({ it.value.episode },{ it.key }))
        val playable = group.mapNotNull { (id,entry) ->
            val uri = if(id == taskId) initialUri else manager.completedDownloadUri(id) ?: return@mapNotNull null
            Triple(id,entry,uri.toString())
        }
        val start = playable.indexOfFirst { it.first == taskId }; check(start >= 0)
        val pending = mutableMapOf<String,AnimeHistoryEntry>()
        val queue = playable.map { (_,entry,uri) ->
            val requestId = "anime-offline-${UUID.randomUUID()}"
            val progress = state.history.firstOrNull { it.identity == entry.identity && it.episodeName == entry.episodeName }
            pending[requestId] = entry.copy(position = progress?.position ?: 0.0)
            PlayerMediaRequest(requestId,uri,"${entry.subject.name} · ${entry.episodeName}",source = PlayerMediaSource.ANIME,
                persistPlaybackHistory = false,originalSourceType = "kazumi-offline",animeSubjectId = entry.subject.id.takeIf { !entry.subject.isSourceSubject },
                animeEpisodeNumber = (entry.episode+1).takeIf { !entry.subject.isSourceSubject })
        }
        withContext(Dispatchers.Main.immediate) {
            identities.clear(); identities.putAll(pending); resumed.clear()
            player.openQueue(queue,start,PlayerPresentation.FULLSCREEN_PLAYER)
            player.requestFullscreenActivityLaunchWhenReady()
        }
    }
    companion object {
        @Volatile private var instance: AnimePlayback? = null
        fun getInstance(context: Context): AnimePlayback = instance ?: synchronized(this) {
            instance ?: AnimePlayback(context.applicationContext).also { instance = it }
        }
    }
}
internal fun animeLegacyMediaUrl(iframe: String): String? {
    val uri = runCatching { animeUrl(iframe).toHttpUrl() }.getOrNull() ?: return null
    return (0 until uri.querySize).mapNotNull { uri.queryParameterValue(it) }.lastOrNull { value ->
        runCatching { animeUrl(value); isAnimeDirectMedia(value) }.getOrDefault(false)
    }
}
