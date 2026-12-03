package com.kiyori.feature.documents

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], manifest = Config.NONE, application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentOfficeImportTest {
    @Test fun `shared image input keeps original bytes and cleans malformed input`() = runBlocking {
        val root = Files.createTempDirectory("office-input-test-").toFile()
        try {
            val source = File(root, "selected.png")
            val image = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
            try { source.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
            finally { image.recycle() }
            val input = copyDocumentImageInput(RuntimeEnvironment.getApplication(), root, Uri.fromFile(source))
            assertEquals("png", input.extension)
            assertArrayEquals(source.readBytes(), input.readBytes())
            assertTrue(input.delete())
            val malformed = File(root, "broken.png").apply { writeText("this is not an image") }
            try { copyDocumentImageInput(RuntimeEnvironment.getApplication(), root, Uri.fromFile(malformed)); fail("malformed input accepted") }
            catch (_: IllegalArgumentException) { /* 输入校验失败时必须已清理临时文件。 */ }
            assertTrue(File(root, "office-inputs").listFiles().orEmpty().isEmpty())
            assertTrue(source.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun `OCR sampling bounds decoded pixels without changing exact input bytes`() {
        assertEquals(1, documentOcrSampleSize(2000, 2000))
        assertEquals(2, documentOcrSampleSize(4000, 3000))
        assertEquals(4, documentOcrSampleSize(8000, 3000))
        assertThrows(IllegalArgumentException::class.java) { documentOcrSampleSize(0, 100) }
    }
}
