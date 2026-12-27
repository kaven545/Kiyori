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
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.api.speech.SpeechVoiceCallAudioPolicy
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Media3 缓冲、短暂失焦或用户暂停均保留当前句。拔线和永久失焦不允许后续句自动外放。 */
internal fun shouldStopQueuedTts(playWhenReady: Boolean, reason: Int, suppression: Int): Boolean =
    !playWhenReady && when (reason) {
        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> true
        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ->
            suppression != Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
        else -> false
    }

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
    private class PreparedTask(val request: Request) {
        val ready = CompletableDeferred<Audio?>()
        val released = CompletableDeferred<Unit>()
        var preparation: Job? = null

        fun cancel() {
            preparation?.cancel()
            // 即使旧合成暂不响应取消，也不能阻塞播放循环等待新一代。
            ready.complete(null)
            released.complete(Unit)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefetchSemaphore = Semaphore(prefetchConcurrency.coerceIn(1, 4))
    private val requests = Channel<PreparedTask>(Channel.UNLIMITED)
    private val prepared = Channel<PreparedTask>(PREPARED_BUFFER_CAPACITY)
    private val generation = AtomicLong(0)
    // 由主线程从入队到终态持有，包括调度器已取走、尚未放入 prepared 的句子。
    private val pending = linkedSetOf<PreparedTask>()
    private var closed = false
    private val speaking = MutableStateFlow(false)
    private val pendingOrPlaying = MutableStateFlow(false)
    private var player: ExoPlayer? = null
    private var playerVoiceCallMode: Boolean? = null

    private class Playback(
        val engine: ExoPlayer,
        val listener: Player.Listener,
        val done: CompletableDeferred<Boolean>,
    )
    private var playback: Playback? = null
    private var paused = false

    val speakingStateFlow: Flow<Boolean> = speaking.asStateFlow()
    val isSpeaking: Boolean get() = speaking.value
    val hasPendingOrPlayingFlow: StateFlow<Boolean> = pendingOrPlaying.asStateFlow()
    val hasPendingOrPlaying: Boolean get() = pendingOrPlaying.value || speaking.value

    private fun refreshPendingState() {
        pendingOrPlaying.value = pending.isNotEmpty() || speaking.value
    }

    private fun terminate(failed: PreparedTask? = null, error: Exception? = null) {
        if (failed != null && failed !in pending) return
        generation.incrementAndGet()
        val abandoned = pending.toList()
        pending.clear()
        val active = playback
        paused = false
        // 先摘除所有旧状态，再唤醒等待者。完成回调中可能立即提交新句。
        while (requests.tryReceive().isSuccess) { /* 已由 abandoned 接管 */ }
        while (prepared.tryReceive().isSuccess) { /* 同上 */ }
        if (active != null) detach(active)
        refreshPendingState()
        active?.done?.complete(false)
        abandoned.forEach { it.cancel() }
        abandoned.forEach { task ->
            if (task === failed && error != null) task.request.completion.completeExceptionally(error)
            else task.request.completion.complete(false)
        }
    }

    // 创建音频的 IO 协程始终拥有关闭责任。移交与取消相遇、未送达、停播和关闭都只走一次 finally。
    private suspend fun prepare(task: PreparedTask) {
        var audio: Audio? = null
        try {
            prefetchSemaphore.withPermit {
                if (isCurrent(task.request)) audio = prepareAudio(task.request)
            }
            if (isCurrent(task.request) && task.ready.complete(audio) && audio != null) {
                task.released.await()
            }
        } catch (cancelled: CancellationException) {
            task.ready.cancel(cancelled)
            throw cancelled
        } catch (error: Exception) {
            task.ready.completeExceptionally(error)
        } finally {
            try {
                audio?.close()
            } catch (error: Exception) {
                AppLogger.w("QueuedTtsPlayback", "Audio cleanup failed (${error.javaClass.simpleName})")
            }
        }
    }

    init {
        // 调度协程：按提交顺序为每条请求派生有界并发合成任务，立即按序投入 prepared 管道。
        scope.launch {
            for (task in requests) {
                if (task !in pending) continue
                try {
                    task.preparation = scope.launch(Dispatchers.IO) { prepare(task) }
                    prepared.send(task)
                } catch (cancelled: CancellationException) {
                    terminate(task, cancelled)
                    throw cancelled
                } catch (failure: Exception) {
                    terminate(task, failure)
                }
            }
        }

        // 播放协程：严格按 FIFO 顺序等待就绪音频并播放，保证顺序不乱、句间衔接最短。
        scope.launch {
            for (task in prepared) {
                if (task !in pending) continue
                try {
                    val audio = task.ready.await()
                    if (task !in pending) continue
                    if (audio == null || !play(task.request, audio)) {
                        terminate(task)
                    } else if (pending.remove(task)) {
                        refreshPendingState()
                        task.request.completion.complete(true)
                    }
                } catch (cancelled: CancellationException) {
                    terminate(task, cancelled)
                    currentCoroutineContext().ensureActive()
                } catch (failure: Exception) {
                    terminate(task, failure)
                } finally {
                    task.released.complete(Unit)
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
            if (closed) return@withContext CompletableDeferred(false)
            val deferred = CompletableDeferred<Boolean>()
            val task = PreparedTask(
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
            pending.add(task)
            if (requests.trySend(task).isFailure) terminate(task)
            refreshPendingState()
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
        terminate()
        true
    }

    // 准备阶段也保留暂停意图；下一句就绪后不能自行恢复播放。
    suspend fun pause(): Boolean = withContext(Dispatchers.Main.immediate) {
        if (closed) return@withContext false
        paused = true
        playback?.engine?.pause()
        speaking.value = false
        true
    }

    suspend fun resume(): Boolean = withContext(Dispatchers.Main.immediate) {
        if (closed) return@withContext false
        if (!paused) return@withContext true
        paused = false
        playback?.takeIf { it.done.isActive }?.engine?.play()
        true
    }

    fun shutdown() {
        scope.launch {
            if (closed) return@launch
            closed = true
            stop()
            try {
                player?.release()
            } finally {
                player = null
                playerVoiceCallMode = null
                requests.close()
                prepared.cancel()
                scope.cancel()
            }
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
            try {
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                        .setUsage(usage)
                        .build(),
                    true,
                )
            } catch (unsupported: IllegalArgumentException) {
                // 设备或 Media3 不接受通话用途与自动焦点的组合时，不能偷换为媒体外放。
                player = null
                playerVoiceCallMode = null
                runCatching { engine.release() }.onFailure { unsupported.addSuppressed(it) }
                if (voiceCallActive) throw IllegalStateException("当前播放器不支持通话语音的自动焦点", unsupported)
                throw unsupported
            }
            playerVoiceCallMode = voiceCallActive
        }
        return engine
    }

    private fun detach(active: Playback) {
        if (playback !== active) return
        playback = null
        speaking.value = false
        try {
            active.engine.removeListener(active.listener)
            active.engine.stop()
            active.engine.clearMediaItems()
        } catch (error: Exception) {
            player = null
            playerVoiceCallMode = null
            runCatching { active.engine.release() }
            AppLogger.w("QueuedTtsPlayback", "Player cleanup failed (${error.javaClass.simpleName})")
        }
    }

    private suspend fun play(request: Request, audio: Audio): Boolean {
        val engine = ensurePlayer()
        if (!isCurrent(request)) return false
        val done = CompletableDeferred<Boolean>()
        fun current() = playback?.done === done && done.isActive && isCurrent(request)
        var started = false
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (current() && shouldStopQueuedTts(playWhenReady, reason, engine.playbackSuppressionReason)) {
                    done.complete(false)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!current()) return
                speaking.value = isPlaying
                refreshPendingState()
                if (isPlaying && !started && current()) {
                    started = true
                    request.onStarted?.invoke()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && current()) done.complete(true)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (current()) done.completeExceptionally(error)
            }
        }
        val active = Playback(engine, listener, done)
        playback = active
        try {
            engine.addListener(listener)
            val factory = audio.stream?.factory() ?: DefaultDataSource.Factory(context)
            val source = ProgressiveMediaSource.Factory(factory)
                // 合成请求不允许播放器隐式重新 POST；失败直接交还现有语音错误通道。
                .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
                .createMediaSource(MediaItem.fromUri(Uri.fromFile(audio.file)))
            if (current()) engine.skipSilenceEnabled = request.skipSilence
            if (current()) engine.setMediaSource(source)
            if (current()) engine.playWhenReady = !paused
            if (current()) engine.prepare()
            return done.await() && isCurrent(request)
        } finally {
            detach(active)
            refreshPendingState()
        }
    }
}
