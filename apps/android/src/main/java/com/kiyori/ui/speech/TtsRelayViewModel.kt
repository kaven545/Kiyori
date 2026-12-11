package com.kiyori.ui.speech

import android.app.Application
import android.media.MediaPlayer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kiyori.runtime.api.voice.relay.KiyoriHttpTtsRelayServer
import com.kiyori.runtime.api.voice.relay.KiyoriTtsRelayConfig
import com.kiyori.runtime.api.voice.relay.KiyoriTtsRelayEngine
import com.kiyori.runtime.api.voice.relay.KiyoriTtsRelayForegroundService
import com.kiyori.runtime.api.voice.relay.KiyoriTtsRelayPreferences
import com.kiyori.runtime.api.voice.relay.KiyoriTtsRelayTelemetry
import com.kiyori.runtime.api.voice.relay.TtsRelaySource
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class TtsRelayUiState(
    val config: KiyoriTtsRelayConfig = KiyoriTtsRelayConfig(),
    val telemetry: KiyoriTtsRelayTelemetry = KiyoriTtsRelayTelemetry(),
    val isSystemDefaultEngine: Boolean = false,
    val previewing: Boolean = false,
    val previewMessage: String? = null,
    val previewError: String? = null,
)

internal class TtsRelayViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = KiyoriTtsRelayPreferences(application)
    private val _state = MutableStateFlow(
        TtsRelayUiState(
            isSystemDefaultEngine = KiyoriTtsRelayEngine.isKiyoriDefaultSystemTts(application),
        ),
    )
    val state: StateFlow<TtsRelayUiState> = _state.asStateFlow()

    private var previewJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var activePreviewFile: File? = null
    private var previewGeneration: Long = 0L

    init {
        viewModelScope.launch {
            combine(prefs.configFlow, KiyoriTtsRelayEngine.telemetry) { config, telemetry ->
                config to telemetry
            }.collect { (config, telemetry) ->
                _state.update {
                    it.copy(
                        config = config,
                        telemetry = telemetry,
                        isSystemDefaultEngine = KiyoriTtsRelayEngine.isKiyoriDefaultSystemTts(getApplication()),
                    )
                }
            }
        }
    }

    fun refreshSystemEngineStatus() {
        _state.update {
            it.copy(
                isSystemDefaultEngine = KiyoriTtsRelayEngine.isKiyoriDefaultSystemTts(getApplication()),
            )
        }
    }

    fun setSystemTtsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.update { it.copy(systemTtsEnabled = enabled) }
        }
    }

    fun setRelayProfileId(profileId: String) {
        viewModelScope.launch {
            prefs.update { it.copy(relayProfileId = profileId) }
        }
    }

    fun setDefaultFormat(format: String) {
        viewModelScope.launch {
            prefs.update { it.copy(defaultFormat = format) }
        }
    }

    fun saveHttpConfig(port: Int, token: String) {
        val safePort = port.coerceIn(
            KiyoriTtsRelayConfig.MIN_HTTP_PORT,
            KiyoriTtsRelayConfig.MAX_HTTP_PORT,
        )
        val cleanToken = token.trim()
        viewModelScope.launch {
            prefs.update { it.copy(httpPort = safePort, httpAccessToken = cleanToken) }
            if (KiyoriHttpTtsRelayServer.isRunning) {
                KiyoriTtsRelayForegroundService.start(getApplication(), safePort, cleanToken)
            }
        }
    }

    fun toggleHttpServer(enable: Boolean) {
        viewModelScope.launch {
            val cfg = prefs.getConfig()
            prefs.update { it.copy(httpServerEnabled = enable) }
            if (enable) {
                KiyoriTtsRelayForegroundService.start(getApplication(), cfg.httpPort, cfg.httpAccessToken)
            } else {
                KiyoriTtsRelayForegroundService.stop(getApplication())
            }
        }
    }

    fun clearLogs() {
        KiyoriTtsRelayEngine.clearLogs()
    }

    fun stopPreview() {
        previewGeneration++
        previewJob?.cancel()
        previewJob = null
        releasePlayer()
        _state.update { current ->
            if (current.previewing) current.copy(previewing = false, previewMessage = null) else current
        }
    }

    fun previewRelay(sampleText: String = "你好，这里是 Kiyori 统一语音中转测试，当前音色已就绪。") {
        if (_state.value.previewing) return
        val generation = ++previewGeneration
        previewJob?.cancel()
        releasePlayer()
        _state.update { it.copy(previewing = true, previewError = null, previewMessage = "正在合成试听音频…") }
        previewJob = viewModelScope.launch {
            val outFile = File(getApplication<Application>().cacheDir, "relay-preview-${UUID.randomUUID()}.audio")
            var localPlayer: MediaPlayer? = null
            var handedOffToPlayer = false
            try {
                val result = KiyoriTtsRelayEngine.synthesizeToAudioFile(
                    context = getApplication(),
                    rawText = sampleText,
                    source = TtsRelaySource.PREVIEW,
                    profileHint = _state.value.config.relayProfileId.takeIf { it.isNotBlank() },
                    outputFile = outFile,
                    preferMp3 = false,
                    rejectSimpleTtsRecursion = false,
                )
                // 在 IO 线程完成数据源绑定与同步 prepare，避免阻塞主线程造成试听卡顿。
                val prepared = withContext(Dispatchers.IO) {
                    val mp = MediaPlayer()
                    localPlayer = mp
                    mp.setDataSource(result.file.absolutePath)
                    mp.prepare()
                    mp
                }
                withContext(Dispatchers.Main) {
                    if (generation != previewGeneration) {
                        runCatching { prepared.release() }
                        localPlayer = null
                        return@withContext
                    }
                    prepared.setOnCompletionListener {
                        runCatching { it.release() }
                        if (mediaPlayer === it) {
                            mediaPlayer = null
                            activePreviewFile = null
                        }
                        runCatching { outFile.delete() }
                    }
                    prepared.setOnErrorListener { mp, _, _ ->
                        runCatching { mp.release() }
                        if (mediaPlayer === mp) {
                            mediaPlayer = null
                            activePreviewFile = null
                        }
                        runCatching { outFile.delete() }
                        true
                    }
                    mediaPlayer = prepared
                    activePreviewFile = outFile
                    handedOffToPlayer = true
                    localPlayer = null
                    prepared.start()
                    _state.update {
                        it.copy(
                            previewing = false,
                            previewMessage = "试听成功 · ${result.profile.name} (${result.latencyMs} ms)",
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    if (generation == previewGeneration) {
                        _state.update { it.copy(previewing = false) }
                    }
                }
                throw cancelled
            } catch (error: Exception) {
                if (generation == previewGeneration) {
                    _state.update {
                        it.copy(
                            previewing = false,
                            previewMessage = null,
                            previewError = KiyoriTtsRelayEngine.sanitizeError(error),
                        )
                    }
                }
            } finally {
                if (!handedOffToPlayer) {
                    localPlayer?.let { mp -> runCatching { mp.release() } }
                    runCatching { outFile.delete() }
                }
            }
        }
    }

    private fun releasePlayer() {
        val player = mediaPlayer
        val file = activePreviewFile
        mediaPlayer = null
        activePreviewFile = null
        if (player != null) {
            // stop() 在未启动状态下会抛 IllegalStateException，必须与 release() 隔离以免泄漏 native 实例。
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        if (file != null) {
            runCatching { file.delete() }
        }
    }

    override fun onCleared() {
        stopPreview()
    }
}
