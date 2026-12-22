package com.kiyori.platform.engines

import android.graphics.Bitmap
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CodexImageInputTest {
    @get:Rule val temp = TemporaryFolder()
    private fun info(f: File) = CodexImageInput.Source(f.path, "image/png", f.length())

    @Test fun rejectsUnstagedMalformedAndOversizedLists() {
        val file = temp.newFile("attachment_bad.png").apply { writeText("This is not a PNG image") }
        assertThrows(IllegalArgumentException::class.java) {
            CodexImageInput.prepare(listOf(info(file)), temp.root)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CodexImageInput.prepare(List(5) { info(file) }, temp.root)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CodexImageInput.prepare(listOf(info(file)), temp.newFolder())
        }
    }

    // The legacy bitmap shadow omits outMimeType, which is mandatory for gallery admission.
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test fun nativeResultOnlyEntersItsOwnGalleryAfterDecode() {
        val store = CodexImageGeneration(org.robolectric.RuntimeEnvironment.getApplication())
        val buffer = java.io.ByteArrayOutputStream()
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, buffer)
        val bytes = buffer.toByteArray()
        val header = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, header)
        assertEquals("image/png", header.outMimeType)
        val payload = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        assertNull(store.saveBase64Image("chat", "A".repeat(256)))
        assertTrue(store.gallery("chat").isEmpty())
        val file = requireNotNull(store.saveBase64Image("chat", "data:image/png;base64,$payload"))
        assertEquals("png", file.extension)
        assertArrayEquals(buffer.toByteArray(), file.readBytes())
        assertEquals(listOf(file), store.gallery("chat"))
        assertTrue(store.gallery("other").isEmpty())
        assertEquals(1L, store.revision.value)
    }

    @Test fun reencodesAndRedacts() {
        val file = temp.newFile("attachment_image.png")
        file.outputStream().use { Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            .compress(Bitmap.CompressFormat.PNG, 100, it) }
        val image = CodexImageInput.prepare(listOf(info(file)), temp.root).single()
        assertTrue(image.dataUrl.startsWith("data:image/jpeg;base64,/9j"))
        assertEquals("[image]", image.toString())
    }
}
