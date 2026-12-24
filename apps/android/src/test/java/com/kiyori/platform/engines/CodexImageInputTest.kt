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

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test fun companionJpegIsBoundedAndOriginalBytesSurviveCrossTurnListing() = kotlinx.coroutines.runBlocking {
        val store = CodexImageGeneration(org.robolectric.RuntimeEnvironment.getApplication())
        val buffer = java.io.ByteArrayOutputStream()
        Bitmap.createBitmap(768, 512, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, buffer)
        val bytes = buffer.toByteArray()
        val size = bytes.size.toLong()
        fun save(n: Long) = store.importVerifiedStream("agy", bytes.inputStream(), n)
        assertNull(save(size - 1))
        assertNull(save(size + 1))
        assertNull(save(Long.MAX_VALUE))
        assertNull(store.importVerifiedStream("agy", "oops".byteInputStream(), 4))
        assertTrue(store.gallery("agy").isEmpty())
        val saved = requireNotNull(save(size))
        assertEquals("jpg", saved.file.extension)
        assertEquals(768, saved.width)
        assertArrayEquals(bytes, saved.file.readBytes())
        assertEquals(listOf(saved.file), store.gallery("agy"))
        val index = com.kiyori.data.engines.ArtifactIndex(temp.newFolder())
        val artifact = saved.file.inputStream().use {
            index.registerStream("agy", "hosted:r1", "item", com.kiyori.capability.engines.ArtifactKind.GENERATED_IMAGE,
                saved.mimeType, it, saved.width, saved.height).getOrThrow()
        }
        assertEquals(artifact, index.listForTurn("agy", "hosted:r1").first.single())
        assertTrue(index.listForTurn("agy", "hosted:r2").first.isEmpty())
        assertTrue(index.listForTurn("another", null).first.isEmpty())
        val id = index.listForTurn("agy", null).first.single().artifactId
        assertArrayEquals(bytes, index.openControlledStream("agy", id)!!.second.use { it.readBytes() })
    }
}
