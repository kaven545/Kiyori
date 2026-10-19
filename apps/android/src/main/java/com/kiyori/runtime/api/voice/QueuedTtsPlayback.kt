package com.kiyori.runtime.api.voice

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 单一语音队列。准备运行在 IO，播放器及全部状态操作固定到主线程。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class QueuedTtsPlayback(
    private val context: Context,
    private val prepareAudio: suspend (Request) -> Audio?,
) {
    data class Request(
        val text: String, val rate: Float?, val pitch: Float?, val extraParams: Map<String, String>,
        val generation: Long, val completion: CompletableDeferred<Boolean>,
        val skipSilence: Boolean = false, val streaming: Boolean = false, val onStarted: (() -> Unit)? = null,
    )
    data class Audio(val file: File, val stream: TtsStreamingAudio? = null, val onClose: () -> Unit = {}) {
        fun close() { try { stream?.close() } finally { onClose() } }
    }
    private data class Prepared(val request: Request, val audio: Audio)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val requests = Channel<Request>(Channel.UNLIMITED)
    private val prepared = Channel<Prepared>(1, onUndeliveredElement = { it.audio.close(); it.request.completion.complete(false) })
    private val generation = AtomicLong(0)
    private val speaking = MutableStateFlow(false)
    private var player: ExoPlayer? = null
    private var completion: CompletableDeferred<Boolean>? = null
    private var paused = false
    @Volatile private var preparing: Deferred<Audio?>? = null
    val speakingStateFlow: Flow<Boolean> = speaking.asStateFlow()
    val isSpeaking: Boolean get() = speaking.value

    init {
        scope.launch(Dispatchers.IO) {
            for (request in requests) {
                var audio: Audio? = null
                try {
                    if (!isCurrent(request)) { request.completion.complete(false); continue }
                    // 与 stop 在同一线程登记任务，消除“stop 后才登记旧下载”的窗口。
                    val task = withContext(Dispatchers.Main.immediate) {
                        if (!isCurrent(request)) null else scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
                            prepareAudio(request).also { audio = it }
                        }.also { preparing = it; it.start() }
                    }
                    if (task == null) { request.completion.complete(false); continue }
                    task.await()
                    if (preparing === task) preparing = null
                    val ready = audio
                    if (ready == null || !isCurrent(request)) {
                        audio?.close(); request.completion.complete(false)
                    } else {
                        prepared.send(Prepared(request, ready)); audio = null
                    }
                } catch (cancelled: CancellationException) {
                    audio?.close(); request.completion.complete(false)
                    if (!currentCoroutineContext().isActive) throw cancelled
                } catch (failure: Exception) {
                    audio?.close(); request.completion.completeExceptionally(failure)
                }
            }
        }
        scope.launch {
            for (item in prepared) {
                try {
                    item.request.completion.complete(if (isCurrent(item.request)) play(item) else false)
                } catch (cancelled: CancellationException) {
                    item.request.completion.complete(false); throw cancelled
                } catch (failure: Exception) { item.request.completion.completeExceptionally(failure) }
                finally { withContext(NonCancellable + Dispatchers.IO) { item.audio.close() } }
            }
        }
    }

    suspend fun enqueue(text: String, interrupt: Boolean, rate: Float?, pitch: Float?, extraParams: Map<String, String>,
        skipSilence: Boolean = false, streaming: Boolean = false, onStarted: (() -> Unit)? = null): CompletableDeferred<Boolean> =
        withContext(Dispatchers.Main.immediate) {
            if (interrupt) stop()
            CompletableDeferred<Boolean>().also {
                requests.send(Request(text, rate, pitch, extraParams, generation.get(), it, skipSilence, streaming, onStarted))
            }
        }

    suspend fun speak(text: String, interrupt: Boolean, rate: Float?, pitch: Float?, extraParams: Map<String, String>): Boolean =
        enqueue(text, interrupt, rate, pitch, extraParams).await()

    fun isCurrent(request: Request): Boolean = request.generation == generation.get()

    suspend fun stop(): Boolean = withContext(Dispatchers.Main.immediate) {
        generation.incrementAndGet()
        preparing?.cancel(); preparing = null
        paused = false
        while (true) (requests.tryReceive().getOrNull() ?: break).completion.complete(false)
        while (true) {
            val item = prepared.tryReceive().getOrNull() ?: break
            withContext(Dispatchers.IO) { item.audio.close() }; item.request.completion.complete(false)
        }
        completion?.complete(false)
        player?.stop()
        speaking.value = false
        true
    }

    // 准备阶段也保留暂停意图；下一句就绪后不能自行恢复播放。
    suspend fun pause(): Boolean = withContext(Dispatchers.Main.immediate) {
        paused = true; player?.pause(); speaking.value = false; true
    }
    suspend fun resume(): Boolean = withContext(Dispatchers.Main.immediate) {
        paused = false; player?.play(); true
    }

    fun shutdown() {
        scope.launch {
            stop()
            player?.release(); player = null
            requests.close(); prepared.cancel()
            scope.cancel()
        }
    }

    private suspend fun play(item: Prepared): Boolean {
        val engine = player ?: ExoPlayer.Builder(context.applicationContext).build().also {
            it.setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                .setUsage(C.USAGE_MEDIA).build(), true)
            it.setHandleAudioBecomingNoisy(true)
            player = it
        }
        val done = CompletableDeferred<Boolean>()
        completion = done
        var started = false
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                speaking.value = isPlaying
                if (isPlaying && !started && isCurrent(item.request)) {
                    started = true; item.request.onStarted?.invoke()
                }
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) done.complete(true) }
            override fun onPlayerError(error: PlaybackException) { done.completeExceptionally(error) }
        }
        engine.addListener(listener)
        try {
            val factory = item.audio.stream?.factory() ?: DefaultDataSource.Factory(context)
            val source = ProgressiveMediaSource.Factory(factory)
                // 合成请求不允许播放器隐式重新 POST；失败直接交还现有语音错误通道。
                .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
                .createMediaSource(MediaItem.fromUri(Uri.fromFile(item.audio.file)))
            engine.skipSilenceEnabled = item.request.skipSilence
            engine.setMediaSource(source)
            engine.playWhenReady = !paused
            engine.prepare()
            return done.await() && isCurrent(item.request)
        } finally {
            engine.removeListener(listener)
            engine.stop(); engine.clearMediaItems()
            completion = null
            speaking.value = false
        }
    }
}
