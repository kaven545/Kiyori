package com.kiyori.feature.chat.components.part

import android.app.Application
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import com.ai.assistance.operit.R
import java.time.Duration
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ToolResultLocaleTest {
    @Test fun cachedAccessibilitySummaryRefreshesWhenLocaleChangesWithoutReplacingContextOrResources() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val chinese = AtomicBoolean(false)
        val resources = mock<Resources>()
        whenever(resources.getString(any<Int>())).thenAnswer { invocation ->
            when (invocation.getArgument<Int>(0)) {
                R.string.tool_execution_result -> if (chinese.get()) "工具执行结果" else "Tool result"
                R.string.success -> if (chinese.get()) "成功" else "Success"
                else -> "resource"
            }
        }
        var configuration by mutableStateOf(Configuration(controller.get().resources.configuration).apply { setLocale(Locale.ENGLISH) })
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        view.setContent {
            CompositionLocalProvider(LocalResources provides resources, LocalConfiguration provides configuration) {
                MaterialTheme { ToolResultDisplay("search", "found", enableDialog = false) }
            }
        }
        controller.get().setContentView(view)
        var time = System.nanoTime()
        fun frame() { repeat(3) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            time += 100_000_000L; clock.sendFrame(time)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 360, 400)
        } }
        fun descriptions(): List<String> = buildList {
            fun collect(node: SemanticsNode) {
                addAll(node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty())
                node.children.forEach(::collect)
            }
            collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
        }
        try {
            frame()
            assertTrue(descriptions().contains("Tool result: search, Success, found"))
            chinese.set(true)
            configuration = Configuration(configuration).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
            frame()
            assertTrue(descriptions().contains("工具执行结果: search, 成功, found"))
            assertFalse(descriptions().any { it.startsWith("Tool result:") })
        } finally {
            view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy()
        }
    }
}
