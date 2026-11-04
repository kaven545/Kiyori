package com.kiyori.runtime.tools.agent

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AgentScreenshotRegistrationTest {
    @Test fun captureAndRegistrationStayOffMainAndKeepOriginalDimensions() {
        val bitmap = Mockito.mock(Bitmap::class.java)
        val result = runBlocking {
            captureAndRegisterAgentScreenshot(
                capture = {
                    assertNotSame(Looper.getMainLooper(), Looper.myLooper())
                    bitmap to (1080 to 1920)
                },
                register = {
                    assertNotSame(Looper.getMainLooper(), Looper.myLooper())
                    assertSame(bitmap, it)
                    Mockito.verify(bitmap, Mockito.never()).recycle()
                    "image-link" to (540 to 960)
                }
            )
        }
        assertEquals("image-link" to (1080 to 1920), result)
        Mockito.verify(bitmap).recycle()
    }

    @Test fun missingCaptureDoesNotRegisterOrChangeDimensions() = runBlocking {
        val result = captureAndRegisterAgentScreenshot(
            capture = { null to (1080 to 1920) },
            register = { error("Missing bitmap must not be registered") }
        )
        assertEquals(null to null, result)
    }

    @Test fun registrationFailureRecyclesAndPropagatesTheOriginalError() {
        val bitmap = Mockito.mock(Bitmap::class.java)
        val failure = IllegalStateException("registration failed")
        try {
            runBlocking {
                captureAndRegisterAgentScreenshot(
                    capture = { bitmap to null },
                    register = { throw failure }
                )
            }
            fail("Registration failure must propagate")
        } catch (error: IllegalStateException) {
            // 协程栈恢复可复制异常，但必须保留原异常对象作为 cause。
            assertTrue(generateSequence<Throwable>(error) { it.cause }.any { it === failure })
        }
        Mockito.verify(bitmap).recycle()
    }

    @Test fun registrationCancellationRecyclesAndPreservesCancellation() {
        val bitmap = Mockito.mock(Bitmap::class.java)
        val cancellation = CancellationException("cancel registration")
        try {
            runBlocking {
                captureAndRegisterAgentScreenshot(
                    capture = { bitmap to null },
                    register = { throw cancellation }
                )
            }
            fail("Registration cancellation must propagate")
        } catch (error: CancellationException) {
            assertEquals(cancellation.message, error.message)
        }
        Mockito.verify(bitmap).recycle()
    }
}
