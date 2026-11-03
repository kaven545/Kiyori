package com.kiyori.feature.chat.components

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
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

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class CompactDialogLayoutTest {
    @Test fun metricsFollowWindowResizeWithoutChangingResourcesConfiguration() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        var size by mutableStateOf(IntSize(600, 800))
        var observed: CompactDialogMetrics? = null
        view.setContent {
            val inherited = LocalWindowInfo.current
            val window = remember(inherited) {
                object : WindowInfo by inherited {
                    override val containerSize: IntSize get() = size
                }
            }
            CompositionLocalProvider(LocalWindowInfo provides window, LocalDensity provides Density(2f)) {
                val metrics = rememberCompactDialogMetrics()
                SideEffect { observed = metrics }
                Box { }
            }
        }
        controller.get().setContentView(view)
        var time = System.nanoTime()
        fun frame() { repeat(3) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            clock.sendFrame(time.also { time += 100_000_000L })
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 600, 800)
        } }
        try {
            frame()
            assertEquals(CompactDialogMetrics(true, true, 360.dp), observed)
            size = IntSize(1000, 1600)
            frame()
            assertEquals(CompactDialogMetrics(false, false, 720.dp), observed)
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
