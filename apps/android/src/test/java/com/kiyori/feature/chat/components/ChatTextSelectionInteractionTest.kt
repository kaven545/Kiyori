package com.kiyori.feature.chat.components

import android.app.Application
import android.widget.Magnifier
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuDropdownProvider
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.design.theme.KiyoriLightColorScheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** 使用 Compose 测试时钟驱动长按与滚动，不能以宿主 Looper 时间代替手势事件时间。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatTextSelectionInteractionTest {
    @get:Rule val compose = createComposeRule()

    // 宿主没有用于 Magnifier 的真实 Surface，只替代其窗口绘制；选区、手势与菜单仍走生产实现。
    @Test
    @Config(shadows = [HostMagnifierShadow::class])
    fun inlineSelectionStaysReadOnlyAndSuppressesPlatformMenuOnLongPress() {
        var snapshot: ChatInlineTextSelectionSnapshot? = null
        var platformRequests = 0
        val platformProvider = object : TextContextMenuProvider {
            override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
                platformRequests++
            }
        }
        compose.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                CompositionLocalProvider(
                    LocalTextContextMenuToolbarProvider provides platformProvider,
                    LocalTextContextMenuDropdownProvider provides platformProvider,
                ) {
                    ChatInlineSelectableMessageContent(
                        ChatMessage("user", "一段可以选择的消息正文", timestamp = 1L),
                        Color.Black, Color.Transparent, 0, 0, { snapshot = it }, {},
                    )
                }
            }
        }
        compose.runOnIdle {
            val initial = requireNotNull(snapshot)
            assertEquals("一段可以选择的消息正文", initial.selectedText)
            assertTrue(requireNotNull(initial.bannerRootBottomY) <= initial.anchorRootTopY)
        }
        val field = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetSelection))
        field.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        val layouts = mutableListOf<TextLayoutResult>()
        field.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(16f, layouts.single().layoutInput.style.fontSize.value, 0.01f)
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(1, 4, false) }
        compose.runOnIdle { assertEquals("段可以", requireNotNull(snapshot).selectedText) }
        val character = layouts.single().getBoundingBox(2)
        field.performTouchInput {
            // 字段语义节点已位于 padding 内部，文字布局坐标可直接使用，不能再次叠加内距。
            longClick(character.center)
        }
        compose.runOnIdle {
            assertTrue("Long press must select text: $snapshot", requireNotNull(snapshot).selectedText.isNotEmpty())
            assertEquals(0, platformRequests)
        }
        saveScreenshot("inline-selection")
    }

    @Test fun fullSelectionToolbarClearsBannerAndAllSixActionsCanBeScrolledIntoView() {
        val font = mutableFloatStateOf(1f)
        var invoked = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font.floatValue)) {
                MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                    key(font.floatValue) {
                        Box(Modifier.width(280.dp).height(400.dp)) {
                            ChatTextSelectionToolbar(
                                ChatInlineTextSelectionSnapshot(1L, "正文", 2, 140f, 140f, 900f, 64f, 140f),
                                Offset.Zero, 56, 80,
                                onAskAi = { invoked++ }, onCopy = { invoked++ }, onSelectAll = { invoked++ },
                                onSearch = { invoked++ }, onTranslate = { invoked++ }, onShare = { invoked++ },
                            )
                        }
                    }
                }
            }
        }
        for (scale in listOf(1f, 2f)) {
            compose.runOnIdle { font.floatValue = scale }
            val actions = compose.onAllNodes(hasClickAction())
            actions.assertCountEquals(6)
            for (index in 0..5) {
                actions[index].performScrollTo().assertIsDisplayed()
                val bounds = actions[index].fetchSemanticsNode().boundsInRoot
                assertTrue(bounds.top >= 150f)
                assertTrue(bounds.height >= 48f)
                assertTrue(bounds.bottom <= 310f)
                actions[index].performClick()
            }
            saveScreenshot("selection-$scale")
        }
        compose.runOnIdle { assertEquals(12, invoked) }
    }

    private fun saveScreenshot(name: String) {
        // 选择手柄会创建额外 Popup root；截图选主内容根，避免把手柄窗口误当成整页。
        val rootId = compose.onAllNodes(isRoot()).fetchSemanticsNodes()
            .maxBy { it.size.width.toLong() * it.size.height }.id
        val bitmap = compose.onNode(SemanticsMatcher("main content root") { it.id == rootId })
            .captureToImage().asAndroidBitmap()
        val output = File("build/outputs/chat-overlay-qa/$name.png")
        output.parentFile!!.mkdirs()
        output.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Implements(Magnifier::class)
    class HostMagnifierShadow {
        @Implementation fun show(sourceX: Float, sourceY: Float) = Unit
        @Implementation fun show(sourceX: Float, sourceY: Float, windowX: Float, windowY: Float) = Unit
        @Implementation fun update() = Unit
        @Implementation fun dismiss() = Unit
    }
}
