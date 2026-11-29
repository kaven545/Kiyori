package com.kiyori.feature.floating.voice

import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager
import com.kiyori.runtime.api.speech.SpeechService
import com.kiyori.runtime.api.speech.SpeechService.RecognitionResult
import com.kiyori.runtime.api.speech.SpeechService.RecognitionState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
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

    private fun fixture(scope: CoroutineScope, engine: Engine, results: MutableList<String>): SpeechInteractionManager {
        val context: Context = mock()
        val keyboard: InputMethodManager = mock()
        whenever(context.getSystemService(Context.INPUT_METHOD_SERVICE)).thenReturn(keyboard)
        whenever(context.getString(any())).thenReturn("state")
        return SpeechInteractionManager(context, scope, { text, _ -> results += text }, {}, engine, {}).also {
            it.requestFocus(mock<View>())
            it.startListening()
        }
    }

    @Test fun finalSnapshotReplacesRevisedPartialAndSendsImmediatelyAfterStop() = runTest {
        val engine = Engine()
        val results = mutableListOf<String>()
        val manager = fixture(backgroundScope, engine, results)
        runCurrent()
        manager.handleRecognitionResult("今天下午", false)
        manager.handleRecognitionResult("明天下午", false)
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
        manager.handleRecognitionResult("第一句", true)
        manager.handleRecognitionResult("第二句草稿", false)
        val release = CompletableDeferred<Unit>()
        engine.finish = { release.await(); engine.result.value = RecognitionResult("第二句修正", true) }
        manager.stopListening(false)
        manager.handleRecognitionResult("第二句修正", true)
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
        manager.startListening()
        runCurrent()
        engine.finish = { engine.result.value = RecognitionResult("", true) }
        manager.stopListening(false)
        runCurrent()
        assertTrue(results.isEmpty())
        assertEquals(1, noSpeechCount)
    }
}
