package com.kiyori.ui.components

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.calculateKiyoriDrawerWidthDp
import com.kiyori.design.theme.resolveKiyoriColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriDrawerUnificationTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun drawerWidthIsMonotonicAcrossAllBreakpointsWithNo599To600Cliff() {
        var previous = 0f
        for (width in 240..1200 step 1) {
            val resolved = calculateKiyoriDrawerWidthDp(width.toFloat())
            assertTrue(
                "Drawer width must be monotonic non-decreasing: at ${width}dp got $resolved < $previous",
                resolved >= previous - 0.001f,
            )
            assertTrue(
                "Drawer must always leave >=56dp scrim gutter at ${width}dp",
                width - resolved >= 56f - 0.001f,
            )
            previous = resolved
        }
        assertEquals(300f, calculateKiyoriDrawerWidthDp(400f), 0.001f)
        assertEquals(320f, calculateKiyoriDrawerWidthDp(599f), 0.001f)
        assertEquals(320f, calculateKiyoriDrawerWidthDp(600f), 0.001f)
        assertEquals(320f, calculateKiyoriDrawerWidthDp(839f), 0.001f)
        assertEquals(360f, calculateKiyoriDrawerWidthDp(840f), 0.001f)
        assertEquals(280f, calculateKiyoriDrawerWidthDp(840f, separatingFoldLeftDp = 280f), 0.001f)
    }

    @Test
    fun sideDrawerDragProgressHandlesLtrAndRtlCorrectly() {
        // LTR: dragging left (negative delta) closes drawer; dragging right stays at 0
        assertEquals(0.5f, resolveKiyoriSideDrawerDragProgress(-160f, 320f, isRtl = false), 0.001f)
        assertEquals(0f, resolveKiyoriSideDrawerDragProgress(120f, 320f, isRtl = false), 0.001f)
        assertTrue(shouldDismissKiyoriSideDrawerOnRelease(0.30f))
        assertFalse(shouldDismissKiyoriSideDrawerOnRelease(0.20f))

        // RTL: dragging right (positive delta) closes drawer; dragging left stays at 0
        assertEquals(0.5f, resolveKiyoriSideDrawerDragProgress(160f, 320f, isRtl = true), 0.001f)
        assertEquals(0f, resolveKiyoriSideDrawerDragProgress(-120f, 320f, isRtl = true), 0.001f)
    }

    @Test
    fun sheetBackStackSupportsPushPopAndReplaceRoot() {
        val stack = KiyoriSheetBackStack("root")
        assertFalse(stack.canPop)
        assertEquals("root", stack.current)
        assertFalse(stack.pop())

        stack.push("detail")
        assertTrue(stack.canPop)
        assertEquals(2, stack.depth)
        assertEquals("detail", stack.current)
        assertFalse(stack.isPopping)

        assertTrue(stack.pop())
        assertTrue(stack.isPopping)
        assertEquals("root", stack.current)
        assertFalse(stack.canPop)

        stack.push("step1")
        stack.push("step2")
        stack.replaceRoot("fresh")
        assertEquals(1, stack.depth)
        assertEquals("fresh", stack.current)
    }

    @Test
    fun buttonDismissalSheetBlocksScrimTapAndShowsSingleCloseAffordance() {
        var dismissRequests by mutableIntStateOf(0)
        var visible by mutableStateOf(true)
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(darkTheme = false)) {
                KiyoriDraggableBottomDrawer(
                    isVisible = visible,
                    partialVisibleFraction = 0.5f,
                    onDismissRequest = { dismissRequests += 1 },
                    onHidden = {},
                    dismissal = KiyoriSheetDismissal.BUTTON,
                ) {
                    KiyoriDrawerScaffold(
                        title = "表单编辑",
                        onClose = { dismissRequests += 1 },
                        scrollableContent = false,
                        isScrolled = true,
                    ) {
                        Text("字段内容")
                    }
                }
            }
        }
        rule.waitForIdle()

        // Tapping scrim at top of screen must NOT dismiss a BUTTON-only sheet
        val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput {
            down(Offset(rootBounds.center.x, rootBounds.top + 24f))
            advanceEventTime(40L)
            up()
        }
        rule.waitForIdle()
        assertEquals("BUTTON dismissal sheet must ignore scrim tap", 0, dismissRequests)
        // Close button is rendered
        rule.onAllNodesWithContentDescription("关闭").assertCountEquals(1)
    }

    @Test
    fun dragDismissalSheetHidesRedundantCloseButtonAndAllowsScrimTap() {
        var dismissRequests by mutableIntStateOf(0)
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(darkTheme = false)) {
                KiyoriDraggableBottomDrawer(
                    isVisible = true,
                    partialVisibleFraction = 0.5f,
                    onDismissRequest = { dismissRequests += 1 },
                    onHidden = {},
                    dismissal = KiyoriSheetDismissal.DRAG,
                ) {
                    KiyoriDrawerScaffold(
                        title = "快捷选择",
                        onClose = { dismissRequests += 1 },
                    ) {
                        Text("选项一")
                    }
                }
            }
        }
        rule.waitForIdle()

        // DRAG dismissal hides redundant close button
        rule.onAllNodesWithContentDescription("关闭").assertCountEquals(0)
        // Tapping scrim dismisses
        val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput {
            down(Offset(rootBounds.center.x, rootBounds.top + 24f))
            advanceEventTime(40L)
            up()
        }
        rule.waitForIdle()
        assertEquals(1, dismissRequests)
        assertEquals(14.dp, KiyoriSurfaceTokens.drawerShadowElevation(isDark = false))
        assertEquals(20.dp, KiyoriSurfaceTokens.drawerShadowElevation(isDark = true))
    }

    @Test
    fun foldLimitAndVelocityDismissSupportBothLtrAndRtl() {
        assertEquals(300f, resolveKiyoriDrawerFoldLimitDp(840f, foldLeftDp = 300f, foldRightDp = 312f, isRtl = false)!!, 0.001f)
        assertEquals(528f, resolveKiyoriDrawerFoldLimitDp(840f, foldLeftDp = 300f, foldRightDp = 312f, isRtl = true)!!, 0.001f)
        assertTrue(shouldDismissKiyoriSideDrawerOnRelease(dragProgress = 0.12f, closingVelocityPxPerSec = 1100f))
        assertFalse(shouldDismissKiyoriSideDrawerOnRelease(dragProgress = 0.02f, closingVelocityPxPerSec = 1100f))
        assertFalse(shouldDismissKiyoriSideDrawerOnRelease(dragProgress = 0.12f, closingVelocityPxPerSec = 400f))
    }

    @Test
    fun sheetBackRegistryDispatchesLifoBeforeOuterDrawerDismiss() {
        val registry = KiyoriSheetBackRegistry()
        val events = mutableListOf<String>()
        var searchOpen = true
        var detailOpen = true

        registry.register {
            if (detailOpen) {
                detailOpen = false
                events += "pop-detail"
                true
            } else {
                false
            }
        }
        registry.register {
            if (searchOpen) {
                searchOpen = false
                events += "exit-search"
                true
            } else {
                false
            }
        }

        assertTrue(registry.dispatchBack())
        assertTrue(registry.dispatchBack())
        assertFalse(registry.dispatchBack())
        assertEquals(listOf("exit-search", "pop-detail"), events)
    }
}
