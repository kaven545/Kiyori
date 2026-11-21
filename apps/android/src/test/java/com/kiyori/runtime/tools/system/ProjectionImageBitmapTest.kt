package com.kiyori.runtime.tools.system

import android.app.Application
import android.graphics.Color
import android.media.Image
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProjectionImageBitmapTest {
    private fun image(width: Int, rowPixels: Int, omitLastPadding: Boolean = false): Image {
        val pixels = IntArray(rowPixels * 2) { Color.MAGENTA }
        pixels[0] = Color.RED; pixels[1] = Color.GREEN
        pixels[rowPixels] = Color.BLUE; pixels[rowPixels + 1] = Color.WHITE
        val buffer = ByteBuffer.allocateDirect(pixels.size * 4).order(ByteOrder.nativeOrder())
        buffer.asIntBuffer().put(pixels)
        if (omitLastPadding) buffer.limit((rowPixels + width) * 4)
        val plane = mock<Image.Plane>()
        whenever(plane.buffer).thenReturn(buffer)
        whenever(plane.pixelStride).thenReturn(4)
        whenever(plane.rowStride).thenReturn(rowPixels * 4)
        return mock<Image>().also {
            whenever(it.width).thenReturn(width); whenever(it.height).thenReturn(2)
            whenever(it.planes).thenReturn(arrayOf(plane))
        }
    }
    @Test fun `aligned image remains usable when crop returns its original bitmap`() {
        val bitmap = projectionImageBitmap(image(2, 2))
        try { assertFalse(bitmap.isRecycled); assertEquals(2, bitmap.width); assertEquals(Color.BLUE, bitmap.getPixel(0, 1)) }
        finally { bitmap.recycle() }
    }
    @Test fun `row padding is removed while preserving every content pixel`() {
        val bitmap = projectionImageBitmap(image(2, 4))
        try {
            assertEquals(2, bitmap.width); assertEquals(2, bitmap.height)
            assertEquals(Color.RED, bitmap.getPixel(0, 0)); assertEquals(Color.GREEN, bitmap.getPixel(1, 0))
            assertEquals(Color.BLUE, bitmap.getPixel(0, 1)); assertEquals(Color.WHITE, bitmap.getPixel(1, 1))
        } finally { bitmap.recycle() }
    }
    @Test fun `last row does not require padding bytes that are outside the plane limit`() {
        val bitmap = projectionImageBitmap(image(2, 4, omitLastPadding = true))
        try { assertEquals(Color.WHITE, bitmap.getPixel(1, 1)) }
        finally { bitmap.recycle() }
    }
}
