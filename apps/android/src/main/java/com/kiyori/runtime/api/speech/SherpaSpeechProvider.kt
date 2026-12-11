package com.kiyori.runtime.api.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.ai.assistance.operit.util.AssetCopyUtils
import com.k2fsa.sherpa.ncnn.*
import com.k2fsa.sherpa.ncnn.ModelConfig
import com.k2fsa.sherpa.ncnn.RecognizerConfig
import com.k2fsa.sherpa.ncnn.SherpaNcnn
import com.k2fsa.sherpa.ncnn.getDecoderConfig
import com.k2fsa.sherpa.ncnn.getFeatureExtractorConfig
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.OperitPaths
import com.kiyori.runtime.api.speech.SpeechPrerollStore
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 基于sherpa-ncnn的本地语音识别实现 sherpa-ncnn是一个轻量级、高性能的语音识别引擎，比Whisper更适合移动端 参考:
 * https://github.com/k2-fsa/sherpa-ncnn
 */
@SuppressLint("MissingPermission")
class SherpaSpeechProvider(private val context: Context) : SpeechService {
    companion object {
        private const val TAG = "SherpaSpeechProvider"
    }

    private var recognizer: SherpaNcnn? = null
    private var modelLease: Closeable? = null
    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private val scope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)

    private fun clearAndReleaseAudioRecord() {
        val record = audioRecord
        audioRecord = null

        if (record != null) {
            try {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "Error stopping AudioRecord", e)
            }
            try {
                record.release()
            } catch (e: Exception) {
                AppLogger.w(TAG, "Error releasing AudioRecord", e)
            }
        }
    }

    private val _recognitionState = MutableStateFlow(SpeechService.RecognitionState.UNINITIALIZED)
    override val currentState: SpeechService.RecognitionState
        get() = _recognitionState.value
    override val recognitionStateFlow: StateFlow<SpeechService.RecognitionState> =
            _recognitionState.asStateFlow()

    private val _recognitionResult = MutableStateFlow(SpeechService.RecognitionResult(""))
    override val recognitionResultFlow: StateFlow<SpeechService.RecognitionResult> =
            _recognitionResult.asStateFlow()

    private val _recognitionError = MutableStateFlow(SpeechService.RecognitionError(0, ""))
    override val recognitionErrorFlow: StateFlow<SpeechService.RecognitionError> =
            _recognitionError.asStateFlow()

    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()
    
    // 添加音量级别Flow实现
    private val _volumeLevelFlow = MutableStateFlow(0f)
    override val volumeLevelFlow: StateFlow<Float> = _volumeLevelFlow.asStateFlow()

    override val isRecognizing: Boolean
        get() = currentState == SpeechService.RecognitionState.RECOGNIZING

    // 音量计算相关常量
    private val VOLUME_SMOOTHING_FACTOR = 0.1f // 平滑因子
    private var currentVolume = 0f

    private val initializeMutex = Mutex()
    private val recognitionMutex = Mutex()

    override suspend fun initialize(): Boolean {
        if (isInitialized.value) return true
        return initializeMutex.withLock {
            if (isInitialized.value) return@withLock true
            AppLogger.d(TAG, "Initializing sherpa-ncnn...")
            try {
                withContext(Dispatchers.IO) {
                    createRecognizer()
                    if (recognizer != null) {
                        AppLogger.d(TAG, "sherpa-ncnn initialized successfully")
                        _isInitialized.value = true
                        _recognitionState.value = SpeechService.RecognitionState.IDLE
                        true
                    } else {
                        AppLogger.e(TAG, "Failed to create sherpa-ncnn recognizer")
                        _recognitionState.value = SpeechService.RecognitionState.ERROR
                        if (_recognitionError.value.message.isBlank()) {
                            _recognitionError.value =
                                SpeechService.RecognitionError(-1, "Failed to initialize recognizer")
                        }
                        false
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "Failed to initialize sherpa-ncnn", e)
                _recognitionState.value = SpeechService.RecognitionState.ERROR
                _recognitionError.value =
                    SpeechService.RecognitionError(-1, e.message ?: "Unknown error")
                false
            }
        }
    }

    private fun createRecognizer() {
        val lease = SherpaSttModels.acquireLease()
        val localModelDir: File = try {
            SherpaSttModels.resolveReadyModelDir(context) ?: run {
                if (SherpaSttModels.hasBundledAssets(context)) {
                    val targetDir = File(OperitPaths.sherpaNcnnModelsDir(context), SherpaSttModels.MODEL_DIR_NAME)
                    AssetCopyUtils.copyAssetDirRecursive(
                        context,
                        SherpaSttModels.ASSET_MODEL_DIR,
                        targetDir,
                    )
                } else {
                    lease.close()
                    _recognitionState.value = SpeechService.RecognitionState.ERROR
                    _recognitionError.value = SpeechService.RecognitionError(
                        SherpaSttModels.ERROR_CODE_MODEL_NOT_INSTALLED,
                        SherpaSttModels.MODEL_NOT_INSTALLED_MESSAGE,
                    )
                    return
                }
            }
        } catch (e: IOException) {
            lease.close()
            AppLogger.e(TAG, "Failed to prepare model files.", e)
            _recognitionState.value = SpeechService.RecognitionState.ERROR
            _recognitionError.value =
                SpeechService.RecognitionError(-1, "准备本地语音模型文件失败，请重新下载或导入离线模型。")
            return
        }

        val featConfig = getFeatureExtractorConfig(sampleRate = 16000.0f, featureDim = 80)

        val modelConfig =
                ModelConfig(
                        encoderParam =
                                File(localModelDir, "encoder_jit_trace-pnnx.ncnn.param")
                                        .absolutePath,
                        encoderBin =
                                File(localModelDir, "encoder_jit_trace-pnnx.ncnn.bin").absolutePath,
                        decoderParam =
                                File(localModelDir, "decoder_jit_trace-pnnx.ncnn.param")
                                        .absolutePath,
                        decoderBin =
                                File(localModelDir, "decoder_jit_trace-pnnx.ncnn.bin").absolutePath,
                        joinerParam =
                                File(localModelDir, "joiner_jit_trace-pnnx.ncnn.param")
                                        .absolutePath,
                        joinerBin =
                                File(localModelDir, "joiner_jit_trace-pnnx.ncnn.bin").absolutePath,
                        tokens = File(localModelDir, "tokens.txt").absolutePath,
                        numThreads = 4,
                        useGPU = false
                )

        val decoderConfig = getDecoderConfig(method = "greedy_search", numActivePaths = 4)

        val recognizerConfig =
                RecognizerConfig(
                        featConfig = featConfig,
                        modelConfig = modelConfig,
                        decoderConfig = decoderConfig,
                        enableEndpoint = true,
                        rule1MinTrailingSilence = 2.4f,
                        rule2MinTrailingSilence = 1.2f,
                        rule3MinUtteranceLength = 20.0f,
                        hotwordsFile = "",
                        hotwordsScore = 1.5f
                )

        try {
            recognizer =
                SherpaNcnn(
                    config = recognizerConfig,
                    assetManager = null // Force using newFromFile
                )
            modelLease?.close()
            modelLease = lease
        } catch (error: Throwable) {
            lease.close()
            throw error
        }
    }

    /**
     * 计算音频缓冲区的音量级别
     * 
     * @param buffer 音频数据缓冲区
     * @return 音量级别，范围在0.0-1.0之间
     */
    private fun calculateVolumeLevel(buffer: ShortArray, size: Int): Float {
        if (size <= 0) return 0f
        
        var sum = 0.0
        for (i in 0 until size) {
            sum += abs(buffer[i].toDouble())
        }
        
        // 计算平均振幅
        val average = sum / size
        
        // 转换为分贝值 (相对于最大振幅)
        val maxAmplitude = 32768.0
        val db = if (average > 0) 20 * log10(average / maxAmplitude) else -160.0
        
        // 将分贝值映射到0-1范围 (典型语音范围约为-60dB到0dB)
        val normalizedDb = (db + 60.0) / 60.0
        val volume = normalizedDb.coerceIn(0.0, 1.0).toFloat()
        
        // 应用平滑处理
        currentVolume = currentVolume * (1 - VOLUME_SMOOTHING_FACTOR) + volume * VOLUME_SMOOTHING_FACTOR
        
        return currentVolume
    }

    override suspend fun startRecognition(
            languageCode: String,
            continuousMode: Boolean,
            partialResults: Boolean,
            audioSource: Int,
    ): Boolean {
        return recognitionMutex.withLock {
            if (!isInitialized.value) {
                if (!initialize()) return@withLock false
            }
            if (
                currentState == SpeechService.RecognitionState.PREPARING ||
                    currentState == SpeechService.RecognitionState.PROCESSING ||
                    currentState == SpeechService.RecognitionState.RECOGNIZING ||
                    recordingJob?.isActive == true
            ) {
                return@withLock false
            }

            // 防御性清理：避免上一次异常/竞态导致 AudioRecord 遗留
            clearAndReleaseAudioRecord()

            _recognitionState.value = SpeechService.RecognitionState.PREPARING
            // 清空上一轮的识别结果，避免新的订阅者立刻收到旧的 StateFlow 值
            _recognitionResult.value = SpeechService.RecognitionResult(text = "", isFinal = false, confidence = 0f)
            recognizer?.reset(false) // 使用SherpaNcnn中的reset方法，参数为false不重新创建识别器

            val pendingPcm = SpeechPrerollStore.consumePending()
            if (pendingPcm != null && pendingPcm.isNotEmpty()) {
                try {
                    recognizer?.let { recognizerInstance ->
                        val samples = FloatArray(pendingPcm.size) { i -> pendingPcm[i] / 32768.0f }
                        recognizerInstance.acceptSamples(samples)
                        while (recognizerInstance.isReady()) {
                            recognizerInstance.decode()
                        }
                    }
                    AppLogger.d(TAG, "Applied preroll: samples=${pendingPcm.size}")
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Failed to apply preroll", e)
                }
            }

            val sampleRateInHz = 16000
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBufferSize = AudioRecord.getMinBufferSize(sampleRateInHz, channelConfig, audioFormat)

            if (minBufferSize <= 0) {
                AppLogger.e(TAG, "AudioRecord.getMinBufferSize returned invalid size: $minBufferSize")
                _recognitionState.value = SpeechService.RecognitionState.ERROR
                _recognitionError.value = SpeechService.RecognitionError(-2, "Invalid AudioRecord buffer size")
                return@withLock false
            }

            audioRecord =
                    AudioRecord(
                            audioSource,
                            sampleRateInHz,
                            channelConfig,
                            audioFormat,
                            minBufferSize * 2
                    )
            val recordInstance = audioRecord
            if (recordInstance == null || recordInstance.state != AudioRecord.STATE_INITIALIZED) {
                AppLogger.e(TAG, "AudioRecord is not initialized (state=${recordInstance?.state})")
                clearAndReleaseAudioRecord()
                _recognitionState.value = SpeechService.RecognitionState.ERROR
                _recognitionError.value = SpeechService.RecognitionError(-3, "AudioRecord not initialized")
                return@withLock false
            }
            try {
                recordInstance.startRecording()
            } catch (e: Exception) {
                AppLogger.e(TAG, "AudioRecord.startRecording failed", e)
                clearAndReleaseAudioRecord()
                _recognitionState.value = SpeechService.RecognitionState.ERROR
                _recognitionError.value = SpeechService.RecognitionError(-4, e.message ?: "AudioRecord start failed")
                return@withLock false
            }
            _recognitionState.value = SpeechService.RecognitionState.RECOGNIZING
            // 重置音量
            currentVolume = 0f
            _volumeLevelFlow.value = 0f
            AppLogger.d(TAG, "Started recording")

            recordingJob =
                    scope.launch {
                    try {
                        val audioBuffer = ShortArray(1600)
                        var lastText = ""
                        // 全部帧交给模型自己的端点检测。先用 VAD 丢帧会切掉轻声、句首和尾音，
                        // 单个静音帧也不等于一句结束；保留静音才能让模型按 trailing-silence 判句。
                        while (isActive && _recognitionState.value == SpeechService.RecognitionState.RECOGNIZING) {
                            val ret = recordInstance.read(audioBuffer, 0, audioBuffer.size, AudioRecord.READ_NON_BLOCKING)
                            check(ret >= 0) { "麦克风读取失败（$ret）" }
                            if (ret == 0) { delay(10); continue }
                            SpeechPrerollStore.appendPcm(audioBuffer, ret)
                            _volumeLevelFlow.value = calculateVolumeLevel(audioBuffer, ret)
                            val engine = checkNotNull(recognizer)
                            engine.acceptSamples(FloatArray(ret) { audioBuffer[it] / 32768f })
                            while (engine.isReady()) { currentCoroutineContext().ensureActive(); engine.decode() }
                            val text = engine.text
                            val endpoint = engine.isEndpoint()
                            if (text.isNotBlank() && (endpoint || partialResults && lastText != text)) {
                                lastText = text
                                _recognitionResult.value = SpeechService.RecognitionResult(text, isFinal = endpoint)
                            }
                            if (endpoint) {
                                engine.reset(false)
                                lastText = ""
                                if (!continuousMode) return@launch
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Recording loop failed", e)
                        _recognitionError.value = SpeechService.RecognitionError(-5, "麦克风采集或本地识别失败")
                        _recognitionState.value = SpeechService.RecognitionState.ERROR
                    } finally {
                        withContext(NonCancellable) {
                            clearAndReleaseAudioRecord()
                            if (_recognitionState.value == SpeechService.RecognitionState.RECOGNIZING)
                                _recognitionState.value = SpeechService.RecognitionState.IDLE
                            _volumeLevelFlow.value = 0f
                        }
                        AppLogger.d(TAG, "Stopped recording.")
                    }
                    }
            return@withLock true
        }
    }

    override suspend fun stopRecognition(): Boolean {
        return recognitionMutex.withLock {
            if (recordingJob?.isActive == true &&
                            _recognitionState.value == SpeechService.RecognitionState.RECOGNIZING
            ) {
                AppLogger.d(TAG, "Stopping recognition...")
                // 非阻塞 read 可直接取消并等待采集线程释放；不要从另一线程 stop 制造读取错误。
                _recognitionState.value =
                        SpeechService.RecognitionState.PROCESSING // Indicate processing then idle

                recordingJob?.cancelAndJoin()
                recordingJob = null

                try {
                    // inputFinished 只是结束输入；补齐模型右侧上下文并排空 decode 才能取最终文字。
                    withContext(Dispatchers.Default) {
                        val engine = checkNotNull(recognizer)
                        engine.acceptSamples(FloatArray(8000))
                        engine.inputFinished()
                        while (engine.isReady()) { currentCoroutineContext().ensureActive(); engine.decode() }
                        _recognitionResult.value = SpeechService.RecognitionResult(text = engine.text, isFinal = true)
                    }
                    _recognitionState.value = SpeechService.RecognitionState.IDLE
                    return@withLock true
                } catch (cancelled: CancellationException) {
                    _recognitionState.value = SpeechService.RecognitionState.IDLE
                    throw cancelled
                } catch (error: Exception) {
                    // 解码失败不能卡在 PROCESSING，也不能把旧 partial 冒充最终结果。
                    AppLogger.e(TAG, "Finalize recognition failed", error)
                    _recognitionError.value = SpeechService.RecognitionError(-5, "本地识别收尾失败，请重新录音")
                    _recognitionState.value = SpeechService.RecognitionState.ERROR
                    return@withLock false
                } finally {
                    clearAndReleaseAudioRecord()
                    _volumeLevelFlow.value = 0f
                }
            }
            return@withLock false
        }
    }

    override suspend fun cancelRecognition() {
        recognitionMutex.withLock {
            withContext(NonCancellable) {
                recordingJob?.cancelAndJoin()
                recordingJob = null
                clearAndReleaseAudioRecord()
                _recognitionState.value = SpeechService.RecognitionState.IDLE
                _volumeLevelFlow.value = 0f
                // 同步清空识别文本，避免下次订阅拿到旧文本。
                _recognitionResult.value = SpeechService.RecognitionResult(text = "", isFinal = false, confidence = 0f)
            }
        }
    }

    override fun shutdown() {
        // 同步停止录音、取消业务协程并重置状态，原生 recognizer 释放切到后台 IO，避免主线程 onCleared 卡顿。
        recordingJob?.cancel()
        recordingJob = null
        clearAndReleaseAudioRecord()
        val recognizerToRelease = recognizer
        val leaseToRelease = modelLease
        recognizer = null
        modelLease = null
        _isInitialized.value = false
        _recognitionState.value = SpeechService.RecognitionState.UNINITIALIZED
        _volumeLevelFlow.value = 0f
        _recognitionResult.value = SpeechService.RecognitionResult(text = "", isFinal = false, confidence = 0f)
        scope.cancel()
        if (recognizerToRelease != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    runCatching { recognizerToRelease.release() }
                } finally {
                    runCatching { leaseToRelease?.close() }
                }
            }
        } else {
            runCatching { leaseToRelease?.close() }
        }
    }

    override suspend fun getSupportedLanguages(): List<String> =
            withContext(Dispatchers.IO) {
                return@withContext listOf("zh", "en")
            }

    // This method is for non-streaming recognition, which we are not using with sherpa-ncnn's
    // streaming API.
    // We can leave it as a no-op or throw an exception if called.
    override suspend fun recognize(audioData: FloatArray) {
        // Not implemented for streaming recognizer
        withContext(Dispatchers.Main) {
            _recognitionError.value =
                    SpeechService.RecognitionError(
                            -10,
                            "Batch recognition not supported in this provider"
                    )
            _recognitionState.value = SpeechService.RecognitionState.ERROR
        }
    }

    override suspend fun transcribePcm(file: File, languageCode: String, onProgress: (Float) -> Unit): String {
        SpeechPcmAudio.validate(file)
        check(initialize()) {
            _recognitionError.value.message.ifBlank { "本地识别引擎初始化失败" }
        }
        return recognitionMutex.withLock {
            check(currentState == SpeechService.RecognitionState.IDLE) { "本地语音引擎正在使用，请结束其他语音任务" }
            _recognitionState.value = SpeechService.RecognitionState.PROCESSING
            try {
                withContext(Dispatchers.IO) {
                    val engine = checkNotNull(recognizer)
                    engine.reset(false)
                    val text = StringBuilder()
                    file.inputStream().buffered().use { input ->
                        val bytes = ByteArray(3200)
                        var processed = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            // InputStream.readNBytes 在最低 Android API 上不可用，完整读取避免奇数字节分块。
                            var count = 0
                            while (count < bytes.size) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(bytes, count, bytes.size - count)
                                if (read < 0) break
                                count += read
                            }
                            if (count == 0) break
                            require(count % 2 == 0) { "PCM16 数据不完整" }
                            engine.acceptSamples(FloatArray(count / 2) { index ->
                                ((bytes[index * 2].toInt() and 255) or (bytes[index * 2 + 1].toInt() shl 8)).toShort() / 32768f
                            })
                            while (engine.isReady()) {
                                currentCoroutineContext().ensureActive()
                                engine.decode()
                            }
                            if (engine.isEndpoint()) {
                                if (engine.text.isNotBlank()) { text.append(engine.text); text.append('\n') }
                                engine.reset(false)
                            }
                            processed += count
                            onProgress(processed.toFloat() / file.length())
                        }
                    }
                    engine.acceptSamples(FloatArray(8000))
                    engine.inputFinished()
                    while (engine.isReady()) { currentCoroutineContext().ensureActive(); engine.decode() }
                    text.append(engine.text)
                    text.toString().trim()
                }
            } finally {
                recognizer?.reset(false)
                _recognitionState.value = SpeechService.RecognitionState.IDLE
            }
        }
    }
}
