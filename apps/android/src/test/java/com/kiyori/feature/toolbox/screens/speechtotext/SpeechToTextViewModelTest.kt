package com.kiyori.feature.toolbox.screens.speechtotext

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModelStore
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.SttProfile
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.SttHttpConfig
import com.kiyori.runtime.api.speech.SpeechService
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.mockito.kotlin.*

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechToTextViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val application: Application = mock()
    private val uri: Uri = mock()
    private val store = ViewModelStore()
    private lateinit var root: File
    private val profile = SttProfile("test", "Test", SpeechServiceType.DOUBAO_WEB_STT, SttHttpConfig("", "", ""), 1, 1)
    private var calls = 0
    private var releases = 0

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        root = java.nio.file.Files.createTempDirectory("speech-viewmodel").toFile()
        whenever(application.cacheDir).thenReturn(root)
    }
    @After fun cleanup() {
        store.clear()
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
        root.deleteRecursively()
    }
    private fun model(recognize: suspend () -> String): SpeechToTextViewModel {
        val delegate: SpeechService = mock()
        val service = object : SpeechService by delegate {
            override suspend fun transcribePcm(file: File, languageCode: String, onProgress: (Float) -> Unit): String {
                calls++
                return recognize()
            }
            override fun shutdown() { releases++ }
        }
        return SpeechToTextViewModel(application, SpeechTranscriptionOperations(
            decode = { _, _, dir -> File(dir, "audio.pcm").also { it.writeBytes(ByteArray(3200)) } },
            createService = { _, _ -> service },
        ), dispatcher).also { store.put("workbench", it) }
    }

    @Test fun returningFromPermissionsOnlyClearsMicrophoneDenialAndNeverStartsRecognition() = runTest(dispatcher) {
        val model = model { error("unexpected transcription") }
        model.editText("保留的正文")
        model.reportMicrophoneDenied("同一提示")
        assertTrue(model.state.value.microphoneDenied)
        model.onMicrophoneGranted()
        assertEquals(TranscriptionState(text = "保留的正文"), model.state.value)
        model.reportMicrophoneDenied("同一提示")
        model.reportError("同一提示")
        model.onMicrophoneGranted()
        assertFalse(model.state.value.microphoneDenied)
        assertEquals("同一提示", model.state.value.error)
        model.reportMicrophoneDenied("权限")
        model.dismissError()
        assertEquals(TranscriptionState(text = "保留的正文"), model.state.value)
        runCurrent()
        assertEquals(0, calls)
    }

    @Test fun deniedMicrophoneDoesNotBlockExplicitFileTranscription() = runTest(dispatcher) {
        val model = model { "文件" }
        model.reportMicrophoneDenied("权限")
        model.start(profile, "zh", uri)
        model.reportMicrophoneDenied("迟到的拒绝")
        assertFalse(model.state.value.microphoneDenied)
        runCurrent()
        assertEquals("文件", model.state.value.text)
        assertEquals(1, calls)
        assertNull(model.state.value.error)
    }

    @Test fun completionAppendsOnceAndDuplicateStartCannotChangeActiveProfile() = runTest(dispatcher) {
        val result = CompletableDeferred<String>()
        val model = model { result.await() }
        model.editText("已有正文")
        model.start(profile, "zh", uri)
        model.start(profile.copy(id = "other"), "en", uri)
        runCurrent()
        assertEquals(1, calls)
        assertEquals(profile, model.state.value.activeProfile)
        model.editText("不能覆盖处理中正文")
        result.complete("  新文字  ")
        runCurrent()
        assertEquals("已有正文\n\n新文字", model.state.value.text)
        assertEquals(TranscriptionPhase.IDLE, model.state.value.phase)
        assertEquals(1, releases)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun cancellationRejectsLateNoncancellableResultAndCleansTask() = runTest(dispatcher) {
        val release = CompletableDeferred<Unit>()
        val model = model { withContext(NonCancellable) { release.await(); "迟到结果" } }
        model.editText("保留")
        model.start(profile, "zh", uri)
        runCurrent()
        model.cancel()
        assertEquals(TranscriptionPhase.CANCELLING, model.state.value.phase)
        release.complete(Unit)
        runCurrent()
        assertEquals("保留", model.state.value.text)
        assertNull(model.state.value.error)
        assertFalse(model.state.value.busy)
        assertEquals(1, releases)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun immediateCancelDoesNotLeaveBusyAndNextTaskCanRun() = runTest(dispatcher) {
        val model = model { "完成" }
        model.start(profile, "zh", uri)
        model.cancel()
        runCurrent()
        assertFalse(model.state.value.busy)
        assertEquals(0, calls)
        model.start(profile, "zh", uri)
        runCurrent()
        assertEquals("完成", model.state.value.text)
        assertEquals(1, calls)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun failurePreservesTextAndExportIsCapturedSnapshot() = runTest(dispatcher) {
        val model = model { error("测试服务拒绝") }
        model.editText("原文")
        model.prepareExport()
        model.editText("修改后")
        assertEquals("原文", model.takeExport())
        assertNull(model.takeExport())
        model.start(profile, "zh", uri)
        runCurrent()
        assertEquals("修改后", model.state.value.text)
        assertEquals("测试服务拒绝", model.state.value.error)
        assertFalse(model.state.value.busy)
        assertEquals(1, releases)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun providerTimeoutIsVisibleAndPreservesDocument() = runTest(dispatcher) {
        val model = model { withTimeout(100) { awaitCancellation() } }
        model.editText("原文")
        model.start(profile, "zh", uri)
        advanceUntilIdle()
        assertEquals("原文", model.state.value.text)
        assertTrue(model.state.value.error.orEmpty().contains("超时"))
        assertFalse(model.state.value.busy)
        assertEquals(1, releases)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun clearResetsDurationErrorsAndPreparedExportWithoutTouchingBusyTask() = runTest(dispatcher) {
        val result = CompletableDeferred<String>()
        val model = model { result.await() }
        model.editText("保留")
        model.start(profile, "zh", uri)
        runCurrent()
        model.clear()
        assertTrue(model.state.value.busy)
        assertEquals("保留", model.state.value.text)
        result.complete("完成")
        runCurrent()
        assertEquals(100L, model.state.value.elapsedMillis)
        model.reportError("旧错误")
        model.prepareExport()
        model.clear()
        assertEquals(TranscriptionState(), model.state.value)
        assertNull(model.takeExport())
    }

    @Test fun livePcmIsConsumedBeforeRecordingEndsAndOnlyConfirmedResultIsAppended() = runTest(dispatcher) {
        val finish = CompletableDeferred<Unit>()
        var received = 0
        var stop: java.util.concurrent.atomic.AtomicBoolean? = null
        val delegate: SpeechService = mock()
        val engine = object : SpeechService by delegate {
            override val supportsStreamingPcm = true
            override suspend fun transcribePcmStream(audio: kotlinx.coroutines.flow.Flow<ByteArray>, languageCode: String): String {
                audio.collect { received += it.size }
                return "实时完成"
            }
            override fun shutdown() { releases++ }
        }
        val model = SpeechToTextViewModel(application, SpeechTranscriptionOperations(
            recordStream = { _, signal, audio, level ->
                stop = signal
                level(0.3f, 100)
                audio(ByteArray(3200))
                finish.await()
            }, createService = { _, _ -> engine },
        ), dispatcher).also { store.put("live", it) }
        model.editText("原文")
        model.start(profile, "zh")
        runCurrent()
        assertEquals(3200, received)
        assertEquals(TranscriptionPhase.RECORDING, model.state.value.phase)
        assertEquals("原文", model.state.value.text)
        model.finishRecording()
        assertTrue(stop!!.get())
        finish.complete(Unit)
        runCurrent()
        assertEquals("原文\n\n实时完成", model.state.value.text)
        assertFalse(model.state.value.busy)
        assertEquals(1, releases)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun liveInterimPreviewUpdatesInterimFieldWithoutPollutingTranscript() = runTest(dispatcher) {
        val finish = CompletableDeferred<Unit>()
        val delegate: SpeechService = mock()
        val engine = object : SpeechService by delegate {
            override val supportsStreamingPcm = true
            override val supportsStreamingPcmPartial = true
            override suspend fun transcribePcmStream(
                audio: kotlinx.coroutines.flow.Flow<ByteArray>,
                languageCode: String,
                onPartial: (String) -> Unit,
            ): String {
                audio.collect { onPartial("中间预览") }
                return "最终确认"
            }
            override fun shutdown() { releases++ }
        }
        val model = SpeechToTextViewModel(application, SpeechTranscriptionOperations(
            recordStream = { _, _, audio, level ->
                level(0.4f, 200)
                audio(ByteArray(3200))
                finish.await()
            }, createService = { _, _ -> engine },
        ), dispatcher).also { store.put("live-preview", it) }
        model.editText("已有")
        model.start(profile, "zh")
        runCurrent()
        assertEquals("中间预览", model.state.value.interimText)
        assertEquals("已有", model.state.value.text)
        model.finishRecording()
        finish.complete(Unit)
        runCurrent()
        assertEquals("", model.state.value.interimText)
        assertEquals("已有\n\n最终确认", model.state.value.text)
        assertFalse(model.state.value.busy)
    }
}
