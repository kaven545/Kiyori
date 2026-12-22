package com.kiyori.platform.engines

import android.graphics.Bitmap
import com.ai.assistance.operit.data.model.AttachmentInfo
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
    private fun info(f: File) = AttachmentInfo(f.path, f.name, "image/png", f.length())

    @Test fun rejectsUnstagedMalformedAndOversizedLists() {
        val file = temp.newFile("attachment_bad.png").apply { writeText("bad") }
        assertThrows(RuntimeException::class.java) {
            CodexImageInput.prepare(listOf(info(file)), temp.root)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CodexImageInput.prepare(List(5) { info(file) }, temp.root)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CodexImageInput.prepare(listOf(info(file)), temp.newFolder())
        }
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
