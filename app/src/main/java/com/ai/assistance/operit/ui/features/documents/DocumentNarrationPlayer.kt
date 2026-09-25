package com.ai.assistance.operit.ui.features.documents

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.api.voice.VoiceService
import com.ai.assistance.operit.api.voice.VoiceServiceFactory
import com.ai.assistance.operit.api.voice.SimpleVoiceProvider
import com.ai.assistance.operit.api.voice.HttpVoiceProvider
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Deferred
import java.util.ArrayDeque

private const val DOCUMENT_NARRATION_TAG = "DocumentNarration"

internal const val DOCUMENT_NARRATION_RATE_MIN = .5f
internal const val DOCUMENT_NARRATION_RATE_MAX = 2f

/**
 * 朗读的呈现状态。它只描述「现在念到哪一句」，正文、章节与阅读进度仍归 [DocumentWorkspace]。
 *
 * @param range 当前句在**章节原文**中的区间，用于高亮与滚动跟随。
 * @param rate 语速。系统 TTS 从下一句生效；HTTP 队列预取 2 句，修改在预取音频播完后生效。
 */
internal data class DocumentNarrationState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val section: Int = 0,
    val index: Int = 0,
    val total: Int = 0,
    val range: IntRange? = null,
    val rate: Float = 1f,
    val remainingMinutes: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val http: Boolean = false,
    val streamingSupported: Boolean = false,
) {
    val position: String get() = "句 ${if (total == 0) 0 else index + 1} / $total"
}

/** 停止后状态不再持有阅读位置；面板必须回到 Workspace 当前锚点，不能跳到第一个片段。 */
internal fun documentNarrationAnchor(state: DocumentNarrationState, section: Int, offset: Int): Pair<Int, Int> =
    if (state.active) state.section to (state.range?.first ?: offset.takeIf { state.section == section } ?: 0)
    else section to offset

/**
 * 逐句朗读。
 *
 * 复用 [VoiceServiceFactory] 的唯一语音服务。系统 TTS 的 speak 只表示已提交，
 * HTTP 引擎则等播放结束；两者必须分别处理，避免位置提前跑完整章或每句才开始下载下一句。
 */
