package com.kiyori.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kiyori.feature.documents.DocumentOfficeParagraphControls
import com.kiyori.feature.documents.rememberDocumentOfficePalette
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
class Adaptive10A1Test {
    private val commands = linkedMapOf(
        "左对齐" to ".uno:LeftPara",
        "居中" to ".uno:CenterPara",
        "右对齐" to ".uno:RightPara",
        "两端对齐" to ".uno:JustifyPara",
        "减少缩进" to ".uno:DecrementIndent",
        "增加缩进" to ".uno:IncrementIndent",
        "单倍" to ".uno:SpacePara1",
        "1.5 倍" to ".uno:SpacePara15",
        "双倍" to ".uno:SpacePara2",
    )

    private fun render(width: Int, font: Float, direction: LayoutDirection, editable: Boolean, onCommand: (String) -> Unit) =
        renderKiyoriLayout(width, font, height = 480) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                // 与抽屉 START 页相同，段落卡外侧还需扣除两道 14dp 边距。
                Column(Modifier.padding(horizontal = 14.dp)) {
                    DocumentOfficeParagraphControls(editable, rememberDocumentOfficePalette(), onCommand)
                }
            }
        }

    private fun KiyoriRenderedLayout.targets() = nodes().let { all ->
        val buttons = all.filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
        assertEquals(commands.size, buttons.size)
        commands.keys.map { label ->
            val caption = all.single { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(label) ||
                    node.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text == label
            }
            buttons.single { it.boundsInRoot.contains(caption.boundsInRoot.center) }
        }
    }

    @Test fun fullSlotsWrapAtTheMeasuredCardBoundaryInBothDirections() {
        for (direction in LayoutDirection.entries) for (width in listOf(280, 331, 332, 600)) {
            render(width, if (width == 280) 2f else 1f, direction, true) { error(it) }.use { ui ->
                val slots = ui.targets().map { it.boundsInRoot }
                slots.forEachIndexed { index, slot ->
                    assertTrue("$width $slot", slot.width >= 48 && slot.height >= 48)
                    assertTrue("$width $slot", slot.left >= 14 && slot.right <= width - 14)
                    assertTrue("$slots", slots.drop(index + 1).none { it.overlaps(slot) })
                }
                val actions = slots.take(6)
                assertEquals(if (width < 332) 2 else 1, actions.map { it.top }.distinct().size)
                actions.zipWithNext().forEach { (first, next) ->
                    if (first.top == next.top) assertEquals(direction == LayoutDirection.Ltr, first.left < next.left)
                    else assertTrue(first.bottom <= next.top)
                }
                if (width == 280) assertTrue(slots.last().top > slots[6].top)
            }
        }
    }

    @Test fun eachLargeFontTargetDispatchesOnlyItsOwnWriterCommand() {
        val sent = mutableListOf<String>()
        render(280, 2f, LayoutDirection.Rtl, true) { sent += it }.use { ui ->
            ui.targets().zip(commands.values).forEach { (node, command) ->
                val slot = node.boundsInRoot
                for (x in listOf(slot.left + 1, slot.center.x, slot.right - 1)) {
                    sent.clear()
                    ui.tap(x, slot.center.y)
                    assertEquals(listOf(command), sent)
                }
            }
        }
    }

    @Test fun readOnlyControlsRejectTouchAndAccessibilityActions() {
        val sent = mutableListOf<String>()
        render(280, 2f, LayoutDirection.Ltr, false) { sent += it }.use { ui ->
            ui.targets().forEach { node ->
                assertTrue(SemanticsProperties.Disabled in node.config)
                val center = node.boundsInRoot.center
                ui.tap(center.x, center.y)
                node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
            }
            assertTrue(sent.isEmpty())
        }
    }
}
