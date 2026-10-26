package com.kiyori.data.anima

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnimaImageExportTest {
    @Test fun haremOriginalCopiesExactBytesAndSquareExportReallyChangesDimensions() {
        val source = Files.createTempFile("anima-harem-export", ".png").toFile()
        try {
            for (canvas in AnimaCanvases.harem) {
                val bitmap = Bitmap.createBitmap(canvas.width, canvas.height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.GREEN)
                source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                bitmap.recycle()
                val original = source.readBytes()
                assertEquals(AnimaExportSize(canvas.width, canvas.height), AnimaImageExport.originalSize(source))
                val exact = ByteArrayOutputStream().also { AnimaImageExport.write(source, it, AnimaExportSize(canvas.width, canvas.height)) }.toByteArray()
                assertArrayEquals(original, exact)
                val square = ByteArrayOutputStream().also { AnimaImageExport.write(source, it, AnimaExportSize(512, 512)) }.toByteArray()
                val result = BitmapFactory.decodeByteArray(square, 0, square.size)
                assertEquals(512, result.width); assertEquals(512, result.height)
                assertEquals(Color.GREEN, result.getPixel(256, 256)); result.recycle()
                assertArrayEquals(original, source.readBytes())
            }
        } finally { source.delete() }
    }

    @Test fun explicit4kExportChangesOnlyTheCopyAndOriginalExportKeepsExactBytes() {
        val source = Files.createTempFile("anima-export", ".png").toFile()
        try {
            val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.BLUE)
            source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            val original = source.readBytes()
            val exact = ByteArrayOutputStream().also { AnimaImageExport.write(source, it, AnimaExportSize()) }.toByteArray()
            assertArrayEquals(original, exact)
            val bytes = ByteArrayOutputStream().also { AnimaImageExport.write(source, it, AnimaExportSize(3840, 2160)) }.toByteArray()
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertEquals(3840, decoded.width); assertEquals(2160, decoded.height)
            assertEquals(Color.BLUE, decoded.getPixel(0, 0)); assertEquals(Color.BLUE, decoded.getPixel(3839, 2159))
            decoded.recycle()
            assertArrayEquals(original, source.readBytes())
            for (size in listOf(AnimaExportSize(0, 512), AnimaExportSize(Int.MAX_VALUE, 512), AnimaExportSize(512, 4097)))
                assertThrows(IllegalArgumentException::class.java) { AnimaImageExport.write(source, ByteArrayOutputStream(), size) }
        } finally { source.delete() }
    }
}
