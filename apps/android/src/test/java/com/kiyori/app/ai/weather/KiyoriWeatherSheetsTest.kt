package com.kiyori.app.ai.weather

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriWeatherSheetsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun weatherSettingsSheetRendersWithoutNestedScrollCrash() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repo = KiyoriWeatherRepository.getInstance(context)

        compose.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                KiyoriWeatherSettingsSheet(
                    repository = repo,
                    onDismiss = {},
                    onRequestLocationPermission = {},
                )
            }
        }

        compose.onNodeWithText("天气位置与设置").assertIsDisplayed()
        compose.onNodeWithText("定位方式").assertIsDisplayed()
        compose.onNodeWithText("热门城市直选（离线可用）").assertIsDisplayed()
    }

    @Test
    fun weatherDetailSheetRendersWithoutCrash() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repo = KiyoriWeatherRepository.getInstance(context)

        compose.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                KiyoriWeatherDetailSheet(
                    repository = repo,
                    onDismiss = {},
                    onOpenSettings = {},
                    onWeatherSearch = {},
                )
            }
        }

        compose.onNodeWithText("手动选择城市").assertIsDisplayed()
    }
}
