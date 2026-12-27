package com.kiyori.ui.components

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.kiyori.feature.files.components.FileManagerDualPane
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerPane
import com.kiyori.feature.files.models.FileManagerPane.LEFT
import com.kiyori.feature.files.models.FileManagerPane.RIGHT
import com.kiyori.feature.files.models.FileManagerPaneState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Adaptive10A6Test {
    private class Panes {
        var direction by mutableStateOf(LayoutDirection.Rtl)
        var swapped by mutableStateOf(false)
        var active by mutableStateOf(LEFT)
        val menus = mutableListOf<Pair<FileManagerPane, String>>()
        val swipes = mutableListOf<Pair<FileManagerPane, String>>()

        private fun directory(name: String) = FileManagerPaneState(
            path = "/$name", environment = "linux",
            files = List(20) { FileItem("$name$it", isDirectory = true) },
        )

        fun render(width: Int): KiyoriRenderedLayout {
            val a = directory("A")
            val b = directory("B")
            val selection = listOf(a.files[2])
            return renderKiyoriLayout(width, height = 280) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    val listA = rememberLazyListState(initialFirstVisibleItemIndex = 2)
                    val listB = rememberLazyListState(initialFirstVisibleItemIndex = 4)
                    // 模拟宿主交换两份会话，目标始终是 B，选择始终属于 A。
                    FileManagerDualPane(
                        left = if (swapped) b else a,
                        right = if (swapped) a else b,
                        activePane = active,
                        leftListState = if (swapped) listB else listA,
                        rightListState = if (swapped) listA else listB,
                        itemSize = 1f,
                        leftSelectedFiles = if (swapped) emptyList() else selection,
                        rightSelectedFiles = if (swapped) selection else emptyList(),
                        leftSelectionMode = !swapped,
                        rightSelectionMode = swapped,
                        leftIsDropTarget = swapped,
                        rightIsDropTarget = !swapped,
                        onPaneClick = { active = it },
                        onRetry = {}, onRefresh = {}, onAdjustFilter = {}, onClearFilter = {},
                        onItemClick = { _, _ -> },
                        onItemLongClick = { pane, file -> menus.add(pane to file.name) },
                        onItemSwipeRight = { pane, file -> swipes.add(pane to file.name) },
                        onItemToggleSelection = { _, _ -> },
                    )
                }
            }
        }
    }

    private fun KiyoriRenderedLayout.pane(label: String) = nodes().single {
        it.config.getOrNull(SemanticsProperties.StateDescription) == label
    }.boundsInRoot

    private fun KiyoriRenderedLayout.row(name: String) = nodes().let { all ->
        val label = all.single { it.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text == name }
        all.single {
            it.config.getOrNull(SemanticsActions.OnLongClick) != null &&
                it.boundsInRoot.contains(label.boundsInRoot.center)
        }
    }

    @Test
    fun directionChangeKeepsPhysicalSidesAndSwapMovesTheSelectedContentAndMenuSource() {
        val host = Panes()
        host.direction = LayoutDirection.Ltr
        host.render(681).use { ui ->
            val firstA = ui.row("A2").boundsInRoot.top
            val firstB = ui.row("B4").boundsInRoot.top
            fun verify(leftLabel: String, rightLabel: String, leftFile: String, rightFile: String) {
                val left = ui.pane(leftLabel)
                val right = ui.pane(rightLabel)
                assertTrue(left.right < right.left)
                assertEquals(left.width, right.width, 0f)
                assertTrue(left.contains(ui.row(leftFile).boundsInRoot.center))
                assertTrue(right.contains(ui.row(rightFile).boundsInRoot.center))
                assertEquals(firstA, ui.row("A2").boundsInRoot.top, 0f)
                assertEquals(firstB, ui.row("B4").boundsInRoot.top, 0f)
                assertEquals(true, ui.row("A2").config[SemanticsProperties.Selected])
                assertEquals(false, ui.row("B4").config[SemanticsProperties.Selected])
                assertTrue(requireNotNull(ui.row("A2").config[SemanticsActions.OnLongClick].action).invoke())
            }
            verify("左栏，当前操作栏", "右栏，目标栏位", "A2", "B4")
            host.direction = LayoutDirection.Rtl
            ui.settle()
            verify("左栏，当前操作栏", "右栏，目标栏位", "A2", "B4")
            host.swapped = true
            host.active = RIGHT
            ui.settle()
            verify("左栏，目标栏位", "右栏，当前操作栏", "B4", "A2")
            assertEquals(listOf(LEFT to "A2", LEFT to "A2", RIGHT to "A2"), host.menus)
        }
    }

    @Test
    fun narrowRtlSwipesUseBothPhysicalSourcesWithoutMovingTheTarget() {
        val host = Panes()
        host.render(280).use { ui ->
            fun swipe(name: String, delta: Float) {
                val center = ui.row(name).boundsInRoot.center
                val now = SystemClock.uptimeMillis()
                fun send(action: Int, dx: Float, elapsed: Long) {
                    val event = MotionEvent.obtain(now, now + elapsed, action, center.x + dx, center.y, 0)
                    try { ui.view.dispatchTouchEvent(event) } finally { event.recycle() }
                }
                send(MotionEvent.ACTION_DOWN, 0f, 0)
                send(MotionEvent.ACTION_MOVE, delta / 2, 16)
                send(MotionEvent.ACTION_MOVE, delta, 32)
                send(MotionEvent.ACTION_UP, delta, 48)
                ui.settle()
            }
            swipe("B4", -54f)
            assertEquals(RIGHT, host.active)
            assertTrue(ui.pane("右栏，当前操作栏，目标栏位").left >= 140f)
            swipe("A2", 54f)
            assertEquals(LEFT, host.active)
            assertTrue(ui.pane("左栏，当前操作栏").right <= 140f)
            assertTrue(ui.pane("右栏，目标栏位").left >= 140f)
            assertEquals(listOf(RIGHT to "B4", LEFT to "A2"), host.swipes)
        }
    }

    @Test
    fun asymmetricSafeAreaIsRemovedOnceBeforeDividingTheAvailableWidth() {
        Panes().render(680).use { ui ->
            val bars = WindowInsetsCompat.Type.navigationBars()
            val insets = WindowInsetsCompat.Builder().setInsets(bars, Insets.of(30, 0, 6, 0))
                .setVisible(bars, true).build()
            ViewCompat.dispatchApplyWindowInsets(requireNotNull(ui.view.getChildAt(0)), insets)
            ui.settle()
            val left = ui.pane("左栏，当前操作栏")
            val right = ui.pane("右栏，目标栏位")
            assertEquals(30f, left.left, 0f)
            assertEquals(674f, right.right, 0f)
            assertEquals(left.width, right.width, 0f)
            assertTrue(right.left - left.right in 1f..2f)
        }
    }
}
