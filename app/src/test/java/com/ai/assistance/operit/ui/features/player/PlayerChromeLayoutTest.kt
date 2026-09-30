package com.ai.assistance.operit.ui.features.player

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.ai.assistance.operit.core.player.Anime4KMode
import com.ai.assistance.operit.core.player.PlayerSessionState
import com.ai.assistance.operit.core.player.PlayerMediaRequest
import com.ai.assistance.operit.core.player.PlayerMediaSource
import com.ai.assistance.operit.core.player.PlayerSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

/** 真实 Compose 测量回归：旧 Anime4K fillMaxSize 会把底栏撑高并挤走后续控件。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class PlayerChromeLayoutTest {
    @Test fun landscapeControlsStayInSeparateBands() = verifyLayout(800, 360, 1f)
    @Test fun shortLandscapeWithLargeFontKeepsTransportVisible() = verifyLayout(640, 280, 1.5f)
    @Test fun narrowPortraitKeepsBothBarsInsideViewport() = verifyLayout(320, 640, 1.5f)

    private fun verifyLayout(width: Int, height: Int, fontScale: Float) {
        // 测量两阶段分别建立独立 View：先取得真实栏高，再验证辅助区投影。
        // 不让 Robolectric 的暂停帧时钟决定 onSizeChanged 重组是否已提交。
        val initial = measureLayout(width, height, fontScale, 0.dp, 0.dp)
        val bounds = measureLayout(width, height, fontScale, initial.getValue("top").height.dp, initial.getValue("bottom").height.dp)
        assertEquals(setOf("top", "bottom", "transport", "anime", "play", "next", "side"), bounds.keys)
        println("viewport=${width}x$height font=$fontScale bounds=$bounds")
        assertEquals(0f, bounds.getValue("top").top, 0.1f)
        assertEquals(height.toFloat(), bounds.getValue("bottom").bottom, 0.1f)
        assertTrue("顶底栏重叠：$bounds", bounds.getValue("top").bottom < bounds.getValue("bottom").top)
        assertTrue("侧键与顶部重叠：$bounds", bounds.getValue("side").top >= bounds.getValue("top").bottom)
        assertTrue("侧键与底部重叠：$bounds", bounds.getValue("side").bottom <= bounds.getValue("bottom").top)
        assertEquals(48f, bounds.getValue("transport").height, 0.1f)
        assertEquals(48f, bounds.getValue("anime").width, 0.1f)
        assertEquals(48f, bounds.getValue("anime").height, 0.1f)
        for (name in listOf("play", "next")) {
            val item = bounds.getValue(name)
            assertEquals(48f, item.width, 0.1f)
            assertTrue("控件被挤出视口：$name $item", item.left >= 0 && item.right <= width && item.bottom <= height)
            assertTrue(item.top >= bounds.getValue("bottom").top)
        }
    }

    private fun measureLayout(width: Int, height: Int, fontScale: Float, topBarHeight: Dp, bottomBarHeight: Dp): Map<String, Rect> {
        val bounds = mutableMapOf<String, Rect>()
        fun Modifier.capture(name: String) = onGloballyPositioned { bounds[name] = it.boundsInRoot() }
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val view = ComposeView(activity)
        val portrait = height > width
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        PlayerTopControls(PlayerSessionState(request = PlayerMediaRequest("layout", "file:///video.mp4", "刀剑神域进击篇：无星之夜 · 正片 · 很长的影片标题", source = PlayerMediaSource.EXTERNAL_INTENT)), 33_700_000, "59%", "20:39", PlayerSettings(), portrait,
                            {}, {}, {}, Modifier.align(Alignment.TopCenter).capture("top"))
                        PlayerBottomBarContainer(Modifier.align(Alignment.BottomCenter).capture("bottom")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("06:12 / 1:36:58")
                                TextButton({}) { Text("选集 1/57") }
                            }
                            Spacer(Modifier.height(24.dp))
                            PlayerTransportRow(Modifier.capture("transport")) {
                                // 故意不从调用方传 size，防止再次依赖外部尺寸才能正常布局。
                                Anime4KTextControl(Anime4KMode.OFF, {}, {}, {}, Modifier.capture("anime"))
                                Spacer(Modifier.weight(1f))
                                PlayerChromeButton(Icons.Outlined.PlayArrow, "播放", modifier = Modifier.capture("play")) {}
                                PlayerChromeButton(Icons.Outlined.PlayArrow, "下一集", modifier = Modifier.capture("next")) {}
                            }
                        }
                        PlayerAuxiliaryControls(topBarHeight, bottomBarHeight, PlayerSettings(), true, {}, {}, {}, {}, Modifier.capture("side"))
                    }
                }
            }
        }
        activity.setContentView(view)
        try {
            repeat(3) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
            }
            return bounds.toMap()
        } finally {
            view.disposeComposition()
            controller.pause().stop().destroy()
        }
    }
}
