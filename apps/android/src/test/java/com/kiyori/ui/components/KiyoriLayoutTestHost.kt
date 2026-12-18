package com.kiyori.ui.components

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.unit.Density
import com.kiyori.design.theme.*
import java.io.File
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** 用实际主题和生产组件按指定窗口、字体离线测量，并保留原生绘制截图。 */
internal fun renderKiyoriLayout(
    width: Int,
    font: Float = 1f,
    dark: Boolean = false,
    height: Int = 1000,
    typography: androidx.compose.material3.Typography = KiyoriTypography,
    scheme: androidx.compose.material3.ColorScheme = if (dark) KiyoriDarkColorScheme else KiyoriLightColorScheme,
    locale: String = "",
    content: @Composable () -> Unit,
): KiyoriRenderedLayout {
    // 屏幕配置与测量窗口一致，否则DecorView下一帧会把宽屏测试重新约束为默认320dp。
    val language = if (locale.isEmpty()) "" else "$locale-"
    org.robolectric.RuntimeEnvironment.setQualifiers("${language}w${width}dp-h${height}dp-mdpi")
    val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    val view = ComposeView(controller.get())
    // PAUSED looper 下显式发送快照和帧，确保输入、点击触发的重组也能落到下一次测量。
    val clock = BroadcastFrameClock()
    val scope = CoroutineScope(Dispatchers.Main + clock)
    val recomposer = Recomposer(scope.coroutineContext)
    scope.launch { recomposer.runRecomposeAndApplyChanges() }
    view.setParentCompositionContext(recomposer)
    view.setContent {
        CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
            KiyoriTheme(colorScheme = scheme, typography = typography, content = content)
        }
    }
    controller.get().setContentView(view)
    controller.visible()
    return KiyoriRenderedLayout(view, width, height, clock) {
        view.disposeComposition()
        recomposer.cancel()
        scope.cancel()
        controller.pause().stop().destroy()
    }.also { it.settle() }
}

internal class KiyoriRenderedLayout(
    val view: ComposeView,
    private val width: Int,
    private val height: Int,
    private val clock: BroadcastFrameClock,
    private val dispose: () -> Unit,
) : java.io.Closeable {
    private var frameTime = System.nanoTime()

    fun settle() {
        repeat(6) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            clock.sendFrame(frameTime.also { frameTime += 100_000_000L })
            shadowOf(Looper.getMainLooper()).idle()
            // 窗口大小相同也必须测量重组后新出现的节点，否则 View 会复用上一帧的测量缓存。
            view.forceLayout()
            view.getChildAt(0)?.forceLayout()
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
        }
    }

    fun nodes(): List<SemanticsNode> {
        fun visit(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::visit)
        return visit((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
    }

    fun bitmap(): android.graphics.Bitmap {
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        return bitmap
    }

    fun tap(x: Float, y: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { action ->
            val event = android.view.MotionEvent.obtain(now, now + 16, action, x, y, 0)
            try { view.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        settle()
    }

    fun capture(name: String) {
        val bitmap = bitmap()
        try {
            val file = File("build/outputs/ui-design/$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { bitmap.recycle() }
    }

    override fun close() = dispose()
}
