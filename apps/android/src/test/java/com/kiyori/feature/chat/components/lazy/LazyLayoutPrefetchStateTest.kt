package com.kiyori.feature.chat.components.lazy

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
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

/** 使用生产聊天列表执行真实预组合，验证预算耗尽后续跑、apply 和取消释放。 */
@OptIn(ExperimentalFoundationApi::class)
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LazyLayoutPrefetchStateTest {
    @Test fun pausablePrefetchRespectsBudgetAndReleasesCompositionOnCancel() {
        val requests = mutableListOf<PrefetchRequest>()
        val scheduler = object : PrefetchScheduler {
            override fun schedulePrefetch(prefetchRequest: PrefetchRequest) { requests += prefetchRequest }
        }
        val strategy = object : LazyListPrefetchStrategy {
            override val prefetchScheduler = scheduler
            override fun LazyListPrefetchScope.onScroll(delta: Float, layoutInfo: LazyListLayoutInfo) {}
            override fun LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyListLayoutInfo) {}
            override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) {}
        }
        val state = LazyListState(prefetchStrategy = strategy)
        val composed = mutableSetOf<Int>()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        view.setContent {
            RecyclerLazyColumn(state = state) {
                items(100) { index ->
                    DisposableEffect(index) {
                        composed += index
                        onDispose { composed -= index }
                    }
                    Box(Modifier.height(40.dp))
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
                        View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY))
                    view.layout(0, 0, 320, 200)
                }
            }
            settle()
            assertFalse(50 in composed)
            val handle = state.prefetchState.schedulePrecomposition(50)
            val request = requests.single()
            var budget = 0L
            val requestScope = object : PrefetchRequestScope {
                override fun availableTimeNanos() = budget
            }
            assertTrue(with(request) { requestScope.execute() })
            assertFalse(50 in composed)
            budget = Long.MAX_VALUE
            assertFalse(with(request) { requestScope.execute() })
            settle()
            assertTrue(50 in composed)
            handle.cancel()
            settle()
            assertFalse(50 in composed)
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
