package com.ai.assistance.operit.ui.features.documents

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.api.voice.VoiceService
import com.ai.assistance.operit.api.voice.VoiceServiceFactory
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DOCUMENT_NARRATION_TAG = "DocumentNarration"

internal const val DOCUMENT_NARRATION_RATE_MIN = .5f
internal const val DOCUMENT_NARRATION_RATE_MAX = 2f

/**
 * 朗读的呈现状态。它只描述「现在念到哪一句」，正文、章节与阅读进度仍归 [DocumentWorkspace]。
 *
 * @param range 当前句在**章节原文**中的区间，用于高亮与滚动跟随。
 * @param rate 语速。引擎按每次 `speak()` 取语速，因此改动**从下一句生效**，不打断当前句。
 */
internal data class DocumentNarrationState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val section: Int = 0,
    val index: Int = 0,
    val total: Int = 0,
    val range: IntRange? = null,
    val rate: Float = 1f,
) {
    val position: String get() = "句 ${if (total == 0) 0 else index + 1} / $total"
}

/**
 * 逐句朗读。
 *
 * 复用 [VoiceServiceFactory] 的唯一语音服务，不新建 TTS 栈：`speak()` 挂起到该句真正播完才返回，
 * 因此「当前句」是可以精确知道的，不需要估算时长。句间间隙由引擎的预取与解码决定，
 * 这里不做任何人工填充，也不宣称无缝。
 */
@Stable
internal class DocumentNarrationController(
    private val context: Context,
    private val sections: () -> List<DocumentSection>,
    private val onSelectSection: (Int) -> Unit,
    private val onNotice: (String) -> Unit,
    private val onUnconfigured: () -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speaking: Job? = null
    private var stopping: Job? = null
    var state by mutableStateOf(DocumentNarrationState()); private set

    private fun voice(): VoiceService = VoiceServiceFactory.getInstance(context)

    fun toggle(section: Int, offset: Int = 0) { if (state.active) stop() else start(section, offset) }

    fun start(section: Int, offset: Int = 0) {
        if (speaking?.isActive == true) return
        state = state.copy(active = true, paused = false, section = section, index = 0, total = 0, range = null)
        speaking = scope.launch {
            try {
                // 等待上一轮 stop 真正完成，避免迟到的停止回调打断刚开始的新一句。
                stopping?.join()
                val service = voice()
                // 未配置或初始化失败时必须把用户送到语音设置；静默不出声无从判断是文档还是引擎的问题。
                if (!service.initialize()) { state = idle(); onUnconfigured(); return@launch }
                var cursor = section
                while (isActive) {
                    val chapters = sections()
                    if (cursor !in chapters.indices) break
                    // 本章念完自动续读下一章；首章沿用用户当前的阅读位置，不强制回到章首。
                    if (cursor != section) onSelectSection(cursor)
                    val sentences = withContext(Dispatchers.IO) {
                        documentNarrationSentences(chapters[cursor].readText()).filter { cursor != section || it.end > offset }
                    }
                    sentences.forEachIndexed { index, sentence ->
                        state = state.copy(active = true, section = cursor, index = index,
                            total = sentences.size, range = sentence.range)
                        check(service.speak(sentence.text, interrupt = false, rate = state.rate)) {
                            "语音引擎没有播放当前句，可能已被其他语音占用"
                        }
                    }
                    cursor++
                }
                state = idle()
                onNotice("朗读已到文档结尾")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state = idle()
                requestStop()
                onNotice("朗读中断：${failure.message ?: failure.javaClass.simpleName}")
            }
        }
    }

    /** 暂停不结束会话：引擎停在当前句，恢复后从同一句继续，不重念也不跳句。 */
    fun pause() {
        if (!state.active || state.paused) return
        state = state.copy(paused = true)
        scope.launch {
            try {
                if (!voice().pause()) { state = state.copy(paused = false); onNotice("当前没有正在播放的语音，无法暂停") }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                state = state.copy(paused = false)
                onNotice("暂停朗读失败：${failure.message ?: failure.javaClass.simpleName}")
            }
        }
    }

    fun resume() {
        if (!state.active || !state.paused) return
        state = state.copy(paused = false)
        scope.launch {
            try {
                if (!voice().resume()) { state = state.copy(paused = true); onNotice("语音引擎没有恢复播放") }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                state = state.copy(paused = true)
                onNotice("恢复朗读失败：${failure.message ?: failure.javaClass.simpleName}")
            }
        }
    }

    fun setRate(value: Float) {
        if (!value.isFinite()) return
        state = state.copy(rate = value.coerceIn(DOCUMENT_NARRATION_RATE_MIN, DOCUMENT_NARRATION_RATE_MAX))
    }

    /** 切换状态、切换文档、进入编辑、用户停止与朗读异常都走这里；停止后不保留任何句位置。 */
    fun stop() {
        val running = state.active
        speaking?.cancel(); speaking = null
        state = idle()
        if (running) requestStop()
    }

    /** 离开组合（关闭工作台或换文档）时必须真正停掉引擎，队列里已预取的音频不能继续播。 */
    fun shutdown() {
        val running = state.active
        speaking?.cancel(); speaking = null
        state = idle()
        scope.launch {
            try { if (running) voice().stop() }
            catch (failure: Exception) { AppLogger.w(DOCUMENT_NARRATION_TAG, "停止朗读失败", failure) }
            finally { scope.cancel() }
        }
    }

    private fun idle() = DocumentNarrationState(rate = state.rate)

    private fun requestStop() {
        stopping = scope.launch {
            try { voice().stop() }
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
    onSelectSection: (Int) -> Unit, onNotice: (String) -> Unit, onUnconfigured: () -> Unit): DocumentNarrationController {
    val context = LocalContext.current.applicationContext
    val latestSections by rememberUpdatedState(sections)
    val latestSelect by rememberUpdatedState(onSelectSection)
    val latestNotice by rememberUpdatedState(onNotice)
    val latestUnconfigured by rememberUpdatedState(onUnconfigured)
    val controller = remember(documentId) {
        DocumentNarrationController(context, { latestSections }, { latestSelect(it) },
            { latestNotice(it) }, { latestUnconfigured() })
    }
    DisposableEffect(controller) { onDispose { controller.shutdown() } }
    return controller
}
