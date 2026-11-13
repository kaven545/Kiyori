package io.legado.app.ui.theme

import android.app.Application
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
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
import io.legado.app.embedded.ReaderDesign
import io.legado.app.ui.main.my.*
import io.legado.app.ui.about.*
import io.legado.app.ui.config.themeConfig.*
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
        listOf(R.string.bookmark, R.string.read_record, R.string.cache_management, R.string.file_manage,
            R.string.book_source_manage, R.string.replace_purify, R.string.txt_toc_rule,
            R.string.dict_rule, R.string.highlight_tag_config).forEach { click(label(it)) }
        click(label(R.string.setting)); click(label(R.string.ai_chat))
        click(label(R.string.web_service)); click("关于阅读"); click("返回 Kiyori")
        assertEquals(1, settings); assertEquals(1, chat)
        assertEquals(listOf(MyIntent.ToggleWebService), intents)
        assertEquals(listOf(PrefClickEvent.OpenAllBookmark, PrefClickEvent.OpenReadRecord,
            PrefClickEvent.OpenBookCacheManage, PrefClickEvent.StartActivity(io.legado.app.ui.file.FileManageActivity::class.java),
            PrefClickEvent.OpenBookSourceManage, PrefClickEvent.OpenReplaceRules, PrefClickEvent.OpenTxtTocRule,
            PrefClickEvent.OpenDictRule, PrefClickEvent.OpenHighlightTagRule, PrefClickEvent.OpenAbout, PrefClickEvent.ExitApp), events)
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
        click(label(R.string.show_status))
        click(label(R.string.predictive_back))
        click(label(R.string.reader_shared_element))
        assertEquals(listOf(ThemeConfigIntent.SetShowStatusBar(false), ThemeConfigIntent.SetPredictiveBackEnabled(false),
            ThemeConfigIntent.SetReaderSharedElementEnabled(false)), events)
        compose.onNodeWithText(label(R.string.compose_engine)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.change_icon)).assertDoesNotExist()
    }

    @Test fun hostDesignProjectsShellWithoutMutatingStoredReaderConfiguration() {
        val original = AppUiConfiguration().let { it.copy(
            appShell = it.appShell.copy(composeEngine = "miuix", useFloatingBottomBar = true),
            theme = it.theme.copy(enableBlur = true, topBarOpacity = 35, topBarButtonStyle = "liquid"),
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
                    assertEquals(8.dp, bookshelfPadding)
                    checked = true
                }
                Text("阅读界面")
            }
        }
        compose.runOnIdle { assertTrue(checked) }
        assertEquals("miuix", original.appShell.composeEngine)
        assertTrue(original.appShell.useFloatingBottomBar)
        assertTrue(original.theme.enableBlur)
        assertEquals(35, original.theme.topBarOpacity)
    }

    @Test fun embeddedFontMultiplierRespectsSystemAccessibilityScaling() {
        assertEquals(2f, resolveReaderFontScale(10, 2f), 0.001f)
        assertEquals(2.6f, resolveReaderFontScale(13, 2f), 0.001f)
        assertEquals(1.04f, resolveReaderFontScale(8, 1.3f), 0.001f)
        assertEquals(2f, resolveReaderFontScale(0, 2f), 0.001f)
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
}
