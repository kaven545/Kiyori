package com.kiyori.ui.components

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriDshLayoutKitTest {
    @get:Rule
    val rule = createComposeRule()

    private fun render(scale: Float = 1f, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) {
                KiyoriSettingsTheme {
                    CompositionLocalProvider(LocalDensity provides Density(2f, scale)) {
                        content()
                    }
                }
            }
        }
    }

    @Test
    fun heroValueSplitterSeparatesTabularNumeralAndTrailingUnitCleanly() {
        assertEquals("12" to " 分钟", kiyoriSplitHeroValueUnit("12 分钟"))
        assertEquals("85" to "%", kiyoriSplitHeroValueUnit("85%"))
        assertEquals("1.2" to " GB", kiyoriSplitHeroValueUnit(" 1.2 GB "))
        assertEquals("03:45" to " / 10:00", kiyoriSplitHeroValueUnit("03:45 / 10:00"))

        val bareNumber = kiyoriSplitHeroValueUnit("34")
        assertEquals("34", bareNumber.first)
        assertNull(bareNumber.second)

        val semver = kiyoriSplitHeroValueUnit("0.2.1-rc.2")
        assertEquals("0.2.1-rc.2", semver.first)
        assertNull(semver.second)
    }

    @Test
    fun identityPaletteIndexIsDeterministicAndInRange() {
        val a1 = kiyoriIdentityPaletteIndex("com.kiyori.mcp.github", 8)
        val a2 = kiyoriIdentityPaletteIndex("com.kiyori.mcp.github", 8)
        assertEquals(a1, a2)
        assertTrue(a1 in 0 until 8)
        assertEquals(0, kiyoriIdentityPaletteIndex("anything", 0))
    }

    @Test
    fun identityInitialStripsCommonPrefixesAndRespectsExplicitTitle() {
        assertEquals("G", kiyoriIdentityInitial("mcp-server-github"))
        assertEquals("T", kiyoriIdentityInitial("org/kiyori-plugin-terminal"))
        assertEquals("清", kiyoriIdentityInitial("pkg.alpha", title = "清漪助手"))
        assertEquals("K", kiyoriIdentityInitial("   ", title = "  "))
    }

    @Test
    fun searchCapsuleEnforces48dpBoundsFocusesOnLeadingTapHandlesImeAndClears() {
        val query = mutableStateOf("")
        var searchCount = 0
        render {
            Box(Modifier.width(320.dp)) {
                KiyoriSearchCapsule(
                    value = query.value,
                    onValueChange = { query.value = it },
                    placeholder = "搜索扩展",
                    onSearch = { searchCount += 1 },
                    modifier = Modifier.testTag("searchCapsule"),
                )
            }
        }

        rule.onNodeWithTag("searchCapsule").assertHeightIsAtLeast(48.dp)
        // 占位文案已清空独立无障碍节点，仅通过输入框自身 contentDescription 暴露
        rule.onAllNodesWithText("搜索扩展", useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithContentDescription("搜索扩展").assertExists()

        // 点击左侧搜索图标槽位（x=10px 位于 44dp=88px 图标槽内）仍会聚焦输入框
        rule.onNodeWithTag("searchCapsule").performTouchInput {
            click(Offset(10f, centerY))
        }
        rule.onNodeWithContentDescription("搜索扩展").assertIsFocused()

        rule.onNodeWithContentDescription("搜索扩展").performTextInput("github")
        assertEquals("github", query.value)

        rule.onNodeWithContentDescription("清空搜索")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        rule.onNodeWithContentDescription("搜索扩展").performImeAction()
        assertEquals(1, searchCount)

        rule.onNodeWithContentDescription("清空搜索").performClick()
        assertEquals("", query.value)
    }

    @Test
    fun searchCapsuleClearsFocusWhenOnSearchIsNull() {
        val query = mutableStateOf("alpha")
        render {
            Box(Modifier.width(320.dp)) {
                KiyoriSearchCapsule(
                    value = query.value,
                    onValueChange = { query.value = it },
                    autofocus = true,
                )
            }
        }

        // 默认占位文案来自中文字符串资源
        rule.onNodeWithContentDescription("搜索").assertIsFocused()
        rule.onNodeWithContentDescription("搜索").performImeAction()
        rule.onNodeWithContentDescription("搜索").assertIsNotFocused()
    }

    @Test
    fun collapsibleLogBoxPersistsExpandedStateCopiesAndResetsTimerOnRepeatOrTextChange() {
        val restorationTester = StateRestorationTester(rule)
        val initialLog = (1..30).joinToString("\n") { "step $it ok" } + "\nERROR: final failure line"
        val logText = mutableStateOf(initialLog)
        val copiedPayloads = mutableListOf<String>()

        restorationTester.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                KiyoriSettingsTheme {
                    CompositionLocalProvider(LocalDensity provides Density(2f, 1f)) {
                        Box(Modifier.width(320.dp)) {
                            KiyoriCollapsibleLogBox(
                                text = logText.value,
                                onCopy = { copiedPayloads += it },
                            )
                        }
                    }
                }
            }
        }

        rule.onNodeWithText("查看详情日志")
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已收起"))
            .performClick()

        rule.onNodeWithText("收起")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已展开"))

        // 模拟配置变更/列表回收恢复，验证 rememberSaveable 保留展开状态
        restorationTester.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("收起").assertIsDisplayed()

        rule.onNodeWithContentDescription("复制日志")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))

        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithContentDescription("复制日志").performClick()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(100L)
            rule.waitForIdle()
            assertEquals(listOf(initialLog), copiedPayloads)
            rule.onNodeWithContentDescription("已复制").assertExists()

            // 1000ms 时再次点击复制，应通过 copyNonce 重置 1600ms 计时
            rule.mainClock.advanceTimeBy(1000L)
            rule.waitForIdle()
            rule.onNodeWithContentDescription("已复制").assertExists().performClick()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(1000L)
            rule.waitForIdle()
            assertEquals(2, copiedPayloads.size)
            rule.onNodeWithContentDescription("已复制").assertExists()

            // 超过第二次点击后的 1600ms 后复位
            rule.mainClock.advanceTimeBy(900L)
            rule.waitForIdle()
            rule.onNodeWithContentDescription("复制日志").assertExists()

            // 文本变更时立即清空已复制状态
            rule.onNodeWithContentDescription("复制日志").performClick()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(100L)
            rule.waitForIdle()
            rule.onNodeWithContentDescription("已复制").assertExists()
            logText.value = "new log output"
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(100L)
            rule.waitForIdle()
            rule.onNodeWithContentDescription("复制日志").assertExists()
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun collapsibleLogBoxBuiltInClipboardCopiesWhenOnCopyIsNull() {
        render {
            Box(Modifier.width(320.dp)) {
                KiyoriCollapsibleLogBox(
                    text = "line-1\nline-2",
                    initiallyExpanded = true,
                )
            }
        }

        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithContentDescription("复制日志").performClick()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(100L)
            rule.waitForIdle()
            rule.onNodeWithContentDescription("已复制").assertExists()
        } finally {
            rule.mainClock.autoAdvance = true
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        assertEquals("line-1\nline-2", clipboard?.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun pageHeroAnnouncesEachStatOnceAndWrapsIntoTwoColumnsOnNarrowWidth() {
        render {
            Box(Modifier.width(300.dp)) {
                KiyoriPageHero(
                    title = "扩展中心",
                    subtitle = "已连接本地运行时",
                    stats = listOf(
                        KiyoriHeroStatData("12", "已安装"),
                        KiyoriHeroStatData("3", "可更新"),
                        KiyoriHeroStatData("85%", "健康度"),
                        KiyoriHeroStatData("1.2 GB", "缓存"),
                    ),
                )
            }
        }

        // clearAndSetSemantics 保证合并语义树只有单次朗读描述，不重复朗读数字与标签
        val stat0 = rule.onNodeWithContentDescription("已安装: 12").fetchSemanticsNode()
        val stat1 = rule.onNodeWithContentDescription("可更新: 3").fetchSemanticsNode()
        val stat2 = rule.onNodeWithContentDescription("健康度: 85%").fetchSemanticsNode()
        val stat3 = rule.onNodeWithContentDescription("缓存: 1.2 GB").fetchSemanticsNode()

        assertNull(stat0.config.getOrNull(SemanticsProperties.Text))
        rule.onAllNodesWithText("12").assertCountEquals(0)
        rule.onAllNodesWithText("已安装").assertCountEquals(0)

        // 窄屏 (< 360dp) 自动折为双列：前两项同行，后两项落至第二行
        assertEquals(stat0.boundsInRoot.top, stat1.boundsInRoot.top, 2f)
        assertTrue(stat2.boundsInRoot.top > stat0.boundsInRoot.bottom)
        assertEquals(stat2.boundsInRoot.top, stat3.boundsInRoot.top, 2f)
    }

    @Test
    fun listRowRendersBothValueAndMetaSimultaneouslyAndRespectsDisabledState() {
        var enabledClicks = 0
        var disabledClicks = 0
        render {
            Column(Modifier.width(320.dp)) {
                KiyoriListRow(
                    title = "音频缓存",
                    subtitle = "本地离线转码文件",
                    value = "128 MB",
                    meta = "2 分钟前",
                    onClick = { enabledClicks += 1 },
                )
                KiyoriListRow(
                    title = "只读同步",
                    value = "已锁定",
                    enabled = false,
                    onClick = { disabledClicks += 1 },
                )
            }
        }

        rule.onNodeWithText("128 MB", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("2 分钟前", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("音频缓存").performClick()
        assertEquals(1, enabledClicks)

        rule.onNodeWithText("只读同步").assertIsNotEnabled().performClick()
        assertEquals(0, disabledClicks)
    }

    @Test
    fun filterStripExposesSelectableGroupAnd48dpTouchTargets() {
        val selected = mutableStateOf("all")
        render {
            Box(Modifier.width(320.dp)) {
                KiyoriFilterStrip(
                    items = listOf(
                        "all" to "全部",
                        "installed" to "已安装",
                        "updates" to "可更新",
                    ),
                    selected = selected.value,
                    onSelect = { selected.value = it },
                )
            }
        }

        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)).assertExists()
        rule.onNodeWithText("全部").assertIsSelected().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("已安装").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals("installed", selected.value)
        rule.onNodeWithText("已安装").assertIsSelected()
    }

    @Test
    fun installCapsuleButtonExposesStateDescriptionsAnd48dpTouchTargets() {
        var getClicks = 0
        var runningClicks = 0
        render {
            Column {
                KiyoriInstallCapsuleButton(state = KiyoriInstallState.GET, onClick = { getClicks += 1 })
                KiyoriInstallCapsuleButton(state = KiyoriInstallState.UPDATE, onClick = {})
                KiyoriInstallCapsuleButton(state = KiyoriInstallState.INSTALLED, onClick = {})
                KiyoriInstallCapsuleButton(state = KiyoriInstallState.RUNNING, onClick = { runningClicks += 1 })
            }
        }

        val getNode = rule.onNodeWithText("获取")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
            .fetchSemanticsNode()
        assertNull(getNode.config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(1, getClicks)

        rule.onNodeWithText("更新")
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "有可用更新"))

        rule.onNodeWithText("已安装")
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已安装"))

        rule.onNodeWithText("安装中")
            .assertHeightIsAtLeast(48.dp)
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "正在安装"))
            .performClick()
        assertEquals(0, runningClicks)
    }

    @Test
    fun bentoMetricTileSplitsValueUnitAndMergesSemantics() {
        render {
            Box(Modifier.width(180.dp)) {
                KiyoriBentoMetricTile(
                    label = "今日缓存",
                    value = "1.2 GB",
                    subtitle = "较昨日减少 15%",
                    tone = KiyoriSemanticTone.GREEN,
                    modifier = Modifier.testTag("bentoTile"),
                )
            }
        }

        val texts = rule.onNodeWithTag("bentoTile")
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .map { it.text }
        assertEquals(listOf("今日缓存", "1.2 GB", "较昨日减少 15%"), texts)
    }

    @Test
    fun identityAvatarHidesDecorativeInitialAndHonorsExplicitDescriptionAtLargeFont() {
        render(scale = 2f) {
            Column {
                KiyoriIdentityAvatar(
                    identity = "com.kiyori.plugin.alpha",
                    title = "Alpha",
                    size = 42.dp,
                    modifier = Modifier.testTag("decorativeAvatar"),
                )
                KiyoriIdentityAvatar(
                    identity = "com.kiyori.plugin.beta",
                    title = "Beta",
                    size = 42.dp,
                    contentDescription = "插件图标",
                )
            }
        }

        // 未传 contentDescription 时装饰性首字不对 TalkBack 暴露
        rule.onAllNodesWithText("A").assertCountEquals(0)
        rule.onNodeWithTag("decorativeAvatar").assertHeightIsAtLeast(42.dp)
        rule.onNodeWithContentDescription("插件图标").assertExists()
    }

    @Test
    fun overviewCardActionStripAndCompactMetricBarMeetTouchAndSemanticsContracts() {
        var footerClicks = 0
        var pinClicks = 0
        var deleteClicks = 0
        render {
            Column(Modifier.width(280.dp)) {
                KiyoriDshOverviewCard(
                    leading = { KiyoriStatusDot(tone = KiyoriSemanticTone.GREEN, size = 10.dp) },
                    title = "本地服务",
                    subtitle = "运行正常",
                    onClick = {},
                    semanticLabel = "本地服务概览",
                    footerTone = KiyoriSemanticTone.BLUE,
                    footerText = "查看诊断",
                    onFooterClick = { footerClicks += 1 },
                )
                KiyoriActionIconStrip(
                    items = listOf(
                        KiyoriActionStripItem(Icons.Outlined.PushPin, "置顶", onClick = { pinClicks += 1 }),
                        KiyoriActionStripItem(Icons.Outlined.ContentCopy, "复制", onClick = {}, enabled = false),
                        KiyoriActionStripItem(Icons.Outlined.Share, "分享", onClick = {}),
                        KiyoriActionStripItem(Icons.Outlined.Delete, "删除", onClick = { deleteClicks += 1 }, destructive = true),
                    ),
                )
                KiyoriCompactMetricBar(
                    items = listOf(
                        KiyoriHeroStatData("48", "曲目"),
                        KiyoriHeroStatData("3.4 GB", "已下载"),
                        KiyoriHeroStatData("2", "队列"),
                    ),
                )
            }
        }

        rule.onNodeWithContentDescription("本地服务概览").assertExists()
        rule.onNodeWithText("查看诊断").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, footerClicks)

        rule.onNodeWithText("置顶").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, pinClicks)
        rule.onNodeWithText("复制").assertHeightIsAtLeast(48.dp).assertIsNotEnabled()
        rule.onNodeWithText("删除").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, deleteClicks)

        val m0 = rule.onNodeWithContentDescription("曲目: 48").fetchSemanticsNode()
        val m2 = rule.onNodeWithContentDescription("队列: 2").fetchSemanticsNode()
        assertTrue(m2.boundsInRoot.top > m0.boundsInRoot.bottom)
    }
}
