package io.legado.app.ui.theme

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asAndroidBitmap
import io.legado.app.data.entities.rule.ExploreKind
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.embedded.*
import io.legado.app.ui.login.*
import io.legado.app.ui.book.read.*
import io.legado.app.data.repository.ReadPreferences
import io.legado.app.data.repository.AppShellSettingsRepository
import io.legado.app.data.repository.ThemeSettingsRepository
import io.legado.app.domain.gateway.AppShellSettingsGateway
import io.legado.app.domain.gateway.ThemeSettingsGateway
import io.legado.app.help.config.AppConfigStore
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlinx.coroutines.flow.MutableStateFlow
import io.legado.app.ui.widget.components.explore.ExploreKindItem
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toImmutableList
import io.legado.app.domain.model.settings.ReadStyleItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.legado.app.support.ReaderRobolectricTestRunner
import splitties.init.injectAsAppCtx
import java.io.File

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "zh-rCN-w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderRefinementPresentationTest {
    @get:Rule val compose = createComposeRule()
    private var originalSystemFontScale = 1f

    @Before fun setUp() {
        originalSystemFontScale = android.content.res.Resources.getSystem().configuration.fontScale
        val context = RuntimeEnvironment.getApplication().also { it.injectAsAppCtx() }
        AppConfigStore.init(context)
        stopKoin()
        startKoin { modules(module {
            single<AppShellSettingsGateway> { AppShellSettingsRepository() }
            single<ThemeSettingsGateway> { ThemeSettingsRepository() }
        }) }
    }

    @After fun tearDown() {
        android.content.res.Resources.getSystem().configuration.fontScale = originalSystemFontScale
        stopKoin()
    }

    private val chrome = object : ReaderChrome {
        override fun styleLegacySheet(dialog: com.google.android.material.bottomsheet.BottomSheetDialog) = Unit
        @Composable override fun NavigationBar(modifier: Modifier, content: @Composable RowScope.() -> Unit) { Row(modifier, content = content) }
        @Composable override fun RowScope.NavigationItem(selected: Boolean, onClick: () -> Unit, label: String,
            modifier: Modifier, icon: @Composable () -> Unit) { icon() }
        @Composable override fun Sheet(visible: Boolean, onDismiss: () -> Unit, gesturesEnabled: Boolean,
            content: @Composable ColumnScope.(() -> Unit) -> Unit) {
            if (visible) Column(Modifier.fillMaxSize()) { content(onDismiss) }
        }
    }

    private fun content(scale: Float = 1f, block: @Composable () -> Unit) {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        // 抽屉使用系统字号重新提供 Density，测试必须修改同一个系统配置来源。
        android.content.res.Resources.getSystem().configuration.fontScale = scale
        compose.setContent {
            CompositionLocalProvider(LocalReaderDesign provides ReaderDesign({ lightColorScheme() }, Typography(), Shapes(), chrome = chrome),
                LocalInspectionMode provides true, LocalDensity provides Density(LocalDensity.current.density, scale)) {
                AppTheme(AppUiConfiguration(), content = block)
            }
        }
    }

    private fun capture(name: String) {
        val file = File("build/outputs/ui-design/reader-refine-$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue(compose.onRoot().captureToImage().asAndroidBitmap()
            .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun discoveryKeeps48dpTouchTargetAndCentersCompactText() {
        var clicks = 0
        content {
            Column {
                repeat(6) { index ->
                    ExploreKindItem(ExploreKind(title = "分类 $index"), true, { clicks++ },
                        modifier = Modifier.testTag("kind-$index"), isMiuix = false, compact = true)
                }
            }
        }
        val row = compose.onNodeWithTag("kind-0").assertHeightIsEqualTo(48.dp).getUnclippedBoundsInRoot()
        val label = compose.onNodeWithText("分类 0", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals((row.top.value + row.bottom.value) / 2f,
            (label.top.value + label.bottom.value) / 2f, 1f)
        compose.onNodeWithTag("kind-0").performTouchInput { click(center.copy(y = 1f)) }
        compose.runOnIdle { assertEquals(1, clicks) }
        capture("discovery")
    }

    @Test fun loginHasTwoColumnsAndPreservesTextAndButtonCallbacks() {
        val events = mutableListOf<SourceLoginIntent>()
        var state by mutableStateOf(SourceLoginUiState(loading = false, title = "书源登录",
            activeSheet = SourceLoginSheet.Form, rows = persistentListOf(
                LoginRowUi.Text("name", "账号", null, LoginRowLayoutUi(), false),
                LoginRowUi.Button("one", "登录选项一", null, LoginRowLayoutUi()),
                LoginRowUi.Button("two", "登录选项二", null, LoginRowLayoutUi()),
                LoginRowUi.Button("three", "登录选项三", null, LoginRowLayoutUi()))))
        content { SourceLoginSheetHost(state, { event ->
            events += event
            if (event is SourceLoginIntent.ValueChanged) state = state.copy(values = state.values.toPersistentMap().put(event.key, event.value))
        }, {}) }
        val a = compose.onNodeWithContentDescription("登录选项一").getUnclippedBoundsInRoot()
        val b = compose.onNodeWithContentDescription("登录选项二").getUnclippedBoundsInRoot()
        val c = compose.onNodeWithContentDescription("登录选项三").getUnclippedBoundsInRoot()
        assertEquals(a.top, b.top); assertTrue(a.right < b.left); assertTrue(c.top >= a.bottom)
        compose.onNode(hasSetTextAction()).performTextInput("reader")
        compose.onNodeWithContentDescription("登录选项一").performClick()
        compose.runOnIdle {
            assertTrue(events.contains(SourceLoginIntent.ValueChanged("name", "reader")))
            assertTrue(events.contains(SourceLoginIntent.RunAction("one", false)))
        }
        capture("login")
    }

    @Test fun fixedReadingBarsReachScreenEdgesAndDismissWithoutClosingBook() {
        val events = mutableListOf<ReadBookIntent>()
        content {
            ReadBookMenuBar(ReadBookUiState(bookName = "阅读界面", chapterName = "第一章",
                menuConfig = ReadMenuConfig(readMenuIconShowText = true, bottomBarButtons =
                    listOf("catalog", "read_aloud", "setting", "theme", "more_actions")
                        .map { ReadBookButtonConfigItem(it, true) }.toImmutableList())
                ).withMenuRoute(ReadBookMenuRoute.Main),
                ReadPreferences(titleBarMode = "0"), false, events::add, {},
                seekState = remember { MutableStateFlow(ReadSeekUiState(seekMax = 10)) })
        }
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val top = compose.onNodeWithTag("reader-fixed-top").getUnclippedBoundsInRoot()
        val bottom = compose.onNodeWithTag("reader-fixed-bottom").getUnclippedBoundsInRoot()
        assertEquals(root.left, bottom.left)
        assertEquals(root.right, bottom.right)
        assertEquals(root.bottom, bottom.bottom)
        assertEquals(root.top, top.top)
        val themeLabel = compose.onNodeWithText("深浅色模式切换", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val moreLabel = compose.onNodeWithText("更多操作", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("长标签不得覆盖相邻操作", themeLabel.right <= moreLabel.left)
        assertTrue(themeLabel.bottom <= bottom.bottom)
        capture("reading")
        compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(io.legado.app.R.string.a11y_close_read_menu)).performClick()
        assertEquals(listOf(ReadBookIntent.HideMenu), events)
    }

    @Test fun themeDrawerFitsLargeTextAndReturnsToFixedMainBar() {
        var state by mutableStateOf(ReadBookUiState(styleConfig = ReadBookStyleConfig(
            styleItems = (0..11).map { ReadStyleItem(id = "theme-$it", name = "阅读样式 $it",
                bgType = 0, bgValue = "#FFFFFF", bgTypeNight = 0, bgValueNight = "#000000",
                bgTypeEInk = 0, bgValueEInk = "#FFFFFF", textColor = 0xFF000000.toInt(),
                textColorNight = 0xFFFFFFFF.toInt(), textColorEInk = 0xFF000000.toInt()) }.toImmutableList()
        )).withMenuRoute(ReadBookMenuRoute.ThemeList))
        content(scale = 1.8f) {
            ReadBookMenuBar(state, ReadPreferences(), false, { event ->
                if (event == ReadBookIntent.ReadMenuBack) state = state.withMenuBack()
            }, {}, seekState = remember { MutableStateFlow(ReadSeekUiState()) })
        }
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val grid = compose.onNode(hasScrollToIndexAction()).getUnclippedBoundsInRoot()
        assertTrue(grid.bottom - grid.top > 100.dp)
        assertTrue(grid.bottom <= root.bottom)
        compose.onNodeWithTag("reader-fixed-bottom").assertDoesNotExist()
        capture("theme-large-text")
        compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(io.legado.app.R.string.legado_md3_back)).performClick()
        compose.onNodeWithTag("reader-fixed-bottom").assertIsDisplayed()
    }
}
