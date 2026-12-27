package io.legado.app.ui.widget.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.domain.model.settings.ThemeSettings
import io.legado.app.embedded.LocalReaderDesign
import io.legado.app.embedded.LocalReaderFrame
import io.legado.app.embedded.ReaderFrame
import io.legado.app.embedded.ReaderMistTokens
import io.legado.app.support.ReaderRobolectricTestRunner
import io.legado.app.ui.theme.AppTheme
import io.legado.app.ui.theme.LocalLegadoThemeColors
import io.legado.app.ui.theme.LocalTopBarBackdrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ReaderLayerPlanTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun factoriesKeepTheBackgroundAndOnlyBuildContentWhileRequested() {
        var eligible by mutableStateOf(false)
        var disabled by mutableStateOf(false)
        var revision by mutableStateOf(0)
        var observed = -1
        var layers: ReaderLayers<Any, Any>? = null
        val created = mutableListOf<String>()
        compose.setContent {
            val tick = revision
            val current = rememberReaderLayers<Any, Any>(
                plan = planReaderLayers(eligible, disabled),
                background = { remember { created += "background"; Any() } },
                content = { remember { created += "content"; Any() } },
                combine = { base, body -> remember(base, body) { created += "combined"; base to body } },
            )
            SideEffect {
                observed = tick
                layers = current
            }
        }

        fun show(live: Boolean, disableContent: Boolean, vararg expectedCreates: String): ReaderLayers<Any, Any>? {
            compose.runOnIdle {
                eligible = live
                disabled = disableContent
                revision++
            }
            return compose.runOnIdle {
                assertEquals(revision, observed)
                assertEquals(expectedCreates.toList(), created)
                created.clear()
                layers
            }
        }

        assertNull(show(false, false))
        assertNull(show(false, true))
        val backgroundOnly = checkNotNull(show(true, true, "background"))
        assertNull(backgroundOnly.content)
        assertSame(backgroundOnly.background, backgroundOnly.backdrop)
        assertSame(backgroundOnly, show(true, true))

        val both = checkNotNull(show(true, false, "content", "combined"))
        assertSame(backgroundOnly.background, both.background)
        assertNotNull(both.content)
        assertEquals(both.background to both.content, both.backdrop)
        assertSame(both, show(true, false))
        val disabledAgain = checkNotNull(show(true, true))
        assertSame(both.background, disabledAgain.backdrop)
        assertNull(disabledAgain.content)
        assertNotSame(both.content, checkNotNull(show(true, false, "content", "combined")).content)
        assertNull(show(false, false))
        val restored = checkNotNull(show(true, false, "background", "content", "combined"))
        assertNotSame(both.background, restored.background)
    }

    @Test fun bothEnginesPublishOnlyTheRequestedLayers() = checkScaffold(supported = true)

    @Test @Config(sdk = [32])
    fun unsupportedPlatformsDoNotPublishAnUnusedBackdrop() = checkScaffold(supported = false)

    private fun checkScaffold(supported: Boolean) {
        var engine by mutableStateOf("material")
        var live by mutableStateOf<Boolean?>(null)
        var disabled by mutableStateOf(true)
        var published: Backdrop? = null
        var observedEngine: String? = null
        val configuration = AppUiConfiguration(theme = ThemeSettings(topBarButtonStyle = "liquid", enableBlur = true))
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true, LocalReaderDesign provides null) {
                AppTheme(configuration, applyBackground = false) {
                    val colors = LocalLegadoThemeColors.current.copy(composeEngine = engine)
                    val frame = live?.let {
                        ReaderFrame(
                            MaterialTheme.colorScheme, MaterialTheme.shapes, MaterialTheme.typography,
                            ReaderMistTokens.light(), realtime = it,
                        )
                    }
                    CompositionLocalProvider(LocalLegadoThemeColors provides colors, LocalReaderFrame provides frame) {
                        AppScaffold(
                            disableContentSampling = disabled,
                            topBar = {
                                val source = LocalTopBarBackdrop.current
                                val actualEngine = LocalLegadoThemeColors.current.composeEngine
                                SideEffect {
                                    published = source
                                    observedEngine = actualEngine
                                }
                            },
                        ) {}
                    }
                }
            }
        }

        for (style in listOf("material", "miuix")) {
            for (realtime in listOf(null, false, true)) {
                for (disableContent in listOf(true, false, true)) {
                    compose.runOnIdle {
                        engine = style
                        live = realtime
                        disabled = disableContent
                    }
                    compose.runOnIdle {
                        assertEquals(style, observedEngine)
                        when {
                            !supported || realtime == false -> assertNull(published)
                            disableContent -> assertTrue(published is LayerBackdrop)
                            else -> {
                                assertNotNull(published)
                                assertTrue(published !is LayerBackdrop)
                            }
                        }
                    }
                }
            }
        }
    }
}
