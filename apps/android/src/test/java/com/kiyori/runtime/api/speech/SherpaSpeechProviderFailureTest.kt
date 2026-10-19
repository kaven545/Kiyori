package com.kiyori.runtime.api.speech

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.mock

class SherpaSpeechProviderFailureTest {
    @Test fun finalizationFailureLeavesErrorInsteadOfProcessingAndCanBeCancelled() = runTest {
        mockStatic(Log::class.java).use {
            val provider = SherpaSpeechProvider(mock<Context>())
            // 不加载真实 JNI/模型：模拟采集已启动、但收尾时引擎已失效的错误路径。
            val jobField = provider.javaClass.getDeclaredField("recordingJob").apply { isAccessible = true }
            val recording = Job()
            jobField.set(provider, recording)
            @Suppress("UNCHECKED_CAST")
            val state = provider.javaClass.getDeclaredField("_recognitionState").run {
                isAccessible = true
                get(provider) as MutableStateFlow<SpeechService.RecognitionState>
            }
            state.value = SpeechService.RecognitionState.RECOGNIZING
            assertFalse(provider.stopRecognition())
            assertTrue(recording.isCancelled)
            assertNull(jobField.get(provider))
            assertEquals(SpeechService.RecognitionState.ERROR, provider.currentState)
            assertEquals(-5, provider.recognitionErrorFlow.value.code)
            assertFalse(provider.recognitionResultFlow.value.isFinal)
            provider.cancelRecognition()
            assertEquals(SpeechService.RecognitionState.IDLE, provider.currentState)
        }
    }
}