@Stable
internal class DocumentNarrationController(
    private val context: Context,
    private val sections: () -> List<DocumentSection>,
    private val onSelectSection: (Int) -> Unit,
    private val onNotice: (String) -> Unit,
    private val onUnconfigured: () -> Unit,
    private val preferences: () -> DocumentNovelStyle,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speaking: Job? = null
    private var stopping: Job? = null
    private var timer: Job? = null
    private var navigationGeneration = 0L
    var state by mutableStateOf(DocumentNarrationState()); private set

    private fun voice(): VoiceService = VoiceServiceFactory.getInstance(context)

    fun toggle(section: Int, offset: Int = 0) { if (state.active) stop() else start(section, offset) }

    fun start(section: Int, offset: Int = 0) {
        if (speaking?.isActive == true) return
        state = state.copy(active = true, paused = false, section = section, index = 0, total = 0, range = null, loading = true, error = null)
        val ticket = navigationGeneration
        speaking = scope.launch {
            try {
                // 等待上一轮 stop 真正完成，避免迟到的停止回调打断刚开始的新一句。
                stopping?.join()
                val service = voice()
                // 未配置或初始化失败时必须把用户送到语音设置；静默不出声无从判断是文档还是引擎的问题。
                if (!service.initialize()) { timer?.cancel(); timer = null; state = idle(); onUnconfigured(); return@launch }
                state = state.copy(http = service is HttpVoiceProvider,
                    streamingSupported = service is HttpVoiceProvider && service.supportsReadingStreaming)
                var cursor = section
                while (isActive) {
                    val chapters = sections()
                    if (cursor !in chapters.indices) break
                    // 本章念完自动续读下一章；首章沿用用户当前的阅读位置，不强制回到章首。
                    if (cursor != section) onSelectSection(cursor)
                    val sentences = withContext(Dispatchers.IO) {
                        documentNarrationSentences(chapters[cursor].readText()).filter { cursor != section || it.end > offset }
                    }
                    if (service is HttpVoiceProvider) {
                        // 播放与后续两句的生成并行，仍按原顺序消费。队列窗口固定为 3，
                        // 不把一整章网络音频预先加载到内存或磁盘。
                        val pending = ArrayDeque<Deferred<Boolean>>()
                        val playbackSection = cursor
                        suspend fun enqueue(index: Int): Deferred<Boolean> {
                            val sentence = sentences[index]
                            val prefs = preferences()
                            check(!prefs.narrationStreaming || service.supportsReadingStreaming) {
                                "当前语音配置使用响应处理链，请关闭流式播放后重试"
                            }
                            return service.enqueueReadingSentence(sentence.speechText, state.rate,
                                prefs.narrationSkipSilence, prefs.narrationStreaming) {
                                if (ticket == navigationGeneration && state.active) state = state.copy(
                                    section = playbackSection, index = index, total = sentences.size,
                                    range = sentence.range, loading = false)
                            }
                        }
                        var next = 0
                        repeat(minOf(3, sentences.size)) {
                            pending.addLast(enqueue(next++))
                        }
                        sentences.forEach {
                            check(pending.removeFirst().await()) { "语音引擎没有播放当前句，可能已被其他语音占用" }
                            if (next < sentences.size) pending.addLast(enqueue(next++))
                        }
                    } else {
                        sentences.forEachIndexed { index, sentence ->
                            state = state.copy(active = true, section = cursor, index = index,
                                total = sentences.size, range = sentence.range, loading = false)
                            val played = if (service is SimpleVoiceProvider) service.speakAndWait(sentence.speechText, state.rate)
                                else service.speak(sentence.speechText, interrupt = false, rate = state.rate)
                            check(played) { "语音引擎没有播放当前句，可能已被其他语音占用" }
                        }
                    }
                    cursor++
                }
                timer?.cancel(); timer = null
                state = idle()
                onNotice("朗读已到文档结尾")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                timer?.cancel(); timer = null
                state = idle().copy(error = "朗读中断：${failure.message ?: failure.javaClass.simpleName}")
                requestStop()
                onNotice(state.error!!)
            }
        }
    }

    /** 暂停不结束会话：引擎停在当前句，恢复后从同一句继续，不重念也不跳句。 */
    fun pause() {
        if (!state.active || state.paused) return
        val ticket = navigationGeneration
        state = state.copy(paused = true)
        scope.launch {
            try {
                if (!voice().pause() && ticket == navigationGeneration && state.active) {
                    state = state.copy(paused = false); onNotice("当前没有正在播放的语音，无法暂停")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (ticket != navigationGeneration || !state.active) return@launch
                state = state.copy(paused = false)
                onNotice("暂停朗读失败：${failure.message ?: failure.javaClass.simpleName}")
            }
        }
    }

    fun resume() {
        if (!state.active || !state.paused) return
        val ticket = navigationGeneration
        state = state.copy(paused = false)
        scope.launch {
            try {
                if (!voice().resume() && ticket == navigationGeneration && state.active) {
                    state = state.copy(paused = true); onNotice("语音引擎没有恢复播放")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (ticket != navigationGeneration || !state.active) return@launch
                state = state.copy(paused = true)
                onNotice("恢复朗读失败：${failure.message ?: failure.javaClass.simpleName}")
            }
        }
    }

    fun setRate(value: Float) {
        if (!value.isFinite()) return
        state = state.copy(rate = value.coerceIn(DOCUMENT_NARRATION_RATE_MIN, DOCUMENT_NARRATION_RATE_MAX))
    }

    fun setTimer(minutes: Int) {
        timer?.cancel(); timer = null
        val duration = minutes.coerceIn(0, 180)
        state = state.copy(remainingMinutes = duration)
        if (duration == 0) return
        val deadline = android.os.SystemClock.elapsedRealtime() + duration * 60_000L
        timer = scope.launch {
            while (isActive) {
                val remaining = deadline - android.os.SystemClock.elapsedRealtime()
                if (remaining <= 0) { stop(); onNotice("定时朗读已结束"); break }
                state = state.copy(remainingMinutes = ((remaining + 59_999) / 60_000).toInt())
                delay(minOf(remaining, 1000L))
            }
        }
    }

    /** 跳转先等待旧音频停止；异步读取结果必须属于最后一次导航请求。 */
    fun moveParagraph(forward: Boolean, readingSection: Int, readingOffset: Int) {
        val current = state
        val anchor = documentNarrationAnchor(current, readingSection, readingOffset)
        val ticket = ++navigationGeneration
        scope.launch {
            try {
                val destination = withContext(Dispatchers.IO) {
                    val book = sections()
                    var part = anchor.first.coerceIn(0, book.lastIndex.coerceAtLeast(0))
                    if (book.isEmpty()) return@withContext null
                    val text = book[part].readText()
                    val offset = anchor.second.coerceIn(0, text.length)
                    if (forward) {
                        val end = text.indexOf('\n', offset)
                        if (end >= 0 && end + 1 < text.length) part to end + 1
                        else if (part < book.lastIndex) ++part to 0 else null
                    } else {
                        val start = text.lastIndexOf('\n', (offset - 1).coerceAtLeast(-1)) + 1
                        if (start > 0) part to (text.lastIndexOf('\n', (start - 2).coerceAtLeast(-1)) + 1)
                        else if (part > 0) {
                            part--
                            val previous = book[part].readText().trimEnd('\n', '\r')
                            part to (previous.lastIndexOf('\n') + 1)
                        } else part to 0
                    }
                }
                if (ticket == navigationGeneration && destination != null) relocate(destination.first, destination.second)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { onNotice("朗读定位失败：${failure.message ?: failure.javaClass.simpleName}") }
        }
    }

    fun relocate(section: Int, offset: Int = 0) {
        val remaining = state.remainingMinutes
        stopPlayback(clearTimer = false)
        onSelectSection(section)
        start(section, offset)
        state = state.copy(remainingMinutes = remaining)
    }

    /** 切换状态、切换文档、进入编辑、用户停止与朗读异常都走这里；停止后不保留任何句位置。 */
    fun stop() = stopPlayback(clearTimer = true)

    private fun stopPlayback(clearTimer: Boolean) {
        navigationGeneration++
        if (clearTimer) { timer?.cancel(); timer = null }
        val running = state.active
        speaking?.cancel(); speaking = null
        state = idle()
        if (running) requestStop()
    }

    /** 离开组合（关闭工作台或换文档）时必须真正停掉引擎，队列里已预取的音频不能继续播。 */
    fun shutdown() {
        navigationGeneration++
        timer?.cancel(); timer = null
        val running = state.active
        speaking?.cancel(); speaking = null
        state = idle()
        scope.launch {
            try { if (running) voice().stop() }
            catch (failure: Exception) { AppLogger.w(DOCUMENT_NARRATION_TAG, "停止朗读失败", failure) }
            finally { scope.cancel() }
        }
    }

    private fun idle() = DocumentNarrationState(rate = state.rate, http = state.http, streamingSupported = state.streamingSupported)

    private fun requestStop() {
        val previous = stopping
        stopping = scope.launch {
            // 连续切章时，新 stop 必须包含之前尚未完成的 stop；否则旧停止会打断新播放。
            try { previous?.join(); voice().stop() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { onNotice("停止朗读失败：${failure.message ?: failure.javaClass.simpleName}") }
        }
    }
}

/**
 * 控制器随文档身份重建：换文档即换会话，旧会话在 `onDispose` 里真正停掉引擎。
 * 回调用 [rememberUpdatedState] 取最新值，避免控制器抓住上一次组合的正文投影。
 */
@Composable
internal fun rememberDocumentNarration(documentId: String, sections: List<DocumentSection>,
    onSelectSection: (Int) -> Unit, onNotice: (String) -> Unit, onUnconfigured: () -> Unit,
    preferences: () -> DocumentNovelStyle): DocumentNarrationController {
    val context = LocalContext.current.applicationContext
    val latestSections by rememberUpdatedState(sections)
    val latestSelect by rememberUpdatedState(onSelectSection)
    val latestNotice by rememberUpdatedState(onNotice)
    val latestUnconfigured by rememberUpdatedState(onUnconfigured)
    val latestPreferences by rememberUpdatedState(preferences)
    val controller = remember(documentId) {
        DocumentNarrationController(context, { latestSections }, { latestSelect(it) },
            { latestNotice(it) }, { latestUnconfigured() }, { latestPreferences() })
    }
    DisposableEffect(controller) { onDispose { controller.shutdown() } }
    return controller
}
