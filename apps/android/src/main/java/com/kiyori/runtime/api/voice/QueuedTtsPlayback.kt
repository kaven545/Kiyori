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
import com.kiyori.runtime.api.speech.SpeechVoiceCallAudioPolicy
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 并发预取 + 严格保序播放的单一语音队列。
 *
 * - 合成阶段采用有界并发预取（默认并发度 3，预取缓冲槽 4），播放第 1 句的同时并行合成第 2、3 句，
 *   消除逐句串行网络合成造成的句间数秒静默停顿。
 * - 播放阶段固定在主线程按 FIFO 提交顺序逐项回收，确保绝不乱序。
 * - 通过 `hasPendingOrPlaying` 准确上报待合成/待播/播放中全周期活跃态，消除句间间隙的假空闲。
 * - 语音通话激活时自动切换 `USAGE_VOICE_COMMUNICATION` 音频属性，使系统 HAL 将 TTS 作为 AEC 参考信号。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class QueuedTtsPlayback(
    private val context: Context,
    prefetchConcurrency: Int = DEFAULT_PREFETCH_CONCURRENCY,
    private val prepareAudio: suspend (Request) -> Audio?,
) {
    companion object {
        internal const val DEFAULT_PREFETCH_CONCURRENCY = 3
        private const val PREPARED_BUFFER_CAPACITY = 4
    }

    data class Request(
        val text: String, val rate: Float?, val pitch: Float?, val extraParams: Map<String, String>,
        val generation: Long, val completion: CompletableDeferred<Boolean>,
        val skipSilence: Boolean = false, val streaming: Boolean = false, val onStarted: (() -> Unit)? = null,
    )
    data class Audio(val file: File, val stream: TtsStreamingAudio? = null, val onClose: () -> Unit = {}) {
        fun close() { try { stream?.close() } finally { onClose() } }
    }
    private data class PreparedTask(
        val request: Request,
        val audioDeferred: Deferred<Audio?>,
    ) {
        fun cancelAndClose(scope: CoroutineScope) {
            audioDeferred.cancel()
            if (audioDeferred.isCompleted && !audioDeferred.isCancelled) {
                runCatching { audioDeferred.getCompleted() }.getOrNull()?.let { ready ->
                    scope.launch(Dispatchers.IO) { ready.close() }
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefetchSemaphore = Semaphore(prefetchConcurrency.coerceIn(1, 4))
    private val requests = Channel<Request>(Channel.UNLIMITED)
    private val prepared = Channel<PreparedTask>(
        PREPARED_BUFFER_CAPACITY,
        onUndeliveredElement = { task ->
            task.cancelAndClose(scope)
            completeRequest(task.request, false)
        },
    )
    private val generation = AtomicLong(0)
    private val activeRequestCount = AtomicInteger(0)
    private val speaking = MutableStateFlow(false)
    private val pendingOrPlaying = MutableStateFlow(false)
    private val activePreparations = CopyOnWriteArraySet<Deferred<Audio?>>()
    private var player: ExoPlayer? = null
    private var playerVoiceCallMode: Boolean? = null
    private var completion: CompletableDeferred<Boolean>? = null
    private var paused = false

    val speakingStateFlow: Flow<Boolean> = speaking.asStateFlow()
    val isSpeaking: Boolean get() = speaking.value
    val hasPendingOrPlayingFlow: StateFlow<Boolean> = pendingOrPlaying.asStateFlow()
    val hasPendingOrPlaying: Boolean get() = pendingOrPlaying.value || speaking.value

    private fun refreshPendingState() {
        pendingOrPlaying.value = activeRequestCount.get() > 0 || speaking.value
    }

    private fun completeRequest(request: Request, played: Boolean) {
        if (request.completion.complete(played)) {
            val remaining = activeRequestCount.decrementAndGet().coerceAtLeast(0)
            if (remaining == 0) activeRequestCount.set(0)
            refreshPendingState()
        }
    }

    private fun failRequest(request: Request, failure: Throwable) {
        if (request.completion.completeExceptionally(failure)) {
            val remaining = activeRequestCount.decrementAndGet().coerceAtLeast(0)
            if (remaining == 0) activeRequestCount.set(0)
            refreshPendingState()
        }
    }

    init {
        // 调度协程：按提交顺序为每条请求派生有界并发合成任务，立即按序投入 prepared 管道。
        scope.launch(Dispatchers.IO) {
            for (request in requests) {
                try {
                    if (!isCurrent(request)) {
                        completeRequest(request, false)
                        continue
                    }
                    // 与 stop 在同一线程登记任务，消除“stop 后才登记旧下载”的竞态窗口。
                    val task: Deferred<Audio?>? = withContext(Dispatchers.Main.immediate) {
                        if (!isCurrent(request)) {
                            null
                        } else {
                            scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
                                prefetchSemaphore.withPermit {
                                    if (!isCurrent(request)) return@withPermit null
                                    var created: Audio? = null
                                    try {
                                        created = prepareAudio(request)
                                        if (created != null && !isCurrent(request)) {
                                            created.close()
                                            return@withPermit null
                                        }
                                        created
                                    } catch (cancelled: CancellationException) {
                                        created?.close()
                                        throw cancelled
                                    }
                                }
                            }.also { deferred ->
                                activePreparations.add(deferred)
                                deferred.invokeOnCompletion { activePreparations.remove(deferred) }
                                deferred.start()
                            }
                        }
                    }
                    if (task == null) {
                        completeRequest(request, false)
                        continue
                    }
                    prepared.send(PreparedTask(request, task))
                } catch (cancelled: CancellationException) {
                    completeRequest(request, false)
                    if (!currentCoroutineContext().isActive) throw cancelled
                } catch (failure: Exception) {
                    failRequest(request, failure)
                }
            }
        }

        // 播放协程：严格按 FIFO 顺序等待就绪音频并播放，保证顺序不乱、句间衔接最短。
        scope.launch {
            for (task in prepared) {
                var readyAudio: Audio? = null
                try {
                    if (!isCurrent(task.request)) {
                        task.cancelAndClose(scope)
                        completeRequest(task.request, false)
                        continue
                    }
                    readyAudio = try {
                        task.audioDeferred.await()
                    } catch (cancelled: CancellationException) {
                        if (!currentCoroutineContext().isActive) throw cancelled
                        null
                    }
                    if (readyAudio == null || !isCurrent(task.request)) {
                        completeRequest(task.request, false)
                    } else {
                        completeRequest(task.request, play(task.request, readyAudio))
                    }
                } catch (cancelled: CancellationException) {
                    completeRequest(task.request, false)
                    throw cancelled
                } catch (failure: Exception) {
                    failRequest(task.request, failure)
                } finally {
                    readyAudio?.let { audio ->
                        withContext(NonCancellable + Dispatchers.IO) { audio.close() }
                    }
                }
            }
        }
    }

    suspend fun enqueue(
        text: String,
        interrupt: Boolean,
        rate: Float?,
        pitch: Float?,
        extraParams: Map<String, String>,
        skipSilence: Boolean = false,
        streaming: Boolean = false,
        onStarted: (() -> Unit)? = null,
    ): CompletableDeferred<Boolean> =
        withContext(Dispatchers.Main.immediate) {
            if (interrupt) stop()
            val deferred = CompletableDeferred<Boolean>()
            activeRequestCount.incrementAndGet()
            refreshPendingState()
            requests.send(
                Request(
                    text = text,
                    rate = rate,
                    pitch = pitch,
                    extraParams = extraParams,
                    generation = generation.get(),
                    completion = deferred,
                    skipSilence = skipSilence,
                    streaming = streaming,
                    onStarted = onStarted,
                )
            )
            deferred
        }

    suspend fun speak(
        text: String,
        interrupt: Boolean,
        rate: Float?,
        pitch: Float?,
        extraParams: Map<String, String>,
    ): Boolean = enqueue(text, interrupt, rate, pitch, extraParams).await()

    fun isCurrent(request: Request): Boolean = request.generation == generation.get()

    suspend fun stop(): Boolean = withContext(Dispatchers.Main.immediate) {
        generation.incrementAndGet()
        activePreparations.toList().forEach { it.cancel() }
        activePreparations.clear()
        paused = false
        while (true) {
            val pendingReq = requests.tryReceive().getOrNull() ?: break
            completeRequest(pendingReq, false)
        }
        while (true) {
            val task = prepared.tryReceive().getOrNull() ?: break
            task.cancelAndClose(scope)
            completeRequest(task.request, false)
        }
        completion?.complete(false)
        player?.stop()
        player?.clearMediaItems()
        speaking.value = false
        activeRequestCount.set(0)
        pendingOrPlaying.value = false
        true
    }

    // 准备阶段也保留暂停意图；下一句就绪后不能自行恢复播放。
    suspend fun pause(): Boolean = withContext(Dispatchers.Main.immediate) {
        paused = true
        player?.pause()
        speaking.value = false
        true
    }

    suspend fun resume(): Boolean = withContext(Dispatchers.Main.immediate) {
        paused = false
        player?.play()
        true
    }

    fun shutdown() {
        scope.launch {
            stop()
            player?.release()
            player = null
            playerVoiceCallMode = null
            requests.close()
            prepared.cancel()
            scope.cancel()
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        val voiceCallActive = SpeechVoiceCallAudioPolicy.isVoiceCallActive
        val engine = player ?: ExoPlayer.Builder(context.applicationContext).build().also {
            it.setHandleAudioBecomingNoisy(true)
            player = it
        }
        if (playerVoiceCallMode != voiceCallActive) {
            val usage = if (voiceCallActive) C.USAGE_VOICE_COMMUNICATION else C.USAGE_MEDIA
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .setUsage(usage)
                    .build(),
                true,
            )
            playerVoiceCallMode = voiceCallActive
        }
        return engine
    }

    private suspend fun play(request: Request, audio: Audio): Boolean {
        val engine = ensurePlayer()
        val done = CompletableDeferred<Boolean>()
        completion = done
        var started = false
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                speaking.value = isPlaying
                refreshPendingState()
                if (isPlaying && !started && isCurrent(request)) {
                    started = true
                    request.onStarted?.invoke()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) done.complete(true)
            }

            override fun onPlayerError(error: PlaybackException) {
                done.completeExceptionally(error)
            }
        }
        engine.addListener(listener)
        try {
            val factory = audio.stream?.factory() ?: DefaultDataSource.Factory(context)
            val source = ProgressiveMediaSource.Factory(factory)
                // 合成请求不允许播放器隐式重新 POST；失败直接交还现有语音错误通道。
                .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
                .createMediaSource(MediaItem.fromUri(Uri.fromFile(audio.file)))
            engine.skipSilenceEnabled = request.skipSilence
            engine.setMediaSource(source)
            engine.playWhenReady = !paused
            engine.prepare()
            return done.await() && isCurrent(request)
        } finally {
            engine.removeListener(listener)
            engine.stop()
            engine.clearMediaItems()
            completion = null
            speaking.value = false
            refreshPendingState()
        }
    }
}
