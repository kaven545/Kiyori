package com.kiyori.feature.documents

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], manifest = Config.NONE, application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentInkDrawingTest {
    @Test fun `native ink follows translated paper frame and ignores another page`() {
        val bitmap = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val line = DocumentInkStroke(2, Color.RED, .04f, false,
                listOf(DocumentInkPoint(.2f, .5f), DocumentInkPoint(.8f, .5f)))
            drawDocumentInk(canvas, listOf(line), 1, 50f, 100f, 200f, 200f)
            assertEquals(Color.WHITE, bitmap.getPixel(150, 200))
            drawDocumentInk(canvas, listOf(line), 2, 50f, 100f, 200f, 200f)
            assertEquals(Color.RED, bitmap.getPixel(150, 200))
            assertEquals(Color.WHITE, bitmap.getPixel(150, 100))
            assertEquals(Color.WHITE, bitmap.getPixel(40, 200))
        } finally { bitmap.recycle() }
    }

    @Test fun `native highlighter blends over page without making it opaque`() {
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.BLUE)
            drawDocumentInk(canvas, listOf(DocumentInkStroke(0, Color.YELLOW, .04f, true,
                listOf(DocumentInkPoint(.2f, .5f), DocumentInkPoint(.8f, .5f)))), 0, 0f, 0f, 200f, 200f)
            val color = bitmap.getPixel(100, 100)
            assertEquals(255, Color.alpha(color))
            assertTrue(Color.red(color) in 70..85)
            assertTrue(Color.green(color) in 70..85)
            assertTrue(Color.blue(color) in 165..185)
            assertEquals(Color.BLUE, bitmap.getPixel(100, 50))
        } finally { bitmap.recycle() }
    }
}
