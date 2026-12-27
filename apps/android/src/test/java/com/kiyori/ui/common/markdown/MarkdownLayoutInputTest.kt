package com.kiyori.ui.common.markdown

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.AiMarkdownTextLayoutSettings
import com.kiyori.design.theme.LocalAiMarkdownTextLayoutSettings
import com.kiyori.platform.util.markdown.MarkdownNodeStable
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.ui.components.KiyoriRenderedLayout
import com.kiyori.ui.components.renderKiyoriLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkdownLayoutInputTest {
    private fun text(value: String, id: Long = 1L) =
        MarkdownNodeStable(MarkdownProcessorType.PLAIN_TEXT, value, emptyList(), stableId = id)

    @Composable
    private fun Render(node: MarkdownNodeStable, size: TextUnit = TextUnit.Unspecified, last: Boolean = false) {
        Column {
            CanvasMarkdownNodeRenderer(
                nodeKey = "static-node-" + node.stableId,
                node = node,
                textColor = Color.Black,
                fontSize = size,
                index = 0,
                xmlRenderer = remember { DefaultXmlRenderer() },
                fillMaxWidth = false,
                isLastNode = last,
            )
        }
    }

    private fun KiyoriRenderedLayout.canvas(caption: String) = nodes().single {
        it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(caption)
    }.boundsInRoot

    @Test fun equalLengthReplacementChangesPaintedWidthAndSpokenTextAtTheSameId() {
        var node by mutableStateOf(text("iiii"))
        renderKiyoriLayout(360, height = 240) { Render(node, 24.sp) }.use { ui ->
            val narrow = ui.canvas("iiii")
            node = node.copy(content = "WWWW")
            ui.settle()
            assertTrue(ui.canvas("WWWW").width > narrow.width)
            assertTrue(ui.nodes().none {
                it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("iiii")
            })
        }
    }

    @Test fun bodySizeDensityFontScaleParagraphGapsAndLastNodeEachRefreshHeight() {
        val node = text("one\n\ntwo")
        var size by mutableStateOf(12.sp)
        var density by mutableStateOf(Density(1f, 1f))
        var settings by mutableStateOf(AiMarkdownTextLayoutSettings(paragraphSpacingDp = 0f))
        var last by mutableStateOf(false)
        renderKiyoriLayout(360, height = 480) {
            CompositionLocalProvider(LocalDensity provides density, LocalAiMarkdownTextLayoutSettings provides settings) {
                Render(node, size, last)
            }
        }.use { ui ->
            fun height(): Float {
                ui.settle()
                return ui.canvas("one two").height
            }
            val before = height()
            size = 20.sp
            val larger = height()
            assertTrue(larger > before)
            settings = settings.copy(paragraphSpacingDp = 16f)
            assertEquals(larger + 16f, height(), 0.5f)
            last = true
            val withoutTail = height()
            assertEquals(larger + 10f, withoutTail, 0.5f)
            density = Density(1f, 1.5f)
            val scaled = height()
            assertTrue(scaled > withoutTail)
            density = Density(1.5f, 1.5f)
            assertTrue(height() > scaled)
        }
    }

    @Test fun headingUsesTheChangedThemeSizeWithAnUnchangedBody() {
        val heading = text("# Title").copy(type = MarkdownProcessorType.HEADER)
        var size by mutableStateOf(18.sp)
        renderKiyoriLayout(360, height = 240) {
            val base = MaterialTheme.typography
            MaterialTheme(typography = base.copy(headlineMedium = base.headlineMedium.copy(fontSize = size))) {
                Render(heading)
            }
        }.use { ui ->
            val before = ui.canvas("Title")
            size = 34.sp
            ui.settle()
            assertTrue(ui.canvas("Title").height > before.height)
        }
    }

    @Test fun changedDescendantAndPrimaryColorRefreshInlineDrawingAndSemantics() {
        val link = MarkdownNodeStable(
            MarkdownProcessorType.LINK, "[link](https://example.org)", listOf(text("first", 3L)), stableId = 2L,
        )
        var node by mutableStateOf(text(link.content).copy(children = listOf(link)))
        var primary by mutableStateOf(Color.Red)
        renderKiyoriLayout(360, height = 240) {
            MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = primary)) {
                Render(node, 28.sp)
            }
        }.use { ui ->
            fun assertInk(color: Color) {
                val bitmap = ui.bitmap()
                try {
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    assertTrue(color.toArgb() in pixels)
                } finally {
                    bitmap.recycle()
                }
            }
            ui.canvas("first")
            assertInk(Color.Red)
            node = node.copy(children = listOf(link.copy(children = listOf(text("other", 3L)))))
            ui.settle()
            ui.canvas("other")
            assertInk(Color.Red)
            primary = Color.Blue
            ui.settle()
            ui.canvas("other")
            assertInk(Color.Blue)
        }
    }

    @Test fun sameListNodeRebuildsMarkerAndBodyWhenOnlyItsTypeChanges() {
        var node by mutableStateOf(text("012. item").copy(type = MarkdownProcessorType.ORDERED_LIST))
        renderKiyoriLayout(360, height = 240) { Render(node) }.use { ui ->
            ui.canvas("012. item")
            node = node.copy(type = MarkdownProcessorType.UNORDERED_LIST)
            ui.settle()
            ui.canvas("• 012. item")
            node = node.copy(content = "*\titem")
            ui.settle()
            ui.canvas("• item")
        }
    }

    @Test fun reusedListPrefixesMatchOriginalCaptureAndRemovalForEveryBatch() {
        val samples = listOf("1.one", "001. \ttwo", "42x test", "3.", "- a", "*\tb", "+  c", "-bad", "  ", "plain")
        for (count in listOf(1, 100, 1000)) repeat(count) { index ->
            val input = samples[index % samples.size].trim()
            for (ordered in listOf(true, false)) {
                val original = if (ordered) Regex("""^(\d+)\.\s*""") else Regex("""^[-*+]\s+""")
                val expected = original.find(input)
                val actual = findCanvasListPrefix(input, ordered)
                assertEquals(expected?.groupValues, actual?.groupValues)
                assertEquals(input.drop(expected?.value?.length ?: 0), input.drop(actual?.value?.length ?: 0))
            }
        }
    }
}
