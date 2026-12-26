package io.legado.app.ui.theme

import android.app.Application
import android.content.Intent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.File
import io.legado.app.R
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.embedded.LocalReaderDesign
import io.legado.app.embedded.LocalReaderMistTokens
import io.legado.app.embedded.ReaderDesign
import io.legado.app.embedded.ReaderDesignOwner
import io.legado.app.embedded.ReaderMistTokens
import io.legado.app.ui.main.my.*
import io.legado.app.ui.about.*
import io.legado.app.ui.config.ConfigNavScreen
import io.legado.app.ui.config.otherConfig.OtherConfigIntent
import io.legado.app.ui.config.otherConfig.OtherConfigScreen
import io.legado.app.ui.config.otherConfig.OtherConfigUiState
import io.legado.app.ui.config.themeConfig.*
import io.legado.app.ui.widget.components.modalBottomSheet.OptionCard
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import io.legado.app.support.ReaderRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import splitties.init.injectAsAppCtx

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "zh-rCN-w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ReaderPresentationTest {
    @get:Rule val compose = createComposeRule()

    @After
    fun resetHostAppearance() {
        ReaderDesignOwner.resetForTest()
    }

    private fun content(dark: Boolean = false, scale: Float = 1f,
        chrome: io.legado.app.embedded.ReaderChrome? = null, block: @Composable () -> Unit) {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        val tokens = ReaderDesign({ if (it) darkColorScheme() else lightColorScheme() }, Typography(), Shapes(), chrome = chrome)
        compose.setContent {
            CompositionLocalProvider(LocalReaderDesign provides tokens, LocalInspectionMode provides true,
                LocalDensity provides Density(LocalDensity.current.density, scale)) {
                AppTheme(AppUiConfiguration(isSystemDarkTheme = dark), content = block)
            }
        }
    }

    private fun click(text: String) = compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
    private fun label(res: Int) = RuntimeEnvironment.getApplication().getString(res)
    private fun capture(name: String) {
        val file = File("build/outputs/ui-design/reader-$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { output ->
            assertTrue(compose.onRoot().captureToImage().asAndroidBitmap()
                .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output))
        }
    }

    @Test fun myPageKeepsEveryDestinationAndSeparatesSettingsServiceAndExit() {
        val events = mutableListOf<PrefClickEvent>()
        val intents = mutableListOf<MyIntent>()
        var settings = 0
        var chat = 0
        content { MyScreen(MyUiState(), intents::add, { settings++ }, { chat++ }, events::add) }
        capture("my-light")
        listOf(R.string.bookmark, R.string.read_record, R.string.cache_management).forEach { click(label(it)) }
        click("导出书籍")
        listOf(R.string.file_manage,
            R.string.book_source_manage, R.string.replace_purify, R.string.txt_toc_rule,
            R.string.dict_rule, R.string.highlight_tag_config).forEach { click(label(it)) }
        click(label(R.string.setting)); click(label(R.string.ai_chat))
        click(label(R.string.web_service)); click("返回 Kiyori")
        compose.onNodeWithText("关于阅读").assertDoesNotExist()
        assertEquals(1, settings); assertEquals(1, chat)
        assertEquals(listOf(MyIntent.ToggleWebService), intents)
        assertEquals(listOf(PrefClickEvent.OpenAllBookmark, PrefClickEvent.OpenReadRecord,
            PrefClickEvent.OpenBookCacheManage, PrefClickEvent.OpenBookExport, PrefClickEvent.OpenFileManager,
            PrefClickEvent.OpenBookSourceManage, PrefClickEvent.OpenReplaceRules, PrefClickEvent.OpenTxtTocRule,
            PrefClickEvent.OpenDictRule, PrefClickEvent.OpenHighlightTagRule, PrefClickEvent.ExitApp), events)
    }

    @Test fun aboutRemovesUpstreamProductLinksAndKeepsLicensesAndDiagnosticsAtLargeFont() {
        val events = mutableListOf<AboutIntent>()
        var licenses = 0
        content(dark = true, scale = 2f) {
            AboutScreen(AboutUiState(), events::add, { licenses++ })
        }
        capture("about-dark-large")
        compose.onNodeWithText("Kiyori 阅读").assertHasNoClickAction()
        compose.onNodeWithText(label(R.string.contributors)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.privacy_policy)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.disclaimer)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.check_update)).assertDoesNotExist()
        click("开源来源"); click(label(R.string.license)); click(label(R.string.about_third_party_licenses))
        click(label(R.string.crash_log)); click(label(R.string.save_log)); click(label(R.string.create_heap_dump))
        assertEquals(1, licenses)
        assertEquals(5, events.size)
        assertTrue(events[0] is AboutIntent.OpenUrl)
        assertEquals("LICENSE.md", (events[1] as AboutIntent.ShowMdFile).fileName)
        assertEquals(listOf(AboutIntent.ShowCrashLogs, AboutIntent.SaveLog, AboutIntent.CreateHeapDump), events.drop(2))
    }

    @Test fun webServiceActionsKeepTheirOwnCallbacksAtLargeFont() {
        val events = mutableListOf<PrefClickEvent>()
        content(scale = 2f) { MyScreen(MyUiState(true, "http://192.0.2.1:1122"), {}, {}, {}, events::add) }
        click(label(R.string.copy_url)); click(label(R.string.open_in_browser))
        capture("my-service-large")
        assertEquals(listOf(PrefClickEvent.CopyUrl("http://192.0.2.1:1122"),
            PrefClickEvent.OpenUrl("http://192.0.2.1:1122")), events)
    }

    @Test fun appearanceExposesEffectiveSettingsAndRetainsOriginalIntents() {
        val events = mutableListOf<ThemeConfigIntent>()
        content { ThemeConfigScreen(ThemeConfigUiState(), events::add, {}) }
        compose.runOnIdle { assertTrue("Hidden sheets must not persist settings", events.isEmpty()) }
        capture("appearance-light")
        // 全局状态栏、明暗模式与字体缩放由宿主「设置 - 界面定制」唯一接管，阅读内部不再重复提供。
        compose.onNodeWithText(label(R.string.show_status)).assertDoesNotExist()
        click(label(R.string.reader_shared_element))
        click(label(R.string.show_swipe_animation))
        assertEquals(listOf(
            ThemeConfigIntent.SetReaderSharedElementEnabled(false),
            ThemeConfigIntent.SetSwipeAnimation(false),
        ), events)
        compose.onNodeWithText(label(R.string.predictive_back)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.eye_protection_enabled)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.compose_engine)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.change_icon)).assertDoesNotExist()
    }

    @Test fun hostDesignProjectsShellWithoutMutatingStoredReaderConfiguration() {
        // API 35 默认使用玻璃顶栏。显式让宿主关闭它，验证阅读本地的 liquid 不会覆盖宿主。
        ReaderDesignOwner.accept(Intent().putExtra("kiyori.appearance.revision", 1L)
            .putExtra("kiyori.appearance.liquidGlassEnabled", false))
        val original = AppUiConfiguration().let { it.copy(
            appShell = it.appShell.copy(composeEngine = "miuix", useFloatingBottomBar = true),
            theme = it.theme.copy(enableBlur = true, topBarOpacity = 35, topBarButtonStyle = "liquid",
                useFlexibleTopAppBar = true),
        ) }
        var checked = false
        content {
            AppTheme(original, applyBackground = false) {
                val projected = LocalAppUiConfiguration.current
                val bookshelfPadding = io.legado.app.ui.main.bookshelf.bookshelfBottomPadding()
                SideEffect {
                    assertEquals("material", projected.appShell.composeEngine)
                    assertFalse(projected.appShell.useFloatingBottomBar)
                    assertFalse(projected.theme.enableBlur)
                    assertEquals(100, projected.theme.topBarOpacity)
                    assertEquals("plain", projected.theme.topBarButtonStyle)
                    assertFalse(projected.theme.useFlexibleTopAppBar)
                    assertEquals(16.dp, bookshelfPadding)
                    checked = true
                }
                Text("阅读界面")
            }
        }
        compose.runOnIdle { assertTrue(checked) }
        assertEquals("miuix", original.appShell.composeEngine)
        assertEquals("liquid", original.theme.topBarButtonStyle)
        assertTrue(original.appShell.useFloatingBottomBar)
        assertTrue(original.theme.enableBlur)
        assertTrue(original.theme.useFlexibleTopAppBar)
        assertEquals(35, original.theme.topBarOpacity)
    }

    @Test fun embeddedFontMultiplierRespectsSystemAccessibilityScaling() {
        assertEquals(2f, resolveReaderFontScale(10, 2f), 0.001f)
        assertEquals(2.6f, resolveReaderFontScale(13, 2f), 0.001f)
        assertEquals(1.04f, resolveReaderFontScale(8, 1.3f), 0.001f)
        assertEquals(2f, resolveReaderFontScale(0, 2f), 0.001f)
    }

    @Test fun mainPageTitlesStayFixedWhileContentScrolls() {
        var title by mutableStateOf("首页")
        var actionClicks = 0
        lateinit var list: androidx.compose.foundation.lazy.LazyListState
        var fraction = -1f
        content {
            val behavior = io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults.defaultScrollBehavior()
            list = androidx.compose.foundation.lazy.rememberLazyListState()
            SideEffect { fraction = behavior.collapsedFraction }
            androidx.compose.foundation.layout.Column(Modifier
                .fillMaxWidth()
                .nestedScroll(behavior.nestedScrollConnection)) {
                io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar(
                    title = title, scrollBehavior = behavior,
                    actions = { TextButton(onClick = { actionClicks++ }) { Text("管理") } },
                )
                androidx.compose.foundation.lazy.LazyColumn(Modifier.testTag("page-list"), state = list) {
                    items(80) { Text("书籍 $it", Modifier.fillMaxWidth()
                        .padding(16.dp)) }
                }
            }
        }
        val originalTitle = compose.onNodeWithText("首页").getUnclippedBoundsInRoot()
        compose.onNodeWithTag("page-list").performTouchInput { swipeUp() }
        compose.runOnIdle { assertTrue(list.firstVisibleItemIndex > 0); assertEquals(0f, fraction, 0.001f) }
        for (next in listOf("首页", "书架", "发现", "订阅")) {
            compose.runOnIdle { title = next }
            compose.onNodeWithText(next).assertIsDisplayed()
            assertEquals(originalTitle.top, compose.onNodeWithText(next).getUnclippedBoundsInRoot().top)
        }
        compose.onNodeWithText("管理").performClick()
        compose.runOnIdle { assertEquals(1, actionClicks) }
        capture("fixed-topbar")
    }

    @Test fun compactSettingsKeepFullRowClicksAndDisabledState() {
        var clicks = 0
        content {
            androidx.compose.foundation.layout.Column {
                io.legado.app.ui.widget.components.settingItem.ClickableSettingItem(
                    title = "书源管理", onClick = { clicks++ })
                io.legado.app.ui.widget.components.settingItem.SettingItem(
                    title = "不可用", enabled = false, onClick = { clicks += 10 })
            }
        }
        compose.onNode(hasText("书源管理") and hasClickAction()).assertHeightIsEqualTo(48.dp)
            .performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x, 1f)) }
        compose.onNode(hasText("不可用") and hasClickAction()).assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun fixedTopBarGrowsForAccessibleTitleAndSubtitle() {
        content(scale = 2f) {
            androidx.compose.foundation.layout.Column {
                io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar(
                    title = "首页", subtitle = "当前书源", modifier = Modifier.testTag("large-topbar"),
                )
                Text("列表内容")
            }
        }
        capture("fixed-topbar-large")
        assertTextFits("首页"); assertTextFits("当前书源")
        val bar = compose.onNodeWithTag("large-topbar").getUnclippedBoundsInRoot()
        assertTrue(compose.onNodeWithText("当前书源").getUnclippedBoundsInRoot().bottom <= bar.bottom)
        assertTrue(compose.onNodeWithText("列表内容").getUnclippedBoundsInRoot().top >= bar.bottom)
        capture("fixed-topbar-large")
    }

    private fun assertTextFits(text: String) {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.size)
        val result = layouts.single()
        // 段落缓存可保留较宽的测量约束，而文本节点按实际字形收窄（如324px段落、70px标题）。
        // hasVisualOverflow 会把这段空白也判作横向溢出；逐行核对字形、截断与高度才对应可见裁切。
        assertFalse("文字高度应完整显示：$text", result.didOverflowHeight)
        assertFalse("不能丢失后续文字：$text", result.multiParagraph.didExceedMaxLines)
        for (line in 0 until result.lineCount) {
            assertFalse("不能省略选项文字：$text", result.isLineEllipsized(line))
            assertTrue("文字左缘越界：$text", result.getLineLeft(line) >= -1f)
            assertTrue("文字右缘越界：$text", result.getLineRight(line) <= result.size.width + 1f)
            assertTrue("文字底缘越界：$text", result.getLineBottom(line) <= result.size.height + 1f)
        }
    }

    @Test fun denseRowsGrowForLargeTextWithoutClippingOptions() {
        val title = "长名称书源的网络请求与自动刷新设置"
        val description = "完整保留说明文字，系统大字体下换行而不是裁切。"
        content(scale = 2f) {
            androidx.compose.foundation.layout.Column {
                io.legado.app.ui.widget.components.settingItem.TinySettingItem(
                    title = title, description = description, modifier = Modifier.testTag("tiny-row"), onClick = {})
                io.legado.app.ui.widget.components.checkBox.CheckboxItem(
                    title = "下载后保留所有已缓存的章节和插图", description = "同时保留正在阅读的位置和本地书签",
                    checked = true, onCheckedChange = {})
            }
        }
        assertTextFits(title); assertTextFits(description)
        assertTextFits("下载后保留所有已缓存的章节和插图"); assertTextFits("同时保留正在阅读的位置和本地书签")
        val row = compose.onNodeWithTag("tiny-row").getUnclippedBoundsInRoot()
        assertTrue(compose.onNodeWithText(description, useUnmergedTree = true).getUnclippedBoundsInRoot().bottom <= row.bottom)
        capture("dense-options-large")
    }

    @Test fun compactMenuKeepsSelectionDisabledAnd48dpTargets() {
        var selected = ""
        content {
            androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth()) {
                io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem(
                    text = "按最近阅读排序", isSelected = true, onClick = { selected = "最近" })
                io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem(
                    text = "不可用选项", enabled = false, onClick = { selected = "错误" })
            }
        }
        compose.onNodeWithText("按最近阅读排序").assertIsSelected().assertHeightIsEqualTo(48.dp)
            .performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x, 1f)) }
        compose.onNodeWithText("不可用选项").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals("最近", selected) }
        capture("compact-menu")
    }

    @Test fun compactDropdownKeepsLongCurrentValueAndSelectionCallback() {
        val longValue = "跟随系统的长选项名称与网络阅读设置"
        var value by mutableStateOf("system")
        content(scale = 2f) {
            io.legado.app.ui.widget.components.settingItem.CompactDropdownSettingItem(
                title = "显示模式", selectedValue = value,
                displayEntries = arrayOf(longValue, "浅色"), entryValues = arrayOf("system", "light"),
                onValueChange = { value = it },
            )
        }
        capture("compact-dropdown-large")
        assertTextFits("显示模式"); assertTextFits(longValue)
        compose.onNode(hasText("显示模式") and hasClickAction()).performClick()
        compose.onNode(hasText(longValue) and isSelected()).assertIsDisplayed()
        compose.onNodeWithText("浅色").performClick()
        compose.runOnIdle { assertEquals("light", value) }
        compose.onNodeWithText(longValue).assertDoesNotExist()
    }

    @Test fun optionCardsGrowForLargeTextAndKeepTheirAction() {
        var clicks = 0
        val label = "从本地文件导入全部书源与订阅规则"
        content(scale = 2f) {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
                OptionCard(
                    icon = Icons.Default.Check,
                    text = label, onClick = { clicks++ })
            }
        }
        assertTextFits(label)
        compose.onNodeWithText(label).assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
        capture("option-card-large")
    }

    @Test fun tinyDropdownKeepsLongValueBelowItsTitle() {
        val longValue = "允许多个来源并行检索并保留完整章节信息"
        var value by mutableStateOf("parallel")
        content(scale = 2f) {
            io.legado.app.ui.widget.components.settingItem.TinyDropdownSettingItem(
                title = "书源检索策略", selectedValue = value,
                displayEntries = arrayOf(longValue, "单来源"), entryValues = arrayOf("parallel", "single"),
                onValueChange = { value = it },
            )
        }
        capture("tiny-dropdown-large")
        assertTextFits("书源检索策略"); assertTextFits(longValue)
        compose.onNode(hasText("书源检索策略") and hasClickAction()).performClick()
        compose.onNode(hasText(longValue) and isSelected()).assertIsDisplayed()
        compose.onNodeWithText("单来源").performClick()
        compose.runOnIdle { assertEquals("single", value) }
        compose.onNodeWithText(longValue).assertDoesNotExist()
    }

    @Test fun fontPreviewUsesCompact48dpRowAndSelectionSemantics() {
        var clicks = 0
        val font = io.legado.app.utils.FileDoc("阅读字体", false, 0, 0, android.net.Uri.EMPTY)
        content {
            io.legado.app.ui.widget.components.FontItem(font, true, { clicks++ })
        }
        compose.onNodeWithText(font.name).assertIsSelected().assertHeightIsEqualTo(48.dp)
            .performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x, 1f)) }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun fontPreviewGrowsForFullFileNameAtLargeFont() {
        val name = "适合长篇小说阅读的完整中文字体名称与版本.ttf"
        content(scale = 2f) {
            io.legado.app.ui.widget.components.FontItem(
                io.legado.app.utils.FileDoc(name, false, 0, 0, android.net.Uri.EMPTY), false, {})
        }
        assertTextFits(name)
        val row = compose.onNode(hasText(name) and hasClickAction()).assertIsNotSelected().assertHeightIsAtLeast(49.dp)
            .getUnclippedBoundsInRoot()
        assertTrue(compose.onNodeWithText(name, useUnmergedTree = true).getUnclippedBoundsInRoot().bottom <= row.bottom)
        capture("font-preview-large")
    }

    @Test fun backgroundResetHasIndependent48dpTargetAndRespectsDisabledState() {
        var enabled by mutableStateOf(true)
        var select = 0
        var reset = 0
        val title = "阅读背景图片与完整的自定义样式名称"
        val resetLabel = "$title · ${label(R.string.restore_default)}"
        content(scale = 2f) {
            io.legado.app.ui.widget.components.settingItem.BgImageCard(
                label = title, bgImage = "file:///missing-reader-preview.png", enabled = enabled,
                onClick = { select++ }, onReset = { reset++ },
                modifier = Modifier.fillMaxWidth().testTag("background-card"))
        }
        assertTextFits(title)
        val preview = compose.onNodeWithTag("background-card").captureToImage().asAndroidBitmap()
        val background = preview.getPixel(preview.width - 10, preview.height - 10)
        assertTrue("图片失效时白字也必须清晰", androidx.core.graphics.ColorUtils.calculateContrast(
            android.graphics.Color.WHITE, background) >= 4.5)
        compose.onNodeWithContentDescription(resetLabel).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x, 1f)) }
        compose.runOnIdle { assertEquals(1, reset); assertEquals(0, select) }
        compose.onNode(hasText(title) and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(1, select); enabled = false }
        compose.onNodeWithContentDescription(resetLabel).assertIsNotEnabled().performTouchInput { click() }
        compose.onNode(hasText(title) and hasClickAction()).assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, reset); assertEquals(1, select) }
        capture("background-preview-large")
    }

    @Test fun styleActionCardsGrowAndExposeDisabledState() {
        var clicks = 0
        val title = "从完整阅读样式中恢复背景和正文颜色"
        content(scale = 2f) {
            androidx.compose.foundation.layout.Column {
                io.legado.app.ui.book.read.sheet.ActionCard(
                    title, Icons.Default.Check, Modifier.fillMaxWidth(), onClick = { clicks++ })
                io.legado.app.ui.book.read.sheet.ActionCard(
                    "暂不可用", Icons.Default.Check, Modifier.fillMaxWidth(), enabled = false,
                    onClick = { clicks += 10 })
            }
        }
        assertTextFits(title)
        val card = compose.onNode(hasText(title) and hasClickAction())
        card.assertHeightIsAtLeast(57.dp)
        card.performClick()
        compose.onNodeWithText("暂不可用").assertIsNotEnabled().assertHasNoClickAction()
        compose.runOnIdle { assertEquals(1, clicks) }
        capture("style-action-large")
    }

    @Test fun clickablePreviewCardsReserve48dpWithoutEnlargingPassiveDecoration() {
        var clicks = 0
        var holds = 0
        content {
            androidx.compose.foundation.layout.Row {
                io.legado.app.ui.widget.components.card.GlassCard(
                    Modifier.size(40.dp).testTag("preview-card"), onClick = { clicks++ },
                    onLongClick = { holds++ }) { Text("选") }
                io.legado.app.ui.widget.components.card.NormalCard(
                    Modifier.size(40.dp).testTag("passive-card")) { Text("示") }
            }
        }
        compose.onNodeWithTag("passive-card").assertWidthIsEqualTo(40.dp).assertHeightIsEqualTo(40.dp)
        compose.onNodeWithTag("preview-card").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x, 1f)) }
            .performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(1, clicks); assertEquals(1, holds) }
    }

    @Test fun managementRowKeepsSwitchEditMenuAndSelectionIndependentAtLargeFont() {
        var enabled by mutableStateOf(true)
        var selected by mutableStateOf(false)
        var selectionMode by mutableStateOf(false)
        val events = mutableListOf<String>()
        val title = "长名称书源与完整的管理选项"
        content(scale = 2f) {
            io.legado.app.ui.widget.components.card.SelectionItemCard(
                title = title, subtitle = "完整分组与说明", isEnabled = enabled,
                isSelected = selected, inSelectionMode = selectionMode,
                onToggleSelection = { selected = !selected; events += "select" },
                onEnabledChange = { enabled = it; events += "enable" },
                onClickEdit = { events += "edit" }, enableSwitchContentDescription = "启用书源",
                editContentDescription = "编辑书源", moreContentDescription = "书源菜单",
                dropdownContent = { dismiss ->
                    io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem(
                        text = "刷新书源", onClick = { events += "refresh"; dismiss() })
                },
            )
        }
        assertTextFits(title); assertTextFits("完整分组与说明")
        // Material Switch 的可视轨道为32dp，框架另留48dp触控区；核对真实命中区而非放大轨道。
        compose.onNodeWithContentDescription("启用书源").assertTouchHeightIsEqualTo(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performTouchInput {
                click(androidx.compose.ui.geometry.Offset(center.x, center.y - with(compose.density) { 24.dp.toPx() } + 1f))
            }
        listOf("编辑书源", "书源菜单").forEach { description ->
            compose.onNodeWithContentDescription(description).assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
                .performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x, 1f)) }
        }
        compose.onNodeWithText("刷新书源").performClick()
        compose.runOnIdle {
            assertEquals(listOf("enable", "edit", "refresh"), events)
            assertFalse(enabled); assertFalse(selected); selectionMode = true
        }
        compose.onNode(hasText(title) and hasClickAction()).assertIsNotSelected().performClick()
        compose.onNode(hasText(title) and hasClickAction()).assertIsSelected()
        compose.runOnIdle { assertEquals(listOf("enable", "edit", "refresh", "select"), events) }
        capture("management-actions-large")
    }

    @Test fun contentSearchMetadataDoesNotCoverLongChapterTitleAtLargeFont() {
        val title = "第一章：完整的长章节标题与正文搜索结果"
        val text = "在此保留完整搜索上下文和命中文字。"
        var clicks = 0
        content(scale = 2f) {
            io.legado.app.ui.book.searchContent.SearchResultItem(
                Modifier, io.legado.app.ui.book.searchContent.SearchResult(
                    chapterTitle = title, resultText = text, query = "搜索", progressPercent = 35.5f),
                isEInkMode = false, isCurrentChapter = true, onClick = { clicks++ })
        }
        assertTextFits(title); assertTextFits(text)
        val chapter = compose.onNodeWithText(title, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val current = compose.onNodeWithText("当前章节", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val progress = compose.onNodeWithText("35.5%", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val body = compose.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(current.top >= chapter.bottom); assertTrue(progress.top >= chapter.bottom)
        assertTrue(body.top >= maxOf(current.bottom, progress.bottom))
        compose.onNode(hasText(title) and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
        capture("content-search-large")
    }

    @Test fun contentSearchHistoryPreservesScopeDeleteAndRowCallbacksAtLargeFont() {
        val query = "完整保留很长的搜索历史与命中关键词"
        val item = io.legado.app.data.entities.SearchContentHistory(id = 1, query = query)
        val events = mutableListOf<String>()
        content(scale = 2f) {
            io.legado.app.ui.book.searchContent.SearchHistoryList(
                history = listOf(item), onlyThisBook = false,
                onHistoryClick = { assertEquals(item, it); events += "search" },
                onDeleteHistory = { assertEquals(item, it); events += "delete" },
                onClearHistory = { events += "clear" }, onToggleScope = { events += "scope" })
        }
        assertTextFits(query)
        val title = compose.onNodeWithText("搜索历史", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val scope = compose.onNodeWithText("仅本书").getUnclippedBoundsInRoot()
        assertTrue(title.right <= scope.left)
        compose.onNodeWithText("仅本书").performClick()
        compose.onNodeWithContentDescription(label(R.string.legado_md3_delete))
            .assertHeightIsAtLeast(48.dp).performClick()
        compose.onNode(hasText(query) and hasClickAction()).performClick()
        compose.onNodeWithText("清除搜索历史").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("scope", "delete", "search", "clear"), events) }
    }

    @Test fun discoveryHeaderGrowsAndKeepsLoginInItsMenuAtLargeFont() {
        val title = "完整显示长名称书源的分组和发现目录"
        var expanded by mutableStateOf(false)
        val events = mutableListOf<String>()
        content(scale = 2f) {
            io.legado.app.ui.main.explore.ExploreSourceHeader(
                item = io.legado.app.data.entities.BookSourcePart(bookSourceName = title, hasLoginUrl = true),
                isExpanded = expanded, loadingKinds = false, onClick = { expanded = !expanded },
                onTop = {}, onEdit = {}, onSearch = {}, onLogin = { events += "login" },
                onRefresh = {}, onDelete = {}, isMiuix = false)
        }
        assertTextFits(title)
        compose.onNodeWithContentDescription(title).assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertTrue(expanded) }
        compose.onNodeWithContentDescription(title).performTouchInput { longClick() }
        compose.onNodeWithText(label(R.string.login)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.login)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("login"), events) }
    }

    @Test fun customFontWeightStepperKeeps48dpButtonsAtLargeFont() {
        var weight by mutableIntStateOf(400)
        content(scale = 2f) {
            io.legado.app.ui.book.read.sheet.FontWeightSetting(weight) { weight = it }
        }
        assertTextFits("400")
        compose.onNodeWithContentDescription(label(R.string.a11y_increase)).assertHeightIsAtLeast(48.dp)
            .performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x, 1f)) }
        compose.runOnIdle { assertEquals(401, weight) }
        compose.onNodeWithContentDescription(label(R.string.a11y_decrease)).assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle { assertEquals(400, weight) }
    }

    @Test fun reorderableMenuConfigurationKeepsFullLabelsAndIndependentActionsAtLargeFont() {
        val title = "完整保留自定义阅读菜单名称与用途"
        val subtitle = "长说明应自然换行并保持排序和可见性操作"
        val events = mutableListOf<String>()
        content(scale = 2f) {
            io.legado.app.ui.widget.components.ConfigListEntryRow(
                entry = io.legado.app.ui.widget.components.ConfigListEntry(
                    id = "copy", enabled = true, label = title, subtitle = subtitle),
                onToggleEnabled = { events += "toggle" }, onSelectIcon = { events += "icon" },
                onClearIcon = {}, dragHandleModifier = Modifier.testTag("reorder-handle"))
        }
        assertTextFits(title); assertTextFits(subtitle)
        compose.onNodeWithTag("reorder-handle").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNodeWithContentDescription(label(R.string.legado_md3_add)).performClick()
        compose.onNodeWithContentDescription(label(R.string.disable_selection)).performClick()
        compose.runOnIdle { assertEquals(listOf("icon", "toggle"), events) }
        capture("menu-configuration-large")
    }

    @Test fun textSelectionMenuConfigurationKeeps48dpGroupAndHideActionsAtLargeFont() {
        val title = "将当前选中文字交给完整自定义菜单操作"
        val events = mutableListOf<String>()
        content(scale = 2f) {
            io.legado.app.ui.book.read.sheet.SelectMenuItemRow(
                item = io.legado.app.ui.book.read.ActionMenuItem(R.id.menu_copy, title),
                showIcon = false, groupActionIcon = Icons.Default.Check,
                groupActionContentDescription = "调整分组", onGroupAction = { events += "group" },
                onMoveToHidden = { events += "hide" })
        }
        assertTextFits(title)
        listOf("调整分组", label(R.string.hidden_items)).forEach { description ->
            compose.onNodeWithContentDescription(description).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
                .performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x, 1f)) }
        }
        compose.runOnIdle { assertEquals(listOf("group", "hide"), events) }
        capture("selection-menu-configuration-large")
    }

    @Test fun homePagerReadsNewSourcesAfterImportAndReplacement() {
        var sources by mutableStateOf(emptyList<String>())
        var selectedSource by mutableStateOf<String?>(null)
        val events = mutableListOf<String>()
        content {
            val pager = io.legado.app.ui.widget.components.tabRow.rememberTabPagerState(
                selectedIndex = sources.indexOfFirst { it == selectedSource }.coerceAtLeast(0),
                pageCount = sources.size.coerceAtLeast(1),
                onPageSelected = { page -> sources.getOrNull(page)?.let {
                    selectedSource = it
                    events += it
                } },
            )
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.testTag("source-pager")) { page ->
                Text(sources.getOrNull(page) ?: "暂无书源", Modifier.fillMaxWidth().padding(48.dp))
            }
        }
        compose.runOnIdle { sources = listOf("甲", "乙"); selectedSource = "甲" }
        compose.onNodeWithTag("source-pager").performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals("乙", selectedSource) }
        compose.runOnIdle { sources = listOf("丙", "丁"); selectedSource = "丁" }
        compose.onNodeWithTag("source-pager").performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(listOf("乙", "丙"), events) }
    }

    @Test fun onboardingUsesKiyoriWelcomeWithoutUpstreamAgreementAtLargeFont() {
        val events = mutableListOf<io.legado.app.feature.onboarding.OnboardingIntent>()
        content(scale = 2f) {
            io.legado.app.feature.onboarding.OnboardingScreen(
                io.legado.app.feature.onboarding.OnboardingUiState(), events::add)
        }
        capture("welcome-large")
        compose.onNodeWithText("Kiyori 阅读").assertIsDisplayed()
        compose.onNodeWithText(label(R.string.privacy_policy)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.onboarding_next_agree)).assertDoesNotExist()
        compose.onNode(hasText(label(R.string.onboarding_next_step)) and hasClickAction()).performClick()
        assertEquals(listOf(io.legado.app.feature.onboarding.OnboardingIntent.Next), events)
    }

    @Test fun compactButtonsReceiveTouchesAcrossTheirFull48dpTarget() {
        var clicks = 0
        content {
            io.legado.app.ui.widget.components.button.series.SmallPlainButton(
                onClick = { clicks++ }, text = "Action")
        }
        compose.onNode(hasClickAction()).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .performTouchInput { click(androidx.compose.ui.geometry.Offset(1f, 1f)) }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun readerSearchKeepsItsInputAnd48dpTargetAtLargeFont() {
        var query by mutableStateOf("")
        content(scale = 2f) {
            io.legado.app.ui.widget.components.CompactSearchField(
                query = query, onQueryChange = { query = it }, placeholder = "搜索章节",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        compose.onNode(hasSetTextAction()).assertHeightIsAtLeast(48.dp).performTextInput("章节一")
        compose.runOnIdle { assertEquals("章节一", query) }
        capture("search-large")
    }

    @Test fun dropdownKeepsHostTypographyAndShapesInItsPopupWindow() {
        var checked = false
        content {
            val typography = MaterialTheme.typography.copy(bodyMedium = androidx.compose.ui.text.TextStyle(fontSize = 23.sp))
            val shapes = Shapes(medium = androidx.compose.foundation.shape.RoundedCornerShape(7.dp))
            MaterialTheme(typography = typography, shapes = shapes) {
                androidx.compose.foundation.layout.Box {
                    io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu(
                        expanded = true, onDismissRequest = {},
                    ) {
                        val actualTypography = MaterialTheme.typography
                        val actualShapes = MaterialTheme.shapes
                        SideEffect {
                            assertEquals(23.sp, actualTypography.bodyMedium.fontSize)
                            assertEquals(shapes.medium, actualShapes.medium)
                            checked = true
                        }
                        Text("菜单内容")
                    }
                }
            }
        }
        compose.runOnIdle { assertTrue(checked) }
    }

    @Test fun playbackCapsulePauseAndStopHaveIndependent48dpHitTargets() {
        val application = RuntimeEnvironment.getApplication().also { it.injectAsAppCtx() }
        io.legado.app.help.config.AppConfigStore.init(application)
        org.koin.core.context.stopKoin()
        org.koin.core.context.startKoin {
            modules(org.koin.dsl.module {
                single {
                    io.legado.app.domain.usecase.CoverAlbumUseCase(
                        io.legado.app.data.repository.CoverAlbumRepository(application,
                            io.legado.app.data.repository.SettingsRepository()))
                }
            })
        }
        var pauses = 0
        var stops = 0
        var opens = 0
        try {
            content {
                val rotation = remember { androidx.compose.animation.core.Animatable(0f) }
                io.legado.app.ui.book.read.CapsuleContent(
                    "Book", null, null, null, true, 0.5f, rotation, 1f,
                    { pauses++ }, { stops++ }, { opens++ },
                )
            }
            for (description in listOf(label(R.string.resume_read_aloud), label(R.string.stop_read_aloud))) {
                compose.onNodeWithContentDescription(description)
                    .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                    // 圆形控件的左侧边缘远离24dp图形，确保外层点击区域真正生效。
                    .performTouchInput { click(androidx.compose.ui.geometry.Offset(1f, center.y)) }
            }
            compose.runOnIdle {
                assertEquals(1, pauses)
                assertEquals(1, stops)
                assertEquals(0, opens)
            }
        } finally {
            org.koin.core.context.stopKoin()
        }
    }

    @Test fun bottomSheetKeepsHostTypographyAndShapesInItsDialogWindow() {
        var checked = false
        content {
            val typography = MaterialTheme.typography.copy(bodyMedium = androidx.compose.ui.text.TextStyle(fontSize = 23.sp))
            val shapes = Shapes(medium = androidx.compose.foundation.shape.RoundedCornerShape(7.dp))
            MaterialTheme(typography = typography, shapes = shapes) {
                io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet(
                    show = true, onDismissRequest = {}, title = "操作",
                ) {
                    val actualTypography = MaterialTheme.typography
                    val actualShapes = MaterialTheme.shapes
                    SideEffect {
                        assertEquals(23.sp, actualTypography.bodyMedium.fontSize)
                        assertEquals(shapes.medium, actualShapes.medium)
                        checked = true
                    }
                    Text("弹层内容")
                }
            }
        }
        compose.runOnIdle { assertTrue(checked) }
    }

    @Test fun embeddedSheetDelegatesActionsAndKeepsContentUntilHostCompletesDismissal() {
        var visible by mutableStateOf(true)
        var hostVisible = false
        var hostDismiss: (() -> Unit)? = null
        var committed = 0
        var dismissed = 0
        val chrome = object : io.legado.app.embedded.ReaderChrome {
            override fun styleLegacySheet(dialog: com.google.android.material.bottomsheet.BottomSheetDialog) = Unit
            @Composable override fun NavigationBar(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
                androidx.compose.foundation.layout.Row(modifier, content = content)
            }
            @Composable override fun androidx.compose.foundation.layout.RowScope.NavigationItem(
                selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier, icon: @Composable () -> Unit) {
                Text(label, modifier)
            }
            @Composable override fun Sheet(visible: Boolean, onDismiss: () -> Unit, gesturesEnabled: Boolean,
                content: @Composable androidx.compose.foundation.layout.ColumnScope.(dismiss: () -> Unit) -> Unit) {
                SideEffect { hostVisible = visible; hostDismiss = onDismiss; assertFalse(gesturesEnabled) }
                androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().then(Modifier)) { content(onDismiss) }
            }
        }
        content(scale = 2f, chrome = chrome) {
            io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet(
                show = visible, onDismissRequest = { dismissed++; visible = false }, title = "阅读操作",
                endAction = { TextButton(onClick = { committed++ }) { Text("保存草稿") } }, sheetGesturesEnabled = false,
            ) { Text("保留阅读内容") }
        }
        compose.onNodeWithText("阅读操作").assertExists()
        compose.onNodeWithText("保存草稿").performClick()
        compose.runOnIdle { assertEquals(1, committed); assertTrue(hostVisible); visible = false }
        compose.onNodeWithText("保留阅读内容").assertExists()
        compose.runOnIdle { assertFalse(hostVisible); requireNotNull(hostDismiss).invoke() }
        compose.onNodeWithText("保留阅读内容").assertDoesNotExist()
        // 外部状态切换已经决定关闭旧抽屉，动画结束不能再触发业务返回。
        compose.runOnIdle { assertEquals(0, dismissed) }
        compose.runOnIdle { visible = true }
        compose.onNodeWithText("保留阅读内容").assertExists()
        compose.runOnIdle { requireNotNull(hostDismiss).invoke() }
        compose.onNodeWithText("保留阅读内容").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test fun configNavReorganizesIntoEightGroupsAndPreservesAllDestinations() {
        val visited = mutableListOf<String>()
        content {
            ConfigNavScreen(
                onBackClick = { visited += "back" },
                onNavigateToOther = { visited += "other" },
                onNavigateToRead = { visited += "read" },
                onNavigateToManga = { visited += "manga" },
                onNavigateToReadAloud = { visited += "aloud" },
                onNavigateToCover = { visited += "cover" },
                onNavigateToTheme = { visited += "theme" },
                onNavigateToBackup = { visited += "backup" },
                onNavigateToAi = { visited += "ai" },
                onNavigateToDownloadCache = { visited += "cache" },
                onNavigateToTranslation = { visited += "translation" },
                onNavigateToLab = { visited += "lab" },
                onNavigateToPrivate = { visited += "private" },
                onNavigateToBubble = { visited += "bubble" },
                onNavigateToBookSourceManage = { visited += "source" },
                onNavigateToReplaceRules = { visited += "replace" },
                onNavigateToTxtTocRule = { visited += "txtToc" },
                onNavigateToDictRule = { visited += "dict" },
            )
        }

        val expectedGroups = listOf(
            "书架与内容",
            "阅读体验",
            "数据与诊断",
        )
        // 从页面起点顺序点击。先滚到末组再反向 performScrollTo 会把首行放在悬浮顶栏下。
        compose.onNodeWithText("界面与交互").assertIsDisplayed()
        listOf(
            "界面与交互",
            "封面外观",
            label(R.string.book_source_manage),
            label(R.string.replace_purify),
            label(R.string.txt_toc_rule),
            label(R.string.dict_rule),
            "下载与缓存",
            "正文排版",
            "段评气泡",
            label(R.string.manga_config),
            "朗读与听书",
            "AI 助手",
            "正文翻译",
            "隐私与安全",
            "备份与恢复",
            "常规与高级",
        ).forEach(::click)

        assertEquals(
            listOf(
                "theme", "cover", "source", "replace", "txtToc", "dict", "cache",
                "read", "bubble", "manga", "aloud", "ai", "translation",
                "private", "backup", "other",
            ),
            visited,
        )
        expectedGroups.forEach { heading ->
            compose.onNode(hasText(heading) and isHeading()).performScrollTo().assertExists()
        }
    }

    @Test fun otherConfigOmitsConflictingLocalLanguageSelectorInEmbeddedMode() {
        val intents = mutableListOf<OtherConfigIntent>()
        content {
            OtherConfigScreen(
                state = OtherConfigUiState(),
                onIntent = intents::add,
                onBackClick = {},
            )
        }
        compose.onNodeWithText("界面语言由 Kiyori「设置 › 界面定制 › 语言」统一管理")
            .performScrollTo()
            .assertExists()
            .assertHasNoClickAction()
        compose.onNode(hasText(label(R.string.language)) and hasClickAction()).assertDoesNotExist()
        click(label(R.string.pt_auto_refresh))
        assertEquals(listOf(OtherConfigIntent.AutoRefreshChanged(true)), intents)
    }

    @Test fun otherConfigRetainsLocalLanguageSelectorInStandaloneMode() {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        val intents = mutableListOf<OtherConfigIntent>()
        compose.setContent {
            CompositionLocalProvider(
                LocalReaderDesign provides null,
                LocalInspectionMode provides true,
            ) {
                AppTheme(AppUiConfiguration()) {
                    OtherConfigScreen(
                        state = OtherConfigUiState(),
                        onIntent = intents::add,
                        onBackClick = {},
                    )
                }
            }
        }
        compose.onNode(hasText(label(R.string.language)) and hasClickAction())
            .performScrollTo()
            .assertExists()
        compose.onNodeWithText("界面语言由 Kiyori「设置 › 界面定制 › 语言」统一管理").assertDoesNotExist()
    }

    @Test fun appThemeReactsLiveToHostAppearanceUpdatesForColorMistAndShapes() {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        val packAPrimary = Color(0xFF1A73E8)
        val packBPrimary = Color(0xFFD81B60)
        val packABackdrop = Color(0xFFE0ECFF)
        val packBBackdrop = Color(0xFFFFE6F0)
        val design = ReaderDesign(
            colorScheme = { lightColorScheme() },
            typography = Typography(),
            shapes = Shapes(medium = RoundedCornerShape(12.dp)),
            resolvedColorScheme = { dark, appearance ->
                val primary = if (appearance?.activeThemePackId == "sakura") packBPrimary else packAPrimary
                if (dark) darkColorScheme(primary = primary) else lightColorScheme(primary = primary)
            },
            resolvedMistTokens = { dark, appearance ->
                val base = ReaderMistTokens.forDarkTheme(dark)
                val top = if (appearance?.activeThemePackId == "sakura") packBBackdrop else packABackdrop
                base.copy(backdropTop = top)
            },
            resolvedShapes = { appearance ->
                val scale = appearance?.cornerScale ?: 1f
                Shapes(medium = RoundedCornerShape((12.dp * scale).coerceAtLeast(0.dp)))
            },
        )
        var observedPrimary: Color? = null
        var observedBackdrop: Color? = null
        var observedMediumShape: androidx.compose.ui.graphics.Shape? = null
        var observedButtonStyle: String? = null

        compose.setContent {
            CompositionLocalProvider(
                LocalReaderDesign provides design,
                LocalInspectionMode provides true,
            ) {
                AppTheme(AppUiConfiguration()) {
                    val primary = LegadoTheme.colorScheme.primary
                    val mist = LocalReaderMistTokens.current
                    val medium = MaterialTheme.shapes.medium
                    val buttonStyle = LocalAppUiConfiguration.current.theme.topBarButtonStyle
                    SideEffect {
                        observedButtonStyle = buttonStyle
                        observedPrimary = primary
                        observedBackdrop = mist?.backdropTop
                        observedMediumShape = medium
                    }
                    Text("实时外观")
                }
            }
        }

        compose.runOnIdle {
            assertEquals(packAPrimary, observedPrimary)
            assertEquals("liquid", observedButtonStyle)
            assertEquals(packABackdrop, observedBackdrop)
            assertEquals(RoundedCornerShape(12.dp), observedMediumShape)
        }

        compose.runOnIdle {
            ReaderDesignOwner.accept(
                Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
                    putExtra("kiyori.appearance.revision", 10L)
                    putExtra("kiyori.appearance.dark", false)
                    putExtra("kiyori.appearance.themePackId", "sakura")
                    putExtra("kiyori.appearance.cornerScale", 1.5f)
                    putExtra("kiyori.appearance.reduceTransparency", true)
                }
            )
        }

        compose.runOnIdle {
            assertEquals(packBPrimary, observedPrimary)
            assertEquals("plain", observedButtonStyle)
            assertEquals(packBBackdrop, observedBackdrop)
            assertEquals(RoundedCornerShape(18.dp), observedMediumShape)
        }
    }
}
