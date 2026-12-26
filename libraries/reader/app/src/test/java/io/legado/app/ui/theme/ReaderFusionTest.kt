package io.legado.app.ui.theme

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.legado.app.constant.ReadMenuBlurMode
import io.legado.app.data.repository.AppShellSettingsRepository
import io.legado.app.data.repository.ReadPreferences
import io.legado.app.data.repository.ThemeSettingsRepository
import io.legado.app.domain.gateway.AppShellSettingsGateway
import io.legado.app.domain.gateway.ThemeSettingsGateway
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.embedded.LocalReaderDesign
import io.legado.app.embedded.ReaderChrome
import io.legado.app.embedded.ReaderDesign
import io.legado.app.help.config.AppConfigStore
import io.legado.app.support.ReaderRobolectricTestRunner
import io.legado.app.ui.book.read.ReadBookSheet
import io.legado.app.ui.book.read.sheet.ReadStyleContent
import io.legado.app.ui.book.read.shouldCaptureReadBookCastBackdrop
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import splitties.init.injectAsAppCtx

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "zh-rCN-w320dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderFusionTest {
    @get:Rule
    val compose = createComposeRule()

    private var originalSystemFontScale = 1f

    @Before
    fun setUp() {
        originalSystemFontScale = android.content.res.Resources.getSystem().configuration.fontScale
        val context = RuntimeEnvironment.getApplication().also { it.injectAsAppCtx() }
        AppConfigStore.init(context)
        stopKoin()
        startKoin {
            modules(
                module {
                    single<AppShellSettingsGateway> { AppShellSettingsRepository() }
                    single<ThemeSettingsGateway> { ThemeSettingsRepository() }
                }
            )
        }
    }

    @After
    fun tearDown() {
        android.content.res.Resources.getSystem().configuration.fontScale = originalSystemFontScale
        stopKoin()
    }

    private val chrome = object : ReaderChrome {
        override fun styleLegacySheet(dialog: com.google.android.material.bottomsheet.BottomSheetDialog) = Unit
        @Composable
        override fun NavigationBar(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
            Row(modifier, content = content)
        }
        @Composable
        override fun RowScope.NavigationItem(
            selected: Boolean,
            onClick: () -> Unit,
            label: String,
            modifier: Modifier,
            icon: @Composable () -> Unit,
        ) {
            icon()
        }
        @Composable
        override fun Sheet(
            visible: Boolean,
            onDismiss: () -> Unit,
            gesturesEnabled: Boolean,
            content: @Composable ColumnScope.(() -> Unit) -> Unit,
        ) {
            if (visible) androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) { content(onDismiss) }
        }
    }

    @Test
    fun onlyVisibleCastOrBgmCaptures() {
        assertFalse(
            shouldCaptureReadBookCastBackdrop(
                isTopRoute = true,
                activeSheet = null,
                bottomBarBlurMode = ReadMenuBlurMode.LiquidGlass,
                effectsAllowed = true,
            )
        )
        assertFalse(
            shouldCaptureReadBookCastBackdrop(
                isTopRoute = true,
                activeSheet = ReadBookSheet.TextSelectMenuConfig,
                bottomBarBlurMode = ReadMenuBlurMode.LiquidGlass,
                effectsAllowed = true,
            )
        )
        assertTrue(
            shouldCaptureReadBookCastBackdrop(
                isTopRoute = true,
                activeSheet = ReadBookSheet.RoleCast(ordinal = 0),
                bottomBarBlurMode = ReadMenuBlurMode.LiquidGlass,
                effectsAllowed = true,
            )
        )
        assertTrue(
            shouldCaptureReadBookCastBackdrop(
                isTopRoute = true,
                activeSheet = ReadBookSheet.BgmScene(paragraphIndex = 2),
                bottomBarBlurMode = ReadMenuBlurMode.LiquidGlass,
                effectsAllowed = true,
            )
        )
        assertFalse(
            shouldCaptureReadBookCastBackdrop(
                isTopRoute = false,
                activeSheet = ReadBookSheet.RoleCast(ordinal = 0),
                bottomBarBlurMode = ReadMenuBlurMode.LiquidGlass,
                effectsAllowed = true,
            )
        )
        assertFalse(
            shouldCaptureReadBookCastBackdrop(
                isTopRoute = true,
                activeSheet = ReadBookSheet.RoleCast(ordinal = 0),
                bottomBarBlurMode = ReadMenuBlurMode.Haze,
                effectsAllowed = true,
            )
        )
        assertFalse(
            shouldCaptureReadBookCastBackdrop(
                isTopRoute = true,
                activeSheet = ReadBookSheet.BgmScene(paragraphIndex = 2),
                bottomBarBlurMode = ReadMenuBlurMode.LiquidGlass,
                effectsAllowed = false,
            )
        )
    }

    @Test
    fun readStyleTabsKeep48dpSlotAtNarrowWidthAndLargeFont() {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        android.content.res.Resources.getSystem().configuration.fontScale = 1.6f
        var openedMore = 0
        var lastPage = -1

        compose.setContent {
            CompositionLocalProvider(
                LocalReaderDesign provides ReaderDesign({ lightColorScheme() }, Typography(), Shapes(), chrome = chrome),
                LocalInspectionMode provides true,
                LocalDensity provides Density(LocalDensity.current.density, 1.6f),
            ) {
                AppTheme(AppUiConfiguration()) {
                    Box(modifier = Modifier.width(320.dp)) {
                        ReadStyleContent(
                            onOpenTypographyConfig = {},
                            onOpenInformationConfig = {},
                            onOpenPaddingConfig = {},
                            onOpenMoreConfig = { openedMore += 1 },
                            onOpenBgTextConfig = {},
                            onOpenFontSelect = {},
                            onToggleDayNight = {},
                            onPageChanged = { lastPage = it },
                            preferences = ReadPreferences(),
                            eyeProtectionEnabled = false,
                            onIntent = {},
                        )
                    }
                }
            }
        }

        val app = RuntimeEnvironment.getApplication()
        val menuLabel = app.getString(io.legado.app.R.string.read_config_menu_system)
        val moreLabel = app.getString(io.legado.app.R.string.more_setting)

        compose.onNodeWithText(menuLabel)
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, lastPage)

        compose.onNodeWithText(moreLabel)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, openedMore)
    }
}
