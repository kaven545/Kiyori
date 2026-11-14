package com.kiyori.feature.toolbox.music

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.kiyori.feature.documents.DocumentReaderSlider
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/** 在实际运行时依赖上组合控件，捕获编译通过但 APK 缺少 Slider 方法的链接错误。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MusicThinSliderTest {
    @Test fun enabledSliderPreservesRangeAndAccessibilityChanges() = withSlider(true) { node, value, finishes, _ ->
        val info = node.config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(25f, info.current)
        assertEquals(0f..100f, info.range)
        assertTrue(node.config[SemanticsActions.SetProgress].action!!.invoke(75f))
        assertEquals(75f, value())
        assertEquals(1, finishes())
    }

    @Test fun disabledSliderStillComposesWithDisabledSemantics() = withSlider(false) { node, _, _, _ ->
        assertNotNull(node.config.getOrNull(SemanticsProperties.Disabled))
        assertEquals(25f, node.config[SemanticsProperties.ProgressBarRangeInfo].current)
    }

    @Test fun musicSliderTracksExternalValueAndRangeChanges() = withSlider(true) { _, _, finishes, update ->
        val node = update(150f, 0f..200f)
        assertEquals(150f, node.config[SemanticsProperties.ProgressBarRangeInfo].current)
        assertEquals(0f..200f, node.config[SemanticsProperties.ProgressBarRangeInfo].range)
        assertEquals(0, finishes())
    }

    @Test fun documentSliderKeepsAccessibilityPreviewAndCommit() = withSlider(true, document = true) { node, value, finishes, _ ->
        assertTrue(node.config[SemanticsActions.SetProgress].action!!.invoke(75f))
        assertEquals(75f, value())
        assertEquals(1, finishes())
    }

    @Test fun documentSliderTracksExternalValueAndRangeChanges() = withSlider(true, document = true) { _, _, finishes, update ->
        val node = update(150f, 0f..200f)
        assertEquals(150f, node.config[SemanticsProperties.ProgressBarRangeInfo].current)
        assertEquals(0f..200f, node.config[SemanticsProperties.ProgressBarRangeInfo].range)
        assertEquals(0, finishes())
    }

    @Test fun disabledDocumentSliderKeepsDisabledSemantics() = withSlider(false, document = true) { node, _, _, _ ->
        assertNotNull(node.config.getOrNull(SemanticsProperties.Disabled))
    }

    private fun withSlider(enabled: Boolean, document: Boolean = false,
        check: (SemanticsNode, () -> Float, () -> Int, (Float, ClosedFloatingPointRange<Float>) -> SemanticsNode) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        val value = mutableFloatStateOf(25f)
        var range by mutableStateOf(0f..100f)
        var finishes = 0
        view.setContent {
            MaterialTheme {
                if (document) {
                    DocumentReaderSlider(value.floatValue, { value.floatValue = it }, { finishes++ }, {},
                        enabled = enabled, valueRange = range)
                } else {
                    MusicThinSlider(value.floatValue, { value.floatValue = it }, range, enabled) { finishes++ }
                }
            }
        }
        controller.get().setContentView(view)
        controller.visible()
        try {
            fun settle() {
                repeat(4) {
                    Snapshot.sendApplyNotifications()
                    clock.sendFrame(System.nanoTime())
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                    view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY))
                    view.layout(0, 0, 320, 100)
                }
            }
            fun findSlider(node: SemanticsNode): SemanticsNode? =
                if (node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null) node
                else node.children.firstNotNullOfOrNull(::findSlider)
            fun slider() = requireNotNull(findSlider((view.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode))
            settle()
            check(slider(), { value.floatValue }, { finishes }) { newValue, newRange ->
                range = newRange
                value.floatValue = newValue
                settle()
                slider()
            }
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
