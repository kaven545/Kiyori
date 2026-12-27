package com.kiyori.ui.components

import android.app.Application
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.ai.assistance.operit.ui.features.documents.*
import com.kiyori.design.theme.KiyoriBottomBarGeometry
import com.kiyori.feature.bilibili.BiliHubBottomBar
import com.kiyori.feature.bilibili.BiliTab
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.documents.*
import com.kiyori.feature.documents.DocumentKind
import com.kiyori.feature.documents.DocumentViewerAction
import com.kiyori.feature.documents.DocumentViewerBottomChrome
import com.kiyori.feature.documents.DocumentViewerCapabilities
import com.kiyori.feature.documents.DocumentViewerMode
import com.kiyori.feature.documents.documentViewerBottomItems
import com.kiyori.feature.files.components.FileManagerCategoryBarAction
import com.kiyori.feature.files.components.FileManagerCategorySelectionBar
import java.time.Duration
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

// 在 Compose 根视图注入同窗遮挡，覆盖默认参数及嵌套消费，避免测试只验证传入的固定 padding。
internal fun KiyoriRenderedLayout.setBottomActionInsets(navigation: Insets, cutout: Insets, ime: Int = 0) {
    val insets = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0))
        .setInsets(WindowInsetsCompat.Type.navigationBars(), navigation)
        .setInsets(WindowInsetsCompat.Type.displayCutout(), cutout)
        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, ime))
        .setVisible(WindowInsetsCompat.Type.ime(), ime > 0)
        .build()
    ViewCompat.dispatchApplyWindowInsets(view.getChildAt(0), insets)
    settle()
}

