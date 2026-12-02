package com.kiyori.feature.documents

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** PdfDocument/PdfRenderer 回读需要 Android 原生 PDF 运行时；本机编译不能当作执行通过。 */
@RunWith(AndroidJUnit4::class)
class DocumentPageExportAndroidTest {
    @Test fun `fresh page PNG and PDF preserve selected page and normalized ink`() = runBlocking {
        val directory = Files.createTempDirectory(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.toPath(), "page-export-").toFile()
        try {
            val source = File(directory, "source.pdf")
            val pdf = PdfDocument()
            try {
                listOf(Color.BLUE, Color.GREEN).forEachIndexed { index, color ->
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(200, 300, index + 1).create())
                    page.canvas.drawColor(color)
                    pdf.finishPage(page)
                }
                source.outputStream().use(pdf::writeTo)
            } finally { pdf.close() }
            val document = WorkspaceDocument("pdf-id", "source.pdf", "/source.pdf", null, DocumentKind.PDF, source, DocumentContent(emptyList()))
            val ink = DocumentInkState(document.id, "key", "a".repeat(64), listOf(
                DocumentInkStroke(1, Color.RED, .04f, false, listOf(DocumentInkPoint(.2f, .5f), DocumentInkPoint(.8f, .5f)))), true)
            val png = File(directory, "page.png")
            writeDocumentPagePng(png, document, ink, null, 1)
            val image = requireNotNull(BitmapFactory.decodeFile(png.absolutePath))
            try {
                assertTrue(image.width in 1000..1440)
                assertEquals(2.0 / 3, image.width.toDouble() / image.height, .001)
                assertEquals(Color.GREEN, image.getPixel(image.width / 2, image.height / 4))
                assertEquals(Color.RED, image.getPixel(image.width / 2, image.height / 2))
            } finally { image.recycle() }
            val exported = File(directory, "annotated.pdf")
            writeDocumentInkPdf(exported, document, ink, null)
            ParcelFileDescriptor.open(exported, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    assertEquals(2, renderer.pageCount)
                    renderer.openPage(1).use { page ->
                        assertEquals(200, page.width)
                        assertEquals(300, page.height)
                        val bitmap = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
                        try {
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            assertEquals(Color.GREEN, bitmap.getPixel(100, 75))
                            assertEquals(Color.RED, bitmap.getPixel(100, 150))
                        } finally { bitmap.recycle() }
                    }
                }
            }
        } finally { directory.deleteRecursively() }
    }
}
