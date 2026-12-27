package com.kiyori.ui.components

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import com.ai.assistance.operit.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriDraggableBottomDrawerPolicyTest {
    @Test fun drawerCentersInsideTheRemainingSafeWidthAndProtectsNestedContentOnce() {
        for (direction in LayoutDirection.entries) {
            for ((width, cap) in listOf(400 to null, 840 to null, 840 to 420)) {
                val rtl = direction == LayoutDirection.Rtl
                val left = if (rtl) 12 else 52
                val right = if (rtl) 52 else 12
                val safeWidth = width - left - right
                val drawerWidth = minOf(safeWidth, cap ?: 600)
                val start = left + (safeWidth - drawerWidth) / 2f
                var bounds = Rect.Zero
                var dismissed = 0
                renderKiyoriLayout(width, 2f, height = 800) {
                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                        KiyoriDraggableBottomDrawer(
                            isVisible = true, partialVisibleFraction = 1f,
                            onDismissRequest = { dismissed++ }, onHidden = {},
                            modifier = Modifier.windowInsetsPadding(WindowInsets(left = 6, top = 12, right = 4, bottom = 20)),
                            maxWidth = cap?.dp,
                        ) {
                            // 子组件像浏览器抽屉一样再次声明安全区，不应额外挤压可用空间。
                            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                                .onGloballyPositioned { bounds = it.boundsInRoot() })
                        }
                    }
                }.use { ui ->
                    ui.setBottomActionInsets(Insets.of(12, 0, 12, 48), Insets.of(left, 36, right, 16))
                    assertEquals(start, bounds.left, .5f)
                    assertEquals(drawerWidth.toFloat(), bounds.width, .5f)
                    assertEquals(36f + KIYORI_BOTTOM_DRAWER_HANDLE_HEIGHT_DP, bounds.top, .5f)
                    assertEquals(752f, bounds.bottom, .5f)
                    ui.setBottomActionInsets(Insets.of(12, 0, 12, 48), Insets.of(left, 36, right, 16), ime = 280)
                    assertEquals(520f, bounds.bottom, .5f)
                    assertTrue(bounds.width >= 280f)
                    // 顶部超出抽屉的区域仍由全窗遮罩承接。
                    ui.tap(width / 2f, 18f)
                    assertEquals(1, dismissed)
                }
            }
        }
    }

    @Test fun partiallyOpenDrawerDoesNotRaiseTheAnchorTwiceWhenTheHostHandlesIme() {
        var viewport = Rect.Zero
        renderKiyoriLayout(width = 420, height = 900) {
            KiyoriDraggableBottomDrawer(
                isVisible = true, partialVisibleFraction = .5f, onDismissRequest = {}, onHidden = {},
                modifier = Modifier.fillMaxSize().imePadding(),
            ) {
                Box(Modifier.fillMaxSize().onGloballyPositioned { viewport = it.boundsInRoot() })
            }
        }.use { ui ->
            ui.setBottomActionInsets(Insets.of(0, 0, 0, 48), Insets.of(0, 36, 0, 0), ime = 280)
            assertEquals(620f, viewport.bottom, .5f)
            assertEquals((900f - 280f - 36f) * .5f - KIYORI_BOTTOM_DRAWER_HANDLE_HEIGHT_DP, viewport.height, .5f)
        }
    }

    @Test fun shortWindowKeepsCloseAndLastRowReachable() {
        for (direction in LayoutDirection.entries) {
            val clicked = mutableListOf<String>()
            renderKiyoriLayout(width = 540, font = 2f, height = 320) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    KiyoriDraggableBottomDrawer(true, 1f, { clicked += "scrim" }, {}) {
                        KiyoriDrawerScaffold(title = "选项", onClose = { clicked += "close" }) {
                            repeat(12) { index ->
                                Box(Modifier.fillMaxWidth().height(48.dp)
                                    .clickable { clicked += "row$index" }
                                    .semantics { contentDescription = "row$index" })
                            }
                        }
                    }
                }
            }.use { ui ->
                ui.setBottomActionInsets(Insets.of(0, 0, 0, 48), Insets.of(68, 36, 40, 0))
                fun bounds(label: String) = ui.nodes().single {
                    it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(label)
                }.boundsInRoot
                val closeLabel = ui.view.context.getString(R.string.close)
                val close = bounds(closeLabel)
                val scroll = ui.nodes().single { SemanticsProperties.VerticalScrollAxisRange in it.config }
                assertTrue(scroll.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 2000f))
                ui.settle()
                assertEquals(close, bounds(closeLabel))
                val last = bounds("row11")
                assertEquals(48f, last.height, .5f)
                for (rect in listOf(last, close)) {
                    assertTrue(rect.left >= 68f && rect.right <= 500f && rect.top >= 36f && rect.bottom <= 272f)
                    ui.tap(rect.center.x, rect.center.y)
                }
                assertEquals(listOf("row11", "close"), clicked)
            }
        }
    }

    @Test fun `release direction respects a fast reversal and slow drag distance`() {
        assertEquals(1, kiyoriBottomDrawerDragDirection(-100f, 1200f))
        assertEquals(-1, kiyoriBottomDrawerDragDirection(100f, -1200f))
        assertEquals(-1, kiyoriBottomDrawerDragDirection(-100f, 200f))
        assertEquals(1, kiyoriBottomDrawerDragDirection(100f, -200f))
        assertEquals(0, kiyoriBottomDrawerDragDirection(0f, 0f))
    }
    @Test
    fun `content viewport follows the exposed drawer height`() {
        assertEquals(
            972f,
            resolveKiyoriBottomDrawerContentViewportHeight(
                drawerHeightDp = 1000f,
                offsetFraction = 0f,
            ),
            0f,
        )
        assertEquals(
            612f,
            resolveKiyoriBottomDrawerContentViewportHeight(
                drawerHeightDp = 1000f,
                offsetFraction = 0.36f,
            ),
            0.001f,
        )
        assertEquals(
            0f,
            resolveKiyoriBottomDrawerContentViewportHeight(
                drawerHeightDp = 1000f,
                offsetFraction = 1f,
            ),
            0f,
        )
    }

    @Test
    fun `modal drawers share the browser partial-height policy`() {
        assertEquals(0.64f, resolveKiyoriBottomDrawerPartialFraction(390f, 844f), 0f)
        assertEquals(0.72f, resolveKiyoriBottomDrawerPartialFraction(844f, 400f), 0f)
        assertEquals(0.78f, resolveKiyoriBottomDrawerPartialFraction(560f, 420f), 0f)
        assertEquals(0.68f, resolveKiyoriBottomDrawerPartialFraction(700f, 1000f), 0f)
        assertEquals(0.72f, resolveKiyoriBottomDrawerPartialFraction(1000f, 700f), 0f)
    }

    @Test
    fun `short windows and large type leave room for fixed drawer controls`() {
        assertEquals(1f, resolveKiyoriBottomDrawerPartialFraction(844f, 390f), 0f)
        assertEquals(1f, resolveKiyoriBottomDrawerPartialFraction(390f, 619f, fontScale = 1.8f), 0f)
        assertEquals(0.64f, resolveKiyoriBottomDrawerPartialFraction(390f, 620f, fontScale = 1.8f), 0f)
        assertEquals(0.64f, resolveKiyoriBottomDrawerPartialFraction(390f, 619f, fontScale = 1.79f), 0f)
    }
}
