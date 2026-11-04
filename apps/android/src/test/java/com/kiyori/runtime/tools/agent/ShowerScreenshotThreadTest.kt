package com.kiyori.runtime.tools.agent

import android.app.Application
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import com.ai.assistance.showerclient.ShowerVideoRenderer
import java.io.OutputStream
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ShowerScreenshotThreadTest {
    private fun fixture(test: (ShowerVideoRenderer, Bitmap, () -> PixelCopy.OnPixelCopyFinishedListener) -> Unit) {
        val bitmap = Mockito.mock(Bitmap::class.java)
        val surface = Mockito.mock(Surface::class.java)
        var listener: PixelCopy.OnPixelCopyFinishedListener? = null
        Mockito.mockStatic(Bitmap::class.java).use { factory ->
            factory.`when`<Bitmap> { Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888) }.thenReturn(bitmap)
            Mockito.mockStatic(PixelCopy::class.java).use { pixelCopy ->
                pixelCopy.`when`<Unit> {
                    PixelCopy.request(Mockito.same(surface), Mockito.same(bitmap),
                        Mockito.any(PixelCopy.OnPixelCopyFinishedListener::class.java), Mockito.any(Handler::class.java))
                }.thenAnswer { call -> listener = call.getArgument(2); null }
                val renderer = ShowerVideoRenderer().apply { attach(surface, 4, 3) }
                try {
                    test(renderer, bitmap) { requireNotNull(listener) }
                } finally {
                    renderer.detach()
                }
            }
        }
    }

    @Test fun successfulCopyEncodesOffMainAndRecyclesAfterEncoding() = fixture { renderer, bitmap, callback ->
        val payload = byteArrayOf(1, 2, 3)
        Mockito.`when`(bitmap.compress(Mockito.any(), Mockito.anyInt(), Mockito.any())).thenAnswer { call ->
            assertNotSame(Looper.getMainLooper(), Looper.myLooper())
            Mockito.verify(bitmap, Mockito.never()).recycle()
            call.getArgument<OutputStream>(2).write(payload)
            true
        }
        runBlocking {
            val pending = async(start = CoroutineStart.UNDISPATCHED) { renderer.captureCurrentFramePng() }
            callback().onPixelCopyFinished(PixelCopy.SUCCESS)
            assertArrayEquals(payload, pending.await())
        }
        Mockito.verify(bitmap).recycle()
    }

    @Test fun cancellationKeepsPixelCopyTargetAliveUntilItsLateCallback() = fixture { renderer, bitmap, callback ->
        runBlocking {
            val pending = async(start = CoroutineStart.UNDISPATCHED) { renderer.captureCurrentFramePng() }
            pending.cancelAndJoin()
            Mockito.verify(bitmap, Mockito.never()).recycle()
            callback().onPixelCopyFinished(PixelCopy.SUCCESS)
            assertTrue(pending.isCancelled)
        }
        Mockito.verify(bitmap).recycle()
        Mockito.verify(bitmap, Mockito.never()).compress(Mockito.any(), Mockito.anyInt(), Mockito.any())
    }

    @Test fun failedCopyReturnsNoImageAndRecycles() = fixture { renderer, bitmap, callback ->
        runBlocking {
            val pending = async(start = CoroutineStart.UNDISPATCHED) { renderer.captureCurrentFramePng() }
            callback().onPixelCopyFinished(PixelCopy.ERROR_SOURCE_INVALID)
            assertNull(pending.await())
        }
        Mockito.verify(bitmap).recycle()
        Mockito.verify(bitmap, Mockito.never()).compress(Mockito.any(), Mockito.anyInt(), Mockito.any())
    }

    @Test fun failedEncodingReturnsNoImageAndRecycles() = fixture { renderer, bitmap, callback ->
        Mockito.`when`(bitmap.compress(Mockito.any(), Mockito.anyInt(), Mockito.any())).thenReturn(false)
        runBlocking {
            val pending = async(start = CoroutineStart.UNDISPATCHED) { renderer.captureCurrentFramePng() }
            callback().onPixelCopyFinished(PixelCopy.SUCCESS)
            assertNull(pending.await())
        }
        Mockito.verify(bitmap).recycle()
    }
}
