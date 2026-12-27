package com.kiyori.feature.floating.voice

import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.api.speech.SpeechService
import com.kiyori.runtime.api.speech.SpeechService.RecognitionResult
import com.kiyori.runtime.api.speech.SpeechService.RecognitionState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.*

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechInteractionManagerTest {
    private class Engine(private val delegate: SpeechService = mock()) : SpeechService by delegate {
        val state = MutableStateFlow(RecognitionState.IDLE)
        val result = MutableStateFlow(RecognitionResult(""))
        val error = MutableStateFlow(SpeechService.RecognitionError(0, ""))
        val volume = MutableStateFlow(0f)
        override val recognitionStateFlow = state
        override val recognitionResultFlow = result
        override val recognitionErrorFlow = error
        override val volumeLevelFlow = volume
        override val currentState get() = state.value
        var finish: suspend () -> Unit = {}
        var cancellations = 0
        override suspend fun startRecognition(languageCode: String, continuousMode: Boolean, partialResults: Boolean, audioSource: Int): Boolean {
            state.value = RecognitionState.RECOGNIZING
            return true
        }
        override suspend fun stopRecognition(): Boolean {
            state.value = RecognitionState.PROCESSING
            finish()
            state.value = RecognitionState.IDLE
            return true
        }
        override suspend fun cancelRecognition() { cancellations++; state.value = RecognitionState.IDLE }
    }

    private fun SpeechInteractionManager.observe(
        scope: CoroutineScope,
        allow: (RecognitionResult) -> Boolean = { true },
    ) = scope.launch {
        // 与全屏同样以 collectLatest 同步放行。门控结果可控，不在夹具复制播放策略。
        recognitionResultFlow.collectLatest { frame ->
            if (allow(frame)) handleRecognitionResult(frame.text, frame.isFinal)
        }
    }

    private fun fixture(
        scope: CoroutineScope,
        engine: Engine,
        results: MutableList<String>,
        observeResults: Boolean = true,
        prepare: suspend () -> Unit = {},
        onNoSpeech: () -> Unit = {},
    ): SpeechInteractionManager {
        val context: Context = mock()
        val keyboard: InputMethodManager = mock()
        whenever(context.getSystemService(Context.INPUT_METHOD_SERVICE)).thenReturn(keyboard)
        whenever(context.getString(any())).thenReturn("state")
        return SpeechInteractionManager(context, scope, { text, _ -> results += text }, {}, engine, prepare, onNoSpeech).also {
            it.requestFocus(mock<View>())
            if (observeResults) it.observe(scope)
            assertTrue(it.startListening())
        }
    }

    @Test fun finalSnapshotReplacesRevisedPartialAndSendsImmediatelyAfterStop() = runTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        val manager = fixture(backgroundScope, engine, results)
        runCurrent()
        engine.result.value = RecognitionResult("今天下午")
        runCurrent()
        assertEquals("今天下午", manager.userMessage)
        engine.result.value = RecognitionResult("明天下午")
        runCurrent()
        assertEquals("明天下午", manager.userMessage)
        engine.finish = { engine.result.value = RecognitionResult("明天下午三点", true) }
        manager.stopListening(false)
        runCurrent()
        assertEquals(listOf("明天下午三点"), results)
        assertEquals(0L, currentTime)
        assertFalse(manager.isProcessingSpeech)
        manager.stopListening(true)
    }

    @Test fun segmentFinalDuringStopCannotPrematurelySubmitTheWholeRecording() = runTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        val manager = fixture(backgroundScope, engine, results)
        runCurrent()
        engine.result.value = RecognitionResult("第一句", true)
        runCurrent()
        engine.result.value = RecognitionResult("第二句草稿")
        runCurrent()
        val release = CompletableDeferred<Unit>()
        engine.finish = { release.await(); engine.result.value = RecognitionResult("第二句修正", true) }
        manager.stopListening(false)
        engine.result.value = RecognitionResult("第二句修正", true)
        runCurrent()
        assertEquals("第一句。第二句修正", manager.userMessage)
        assertTrue(results.isEmpty())
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("第一句。第二句修正"), results)
        assertFalse(manager.isProcessingSpeech)
    }

    @Test fun cancelInterruptsPendingOnlineResultAndRejectsLateFinal() = runTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        val manager = fixture(backgroundScope, engine, results)
        runCurrent()
        engine.finish = { awaitCancellation() }
        manager.stopListening(false)
        runCurrent()
        manager.stopListening(true)
        runCurrent()
        manager.handleRecognitionResult("迟到结果", true)
        engine.result.value = RecognitionResult("迟到结果", true)
        runCurrent()
        assertTrue(results.isEmpty())
        assertFalse(manager.isProcessingSpeech)
        assertFalse(manager.isRecording)
        assertTrue(engine.cancellations >= 1)
    }

    @Test fun asynchronousServiceErrorClearsRecordingState() = runTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val context: Context = mock()
        val keyboard: InputMethodManager = mock()
        whenever(context.getSystemService(Context.INPUT_METHOD_SERVICE)).thenReturn(keyboard)
        whenever(context.getString(any())).thenReturn("state")
        val manager = SpeechInteractionManager(
            context = context,
            coroutineScope = backgroundScope,
            onSpeechResult = { text, _ -> results += text },
            onStateChange = {},
            speechService = engine,
            prepareMicrophone = {},
            onError = { errors += it },
        )
        manager.requestFocus(mock<View>())
        manager.startListening()
        runCurrent()
        engine.error.value = SpeechService.RecognitionError(-1, "网络连接超时")
        engine.state.value = RecognitionState.ERROR
        runCurrent()
        assertFalse(manager.isRecording)
        assertFalse(manager.isProcessingSpeech)
        assertTrue(results.isEmpty())
        assertEquals(listOf("网络连接超时"), errors)
    }

    @Test fun sileroVadAutoStopSubmitsFinalResultImmediatelyWithoutSilenceDelay() = runTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        val manager = fixture(backgroundScope, engine, results)
        runCurrent()
        engine.result.value = RecognitionResult("你好世界", true)
        engine.state.value = RecognitionState.IDLE
        runCurrent()
        assertEquals(listOf("你好世界"), results)
        assertEquals(0L, currentTime)
        assertFalse(manager.isRecording)
        assertFalse(manager.isProcessingSpeech)
    }

    @Test fun emptyFinalResultInvokesNoSpeechCallback() = runTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        var noSpeechCount = 0
        val context: Context = mock()
        val keyboard: InputMethodManager = mock()
        whenever(context.getSystemService(Context.INPUT_METHOD_SERVICE)).thenReturn(keyboard)
        whenever(context.getString(any())).thenReturn("state")
        val manager = SpeechInteractionManager(
            context = context,
            coroutineScope = backgroundScope,
            onSpeechResult = { text, _ -> results += text },
            onStateChange = {},
            speechService = engine,
            prepareMicrophone = {},
            onNoSpeech = { noSpeechCount++ },
        )
        manager.requestFocus(mock<View>())
        manager.observe(backgroundScope)
        manager.startListening()
        runCurrent()
        engine.finish = { engine.result.value = RecognitionResult("", true) }
        manager.stopListening(false)
        runCurrent()
        assertTrue(results.isEmpty())
        assertEquals(1, noSpeechCount)
    }

    private fun runTimeoutTest(body: suspend TestScope.() -> Unit) =
        Mockito.mockStatic(KiyoriLogger::class.java).use { runTest(testBody = body) }

    @Test fun refusedFinalCannotReturnThroughIdleStopResubscriptionOrTimeout() = runTimeoutTest {
        for (manualStop in listOf(false, true)) {
            val engine = Engine()
            val results = mutableListOf<String>()
            var unconfirmed = 0
            var offers = 0
            val manager = fixture(backgroundScope, engine, results, observeResults = false) { unconfirmed++ }
            val screen = manager.observe(backgroundScope) { frame ->
                offers++
                frame.confidence < 0.5f
            }
            runCurrent()
            engine.result.value = RecognitionResult("同文", true, 0.2f)
            runCurrent()
            assertEquals("同文", manager.userMessage)
            engine.result.value = RecognitionResult("同文", true, 0.8f)
            runCurrent()
            assertEquals(2, offers)
            assertEquals("同文", manager.userMessage)
            screen.cancel()
            if (manualStop) manager.stopListening(false) else engine.state.value = RecognitionState.IDLE
            runCurrent()
            assertTrue(manager.isProcessingSpeech)
            manager.observe(backgroundScope) {
                offers++
                true
            }
            manager.handleRecognitionResult("同文", true)
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(2, offers)
            assertTrue(results.isEmpty())
            assertEquals(1, unconfirmed)
            assertFalse(manager.isProcessingSpeech)
        }
    }

    @Test fun idleOrStopBeforeCollectorWaitsForApprovalOfTheExactTail() = runTimeoutTest {
        for (manualStop in listOf(false, true)) {
            for (admit in listOf(false, true)) {
                val engine = Engine()
                val results = mutableListOf<String>()
                val manager = fixture(backgroundScope, engine, results, observeResults = false)
                runCurrent()
                engine.result.value = RecognitionResult("与问候无关", true)
                if (manualStop) manager.stopListening(false) else engine.state.value = RecognitionState.IDLE
                runCurrent()
                assertTrue(results.isEmpty())
                assertTrue(manager.isProcessingSpeech)
                manager.observe(backgroundScope) { admit }
                runCurrent()
                assertEquals(admit, results.isNotEmpty())
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(if (admit) listOf("与问候无关") else emptyList(), results)
                assertFalse(manager.isProcessingSpeech)
            }
        }
    }

    @Test fun processingRefusesNewPressAndKeepsEqualSegmentsWithEmptyTail() = runTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        val manager = fixture(backgroundScope, engine, results)
        runCurrent()
        engine.result.value = RecognitionResult("继续", true, 0.3f)
        runCurrent()
        engine.result.value = RecognitionResult("继续", true, 0.7f)
        runCurrent()
        val release = CompletableDeferred<Unit>()
        engine.finish = { release.await(); engine.result.value = RecognitionResult("", true) }
        manager.stopListening(false)
        runCurrent()
        assertFalse(manager.startListening())
        assertEquals("继续。继续", manager.userMessage)
        assertTrue(results.isEmpty())
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("继续。继续"), results)
        assertFalse(manager.isProcessingSpeech)
    }

    @Test fun preparationAndOldStopCannotClaimAReopenedCapture() = runTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        val prepared = CompletableDeferred<Unit>()
        val manager = fixture(backgroundScope, engine, results, prepare = { prepared.await() })
        runCurrent()
        engine.result.value = RecognitionResult("上次识别", true)
        runCurrent()
        prepared.complete(Unit)
        runCurrent()
        assertEquals("", manager.userMessage)
        engine.finish = { awaitCancellation() }
        manager.stopListening(false)
        runCurrent()
        manager.stopListening(true)
        assertTrue(manager.startListening())
        runCurrent()
        assertTrue(manager.isRecording)
        assertTrue(results.isEmpty())
        val release = CompletableDeferred<Unit>()
        engine.finish = { release.await() }
        manager.stopListening(false)
        engine.result.value = RecognitionResult("本次识别", true)
        runCurrent()
        advanceTimeBy(3_001)
        assertTrue(manager.isProcessingSpeech)
        assertTrue(results.isEmpty())
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("本次识别"), results)
    }

    @Test fun partialAndUnobservedFinalRemainUnconfirmed() = runTimeoutTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        var unconfirmed = 0
        val manager = fixture(backgroundScope, engine, results, observeResults = false) { unconfirmed++ }
        val screen = manager.observe(backgroundScope)
        runCurrent()
        engine.result.value = RecognitionResult("临时文字")
        runCurrent()
        assertEquals("临时文字", manager.userMessage)
        manager.stopListening(false)
        advanceTimeBy(3_001)
        assertEquals(1, unconfirmed)
        screen.cancel()
        assertTrue(manager.startListening())
        runCurrent()
        engine.result.value = RecognitionResult("没有收集者", true)
        engine.state.value = RecognitionState.IDLE
        advanceTimeBy(3_001)
        assertEquals(2, unconfirmed)
        assertTrue(results.isEmpty())
    }

    @Test fun staleManagerCannotApproveTheNewOwnersFinalOrStopItsCapture() = runTest {
        val engine = Engine()
        val first = mutableListOf<String>()
        val second = mutableListOf<String>()
        val old = fixture(backgroundScope, engine, first)
        runCurrent()
        old.stopListening(false)
        runCurrent()
        assertTrue(old.isProcessingSpeech)
        val active = fixture(backgroundScope, engine, second)
        runCurrent()
        val cancellations = engine.cancellations
        old.stopListening(true)
        engine.result.value = RecognitionResult("新窗口", true)
        engine.state.value = RecognitionState.IDLE
        advanceTimeBy(3_001)
        assertEquals(cancellations, engine.cancellations)
        assertTrue(first.isEmpty())
        assertEquals(listOf("新窗口"), second)
        assertFalse(active.isProcessingSpeech)
    }
}
