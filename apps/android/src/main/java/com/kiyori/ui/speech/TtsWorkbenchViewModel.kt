package com.kiyori.ui.speech

import android.app.Application
import com.ai.assistance.operit.R
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeClient
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.kiyori.runtime.api.voice.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class TtsArtifact(val file: File, val profileName: String, val characters: Int, val elapsedMs: Long)
internal data class TtsWorkbenchState(
    val text: String = "", val source: String = "", val busy: Boolean = false,
    val stage: String = "", val completed: Int = 0, val total: Int = 0,
    val error: String? = null, val artifact: TtsArtifact? = null,
)

/** 任务独立于 AI 的 VoiceService 单例；仅原子发布全部完成的合成文件。 */
internal class TtsWorkbenchViewModel(application: Application) : AndroidViewModel(application) {
    private fun message(id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)
    private val mutableState = MutableStateFlow(TtsWorkbenchState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var export: File? = null
    val hasPendingExport: Boolean get() = export != null
    fun edit(text: String) { if (!state.value.busy) mutableState.update { it.copy(text = text, source = "") } }
    fun reportError(message: String) { mutableState.update { it.copy(error = message) } }
    fun cancel() { job?.cancel() }
    fun clear() {
        if (state.value.busy) return
        val old = state.value.artifact?.file
        mutableState.value = TtsWorkbenchState()
        if (old != export) old?.delete()
    }
    fun import(uri: Uri, encoding: String) = operation(message(R.string.ki_voice_import)) { directory ->
        val (name, text) = TtsDocumentInput.read(getApplication(), uri, encoding, directory)
        mutableState.update { it.copy(text = text, source = name, stage = message(R.string.ki_voice_import_success)) }
    }
    fun synthesize(profile: TtsProfile, text: String = state.value.text, mp3: Boolean = false) {
        if (state.value.busy) return
        val pieces = try { TtsAudioFiles.segments(text) } catch (failure: IllegalArgumentException) {
            reportError(message(R.string.ki_voice_invalid_text)); return
        }
        operation(message(R.string.ki_voice_preparing)) { directory ->
            val start = android.os.SystemClock.elapsedRealtime()
            val engine = VoiceServiceFactory.createVoiceService(getApplication(), profile)
            try {
                check(withTimeout(30_000) { engine.initialize() }) { "语音引擎初始化失败" }
                mutableState.update { it.copy(total = pieces.size) }
                val combined = File(directory, "combined.pcm")
                var totalBytes = 0L
                combined.outputStream().buffered().use { output ->
                    pieces.forEachIndexed { index, piece ->
                        ensureActive()
                        mutableState.update { it.copy(stage = message(R.string.ki_voice_synth_busy, index + 1, pieces.size), completed = index) }
                        if (piece.isNotBlank()) {
                            val segment = File(directory, "segment.audio")
                            withTimeout(120_000) { engine.synthesizeToFile(piece, segment, profile.speechRate, profile.pitch) }
                            val pcm = File(directory, "segment.pcm")
                            val decoded = FFmpegRuntimeClient.getInstance(getApplication()).executeArguments(listOf(
                                "-nostdin", "-v", "error", "-protocol_whitelist", "file,pipe", "-i", segment.absolutePath,
                                "-map", "0:a:0", "-vn", "-t", "701", "-ac", "1", "-ar", "24000",
                                "-c:a", "pcm_s16le", "-f", "s16le", "-y", pcm.absolutePath,
                            ))
                            check(decoded.succeeded && pcm.length() in 2..32L * 1024 * 1024 && pcm.length() % 2 == 0L) {
                                "第 ${index + 1} 段音频无效或超过时长上限；未发布半成品"
                            }
                            totalBytes += pcm.length()
                            check(totalBytes <= TtsAudioFiles.MAX_AUDIO_BYTES) { "合成音频超过 256 MiB 上限，请拆分文本" }
                            pcm.inputStream().use { input ->
                                val buffer = ByteArray(8192)
                                while (true) { ensureActive(); val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count) }
                            }
                            segment.delete(); pcm.delete()
                        }
                    }
                }
                ensureActive()
                mutableState.update { it.copy(stage = message(R.string.ki_voice_preparing), completed = pieces.size) }
                val wav = File(directory, "result.wav")
                check(combined.length() > 0) { "没有生成音频" }
                wav.outputStream().buffered().use { output ->
                    TtsAudioFiles.writeHeader(output, combined.length())
                    combined.inputStream().use { it.copyTo(output) }
                }
                val result = if (mp3) File(directory, "result.mp3").also { target ->
                    val encoded = FFmpegRuntimeClient.getInstance(getApplication()).executeArguments(listOf(
                        "-nostdin", "-v", "error", "-i", wav.absolutePath, "-c:a", "libmp3lame", "-b:a", "128k", "-y", target.absolutePath))
                    check(encoded.succeeded && target.length() > 0) { "MP3 编码失败，未发布半成品" }
                } else wav
                // 与 onCleared 在主线程串行发布，避免销毁与重命名之间遗留孤立结果。
                withContext(Dispatchers.Main.immediate) {
                    ensureActive()
                    val destination = File(getApplication<Application>().cacheDir, "tts-result-${UUID.randomUUID()}.${if (mp3) "mp3" else "wav"}")
                    check(result.renameTo(destination)) { "无法保存合成文件，请检查存储空间" }
                    val old = state.value.artifact?.file
                    mutableState.update { it.copy(artifact = TtsArtifact(destination, profile.name, text.length,
                        android.os.SystemClock.elapsedRealtime() - start), stage = message(R.string.ki_voice_done)) }
                    if (old != export) old?.delete()
                }
            } finally { withContext(NonCancellable + Dispatchers.Main.immediate) { engine.shutdown() } }
        }
    }

