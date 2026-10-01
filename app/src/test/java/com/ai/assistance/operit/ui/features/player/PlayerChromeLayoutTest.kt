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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.Composable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.ai.assistance.operit.core.player.Anime4KMode
import com.ai.assistance.operit.core.player.PlayerSessionState
import com.ai.assistance.operit.core.player.PlayerMediaRequest
import com.ai.assistance.operit.core.player.PlayerMediaSource
import com.ai.assistance.operit.core.player.PlayerSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** 真实 Compose 测量回归：旧 Anime4K fillMaxSize 会把底栏撑高并挤走后续控件。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerChromeLayoutTest {
    @Before fun initializeHostFileSystems() {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
    }
    @Test fun landscapeControlsStayInSeparateBands() = verifyLayout(800, 360, 1f)
    @Test fun shortLandscapeWithLargeFontKeepsTransportVisible() = verifyLayout(640, 280, 1.5f)
    @Test fun narrowPortraitKeepsBothBarsInsideViewport() = verifyLayout(320, 640, 1.5f)

    @Test fun allNineControlsFitNarrowPortraitWithoutOverlap() = verifyNineControls(320, 640, 1.5f)
    @Test fun allNineControlsFitLandscapeWithoutOverlap() = verifyNineControls(800, 360, 1f)

    @Test fun verticalIndicatorsKeepOriginalTrackAndCompletePercentAtAllFontSizes() {
        for (fontScale in listOf(1f, 1.5f, 2f)) {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val view = ComposeView(controller.get())
            val bounds = mutableMapOf<Int, Rect>()
            val percents = listOf(0, 9, 50, 100)
            view.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    MaterialTheme {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            percents.forEach { percent ->
                                // 无资源 JVM 环境替换装饰图案，测量使用实际生产容器、文字和轨道。
                                PlayerVerticalIndicator(percent / 100f, percent, rememberVectorPainter(Icons.Outlined.PlayArrow),
                                    Modifier.onGloballyPositioned { bounds[percent] = it.boundsInRoot() })
                            }
                        }
                    }
                }
            }
            controller.get().setContentView(view)
            try {
                repeat(3) {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                    view.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.EXACTLY))
                    view.layout(0, 0, 480, 280)
                }
                val results = mutableListOf<TextLayoutResult>()
                fun collect(node: androidx.compose.ui.semantics.SemanticsNode) {
                    node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
                    node.children.forEach(::collect)
                }
                collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
                assertEquals(percents.map { "$it%" }.toSet(), results.map { it.layoutInput.text.text }.toSet())
                results.forEach {
                    assertEquals(1, it.lineCount)
                    assertFalse("百分比被裁切：${it.layoutInput.text} font=$fontScale", it.hasVisualOverflow)
                }
                bounds.values.forEach {
                    assertTrue(it.height >= 184f && it.width >= 64f && it.bottom <= 280f)
                    if (fontScale == 1f) { assertEquals(64f, it.width, 0.1f); assertEquals(184f, it.height, 0.1f) }
                }
                val bitmap = android.graphics.Bitmap.createBitmap(480, 280, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bitmap))
                val x = bounds.getValue(100).center.x.toInt()
                val trackPixels = (0 until 280).count { y ->
                    val pixel = bitmap.getPixel(x, y)
                    android.graphics.Color.blue(pixel) == 255 && android.graphics.Color.red(pixel) in 111..139 && android.graphics.Color.green(pixel) in 108..140
                }
                assertTrue("轨道被压短：$trackPixels font=$fontScale", trackPixels in 102..105)
                val file = java.io.File("build/outputs/player-layout-qa/vertical-indicators-$fontScale.png")
                file.parentFile!!.mkdirs()
                file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
                bitmap.recycle()
            } finally { view.disposeComposition(); controller.pause().stop().destroy() }
        }
    }

    @Test fun lockAndUnlockKeepTheSameCenterAndSize() {
        for ((width, height) in listOf(800 to 360, 640 to 280, 320 to 640)) {
            val bounds = mutableMapOf<String, Rect>()
            renderPolish("lock-$width", width, height) {
                Box(Modifier.fillMaxSize()) {
                    PlayerAuxiliaryControls(52.dp, 106.dp, PlayerSettings(), true, {}, {}, {}, {},
                        Modifier.onGloballyPositioned { bounds["tools"] = it.boundsInRoot() })
                    PlayerUnlockControl(PlayerSettings(), {}, Modifier.onGloballyPositioned { bounds["unlock"] = it.boundsInRoot() })
                }
            }
            val tools = bounds.getValue("tools")
            val unlock = bounds.getValue("unlock")
            assertEquals(height / 2f, tools.center.y, 0.1f)
            assertEquals(tools.center, unlock.center)
            assertEquals(48f, unlock.width, 0.1f)
            assertEquals(48f, unlock.height, 0.1f)
            assertEquals(152f, tools.height, 0.1f)
        }
    }

    @Test fun actualPanelsShareGeometryAndRenderCompactContent() {
        val session = com.ai.assistance.operit.core.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        val store = com.ai.assistance.operit.core.player.PlayerSettingsStore.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        com.ai.assistance.operit.core.player.PlayerDebugLogBuffer.append(
            com.ai.assistance.operit.core.player.PlayerDebugLogLevel.INFO, "PlayerRender", "布局回归样本：缓冲状态已更新")
        for ((width, height) in listOf(800 to 360, 640 to 280, 320 to 640)) {
            for (page in listOf(PlayerPanel.ANIME4K, PlayerPanel.SPEED)) {
                renderPolish("${page.name.lowercase()}-$width", width, height) {
                    PlayerPanelHost(page, session, PlayerSessionState(speed = 1.25), PlayerSettings(), store, {}, {})
                }
            }
            renderPolish("diagnostics-$width", width, height) {
                PlayerLogDialog(PlayerSessionState(videoCodec = "h264", audioCodec = "aac", bufferedPositionSeconds = 98.0), {}, {})
            }
        }
    }

    @Test fun actualLandscapeChromeRendersWithBufferAndTransportHierarchy() {
        val session = com.ai.assistance.operit.core.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        for ((width, height) in listOf(800 to 360, 640 to 280)) renderPolish("chrome-$width", width, height) {
            PlayerControls(PlayerSessionState(request = PlayerMediaRequest("chrome", "https://example.test/movie.mp4", "视频播放测试", source = PlayerMediaSource.BROWSER_CANDIDATE, sourceSessionId = "layout"),
                positionSeconds = 30.0, durationSeconds = 100.0, bufferedPositionSeconds = 75.0, speed = 1.25, queueIndex = 1, queueSize = 3),
                PlayerSettings(), session, false, 0, "80%", "00:00", {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
    }

    @Test fun listeningSubtitlePageRendersLongCueAndEmptyState() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val session = com.ai.assistance.operit.core.player.PlayerSession.getInstance(context)
        val workspace = com.ai.assistance.operit.core.player.MusicWorkspace.getInstance(context)
        for (text in listOf("", "在播放的同一时间轴上显示视频字幕。\n这是一段较长的双行字幕，用于检查窄屏和大字体下的排版。")) {
            renderPolish(if (text.isEmpty()) "listening-empty" else "listening-cue", 320, 420) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                com.ai.assistance.operit.ui.features.toolbox.VideoListeningLyrics(
                    PlayerSessionState(subtitleTracks = listOf(com.ai.assistance.operit.core.player.PlayerTrack(1, "简体中文", "zh", true)),
                        selectedSubtitleTrackId = 1, subtitleText = text), session, true, workspace)
                }
            }
        }
    }

    private fun renderPolish(name: String, width: Int, height: Int, content: @Composable () -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, if (width < 800) 1.3f else 1f),
                LocalConfiguration provides android.content.res.Configuration(controller.get().resources.configuration).apply {
                    orientation = if (width > height) android.content.res.Configuration.ORIENTATION_LANDSCAPE else android.content.res.Configuration.ORIENTATION_PORTRAIT
                    screenWidthDp = width; screenHeightDp = height
                }) { MaterialTheme { content() } }
        }
        controller.get().setContentView(view)
        try {
            repeat(4) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
            }
            if (name.startsWith("floating-")) {
                val buttons = mutableListOf<Rect>()
                fun collectButtons(node: androidx.compose.ui.semantics.SemanticsNode) {
                    if (node.config.getOrNull(SemanticsActions.OnClick) != null) buttons += node.boundsInRoot
                    node.children.forEach(::collectButtons)
                }
                collectButtons((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
                assertTrue("必须保留关闭、播放与恢复入口", buttons.size >= 3)
                buttons.forEach { bounds ->
                    assertTrue("热区被裁切 $name $bounds", bounds.width >= 47.9f && bounds.height >= 47.9f &&
                        bounds.left >= 0 && bounds.top >= 0 && bounds.right <= width && bounds.bottom <= height)
                }
                buttons.forEachIndexed { index, first -> buttons.drop(index + 1).forEach { second ->
                    assertFalse("小窗按钮重叠 $name: $first $second", first.overlaps(second))
                } }
            }
            val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.rgb(35, 45, 62)); view.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/outputs/player-layout-qa/$name.png"); file.parentFile!!.mkdirs()
            file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }; bitmap.recycle()
        } finally { view.disposeComposition(); controller.pause().stop().destroy() }
    }

    @Test fun floatingPlayerRendersNarrowViewportWithLargeFont() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val session = com.ai.assistance.operit.core.player.PlayerSession.getInstance(controller.get())
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MaterialTheme {
                    PlayerFloatingWindow(
                        session, PlayerSessionState(request = PlayerMediaRequest("floating-layout", "https://example.test/video.mp4",
                            "很长的在线视频标题 · 第一集", source = PlayerMediaSource.BROWSER_CANDIDATE, sourceSessionId = "test"),
                            positionSeconds = 372.0, durationSeconds = 5832.0, paused = true), { _, _ -> }, {}, {}, {}, {})
                }
            }
        }
        controller.get().setContentView(view)
        try {
            repeat(3) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, 320, 180)
            }
            val bitmap = android.graphics.Bitmap.createBitmap(320, 180, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/outputs/player-layout-qa/floating-320x180.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            assertFalse("UI 测量不得启动播放器内核", session.state.value.hasMedia)
        } finally { view.disposeComposition(); controller.pause().stop().destroy() }
    }

    @Test fun floatingWindowRendersPhoneTabletPortraitAndError() {
        val session = com.ai.assistance.operit.core.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        for ((width, height) in listOf(120 to 240, 135 to 240, 151 to 240, 152 to 168, 200 to 112, 240 to 135, 280 to 498, 420 to 236, 640 to 360)) {
            renderPolish("floating-$width-$height", width, height) {
                PlayerFloatingWindow(session, PlayerSessionState(paused = true, durationSeconds = 100.0, positionSeconds = 36.0,
                    queueSize = 3, queueIndex = 1,
                    surfaceLease = com.ai.assistance.operit.core.player.PlayerSurfaceLeaseState(phase = com.ai.assistance.operit.core.player.PlayerSurfaceTransferPhase.FLOATING_ACTIVE)),
                    { _, _ -> }, {}, {}, {}, {})
            }
        }
        renderPolish("floating-error", 240, 135) {
            PlayerFloatingWindow(session, PlayerSessionState(error = "视频无法加载，请恢复完整播放器查看详情"), { _, _ -> }, {}, {}, {}, {})
        }
        assertFalse("排版测量不创建播放器内核", session.state.value.hasMedia)
    }

    @Test fun actualNineControlBarRendersWithCompactSpeedIcon() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val session = com.ai.assistance.operit.core.player.PlayerSession.getInstance(controller.get())
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        PlayerBottomControls(PlayerSessionState(positionSeconds = 372.0, durationSeconds = 5832.0, paused = true),
                            PlayerSettings(), session, true, {}, {}, {}, {})
                    }
                }
            }
        }
        controller.get().setContentView(view)
        try {
            repeat(3) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, 320, 200)
            }
            val bitmap = android.graphics.Bitmap.createBitmap(320, 200, android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.rgb(35, 45, 62))
            view.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/outputs/player-layout-qa/nine-controls-320.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        } finally { view.disposeComposition(); controller.pause().stop().destroy() }
    }

    private fun verifyNineControls(width: Int, height: Int, fontScale: Float) {
        val bounds = mutableMapOf<Int, Rect>()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale), LocalConfiguration provides android.content.res.Configuration(controller.get().resources.configuration).apply {
                orientation = if (width > height) android.content.res.Configuration.ORIENTATION_LANDSCAPE else android.content.res.Configuration.ORIENTATION_PORTRAIT
            }) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        PlayerBottomBarContainer(Modifier.align(Alignment.BottomCenter)) {
                            PlayerNineControlRow((0..8).map { index -> {
                                val modifier = Modifier.onGloballyPositioned { bounds[index] = it.boundsInRoot() }
                                if (index == 0) Anime4KTextControl(Anime4KMode.OFF, {}, modifier)
                                else PlayerChromeButton(Icons.Outlined.PlayArrow, "slot $index", modifier = modifier) {}
                            } })
                        }
                    }
                }
            }
        }
        controller.get().setContentView(view)
        try {
            repeat(3) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
            }
            assertEquals(9, bounds.size)
            (0..8).forEach { index ->
                val rect = bounds.getValue(index)
                assertTrue("九项控件被挤出视口 $index: $rect", rect.left >= 0 && rect.right <= width && rect.width >= 30)
                assertEquals(48f, rect.height, 0.1f)
                if (index > 0) assertTrue("相邻热区重叠", bounds.getValue(index - 1).right <= rect.left)
            }
        } finally { view.disposeComposition(); controller.pause().stop().destroy() }
    }

    private fun verifyLayout(width: Int, height: Int, fontScale: Float) {
        // 测量两阶段分别建立独立 View：先取得真实栏高，再验证辅助区投影。
        // 不让 Robolectric 的暂停帧时钟决定 onSizeChanged 重组是否已提交。
        val initial = measureLayout(width, height, fontScale, 0.dp, 0.dp)
        val bounds = measureLayout(width, height, fontScale, initial.getValue("top").height.dp, initial.getValue("bottom").height.dp)
        val withPanel = measureLayout(width, height, fontScale, initial.getValue("top").height.dp, initial.getValue("bottom").height.dp, showPanel = true)
        for (name in listOf("top", "bottom", "side")) assertEquals("打开面板改变了 $name 的位置", bounds[name], withPanel[name])
        val panel = withPanel.getValue("panel")
        assertTrue("弹层必须四周留边", panel.left > 0 && panel.top > 0 && panel.right < width && panel.bottom < height)
        if (width > height) assertTrue("横屏抽屉不超过约半屏宽", panel.width <= width * 0.55f)
        else assertTrue("竖屏弹窗不超过六成屏高", panel.height <= height * 0.60f)
        assertEquals(setOf("top", "bottom", "transport", "anime", "play", "next", "side"), bounds.keys)
        println("viewport=${width}x$height font=$fontScale bounds=$bounds")
        assertEquals(0f, bounds.getValue("top").top, 0.1f)
        assertEquals(height.toFloat(), bounds.getValue("bottom").bottom, 0.1f)
        assertTrue("顶底栏重叠：$bounds", bounds.getValue("top").bottom < bounds.getValue("bottom").top)
        assertTrue("侧键与顶部重叠：$bounds", bounds.getValue("side").top >= bounds.getValue("top").bottom)
        assertEquals("锁定工具组必须与画面垂直中心一致", height / 2f, bounds.getValue("side").center.y, 0.1f)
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

    private fun measureLayout(width: Int, height: Int, fontScale: Float, topBarHeight: Dp, bottomBarHeight: Dp, showPanel: Boolean = false): Map<String, Rect> {
        val bounds = mutableMapOf<String, Rect>()
        fun Modifier.capture(name: String) = onGloballyPositioned { bounds[name] = it.boundsInRoot() }
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val view = ComposeView(activity)
        val portrait = height > width
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale), LocalConfiguration provides android.content.res.Configuration(activity.resources.configuration).apply {
                orientation = if (width > height) android.content.res.Configuration.ORIENTATION_LANDSCAPE else android.content.res.Configuration.ORIENTATION_PORTRAIT
            }) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        PlayerTopControls(PlayerSessionState(request = PlayerMediaRequest("layout", "file:///video.mp4", "刀剑神域进击篇：无星之夜 · 正片 · 很长的影片标题", source = PlayerMediaSource.EXTERNAL_INTENT)), 33_700_000, "59%", "20:39", PlayerSettings(), portrait,
                            {}, {}, {}, Modifier.align(Alignment.TopCenter).capture("top"), onListen = {}, onFloating = {})
                        PlayerBottomBarContainer(Modifier.align(Alignment.BottomCenter).capture("bottom")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("06:12 / 1:36:58")
                                TextButton({}) { Text("选集 1/57") }
                            }
                            Spacer(Modifier.height(24.dp))
                            PlayerTransportRow(Modifier.capture("transport")) {
                                // 故意不从调用方传 size，防止再次依赖外部尺寸才能正常布局。
                                Anime4KTextControl(Anime4KMode.OFF, {}, Modifier.capture("anime"))
                                Spacer(Modifier.weight(1f))
                                PlayerChromeButton(Icons.Outlined.PlayArrow, "播放", modifier = Modifier.capture("play")) {}
                                PlayerChromeButton(Icons.Outlined.PlayArrow, "下一集", modifier = Modifier.capture("next")) {}
                            }
                        }
                        PlayerAuxiliaryControls(topBarHeight, bottomBarHeight, PlayerSettings(), true, {}, {}, {}, {}, Modifier.capture("side"))
                        if (showPanel) PlayerPanelFrame("字幕", onDismiss = {}, modifier = Modifier.capture("panel")) {
                            Column(Modifier.fillMaxSize()) {
                                PlayerSectionLabel("当前字幕", "2 条可用轨道")
                                PlayerPanelAction("简体中文", "zh · ASS", Icons.Outlined.PlayArrow, true) {}
                                PlayerPanelToggle("优先中文字幕", "下一个视频优先选择中文轨道", true) {}
                            }
                        }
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
            if (showPanel) {
                val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.rgb(35, 45, 62))
                view.draw(android.graphics.Canvas(bitmap))
                val file = java.io.File("build/outputs/player-layout-qa/panel-${width}x$height.png")
                file.parentFile!!.mkdirs()
                file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
            return bounds.toMap()
        } finally {
            view.disposeComposition()
            controller.pause().stop().destroy()
        }
    }
}
