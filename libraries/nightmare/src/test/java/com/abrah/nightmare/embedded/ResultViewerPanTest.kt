package com.abrah.nightmare.embedded

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.abrah.nightmare.canvas.Result
import com.abrah.nightmare.ui.ResultViewer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 真实作品预览的像素位移验证：缩放后拖动 30px，画面仍移动 30px。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h800dp-mdpi")
class ResultViewerPanTest {
    @get:Rule val rule = createComposeRule()

    @Test fun screenSpaceDragStaysOneToOneAfterPinch() {
        val bitmap = Bitmap.createBitmap(360, 600, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.DKGRAY)
            for (y in 298..301) for (x in 0 until width) setPixel(x, y, android.graphics.Color.RED)
            for (x in 178..181) for (y in 0 until height) setPixel(x, y, android.graphics.Color.CYAN)
        }.asImageBitmap()
        val result = Result(id = "pan-test", savedAt = 0, seed = "1", model = "test", prompt = "",
            width = 360, height = 600, batchLabel = "pan-test-picture")
        rule.setContent { MaterialTheme {
            ResultViewer(items = listOf(result), startIndex = 0, imageFor = { bitmap },
                detailsFor = { listOf("Model" to "Anima BF16", "Seed" to "4242") },
                onDismiss = {}, onOpenFlow = {}, onDelete = {})
        } }
        rule.onNodeWithContentDescription("pan-test-picture").assertIsDisplayed()
        fun markerX(): Float {
            val pixels = rule.onRoot().captureToImage().toPixelMap()
            val xs = (0 until pixels.width).filter { x ->
                val c = pixels[x, pixels.height / 2]
                c.green > .8f && c.blue > .8f && c.red < .2f
            }
            check(xs.isNotEmpty()) { "Test marker missing from rendered viewer" }
            return xs.average().toFloat()
        }
        fun markerY(): Float {
            val pixels = rule.onRoot().captureToImage().toPixelMap()
            val ys = (0 until pixels.height).filter { y ->
                // 取左侧，避开放大和右移后的青色竖线交点。
                val c = pixels[pixels.width / 2 - 60, y]
                c.red > .8f && c.green < .2f && c.blue < .2f
            }
            check(ys.isNotEmpty()) { "Vertical focus marker missing" }
            return ys.average().toFloat()
        }
        fun zoomAndDrag(expectedScale: Float) {
            val beforeY = markerY()
            rule.onRoot().performTouchInput {
                val focus = center.copy(y = beforeY)
                pinch(start0 = focus + Offset(-35f, 0f), end0 = focus + Offset(-70f, 0f),
                    start1 = focus + Offset(35f, 0f), end1 = focus + Offset(70f, 0f), durationMillis = 240)
            }
            val zoom = org.robolectric.shadows.ShadowLog.getLogsForTag("NmViewer").last { it.msg.startsWith("zoom ") }
                .msg.substringAfter(" -> ").substringBefore(" on ").toFloat()
            assertEquals(expectedScale, zoom, .01f)
            assertEquals(beforeY, markerY(), 2f)
            val before = markerX()
            rule.onRoot().performTouchInput { swipe(center, center + Offset(30f, 0f), 240) }
            assertEquals(30f, markerX() - before, 2f)
        }
        zoomAndDrag(2f)
        zoomAndDrag(4f)
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val clipboard = app.getSystemService(android.content.ClipboardManager::class.java)
        rule.onNodeWithContentDescription(app.getString(com.abrah.nightmare.R.string.nightmare_picture_cd_info_picture)).performClick()
        rule.onNodeWithText(app.getString(com.abrah.nightmare.R.string.nightmare_results_copy_all)).performClick()
        rule.waitUntil(10_000) { clipboard.primaryClip?.getItemAt(0)?.text?.toString() == "Model: Anima BF16\nSeed: 4242" }
        rule.onNodeWithText(app.getString(com.abrah.nightmare.R.string.nightmare_close)).performClick()
    }
}
