package com.kiyori.ui.components

import android.app.Application
import android.content.res.Resources
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.app.ai.shell.*
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.feature.files.components.FileManagerTopBar
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsHeader
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderFrame
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/** 实测生产顶栏的48dp独立命中区、窄屏位置、禁用态和字体缩放。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@OptIn(ExperimentalMaterial3Api::class)
class KiyoriTopBarLayoutTest {
    @Test fun ordinaryBarsMatchSettingsPositionsAndKeepTheirHeightAcrossWidthsAndThemes() {
        for (width in listOf(280, 320, 360, 412, 600, 840)) for (font in listOf(1f, 1.3f, 2f)) for (dark in listOf(false, true)) {
            val icons = mutableListOf<Rect>()
            var actionStrip = Rect.Zero
            render(width, font, dark) {
                Column {
                    KiyoriSettingsTheme { KiyoriCollapsingSettingsHeader("设置", {}, KiyoriSettingsNavigationIcon.BACK,
                        headerAction = { Row(Modifier.fillMaxWidth().onGloballyPositioned {
                            actionStrip = it.boundsInRoot()
                        }) { repeat(4) { index ->
                            KiyoriTopBarIconButton({}) {
                                Icon(Icons.Outlined.Search, "设置$index", Modifier.onGloballyPositioned { icons += it.boundsInRoot() })
                            }
                        } } }, headerActionWidth = 192.dp, statusBarHeight = 0.dp,
                        frame = calculateKiyoriSettingsHeaderFrame(1f), navigationIconVisible = false) }
                    KiyoriChatTopBar("AI", "对话", {}, actions = {
                        repeat(3) { index ->
                            KiyoriToolbarAction(Icons.Outlined.Search, "AI$index", KiyoriActionRole.NAVIGATE, onClick = {})
                        }
                    })
                    FileManagerTopBar("/", 0, 0, 0, "", false, false, false, 0,
                        {}, {}, {}, {}, {}, {}, false, {}, {})
                }
            }.use { rendered ->
                // Home uses fillMaxWidth. Its opaque background must stay inside the reserved slot.
                assertEquals(192f, actionStrip.width, .1f)
                assertEquals(width - 200f, actionStrip.left, .1f)
                val settings = rendered.actions().filter { it.label().startsWith("设置") }
                val ai = rendered.actions().filter { it.label().startsWith("AI") }
                val files = rendered.actions().filter {
                    it.label() in listOf("搜索当前列", "筛选当前列", "排序当前列", "上一级", "更多视图操作")
                }
                val expectedFileActionCount = if (width < 320 || files.any { it.label() == "更多视图操作" }) 3 else 4
                if (width >= 600 || width == 320) assertEquals(4, expectedFileActionCount)
                if (expectedFileActionCount == 3) assertTrue(files.any { it.label() == "更多视图操作" })
                assertEquals(4, settings.size); assertEquals(3, ai.size); assertEquals(expectedFileActionCount, files.size)
                for (group in listOf(settings, ai, files)) {
                    group.forEachIndexed { index, node ->
                        assertEquals(48f, node.boundsInRoot.width, .1f)
                        assertEquals(48f, node.boundsInRoot.height, .1f)
                        assertEquals((width - group.size * 48 - 8 + index * 48).toFloat(), node.boundsInRoot.left, .1f)
                        if (index > 0) assertEquals(group[index - 1].boundsInRoot.right, node.boundsInRoot.left, .1f)
                    }
                }
                assertEquals(28f, settings.first().boundsInRoot.center.y, .1f)
                assertEquals(84f, ai.first().boundsInRoot.center.y, .1f)
                // 窄屏已将次级操作收进溢出菜单，不再拆出第三层顶栏，始终与单行顶栏对齐（140f）。
                assertEquals(140f, files.first().boundsInRoot.center.y, .1f)
                val upAction = files.first { it.label() == "上一级" }
                assertNotNull(upAction.config.getOrNull(SemanticsProperties.Disabled))
                assertTrue(icons.isNotEmpty())
                icons.forEach { assertEquals(22f, it.width, .1f); assertEquals(22f, it.height, .1f) }
            }
        }
    }

    @Test fun fileParentButtonIsBetweenSortAndRefreshAndCallsOnlyParentNavigation() {
        val clicked = mutableListOf<String>()
        render(360) {
            FileManagerTopBar("/storage/emulated/0/Download", 0, 0, 0, "", false, false, false, 0,
                {}, {}, {}, {}, {}, { clicked += "sort" }, true, { clicked += "up" }, { clicked += "refresh" })
        }.use { rendered ->
            val actions = rendered.actions().filter { it.label() in listOf("搜索当前列", "筛选当前列", "排序当前列", "上一级") }
            assertEquals(listOf("搜索当前列", "筛选当前列", "排序当前列", "上一级"), actions.map { it.label() })
            rendered.tap(actions[3].boundsInRoot.center.x, actions[3].boundsInRoot.center.y)
            assertEquals(listOf("up"), clicked)
        }
    }

    @Test fun minusOneQuickToolsShareNarrowWidthAndKeepEveryActionReachable() {
        val clicked = mutableListOf<KiyoriMinusOneQuickToolAction>()
        render(280, font = 2f) {
            Box(Modifier.padding(horizontal = 12.dp)) {
                KiyoriMinusOneQuickToolsSection { clicked += it }
            }
        }.use { rendered ->
            val actions = rendered.actions().sortedWith(
                compareBy({ it.boundsInRoot.top }, { it.boundsInRoot.left })
            )
            assertEquals(8, actions.size)
            for (node in actions) {
                assertEquals(58f, node.boundsInRoot.width, .1f)
                assertTrue(node.boundsInRoot.height >= 48f)
                rendered.tap(node.boundsInRoot.center.x, node.boundsInRoot.center.y)
            }
            assertEquals(kiyoriMinusOneQuickTools.map { it.action }, clicked)
        }
    }

    @Test fun denseButtonsKeepIndependentTouchAndDisabledSelectedLoadingSemantics() {
        val clicked = mutableListOf<Int>()
        render(280) {
            TopAppBar(title = {}, windowInsets = WindowInsets(0), actions = {
                KiyoriTopBarActions { repeat(4) { index ->
                    KiyoriToolbarAction(Icons.Outlined.Search, "动作$index", KiyoriActionRole.NAVIGATE,
                        enabled = index != 1, selected = index == 0, loading = index == 2, onClick = { clicked += index })
                } }
            })
        }.use { rendered ->
            val actions = rendered.actions()
            assertEquals(4, actions.size)
            assertEquals(true, actions[0].config[SemanticsProperties.Selected])
            assertNotNull(actions[1].config.getOrNull(SemanticsProperties.Disabled))
            assertNotNull(actions[2].config.getOrNull(SemanticsProperties.Disabled))
            assertNotNull(actions[2].config.getOrNull(SemanticsProperties.StateDescription))
            actions.forEach { rendered.tap(it.boundsInRoot.left + 1, it.boundsInRoot.center.y) }
            assertEquals(listOf(0, 3), clicked)
        }
    }

    @Test fun minusOneCustomOrderColorAndAllButtonRemainReachableWithFiveItems() {
        val tools = kiyoriMinusOneQuickTools.take(4).reversed() + kiyoriMinusOneExtraBuiltinQuickTools.first()
        val clicked = mutableListOf<String>()
        var all = 0
        val resolved = mutableListOf<com.kiyori.design.theme.KiyoriSemanticColors>()
        render(280) {
            resolved += resolveMinusOneQuickToolColors(tools.first(), "BROWSER")
            KiyoriMinusOneQuickToolsSection(tools, mapOf(tools.first().id to "BROWSER"),
                onClick = { clicked += it.id }, onOpenAll = { all++ }, onLongClick = {})
        }.use { rendered ->
            val actions = rendered.actions()
            val allButton = actions.first { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "全部" } == true }
            rendered.tap(allButton.boundsInRoot.center.x, allButton.boundsInRoot.center.y)
            val toolActions = actions.filter { it.config.getOrNull(SemanticsActions.OnLongClick) != null }.sortedWith(compareBy({ it.boundsInRoot.top }, { it.boundsInRoot.left }))
            assertEquals(5, toolActions.size)
            toolActions.forEach { rendered.tap(it.boundsInRoot.center.x, it.boundsInRoot.center.y) }
            assertEquals(tools.map { it.id }, clicked)
            assertEquals(1, all)
            assertEquals(toolActions.first().boundsInRoot.left, toolActions.last().boundsInRoot.left, .1f)
            assertEquals(com.kiyori.design.theme.resolveKiyoriSettingsHomeIconColors(com.kiyori.design.theme.KiyoriSettingsHomeIconPalette.BROWSER, false), resolved.last())
        }
    }

    @Test fun minusOneLongPressHasAnAccessibleLabelAndTriggersTheCallback() {
        var pressed: String? = null
        render(280) {
            KiyoriMinusOneQuickToolsSection(kiyoriMinusOneQuickTools.take(1), onClick = {}, onLongClick = { pressed = it.id })
        }.use { rendered ->
            val node = rendered.actions().single()
            assertEquals("管理新版", node.config[SemanticsActions.OnLongClick].label)
            assertTrue(node.config[SemanticsActions.OnLongClick].action!!.invoke())
            assertEquals(kiyoriMinusOneQuickTools.first().id, pressed)
        }
    }

    @Test fun minusOneExplicitEmptyListOffersAnAddAction() {
        var all = 0
        render(280) {
            KiyoriMinusOneQuickToolsSection(emptyList(), onClick = { fail("empty tool clicked") }, onOpenAll = { all++ })
        }.use { rendered ->
            val actions = rendered.actions()
            assertEquals(2, actions.size)
            val add = actions.first { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "添加或显示快捷工具" } == true }
            rendered.tap(add.boundsInRoot.center.x, add.boundsInRoot.center.y)
            assertEquals(1, all)
        }
    }

    @Test fun searchAndBodyActionsRetainTheirIndependentGeometry() {
        render(320) {
            Column {
                KiyoriSearchTopBar(leading = {}, trailing = {
                    KiyoriToolbarAction(Icons.Outlined.Search, "搜索", KiyoriActionRole.NAVIGATE, onClick = {})
                }) { Box(Modifier.weight(1f).height(42.dp)) }
                KiyoriToolbarAction(Icons.Outlined.Search, "正文", KiyoriActionRole.NAVIGATE, onClick = {})
            }
        }.use { rendered ->
            val actions = rendered.actions()
            assertEquals(48f, actions[0].boundsInRoot.width, .1f)
            assertEquals(264f, actions[0].boundsInRoot.left, .1f)
            assertEquals(28f, actions[0].boundsInRoot.center.y, .1f)
            assertEquals(48f, actions[1].boundsInRoot.width, .1f)
        }
    }

    private fun SemanticsNode.label(): String = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()

    private fun render(width: Int, font: Float = 1f, dark: Boolean = false, content: @Composable () -> Unit): Rendered {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val baseResources = controller.get().resources
        // 此纯布局宿主不装载应用资源；仅提供动作加载和 Material tooltip 的语义文字。
        val resources = object : Resources(baseResources.assets, baseResources.displayMetrics, baseResources.configuration) {
            override fun getText(id: Int): CharSequence = when (id) {
                R.string.processing -> "处理中"
                R.string.kiyori_full_title -> "查看完整标题"
                androidx.compose.foundation.R.string.tooltip_label -> "显示提示"
                androidx.compose.foundation.R.string.tooltip_description -> "提示"
                else -> super.getText(id)
            }
        }
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalResources provides resources) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme(), content = content)
            }
        }
        controller.get().setContentView(view)
        controller.visible()
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, 300)
        }
        return Rendered(view) { view.disposeComposition(); controller.pause().stop().destroy() }
    }

    private class Rendered(val view: ComposeView, val dispose: () -> Unit) : java.io.Closeable {
        fun actions(): List<SemanticsNode> {
            val result = mutableListOf<SemanticsNode>()
            fun visit(node: SemanticsNode) {
                if (node.config.getOrNull(SemanticsActions.OnClick) != null) result += node
                node.children.forEach(::visit)
            }
            visit((view.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode)
            return result
        }
        fun tap(x: Float, y: Float) {
            val time = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                assertTrue(view.getChildAt(0).dispatchTouchEvent(event))
                event.recycle()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            }
        }
        override fun close() = dispose()
    }
}
