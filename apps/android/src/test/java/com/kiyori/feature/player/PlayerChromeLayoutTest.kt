package com.kiyori.feature.player

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.runtime.player.Anime4KMode
import com.kiyori.runtime.player.PlayerMediaRequest
import com.kiyori.runtime.player.PlayerMediaSource
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.runtime.player.PlayerSettings
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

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

    @Test fun narrowPortraitTopBarFitsAllEightIconsIncludingDanmakuNextToSubtitles() {
        renderPolish("top-bar-portrait-320", 320, 140, inspect = { host, _ ->
            val labels = mutableMapOf<String, Rect>()
            fun collect(node: androidx.compose.ui.semantics.SemanticsNode) {
                node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.forEach { desc ->
                    labels[desc] = node.boundsInRoot
                }
                node.children.forEach(::collect)
            }
            collect((host.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode)
            val expected = listOf("画质", "小窗播放", "听视频", "弹幕设置，显示已开启", "字幕", "章节", "音轨", "更多")
            expected.forEach { name ->
                val rect = requireNotNull(labels[name]) { "窄竖屏顶栏缺少图标按钮：$name，实际：${labels.keys}" }
                assertTrue("按钮被裁出视口：$name $rect", rect.left >= 0f && rect.right <= 320f && rect.width >= 34f && rect.height >= 48f)
            }
            val ordered = expected.map { labels.getValue(it) }
            ordered.zipWithNext().forEach { (left, right) ->
                assertTrue("顶栏相邻按钮重叠：$left vs $right", left.right <= right.left + 0.5f)
            }
        }) {
            val request =
                PlayerMediaRequest(
                    requestId = "top-all-8",
                    uri = "https://example.test/video.mp4",
                    title = "全动作窄竖屏顶栏测试",
                    source = PlayerMediaSource.BILIBILI,
                    qualityOptions = listOf(com.kiyori.runtime.player.PlayerQualityOption(80, "1080P")),
                    selectedQuality = 80,
                    resolveQuality = { error("unused") },
                )
            PlayerTopControls(
                state = PlayerSessionState(request = request),
                networkSpeedBytesPerSecond = 0L,
                batteryText = "88%",
                clockText = "13:45",
                settings = PlayerSettings(),
                isPortrait = true,
                onBack = {},
                onPanel = {},
                onInteraction = {},
                onListen = {},
                onFloating = {},
            )
        }
    }

    @Test fun narrowPortraitBottomBarPlacesInterpolationRightOfSuperResolution() {
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        renderPolish("bottom-bar-sr-vfi-320", 320, 140, inspect = { host, _ ->
            val labels = mutableMapOf<String, Rect>()
            fun collect(node: androidx.compose.ui.semantics.SemanticsNode) {
                node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.forEach { desc ->
                    labels[desc] = node.boundsInRoot
                }
                node.children.forEach(::collect)
            }
            collect((host.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode)
            val sr = requireNotNull(labels.entries.firstOrNull { it.key.startsWith("超分画质") }?.value) {
                "底栏缺少超分按钮：${labels.keys}"
            }
            val vfi = requireNotNull(labels.entries.firstOrNull { it.key.startsWith("GPU 光流插帧") }?.value) {
                "底栏缺少插帧按钮：${labels.keys}"
            }
            assertTrue("插帧必须位于超分右侧：$sr vs $vfi", sr.right <= vfi.left + 0.5f)
            assertTrue("超分与插帧必须在视口内：$sr / $vfi", sr.left >= 0f && vfi.right <= 320f)
        }) {
            Box(Modifier.fillMaxSize()) {
                PlayerBottomControls(
                    state =
                        PlayerSessionState(
                            durationSeconds = 100.0,
                            positionSeconds = 30.0,
                            anime4KMode = Anime4KMode.ANIME_ULTRA,
                            frameInterpolation =
                                com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings(
                                    mode = com.ai.assistance.operit.core.player.PlayerFrameInterpolationMode.ULTRA,
                                    multiplier = com.ai.assistance.operit.core.player.PlayerFrameInterpolationMultiplier.X5,
                                ),
                        ),
                    settings = PlayerSettings(),
                    session = session,
                    isPortrait = true,
                    onRotate = {},
                    onPanel = {},
                    onInteraction = {},
                    onSeekInteractionChanged = {},
                )
            }
        }
    }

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
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        val store = com.kiyori.runtime.player.PlayerSettingsStore.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        com.kiyori.runtime.player.PlayerDebugLogBuffer.append(
            com.kiyori.runtime.player.PlayerDebugLogLevel.INFO, "PlayerRender", "布局回归样本：缓冲状态已更新")
        for ((width, height) in listOf(800 to 360, 640 to 280, 320 to 640)) {
            for (page in listOf(PlayerPanel.ANIME4K, PlayerPanel.FRAME_INTERPOLATION, PlayerPanel.SPEED)) {
                renderPolish("${page.name.lowercase()}-$width", width, height) {
                    PlayerPanelHost(
                        page,
                        session,
                        PlayerSessionState(
                            speed = 1.25,
                            anime4KMode = Anime4KMode.ANIME_ULTRA,
                            frameInterpolation =
                                com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings(
                                    mode = com.ai.assistance.operit.core.player.PlayerFrameInterpolationMode.ULTRA,
                                    multiplier = com.ai.assistance.operit.core.player.PlayerFrameInterpolationMultiplier.X5,
                                    showFpsHud = true,
                                ),
                            frameInterpolationTelemetry =
                                com.ai.assistance.operit.core.player.PlayerFrameInterpolationTelemetry(
                                    active = true,
                                    sourceFps = 24.0f,
                                    outputFps = 120.0f,
                                    targetFps = 120.0f,
                                    effectiveMultiplier = 5.0f,
                                    gpuTimeMs = 3.2f,
                                    interpolatedFrames = 480L,
                                    sceneCuts = 3L,
                                    duplicateSkips = 14L,
                                ),
                        ),
                        PlayerSettings(),
                        store,
                        {},
                        {},
                    )
                }
            }
            renderPolish("diagnostics-$width", width, height) {
                PlayerLogDialog(PlayerSessionState(videoCodec = "h264", audioCodec = "aac", bufferedPositionSeconds = 98.0), {}, {})
            }
        }
    }

    @Test fun actualLandscapeChromeRendersWithBufferAndTransportHierarchy() {
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        for ((width, height) in listOf(800 to 360, 640 to 280)) renderPolish("chrome-$width", width, height) {
            PlayerControls(PlayerSessionState(request = PlayerMediaRequest("chrome", "https://example.test/movie.mp4", "视频播放测试", source = PlayerMediaSource.BROWSER_CANDIDATE, sourceSessionId = "layout"),
                positionSeconds = 30.0, durationSeconds = 100.0, bufferedPositionSeconds = 75.0, speed = 1.25, queueIndex = 1, queueSize = 3),
                PlayerSettings(), session, false, 0, "80%", "00:00", {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
    }

    @Test fun listeningSubtitlePageRendersLongCueAndEmptyState() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(context)
        val workspace = com.kiyori.runtime.player.MusicWorkspace.getInstance(context)
        for (text in listOf("", "在播放的同一时间轴上显示视频字幕。\n这是一段较长的双行字幕，用于检查窄屏和大字体下的排版。")) {
            renderPolish(if (text.isEmpty()) "listening-empty" else "listening-cue", 320, 420) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                com.kiyori.feature.toolbox.music.VideoListeningLyrics(
                    PlayerSessionState(subtitleTracks = listOf(com.kiyori.runtime.player.PlayerTrack(1, "简体中文", "zh", true)),
                        selectedSubtitleTrackId = 1, subtitleText = text), session, true, workspace)
                }
            }
        }
    }

    private fun renderPolish(name: String, width: Int, height: Int, dynamicFrames: Boolean = false,
        inspect: (ComposeView, () -> Unit) -> Unit = { _, _ -> }, content: @Composable () -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        // 手工 measure/layout 的 JVM 宿主没有真实窗口 vsync；动态断言使用显式帧时钟，
        // 不能只读取首次 measure 创建的静态 composition 来冒充重组后的状态。
        val frameClock = androidx.compose.runtime.BroadcastFrameClock()
        val frameScope = CoroutineScope(Dispatchers.Unconfined + frameClock)
        val recomposer = if (dynamicFrames) androidx.compose.runtime.Recomposer(frameScope.coroutineContext) else null
        if (recomposer != null) {
            view.setParentCompositionContext(recomposer)
            frameScope.launch { recomposer.runRecomposeAndApplyChanges() }
        }
        val frame: () -> Unit = {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            frameClock.sendFrame(System.nanoTime())
        }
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
            inspect(view, frame)
            if (name.startsWith("floating-")) {
                val scale = playerFloatingControlScale(width.toFloat(), height.toFloat())
                val buttons = mutableListOf<Rect>()
                val progress = mutableListOf<Rect>()
                val labels = mutableMapOf<String, Rect>()
                var handle: Rect? = null
                fun collectButtons(node: androidx.compose.ui.semantics.SemanticsNode, clickBounds: Rect? = null) {
                    val target = if (node.config.getOrNull(SemanticsActions.OnClick) != null) node.boundsInRoot else clickBounds
                    if (node.config.getOrNull(SemanticsActions.OnClick) != null) buttons += node.boundsInRoot
                    if (node.config.getOrNull(SemanticsActions.SetProgress) != null) progress += node.boundsInRoot
                    node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.forEach { label ->
                        labels[label] = target ?: node.boundsInRoot
                        if (label == "拖动调整小窗大小") handle = node.boundsInRoot
                    }
                    node.children.forEach { collectButtons(it, target) }
                }
                collectButtons((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
                assertTrue("必须保留关闭和恢复入口", buttons.size >= 2)
                buttons.forEach { bounds ->
                    assertTrue("热区被裁切 $name $bounds", bounds.width >= 48f * scale - 1 && bounds.height >= 48f * scale - 1 &&
                        bounds.left >= 0 && bounds.top >= 0 && bounds.right <= width && bounds.bottom <= height)
                }
                buttons.forEachIndexed { index, first -> buttons.drop(index + 1).forEach { second ->
                    assertFalse("小窗按钮重叠 $name: $first $second", first.overlaps(second))
                } }
                if (name != "floating-error") {
                    assertEquals("必须提供可拖动进度", 1, progress.size)
                    val seek = progress.single()
                    assertEquals(52f * scale, seek.height, 1f)
                    assertEquals("进度须从最左开始", 0f, seek.left, 0.1f)
                    assertEquals("进度须覆盖右端", width.toFloat(), seek.right, 0.1f)
                    assertFalse("进度侵犯缩放手柄", seek.overlaps(requireNotNull(handle)))
                    buttons.forEach { assertFalse("进度与按钮重叠 $name: $seek $it", seek.overlaps(it)) }
                    val play = labels.getValue("播放")
                    // 奇数像素画框的居中布局会取整到物理像素，误差只能在半像素内。
                    assertEquals("播放必须水平居中", width / 2f, play.center.x, 0.51f)
                    assertEquals("播放必须位于同比例底栏中心", height - 28f * scale, play.center.y, 1f)
                    assertEquals(48f * scale, play.height, 1f)
                    run {
                        val back = labels.entries.single { it.key.startsWith("后退 ") }.value
                        val forward = labels.entries.single { it.key.startsWith("前进 ") }.value
                        assertEquals(play.center.y, back.center.y, 0.1f)
                        assertEquals(play.center.y, forward.center.y, 0.1f)
                        assertEquals(play.center.x - back.center.x, forward.center.x - play.center.x, 1f)
                    }
                    buttons.forEach { assertFalse("缩放手柄与按钮重叠 $name", requireNotNull(handle).overlaps(it)) }
                }
            }
            val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.rgb(35, 45, 62)); view.draw(android.graphics.Canvas(bitmap))
            if (name.startsWith("floating-")) {
                assertEquals("圆角之外必须露出宿主背景", android.graphics.Color.rgb(35, 45, 62), bitmap.getPixel(0, 0))
                assertEquals("右上角没有裁剪", android.graphics.Color.rgb(35, 45, 62), bitmap.getPixel(width - 1, 0))
                assertEquals("左下角没有裁剪", android.graphics.Color.rgb(35, 45, 62), bitmap.getPixel(0, height - 1))
                assertEquals("右下角没有裁剪", android.graphics.Color.rgb(35, 45, 62), bitmap.getPixel(width - 1, height - 1))
                if (name != "floating-error" && width >= 192 && height < 144) {
                    // Semantics 合并后的区域是点击目标，不是图标；从实际绘制像素检验视觉尺寸。
                    val pixels = mutableListOf<Pair<Int, Int>>()
                    val centerY = (height - 28 * playerFloatingControlScale(width.toFloat(), height.toFloat())).toInt()
                    for (x in width / 2 - 11..width / 2 + 11) for (y in centerY - 11..centerY + 11) {
                        val color = bitmap.getPixel(x, y)
                        if (android.graphics.Color.red(color) > 200 && android.graphics.Color.green(color) > 200 &&
                            android.graphics.Color.blue(color) > 200) pixels += x to y
                    }
                    assertTrue("中央必须实际绘制播放图标", pixels.isNotEmpty())
                    assertTrue("最小画框图标不能继续放大", pixels.maxOf { it.first } - pixels.minOf { it.first } + 1 <= 24)
                    assertTrue("最小画框图标不能继续放大", pixels.maxOf { it.second } - pixels.minOf { it.second } + 1 <= 24)
                }
            }
            val file = java.io.File("build/outputs/player-layout-qa/$name.png"); file.parentFile!!.mkdirs()
            file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }; bitmap.recycle()
        } finally { view.disposeComposition(); recomposer?.close(); frameScope.cancel(); controller.pause().stop().destroy() }
    }

    @Test fun floatingPlayerRendersNarrowViewportWithLargeFont() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(controller.get())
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
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        for ((width, height) in listOf(120 to 240, 135 to 240, 191 to 168, 192 to 168, 200 to 112, 240 to 135,
            256 to 143, 256 to 144, 248 to 239, 248 to 240, 280 to 271, 280 to 272, 280 to 498, 420 to 236, 640 to 360)) {
            renderPolish("floating-$width-$height", width, height) {
                PlayerFloatingWindow(session, PlayerSessionState(paused = true, durationSeconds = 100.0, positionSeconds = 36.0,
                    queueSize = 3, queueIndex = 1,
                    surfaceLease = com.kiyori.runtime.player.PlayerSurfaceLeaseState(phase = com.kiyori.runtime.player.PlayerSurfaceTransferPhase.FLOATING_ACTIVE)),
                    { _, _ -> }, {}, {}, {}, {})
            }
        }
        renderPolish("floating-error", 240, 135) {
            PlayerFloatingWindow(session, PlayerSessionState(error = "视频无法加载，请恢复完整播放器查看详情"), { _, _ -> }, {}, {}, {}, {})
        }
        assertFalse("排版测量不创建播放器内核", session.state.value.hasMedia)
    }

    @Test fun floatingControlsKeepNormalizedGeometryDuringProportionalResize() {
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        var baseline: Map<String, Rect>? = null
        for ((width, height) in listOf(200 to 112, 300 to 168, 400 to 224, 600 to 336)) {
            renderPolish("proportional-$width", width, height, inspect = { host, _ ->
                val bounds = mutableMapOf<String, Rect>()
                fun collect(node: androidx.compose.ui.semantics.SemanticsNode) {
                    node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.forEach { label ->
                        bounds[label] = node.boundsInRoot
                    }
                    node.children.forEach(::collect)
                }
                collect((host.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode)
                val names = listOf("播放", "播放进度", "恢复完整播放器", "关闭小窗并停止播放", "拖动调整小窗大小") +
                    bounds.keys.filter { it.startsWith("前进 ") || it.startsWith("后退 ") }
                val normalized = names.associateWith { name -> bounds.getValue(name).let {
                    Rect(it.left / width, it.top / height, it.right / width, it.bottom / height)
                } }
                val first = baseline
                if (first == null) baseline = normalized else normalized.forEach { (name, actual) ->
                    val expected = first.getValue(name)
                    // 每个槽位测量、间距和整行居中均取整；累计误差最多约2个物理像素。
                    assertEquals("缩放后左侧位置改变 $name", expected.left, actual.left, 0.01f)
                    assertEquals("缩放后上侧位置改变 $name", expected.top, actual.top, 0.01f)
                    assertEquals("缩放后右侧位置改变 $name", expected.right, actual.right, 0.01f)
                    assertEquals("缩放后下侧位置改变 $name", expected.bottom, actual.bottom, 0.01f)
                }
            }) {
                PlayerFloatingWindow(session, PlayerSessionState(paused = true, durationSeconds = 100.0), { _, _ -> }, {}, {}, {}, {})
            }
        }
    }

    @Test fun hiddenControlsDockProgressAtBottomWithoutSeekTargetAndRestoreOnTap() {
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        renderPolish("hidden-progress", 200, 112, dynamicFrames = true, inspect = { host, frame ->
            fun tap() {
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(0L, 10L, action, 100f, 40f, 0)
                    try { assertTrue(host.dispatchTouchEvent(event)) } finally { event.recycle() }
                }
                repeat(3) {
                    frame(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                    host.forceLayout()
                    host.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(112, View.MeasureSpec.EXACTLY))
                    host.layout(0, 0, 200, 112)
                }
            }
            fun seeks(node: androidx.compose.ui.semantics.SemanticsNode): Int =
                (if (node.config.getOrNull(SemanticsActions.SetProgress) != null) 1 else 0) + node.children.sumOf(::seeks)
            fun root() = (host.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode
            assertEquals(1, seeks(root()))
            tap()
            assertEquals("隐藏态不能保留seek热区", 0, seeks(root()))
            val bitmap = android.graphics.Bitmap.createBitmap(200, 112, android.graphics.Bitmap.Config.ARGB_8888)
            try {
                host.draw(android.graphics.Canvas(bitmap))
                assertTrue("底边必须显示蓝色细进度", android.graphics.Color.blue(bitmap.getPixel(100, 111)) > 100)
                assertTrue("旧上方轨道必须消失", android.graphics.Color.blue(bitmap.getPixel(100, 77)) < 60)
            } finally { bitmap.recycle() }
            tap()
            assertEquals("显示控件应恢复seek", 1, seeks(root()))
        }) {
            PlayerFloatingWindow(session, PlayerSessionState(paused = true, durationSeconds = 100.0, positionSeconds = 75.0),
                { _, _ -> }, {}, {}, {}, {})
        }
    }

    @Test fun floatingTextureAndWindowOutlineFollowSizeWithoutStartingRuntime() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(context)
        val texture = createPlayerFloatingSurfaceView(context, session)
        val window = View(context).apply { clipPlayerFloatingOutline() }
        assertFalse(texture.isOpaque)
        assertNotNull(texture.surfaceTextureListener)
        for (view in listOf(texture, window)) {
            assertTrue(view.clipToOutline)
            for ((width, height) in listOf(200 to 112, 280 to 498, 640 to 360)) {
                view.layout(0, 0, width, height)
                val outline = android.graphics.Outline()
                view.outlineProvider.getOutline(view, outline)
                val rect = android.graphics.Rect()
                assertTrue(outline.getRect(rect))
                assertEquals(android.graphics.Rect(0, 0, width, height), rect)
                assertEquals(8f * context.resources.displayMetrics.density, outline.radius, 0.01f)
            }
        }
        assertFalse("显示适配不启动第二内核", session.state.value.hasMedia)
    }

    @Test fun floatingProgressKeepsDraftAcrossTicksAndCommitsFrozenDurationOnce() {
        var state by androidx.compose.runtime.mutableStateOf(PlayerSessionState(positionSeconds = 10.0, durationSeconds = 100.0))
        val targets = mutableListOf<Double>()
        val active = mutableListOf<Boolean>()
        renderPolish("seek-draft", 200, 48, dynamicFrames = true, inspect = { host, frame ->
            fun settle() {
                repeat(3) {
                    frame()
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                    host.forceLayout()
                    host.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY))
                    host.layout(0, 0, 200, 48)
                }
            }
            fun find(view: View): PlayerFloatingSeekView? {
                if (view is PlayerFloatingSeekView) return view
                if (view is android.view.ViewGroup) for (index in 0 until view.childCount) find(view.getChildAt(index))?.let { return it }
                return null
            }
            val input = requireNotNull(find(host))
            fun send(action: Int, fraction: Float, time: Long) {
                val event = android.view.MotionEvent.obtain(0L, time, action,
                    input.trackInsetPx + fraction * (input.width - 2 * input.trackInsetPx), 30f, 0)
                try { input.dispatchTouchEvent(event) } finally { event.recycle() }
                settle()
            }
            send(android.view.MotionEvent.ACTION_DOWN, 0.5f, 0)
            assertEquals("按下必须开启草稿", listOf(true), active)
            state = state.copy(positionSeconds = 11.0, durationSeconds = 200.0)
            settle()
            fun progressNode(node: androidx.compose.ui.semantics.SemanticsNode): androidx.compose.ui.semantics.SemanticsNode? {
                if (node.config.getOrNull(SemanticsActions.SetProgress) != null) return node
                return node.children.firstNotNullOfOrNull(::progressNode)
            }
            val root = (host.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
            val progress = requireNotNull(progressNode(root))
            assertEquals("00:50 / 01:40", progress.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.StateDescription))
            assertEquals(0.5f, requireNotNull(progress.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)).current, 0f)
            send(android.view.MotionEvent.ACTION_MOVE, 0.75f, 2000)
            assertTrue(targets.isEmpty())
            send(android.view.MotionEvent.ACTION_UP, 0.75f, 3000)
            assertEquals(listOf(75.0), targets)
            assertEquals(listOf(true, false), active)
            send(android.view.MotionEvent.ACTION_DOWN, 0.5f, 4000)
            send(android.view.MotionEvent.ACTION_CANCEL, 0.5f, 4010)
            assertEquals(listOf(75.0), targets)
            assertEquals(listOf(true, false, true, false), active)
            send(android.view.MotionEvent.ACTION_DOWN, 0.5f, 5000)
            state = state.copy(loadGeneration = 1L)
            settle()
            send(android.view.MotionEvent.ACTION_UP, 0.5f, 5010)
            assertEquals("切片不能提交旧触点", listOf(75.0), targets)
            assertFalse("销毁必须结束自动隐藏锁定", active.last())
        }) {
            androidx.compose.runtime.key(state.loadGeneration) {
                PlayerFloatingProgress(state, true, Modifier.fillMaxSize(), { active += it }, { targets += it })
            }
        }
    }

    @Test fun floatingProgressAccessibilityClampsAndUnknownDurationHasNoSeekAction() {
        var state by androidx.compose.runtime.mutableStateOf(PlayerSessionState(durationSeconds = 100.0))
        val targets = mutableListOf<Double>()
        renderPolish("seek-accessibility", 200, 48, dynamicFrames = true, inspect = { host, frame ->
            fun actions(node: androidx.compose.ui.semantics.SemanticsNode): List<androidx.compose.ui.semantics.AccessibilityAction<(Float) -> Boolean>> =
                listOfNotNull(node.config.getOrNull(SemanticsActions.SetProgress)) + node.children.flatMap(::actions)
            fun root() = (host.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
            val action = requireNotNull(actions(root()).single().action)
            assertFalse(action(Float.NaN))
            assertTrue(action(2f)); assertTrue(action(-1f))
            assertEquals(listOf(100.0, 0.0), targets)
            for (duration in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
                state = state.copy(durationSeconds = duration)
                frame()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                host.forceLayout()
                host.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY))
                host.layout(0, 0, 200, 48)
                assertTrue(actions(root()).isEmpty())
            }
        }) {
            PlayerFloatingProgress(state, true, Modifier.fillMaxSize(), {}, { targets += it })
        }
    }

    @Test fun floatingSeekAndResizeReceiveSeparateWindowTouchStreams() {
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        var moves = 0
        var resizes = 0
        renderPolish("seek-routing", 200, 112, inspect = { host, _ ->
            fun send(action: Int, x: Float, y: Float, time: Long) {
                val event = android.view.MotionEvent.obtain(0L, time, action, x, y, 0)
                try { assertTrue(host.dispatchTouchEvent(event)) } finally { event.recycle() }
            }
            send(android.view.MotionEvent.ACTION_DOWN, 76f, 76f, 0)
            send(android.view.MotionEvent.ACTION_MOVE, 116f, 76f, 10)
            send(android.view.MotionEvent.ACTION_UP, 116f, 76f, 20)
            assertEquals("进度不得拖动窗口", 0, moves)
            assertEquals("进度不得缩放窗口", 0, resizes)
            // 最右侧进度也只能 seek，不能再误落在旧的底部缩放区。
            send(android.view.MotionEvent.ACTION_DOWN, 196f, 76f, 30)
            send(android.view.MotionEvent.ACTION_MOVE, 150f, 76f, 40)
            send(android.view.MotionEvent.ACTION_UP, 150f, 76f, 50)
            assertEquals(0, resizes)
            send(android.view.MotionEvent.ACTION_DOWN, 188f, 88f, 60)
            send(android.view.MotionEvent.ACTION_MOVE, 199f, 108f, 70)
            send(android.view.MotionEvent.ACTION_UP, 199f, 108f, 80)
            assertEquals(0, moves)
            assertTrue("进度不能挡住缩放手柄", resizes > 0)
        }) {
            PlayerFloatingWindow(session, PlayerSessionState(paused = true, durationSeconds = 100.0, positionSeconds = 36.0),
                { _, _ -> moves++ }, { resizes++ }, {}, {}, {})
        }
    }

    @Test fun minimumWindowTopButtonsCannotStealCentralTransportTaps() {
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        var closes = 0
        var restores = 0
        var moves = 0
        renderPolish("compact-hit-routing", 200, 112, inspect = { host, _ ->
            fun tap(x: Float, y: Float) {
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(0L, 10L, action, x, y, 0)
                    try { assertTrue(host.dispatchTouchEvent(event)) } finally { event.recycle() }
                }
            }
            tap(14f, 76f); tap(186f, 76f)
            // 布局宿主尚未加载媒体；相对快退在0秒也必须安全，不能产生负seek异常。
            tap(64f, 96f); tap(136f, 96f)
            assertEquals("顶栏隐式热区不能盖住进度或后退", 0, closes)
            assertEquals("顶栏隐式热区不能盖住进度或前进", 0, restores)
            assertEquals(0, moves)
            tap(16f, 14f); tap(184f, 14f)
            assertEquals(1, closes); assertEquals(1, restores)
        }) {
            PlayerFloatingWindow(session, PlayerSessionState(paused = true, durationSeconds = 100.0),
                { _, _ -> moves++ }, {}, {}, { restores++ }, { closes++ })
        }
    }

    @Test fun invalidDurationDuringDragCancelsAndCannotCommitWhenDurationReturns() {
        var state by androidx.compose.runtime.mutableStateOf(PlayerSessionState(durationSeconds = 100.0))
        val active = mutableListOf<Boolean>()
        val targets = mutableListOf<Double>()
        renderPolish("seek-invalidates", 200, 48, dynamicFrames = true, inspect = { host, frame ->
            fun settle() {
                repeat(3) {
                    frame(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                    host.forceLayout()
                    host.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY))
                    host.layout(0, 0, 200, 48)
                }
            }
            val down = android.view.MotionEvent.obtain(0L, 0L, android.view.MotionEvent.ACTION_DOWN, 100f, 32f, 0)
            try { assertTrue(host.dispatchTouchEvent(down)) } finally { down.recycle() }
            settle()
            assertEquals(listOf(true), active)
            state = state.copy(durationSeconds = Double.NaN); settle()
            assertFalse(active.last())
            state = state.copy(durationSeconds = 200.0); settle()
            val up = android.view.MotionEvent.obtain(0L, 20L, android.view.MotionEvent.ACTION_UP, 150f, 32f, 0)
            try { host.dispatchTouchEvent(up) } finally { up.recycle() }
            assertTrue("恢复时长不能提交旧手势", targets.isEmpty())
        }) {
            PlayerFloatingProgress(state, true, Modifier.fillMaxSize(), { active += it }, { targets += it })
        }
    }

    @Test fun bufferingKeepsPauseAtCenterAndInvalidDurationDisablesSeeking() {
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
        renderPolish("buffering-transport", 200, 112, dynamicFrames = true, inspect = { host, frame ->
            repeat(3) { frame(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)) }
            val controls = mutableMapOf<String, androidx.compose.ui.semantics.SemanticsNode>()
            fun collect(node: androidx.compose.ui.semantics.SemanticsNode) {
                node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.forEach { controls[it] = node }
                node.children.forEach(::collect)
            }
            collect((host.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode)
            val pause = controls.getValue("暂停")
            assertEquals(100f, pause.boundsInRoot.center.x, 0.51f)
            assertEquals(112 - 28f * playerFloatingControlScale(200f, 112f), pause.boundsInRoot.center.y, 1f)
            for (control in controls.filterKeys { it.startsWith("后退 ") || it.startsWith("前进 ") }.values) {
                assertNotNull(control.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Disabled))
            }
        }) {
            PlayerFloatingWindow(session, PlayerSessionState(paused = false, buffering = true, durationSeconds = Double.POSITIVE_INFINITY),
                { _, _ -> }, {}, {}, {}, {})
        }
    }

    @Test fun actualNineControlBarRendersWithCompactSpeedIcon() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val session = com.kiyori.runtime.player.PlayerSession.getInstance(controller.get())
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
