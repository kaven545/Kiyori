package com.kiyori.ui.components

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.time.Duration
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriScrollHandleTest {
    @Test fun progressMovesLayoutAndSemanticsWithoutRecomposingTheReader() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        var progress by mutableFloatStateOf(0f)
        var compositions = 0
        var requested = -1f
        view.setContent {
            SideEffect { compositions++ }
            MaterialTheme {
                KiyoriScrollHandle({ progress }, { requested = it }, "reader", Modifier.height(300.dp))
            }
        }
        controller.get().setContentView(view)
        var time = System.nanoTime()
        fun frame() { repeat(3) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            time += 100_000_000L
            clock.sendFrame(time)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 360, 1200)
            val bitmap = android.graphics.Bitmap.createBitmap(360, 1200, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            bitmap.recycle()
        } }
        fun handle(): SemanticsNode {
            fun find(node: SemanticsNode): SemanticsNode? =
                if (node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("reader") == true) node
                else node.children.firstNotNullOfOrNull(::find)
            return requireNotNull(find((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode))
        }
        try {
            frame()
            val initialTop = handle().boundsInRoot.top
            val initialCompositions = compositions
            progress = .75f
            frame()
            assertTrue(handle().boundsInRoot.top > initialTop)
            assertEquals(.75f, handle().config[SemanticsProperties.ProgressBarRangeInfo].current, .001f)
            assertEquals(initialCompositions, compositions)
            val seek = requireNotNull(handle().config[SemanticsActions.SetProgress].action)
            assertTrue(seek(2f))
            assertEquals(1f, requested, 0f)
            assertFalse(seek(Float.NaN))
            assertEquals(1f, requested, 0f)
        } finally {
            view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy()
        }
    }
}
