package com.kiyori.data.imageprocessing

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageFilesTest {
    private fun image(root: File, name: String, width: Int, height: Int, color: Int): WorkbenchImage {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        val file = File(root, "$name.png")
        try { file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } } finally { bitmap.recycle() }
        return WorkbenchImage(name, file, name, ImageSize(width, height), file.length())
    }
    @Test fun stitchProducesActualLayoutColorsAndPreservesOriginalBytes() {
        val root = Files.createTempDirectory("image-stitch-test").toFile()
        try {
            val files = ImageFiles(RuntimeEnvironment.getApplication(), root) { false }
            val red = image(root, "red", 20, 40, Color.RED); val blue = image(root, "blue", 10, 10, Color.BLUE)
            val original = red.file.readBytes()
            val product = files.stitch(listOf(red, blue), StitchDirection.VERTICAL, true, 2, 2, Color.WHITE, ImageOutputFormat.PNG, 100) {}
            assertEquals(ImageSize(14, 36), product.size)
            val result = BitmapFactory.decodeFile(product.file.absolutePath)
            try {
                assertEquals(Color.WHITE, result.getPixel(0, 0)); assertEquals(Color.RED, result.getPixel(4, 4))
                assertEquals(Color.WHITE, result.getPixel(5, 22)); assertEquals(Color.BLUE, result.getPixel(4, 25))
            } finally { result.recycle() }
            assertArrayEquals(original, red.file.readBytes())
        } finally { root.deleteRecursively() }
    }
    @Test fun resizingAndJpegAlphaFlattenUseRequestedPixelsAndWhiteBackground() {
        val root = Files.createTempDirectory("image-resize-test").toFile()
        try {
            val files = ImageFiles(RuntimeEnvironment.getApplication(), root) { false }
            val source = image(root, "transparent", 40, 20, Color.TRANSPARENT)
            val product = files.compress(source, ImageSize(20, 10), ImageOutputFormat.JPEG, 80, Color.TRANSPARENT)
            assertEquals(ImageSize(20, 10), files.dimensions(product.file))
            val bitmap = BitmapFactory.decodeFile(product.file.absolutePath)
            try { val pixel = bitmap.getPixel(5, 5); assertTrue(Color.red(pixel) >= 250 && Color.green(pixel) >= 250 && Color.blue(pixel) >= 250) }
            finally { bitmap.recycle() }
            val png = files.compress(source, ImageSize(10, 5), ImageOutputFormat.PNG, 100, Color.WHITE)
            val transparent = BitmapFactory.decodeFile(png.file.absolutePath)
            try { assertEquals(0, Color.alpha(transparent.getPixel(1, 1))) } finally { transparent.recycle() }
            val cancelled = ImageFiles(RuntimeEnvironment.getApplication(), root) { true }
            assertThrows(CancellationException::class.java) { cancelled.compress(source, ImageSize(20, 10), ImageOutputFormat.PNG, 100, Color.WHITE) }
        } finally { root.deleteRecursively() }
    }
}
