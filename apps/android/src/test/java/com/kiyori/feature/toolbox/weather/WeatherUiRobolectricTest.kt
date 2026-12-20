package com.kiyori.feature.toolbox.weather

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.feature.toolbox.weather.data.WeatherRepository
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.HourlyForecastItem
import com.kiyori.feature.toolbox.weather.domain.MinutelyPoint
import com.kiyori.feature.toolbox.weather.domain.MinutelyPrecipitation
import com.kiyori.feature.toolbox.weather.domain.TemperatureUnit
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WindSpeedUnit
import com.kiyori.feature.toolbox.weather.ui.DailyForecastCard
import com.kiyori.feature.toolbox.weather.ui.HourlyForecastChartCard
import com.kiyori.feature.toolbox.weather.ui.MinutelyPrecipitationCard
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

    @Test
    fun hourlyChartSeparatesUnknownFromZeroAndExposesSelectedHour() {
        val first = HourlyForecastItem("2026-12-31T23:00", 3.0, condition = WeatherCondition.CLEAR)
        val second = first.copy(timeIso = "2027-01-01T00:00", precipProbabilityPercent = 0)
        compose.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                HourlyForecastChartCard(
                    hourly = listOf(first, second),
                    observedTimeIso = "2027-01-01T00:20",
                    temperatureUnit = TemperatureUnit.CELSIUS,
                    windSpeedUnit = WindSpeedUnit.KMH,
                )
            }
        }
        compose.onNodeWithText("23:00").assertIsDisplayed()
        compose.onNodeWithText("降水").performClick()
        compose.onNodeWithText("降水").assertIsSelected()
        compose.onNodeWithText("--").assertIsDisplayed()
        compose.onNodeWithText("0%").assertIsDisplayed()
        compose.onNodeWithText("现在").performClick()
        compose.onNodeWithText("现在").assertIsSelected()
    }

    @Test
    fun dailyForecastStartingTomorrowDoesNotMarkFirstRowAsToday() {
        val tomorrow = DailyForecastItem("2027-01-01", WeatherCondition.CLEAR, tempMaxC = 7.0, tempMinC = 2.0)
        compose.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                DailyForecastCard(
                    daily = listOf(tomorrow),
                    observedTimeIso = "2026-12-31T23:50+08:00",
                    currentTempC = 6.0,
                    temperatureUnit = TemperatureUnit.CELSIUS,
                    windSpeedUnit = WindSpeedUnit.KMH,
                )
            }
        }
        compose.onNodeWithText("明天").assertIsDisplayed()
        compose.onNodeWithText("今天").assertDoesNotExist()
    }

    @Test
    fun sparseMinuteChartExposesRealRangeAndPeakForScreenReaders() {
        val forecast = MinutelyPrecipitation(
            summary = "部分时段有雨",
            points = listOf(
                MinutelyPoint("2026-12-31T23:55+08:00", 0.0),
                MinutelyPoint("2027-01-01T00:15+08:00", 1.3),
            ),
        )
        compose.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                MinutelyPrecipitationCard(forecast)
            }
        }
        compose.onNodeWithText("跨度 20 分钟").assertIsDisplayed()
        compose.onNodeWithText("2 小时").assertDoesNotExist()
        compose.onNodeWithContentDescription(
            "分钟降水，23:55 至 00:15，共 20 分钟，2 个预报点，峰值 00:15 · 1.3 mm/h",
        ).assertIsDisplayed()
    }
}
