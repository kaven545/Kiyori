package com.kiyori.feature.toolbox.weather

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.feature.toolbox.weather.data.WeatherRepository
import com.kiyori.feature.toolbox.weather.ui.WeatherAppScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherUiRobolectricTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun weatherAppRendersMainCityManagerAndSettingsWithoutCrash() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        WeatherRepository.getInstance(context)

        compose.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                WeatherAppScreen(onBack = {})
            }
        }

        // 主页顶栏操作按钮可见
        compose.onNodeWithContentDescription("城市管理").assertIsDisplayed()
        compose.onNodeWithContentDescription("天气设置").assertIsDisplayed()

        // 进入城市管理页
        compose.onNodeWithContentDescription("城市管理").performClick()
        compose.onNodeWithText("城市管理").assertIsDisplayed()
        compose.onNodeWithText("热门城市快速添加").assertIsDisplayed()

        // 返回主天气页再进入设置页
        compose.onNodeWithContentDescription("返回天气").performClick()
        compose.onNodeWithContentDescription("天气设置").performClick()
        compose.onNodeWithText("天气设置与数据源").assertIsDisplayed()
        compose.onNodeWithText("和风天气官方 API（与 AI 工具共用）").assertIsDisplayed()
    }
}
