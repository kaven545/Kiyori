package com.kiyori.integration.imagegeneration

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.LocaleList
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import com.abrah.nightmare.DeviceProbe
import com.abrah.nightmare.R as NightmareR
import com.abrah.nightmare.embedded.GenerationLogScreen
import com.abrah.nightmare.embedded.GenerationLogStore
import com.abrah.nightmare.embedded.ImageGenerationDesign
import com.abrah.nightmare.embedded.NightmareContext
import com.abrah.nightmare.embedded.NightmareLocales
import com.abrah.nightmare.ui.DeviceSheet
import com.abrah.nightmare.ui.LoadState
import com.abrah.nightmare.ui.ShellLoad
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
class GenerationLocaleChromeTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        clearModuleLocale()
    }

    @After
    fun tearDown() {
        clearModuleLocale()
    }

    private fun clearModuleLocale() {
        runBlocking {
            NightmareLocales(app).save(LocaleList.getEmptyLocaleList())
        }
    }

    @Test
    fun independentLocaleReachesDrawerMetricsAndExport() {
        // 宿主保持中文（zh-rCN），模块独立切换到英文与俄文。
        for (lang in listOf("en", "ru")) {
            runBlocking {
                assertTrue(NightmareLocales(app).save(LocaleList.forLanguageTags(lang)).isSuccess)
            }
            val localized = NightmareContext.wrap(app)
            assertEquals(lang, localized.resources.configuration.locales[0].language)

            // 1. 抽屉三入口 + 设备指标 + 缺值本地化
            val metrics = readDeviceMetrics(app).toMap()
            val memoryKey = localized.getString(NightmareR.string.kiyori_gen_device_metric_memory)
            val tempKey = localized.getString(NightmareR.string.kiyori_gen_device_metric_battery_temp)
            val unavailable = localized.getString(NightmareR.string.kiyori_gen_device_unavailable)
            assertTrue("Expected localized metric key $memoryKey for $lang", metrics.containsKey(memoryKey))
            assertEquals(unavailable, metrics[tempKey])
        }

        // 切至俄文验证 Compose 抽屉、设备状态与日志导出四项均跟随模块语言
        runBlocking {
            assertTrue(NightmareLocales(app).save(LocaleList.forLanguageTags("ru")).isSuccess)
        }
        val ru = NightmareContext.wrap(app)
        val store = GenerationLogStore.get(app)
        runBlocking {
            store.begin("canvas", "{}", "Anima", "env")
            store.append("backend", "step 1")
            store.end("done", null)
            store.sessions()
        }

        var showDevice by mutableStateOf(false)
        var showLogs by mutableStateOf(false)
        var showDrawer by mutableStateOf(true)

        rule.setContent {
            KiyoriImageGenerationChrome.Theme(Intent().putExtra("kiyori.appearance.dark", false)) {
                Box(Modifier.fillMaxSize()) {
                    if (showDrawer) {
                        KiyoriImageGenerationChrome.Drawer(
                            open = true,
                            onClose = { showDrawer = false },
                            onModels = {},
                            onFlows = {},
                            onResults = {},
                            flowName = "Flow A",
                            flowDirty = true,
                            modelCount = 1,
                            flowCount = 2,
                            resultCount = 3,
                            onSettings = {},
                        )
                    }
                    if (showDevice) {
                        DeviceSheet(
                            caps = DeviceProbe.Caps(79, 8, true, "SM8750"),
                            onDismiss = { showDevice = false },
                            load = ShellLoad("", LoadState.IDLE, "4 GB", "12 GB"),
                        )
                    }
                    if (showLogs) {
                        GenerationLogScreen(store)
                    }
                }
            }
        }

        // 抽屉三入口跟随俄文，而非宿主中文
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_nav_models)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_nav_workflows)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_nav_results)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_drawer_unsaved)).assertIsDisplayed()

        // 设备面板显示俄文状态与未选择模型文案
        rule.runOnIdle {
            showDrawer = false
            showDevice = true
        }
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_device_info)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_device_unselected)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_device_load_idle)).assertIsDisplayed()

        // 日志导出弹窗四项全部为俄文
        rule.runOnIdle {
            showDevice = false
            showLogs = true
        }
        val exportCd = ru.getString(NightmareR.string.kiyori_gen_log_export_share)
        val loadingText = ru.getString(NightmareR.string.kiyori_gen_log_reading)
        rule.waitUntil(10_000) {
            rule.onAllNodesWithContentDescription(exportCd).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithText(loadingText).fetchSemanticsNodes().isEmpty()
        }
        rule.onNodeWithContentDescription(exportCd).performClick()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_log_export_title)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_log_export_save_md_title)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_log_export_save_jsonl_title)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_log_export_share_md_title)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_log_export_share_jsonl_title)).assertIsDisplayed()
        rule.onNodeWithText(ru.getString(NightmareR.string.kiyori_gen_log_export_close)).performClick()
    }

    @Test
    fun rtlCategoryRetainsDraft() {
        var includePerformance by mutableStateOf(true)
        val localized = NightmareContext.wrap(app)
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                KiyoriImageGenerationChrome.Theme {
                    val keys = listOf("APPEARANCE", "MODELS") +
                        if (includePerformance) listOf("PERFORMANCE", "ADVANCED") else listOf("ADVANCED")
                    val labels = keys.map { "Cat-$it" }
                    KiyoriImageGenerationChrome.SettingsCategories(labels, 0, keys) { idx ->
                        val key = keys[idx]
                        var draft by rememberSaveable(key) { mutableStateOf("") }
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            label = { Text("Draft-$key") },
                        )
                    }
                }
            }
        }

        // 进入 MODELS 写入草稿，用内联镜像返回按钮回到概览再重进，草稿保留
        rule.onNodeWithText("Cat-MODELS").performClick()
        rule.onNodeWithText("Draft-MODELS").performTextInput("rtl-saved-draft")
        val backLabel = localized.getString(NightmareR.string.kiyori_gen_settings_all_with_category, "Cat-MODELS")
        rule.onNodeWithText(backLabel).performClick()
        rule.onNodeWithText(localized.getString(NightmareR.string.kiyori_gen_settings_preferences)).assertIsDisplayed()

        rule.onNodeWithText("Cat-MODELS").performClick()
        rule.onNodeWithText("Draft-MODELS").assertTextContains("rtl-saved-draft")

        // 返回概览后进入可选分类 PERFORMANCE，再移除该可选分类，应安全退回概览不越界
        rule.onNodeWithText(backLabel).performClick()
        rule.onNodeWithText("Cat-PERFORMANCE").performClick()
        rule.onNodeWithText("Draft-PERFORMANCE").assertIsDisplayed()
        rule.runOnIdle { includePerformance = false }
        rule.onNodeWithText(localized.getString(NightmareR.string.kiyori_gen_settings_preferences)).assertIsDisplayed()
        assertFalse(includePerformance)
    }
}