    /** SAF 选择器返回前固定文件，后续清空或合成不能换掉待导出的内容。 */
    fun prepareExport(): String? {
        if (export != null) return null
        val artifact = state.value.artifact ?: return null
        export = artifact.file
        return "Kiyori-${System.currentTimeMillis()}.${artifact.file.extension}"
    }
    fun cancelExport() {
        val source = export ?: return
        export = null
        if (source != state.value.artifact?.file) source.delete()
    }

    suspend fun exportTo(uri: Uri?): Boolean {
        val source = export ?: return false
        try {
            if (uri == null) return false
            return withContext(Dispatchers.IO) {
                source.inputStream().use { input ->
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { output ->
                        input.copyTo(output)
                    } ?: error("No output stream")
                }
                true
            }
        } finally {
            // Keep lease changes on the caller (main) thread, even if IO dispatch was cancelled.
            cancelExport()
        }
    }

    private fun operation(stage: String, action: suspend CoroutineScope.(File) -> Unit) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, stage = stage, error = null, completed = 0, total = 0) }
        // Enter try/finally before dispatch so an immediate back press cannot leave busy set.
        job = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withContext(Dispatchers.IO) {
                    val directory = File(getApplication<Application>().cacheDir, "tts-task-${UUID.randomUUID()}")
                    check(directory.mkdir()) { "无法创建合成工作目录" }
                    try {
                        withTimeout(30 * 60_000L) { action(directory) }
                    } finally {
                        directory.deleteRecursively()
                    }
                }
            } catch (timeout: TimeoutCancellationException) {
                mutableState.update { it.copy(error = message(R.string.ki_voice_synth_timeout), stage = "") }
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(stage = message(R.string.ki_voice_stopped)) }
                throw cancelled
            } catch (failure: Exception) {
                // 不展示异常栈/原始响应，避免正文、签名 URL 和密钥进入界面或日志。
                mutableState.update { it.copy(error = message(R.string.ki_voice_synth_error), stage = "") }
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }
    override fun onCleared() {
        job?.cancel()
        cancelExport()
        state.value.artifact?.file?.delete()
    }
}