/** 实测生产Compose布局及触摸，不以源码中出现height(50.dp)替代验收。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriBottomBarLayoutTest {
    @Test fun embeddedReaderUsesTheSameFixedFiveLabeledSlots() {
        for (width in listOf(280, 600)) for (font in listOf(1f, 2f)) {
            var chosen = -1
            val labels = listOf("书架", "发现", "书源", "书摘", "我的")
            render("reader-$width-$font", width, font) {
                with(com.kiyori.integration.reading.KiyoriReaderChrome) {
                    NavigationBar(Modifier) {
                        labels.forEachIndexed { index, label ->
                            NavigationItem(index == 0, { chosen = index }, label, Modifier) {
                                Icon(Icons.Outlined.Home, null)
                            }
                        }
                    }
                }
            }.use { rendered ->
                assertEquals(labels, rendered.texts())
                rendered.assertSeparateActions(5)
                rendered.actions().forEachIndexed { index, node ->
                    assertTrue("Floating slot height >= 48dp", node.boundsInRoot.height >= 48f)
                    rendered.tap(node.boundsInRoot.center.x, node.boundsInRoot.center.y)
                    assertEquals(index, chosen)
                }
                rendered.assertNoVerticalTextOverflow()
            }
        }
    }
    @Before fun initializeHostFileSystems() {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
    }

    @Test fun labeledAndIconOnlyBarsStayEqualAndPreserveIconCenter() {
        for (width in listOf(280, 320, 600)) for (font in listOf(1f, 1.5f, 2f)) {
            val bars = mutableMapOf<String, Rect>()
            val icons = mutableMapOf<String, Rect>()
            render("shared-$width-$font", width, font) {
                Column {
                    for (labeled in listOf(false, true)) KiyoriBottomBarRow(
                        modifier = Modifier.onGloballyPositioned { bars["$labeled"] = it.boundsInRoot() },
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        repeat(5) { index ->
                            KiyoriBottomBarItem("操作$index", {}, label = if (labeled) "操作$index" else null) { modifier ->
                                Icon(Icons.Outlined.Home, null, modifier.onGloballyPositioned {
                                    icons["$labeled-$index"] = it.boundsInRoot()
                                })
                            }
                        }
                    }
                }
            }.use { rendered ->
                bars.values.forEach { assertEquals(50f, it.height, .1f) }
                assertEquals(22f, icons.getValue("false-0").center.y, .1f)
                val labels = rendered.textNodes()
                assertEquals(5, labels.size)
                labels.forEachIndexed { index, node ->
                    val icon = icons.getValue("true-$index")
                    assertTrue("图标压到文字: $width/$font", icon.bottom < node.boundsInRoot.top)
                    assertTrue("标签越过槽位边缘", node.boundsInRoot.bottom <= bars.getValue("true").bottom - 2f)
                    assertTrue("图标被压没 width=$width font=$font icon=$icon text=${node.boundsInRoot}", icon.height >= 10f)
                }
                rendered.assertNoVerticalTextOverflow()
                rendered.assertSeparateActions(10)
            }
        }
    }

    @Test fun navigationInsetsAreAddedOnceOutsideTheFixedContent() {
        val bounds = mutableMapOf<String, Rect>()
        val insets = WindowInsets(bottom = 24.dp)
        render("insets", 320, 1f) {
            Column {
                KiyoriBottomBarRow(Modifier.onGloballyPositioned { bounds["direct"] = it.boundsInRoot() }, windowInsets = insets) {
                    KiyoriBottomBarItem("返回", {}) { Icon(Icons.Outlined.Home, null, it) }
                }
                Box(Modifier.windowInsetsPadding(insets)) {
                    KiyoriBottomBarRow(Modifier.onGloballyPositioned { bounds["consumed"] = it.boundsInRoot() }, windowInsets = insets) {
                        KiyoriBottomBarItem("返回", {}) { Icon(Icons.Outlined.Home, null, it) }
                    }
                }
            }
        }.use {
            assertEquals(74f, bounds.getValue("direct").height, .1f)
            assertEquals(50f, bounds.getValue("consumed").height, .1f)
        }
    }

    @Test @Config(sdk = [35])
    fun sideCutoutsProtectBothEndsAndDoNotOverrideExplicitInsets() {
        for (direction in LayoutDirection.entries) {
            val areas = mutableMapOf<String, Rect>()
            val clicked = mutableListOf<String>()
            fun track(key: String) = Modifier.onGloballyPositioned { areas[key] = it.boundsInRoot() }
            renderKiyoriLayout(width = 420, font = 2f) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    val slots: @Composable RowScope.() -> Unit = {
                        for (name in listOf("first", "last")) {
                            KiyoriFloatingCapsuleBottomBarItem(name, { clicked += name }, modifier = track(name)) {
                                Icon(Icons.Outlined.Home, null, it)
                            }
                        }
                    }
                    Column {
                        KiyoriFloatingCapsuleBottomBar(modifier = track("capsule"), horizontalMargin = 0.dp, content = slots)
                        Box(Modifier.windowInsetsPadding(WindowInsets(left = 16, right = 4, bottom = 12))) {
                            KiyoriSafeFloatingBottomBar(modifier = track("safe"), horizontalMargin = 0.dp) {
                                Spacer(Modifier.weight(1f).height(48.dp).then(track("safeSlot")))
                            }
                        }
                        KiyoriSplitFloatingBottomBar(
                            Icons.Outlined.Home, "leading", { clicked += "leading" },
                            modifier = track("split"), horizontalMargin = 0.dp,
                        ) {
                            Spacer(Modifier.weight(1f).height(48.dp).then(track("splitSlot")))
                        }
                        KiyoriBottomBarRow(modifier = track("row"), horizontalPadding = 0.dp) {
                            Spacer(Modifier.weight(1f).height(48.dp).then(track("rowSlot")))
                        }
                        KiyoriFloatingCapsuleBottomBar(
                            modifier = track("zero"), windowInsets = WindowInsets(0, 0, 0, 0), horizontalMargin = 0.dp,
                        ) {
                            Spacer(Modifier.weight(1f).height(48.dp).then(track("zeroSlot")))
                        }
                        Spacer(Modifier.height(rememberKiyoriFloatingBottomBarClearance()).width(1.dp).then(track("clearance")))
                    }
                }
            }.use { ui ->
                for (nav in listOf(0, 24, 48)) {
                    val rtl = direction == LayoutDirection.Rtl
                    val left = if (rtl) 20 else 52
                    val right = if (rtl) 52 else 20
                    val bottom = maxOf(16, nav)
                    ui.setBottomActionInsets(Insets.of(20, 0, 20, nav), Insets.of(left, 36, right, 16))
                    val first = areas.getValue("first")
                    val last = areas.getValue("last")
                    assertEquals(left + 5f, minOf(first.left, last.left), .5f)
                    assertEquals(420f - right - 5, maxOf(first.right, last.right), .5f)
                    assertEquals(rtl, first.left > last.left)
                    assertEquals(70f + bottom, areas.getValue("capsule").height, .5f)
                    assertEquals(70f + bottom, areas.getValue("split").height, .5f)
                    assertEquals(74f + bottom - 12, areas.getValue("safe").height, .5f)
                    assertEquals(left + 5f, areas.getValue("safeSlot").left, .5f)
                    assertEquals(415f - right, areas.getValue("safeSlot").right, .5f)
                    assertEquals(50f + bottom, areas.getValue("row").height, .5f)
                    assertEquals(left.toFloat(), areas.getValue("rowSlot").left, .5f)
                    assertEquals(420f - right, areas.getValue("rowSlot").right, .5f)
                    assertEquals(70f, areas.getValue("zero").height, .5f)
                    assertEquals(410f, areas.getValue("zeroSlot").width, .5f)
                    assertEquals(KiyoriBottomBarGeometry.floatingClearance + bottom.toFloat(), areas.getValue("clearance").height, .5f)
                    val leading = ui.nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("leading") }.boundsInRoot
                    val splitSlot = areas.getValue("splitSlot")
                    assertEquals(left + if (rtl) 5f else 0f, minOf(leading.left, splitSlot.left), .5f)
                    assertEquals(420f - right - if (rtl) 0f else 5f, maxOf(leading.right, splitSlot.right), .5f)
                    clicked.clear()
                    for (area in listOf(first, last, leading)) ui.tap(area.center.x, area.center.y)
                    assertEquals(listOf("first", "last", "leading"), clicked)
                }
            }
        }
    }

    @Test fun bottomAndSideOfEachSlotRespondAndDisabledSlotDoesNot() {
        val clicked = mutableListOf<Int>()
        render("touch", 320, 1f) {
            KiyoriBottomBarRow(windowInsets = WindowInsets(0, 0, 0, 0)) {
                repeat(5) { index ->
                    KiyoriBottomBarItem("操作$index", { clicked += index }, enabled = index != 2) {
                        Icon(Icons.Outlined.Home, null, it)
                    }
                }
            }
        }.use { rendered ->
            rendered.assertSeparateActions(5)
            rendered.actions().forEach { node -> rendered.tap(node.boundsInRoot.left + 1, node.boundsInRoot.bottom - 1) }
            assertEquals(listOf(0, 1, 3, 4), clicked)
            assertNotNull(rendered.actions()[2].config.getOrNull(SemanticsProperties.Disabled))
        }
    }

    @Test fun actualBilibiliBarKeepsFiveTabsAndSelectedState() {
        for (dark in listOf(false, true)) for (font in listOf(1f, 2f)) {
            var chosen: BiliTab? = null
            render("bilibili-$dark-$font", 320, font, dark) {
                BiliHubBottomBar(BiliTab.BANGUMI) { chosen = it }
            }.use { rendered ->
                rendered.assertSeparateActions(5)
                assertEquals(BiliTab.entries.map { it.label }, rendered.texts())
                rendered.actions().forEachIndexed { index, node ->
                    assertTrue("Floating slot height >= 48dp", node.boundsInRoot.height >= 48f)
                    assertEquals(index == BiliTab.BANGUMI.ordinal, node.config[SemanticsProperties.Selected])
                    assertEquals(Role.Tab, node.config[SemanticsProperties.Role])
                }
                rendered.actions().last().config[SemanticsActions.OnClick].action!!.invoke()
                assertEquals(BiliTab.MINE, chosen)
                rendered.assertNoVerticalTextOverflow()
            }
        }
    }

    @Test fun floatingCapsuleBottomBarFitsFiveFourCharLabelsCleanly() {
        val fourCharLabels = listOf("软件首页", "浏览网页", "实用工具", "文件管理", "系统设置")
        for (width in listOf(320, 360, 412)) {
            val clicked = mutableListOf<Int>()
            render("floating-$width", width, 1f) {
                KiyoriFloatingCapsuleBottomBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                ) {
                    fourCharLabels.forEachIndexed { index, label ->
                        KiyoriFloatingCapsuleBottomBarItem(
                            contentDescription = label,
                            label = label,
                            selected = index == 3,
                            role = Role.Tab,
                            onClick = { clicked += index },
                        ) { iconModifier ->
                            Icon(Icons.Outlined.Home, null, iconModifier)
                        }
                    }
                }
            }.use { rendered ->
                assertEquals(fourCharLabels, rendered.texts())
                val actions = rendered.actions()
                assertEquals(5, actions.size)
                actions.forEach { node ->
                    assertTrue("Floating slot height >= 48dp", node.boundsInRoot.height >= 48f)
                    rendered.tap(node.boundsInRoot.center.x, node.boundsInRoot.center.y)
                }
                assertEquals(listOf(0, 1, 2, 3, 4), clicked)
                rendered.assertNoVerticalTextOverflow()
            }
        }
    }

    @Test fun everyDocumentFormatAndModeHasTheSameHeightAndBlockedActionsStillExplain() {
        for (mode in DocumentViewerMode.entries) for (kind in DocumentKind.entries) {
            val items = documentViewerBottomItems(DocumentViewerCapabilities(kind, editable = kind.editable, busy = true), mode)
            var blocked: String? = null
            var action: DocumentViewerAction? = null
            render("document-${kind.name}-${mode.name}", 320, 2f) {
                DocumentViewerBottomChrome(items, { action = it }, { blocked = it })
            }.use { rendered ->
                rendered.assertSeparateActions(5)
                assertEquals(items.map { it.label }, rendered.texts())
                rendered.actions().forEachIndexed { index, node ->
                    assertTrue("Floating slot height >= 48dp", node.boundsInRoot.height >= 48f)
                    assertNull(node.config.getOrNull(SemanticsProperties.Disabled))
                    node.config[SemanticsActions.OnClick].action!!.invoke()
                    if (items[index].blockedReason != null) assertEquals(items[index].blockedReason, blocked)
                    else assertEquals(items[index].action, action)
                }
                rendered.assertNoVerticalTextOverflow()
            }
        }
    }

    @Test fun actualFileSelectionBarFitsNarrowScreenWithoutLosingDisabledState() {
        var clicked = false
        render("file-selection", 280, 2f, dark = true) {
            FileManagerCategorySelectionBar(listOf("分享", "复制", "移动", "删除", "更多").mapIndexed { index, label ->
                FileManagerCategoryBarAction(label, Icons.Outlined.Home, WebSessionBrowserMenuTone.TOOLBOX, index != 0) { clicked = true }
            })
        }.use { rendered ->
            rendered.assertSeparateActions(5)
            rendered.assertNoVerticalTextOverflow()
            assertTrue("Floating slot height >= 48dp", rendered.actions().first().boundsInRoot.height >= 48f)
            assertNotNull(rendered.actions().first().config.getOrNull(SemanticsProperties.Disabled))
            rendered.tap(rendered.actions().first().boundsInRoot.center.x, rendered.actions().first().boundsInRoot.center.y)
            assertFalse(clicked)
        }
    }

    private fun render(name: String, width: Int, font: Float, dark: Boolean = false, content: @Composable () -> Unit): Rendered {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { content() }
                }
            }
        }
        controller.get().setContentView(view)
        controller.visible()
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, 160)
        }
        val bitmap = android.graphics.Bitmap.createBitmap(width, 110, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(if (dark) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        view.draw(android.graphics.Canvas(bitmap))
        val file = java.io.File("build/outputs/bottom-bar-layout-qa/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        return Rendered(view) { view.disposeComposition(); controller.pause().stop().destroy() }
    }

    private class Rendered(val view: ComposeView, val dispose: () -> Unit) : java.io.Closeable {
        private fun nodes(): List<SemanticsNode> {
            val nodes = mutableListOf<SemanticsNode>()
            fun visit(node: SemanticsNode) { nodes += node; node.children.forEach(::visit) }
            visit((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
            return nodes
        }
        fun actions() = nodes().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
        fun textNodes() = nodes().filter { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }
        fun texts() = textNodes().flatMap { it.config[SemanticsProperties.Text].map { value -> value.text } }
        fun assertSeparateActions(count: Int) {
            val bounds = actions().map { it.boundsInRoot }
            assertEquals(count, bounds.size)
            bounds.forEachIndexed { index, first ->
                assertTrue(first.width > 40f && first.height >= KiyoriBottomBarGeometry.contentHeight)
                bounds.drop(index + 1).forEach { second -> assertFalse("操作槽位重叠", first.overlaps(second)) }
            }
        }
        fun assertNoVerticalTextOverflow() {
            textNodes().forEach { node ->
                val results = mutableListOf<TextLayoutResult>()
                node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
                results.forEach {
                    // didOverflowHeight也包含横向省略导致的didExceedMaxLines；检查真实纵向度量。
                    assertEquals(1, it.lineCount)
                    assertTrue("标签纵向裁切: ${it.layoutInput.text} size=${it.size} paragraph=${it.multiParagraph.height}",
                        it.size.height >= it.multiParagraph.height && it.getLineBottom(0) <= it.size.height)
                }
            }
        }
        fun tap(x: Float, y: Float) {
            val time = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                assertTrue("测试宿主未传递触摸", view.getChildAt(0).dispatchTouchEvent(event))
                event.recycle()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            }
        }
        override fun close() = dispose()
    }
}
