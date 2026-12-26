package com.kiyori.integration.imagegeneration

import android.app.Application
import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.kiyori.design.theme.resolveKiyoriColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class ImageGenerationOverlayTest {
    @get:Rule val rule = createComposeRule()
    @org.junit.Before fun installHostChrome() {
        com.abrah.nightmare.embedded.ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        clearModuleLocale()
    }

    @org.junit.After fun clearModuleLocale() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        kotlinx.coroutines.runBlocking {
            com.abrah.nightmare.embedded.NightmareLocales(app).save(android.os.LocaleList.getEmptyLocaleList())
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
    fun deviceDrawerShowsItsContentAndHasAnAnimatedClose() {
        var open by mutableStateOf(true)
        var appearance by mutableStateOf(Intent().putExtra("kiyori.appearance.dark", false))
        rule.setContent {
            KiyoriImageGenerationChrome.Theme(intent = appearance) {
                Text("工作台背景")
                if (open) com.abrah.nightmare.ui.DeviceSheet(
                    com.abrah.nightmare.DeviceProbe.Caps(79, 8, true, "SM8750"), { open = false },
                    com.abrah.nightmare.ui.ShellLoad("Anima Base v1 Turbo", com.abrah.nightmare.ui.LoadState.IDLE, "4.6 GB", "15.9 GB"))
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("设备信息").assertIsDisplayed()
        rule.onNodeWithText("Anima Base v1 Turbo").assertIsDisplayed()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("系统可用 / 总内存").fetchSemanticsNodes().isNotEmpty() }
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val handle = context.getString(com.ai.assistance.operit.R.string.expand_verb) + " / " +
            context.getString(com.ai.assistance.operit.R.string.collapse_verb)
        rule.onNodeWithContentDescription(handle).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        for (dark in listOf(false, true)) for (scale in listOf(1f, 2f)) {
            rule.runOnIdle { appearance = Intent().putExtra("kiyori.appearance.dark", dark).putExtra("kiyori.appearance.scale", scale) }
            rule.mainClock.advanceTimeBy(500)
            rule.onNodeWithText("Anima Base v1 Turbo").assertIsDisplayed()
            rule.runOnIdle {
            val target = ShadowDialog.getLatestDialog().window!!.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(target.width, target.height, android.graphics.Bitmap.Config.ARGB_8888)
            target.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/outputs/ui-design/image-generation/device-panel-$scale-$dark.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            }
        }
        rule.onNodeWithContentDescription("关闭设备信息").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { assertFalse(open) }
    }

    @Test fun fullPagePreservesWorkbenchAndBackClosesTheDrawerBeforeThePage() {
        var page by mutableStateOf(false)
        var drawer by mutableStateOf(false)
        var creations = 0
        rule.setContent {
            KiyoriImageGenerationChrome.Theme {
                androidx.compose.runtime.remember { creations++ }
                Text("原工作台")
                if (page) KiyoriImageGenerationChrome.Page("模型", { page = false }, {
                    KiyoriImageGenerationChrome.Drawer(drawer, { drawer = false }, {}, {}, {},
                        "保留的工作流", false, 2, 3, 4, {})
                }) { Text("模型独立页") }
            }
        }
        rule.runOnIdle { page = true; drawer = true }
        rule.onNodeWithText("保留的工作流").assertIsDisplayed()
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.runOnIdle { assertFalse(drawer); assertTrue(page); assertEquals(1, creations) }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("模型独立页").assertIsDisplayed()
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.runOnIdle { assertFalse(page); assertEquals(1, creations) }
        rule.onNodeWithText("原工作台").assertIsDisplayed()
    }

    @Test fun childBackHandlerConsumesWindowBackBeforeClosingTheFullPage() {
        var open by mutableStateOf(true)
        var detail by mutableStateOf(true)
        rule.setContent {
            KiyoriImageGenerationChrome.Theme {
                if (open) KiyoriImageGenerationChrome.Page("模型", { open = false }, {}, fixedHeader = true) {
                    androidx.activity.compose.BackHandler(enabled = detail) { detail = false }
                    Text(if (detail) "模型分类详情" else "模型分类首页")
                }
            }
        }
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.runOnIdle { assertFalse(detail); assertTrue(open) }
        rule.onNodeWithText("模型分类首页").assertIsDisplayed()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.runOnIdle { assertFalse(open) }
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
    fun libraryHeadersStayInOneRowWhileTheirListsScrollAndKeepImportState() {
        var tab by mutableStateOf(com.abrah.nightmare.ui.LibraryTab.MODELS)
        var busy by mutableStateOf(false)
        val imports = mutableListOf<com.abrah.nightmare.ui.LibraryTab>()
        rule.setContent {
            KiyoriImageGenerationChrome.Theme {
                KiyoriImageGenerationChrome.Page(androidx.compose.ui.res.stringResource(tab.labelRes), {}, {},
                    fixedHeader = true, headerAction = {
                        if (tab != com.abrah.nightmare.ui.LibraryTab.RESULTS) com.abrah.nightmare.ui.ImportButton(!busy,
                            description = if (tab == com.abrah.nightmare.ui.LibraryTab.FLOWS) "导入工作流" else "导入模型") { imports += tab }
                    }) {
                    androidx.compose.runtime.key(tab) {
                        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().testTag("management-list")) {
                            items(100) { Text("内容 $it", Modifier.fillParentMaxWidth()) }
                        }
                    }
                }
            }
        }
        for ((destination, title) in listOf(com.abrah.nightmare.ui.LibraryTab.MODELS to "模型",
            com.abrah.nightmare.ui.LibraryTab.FLOWS to "工作流", com.abrah.nightmare.ui.LibraryTab.RESULTS to "作品")) {
            rule.runOnIdle { tab = destination; busy = false }
            val add = if (destination == com.abrah.nightmare.ui.LibraryTab.FLOWS) "导入工作流" else "导入模型"
            val before = rule.onNodeWithText(title).fetchSemanticsNode().boundsInRoot
            if (destination != com.abrah.nightmare.ui.LibraryTab.RESULTS) {
                val button = rule.onNode(hasClickAction() and hasAnyDescendant(hasContentDescription(add)), useUnmergedTree = true)
                val action = button.fetchSemanticsNode().boundsInRoot
                assertTrue("标题和加号必须在同一行", kotlin.math.abs(before.center.y - action.center.y) < 1f)
                assertTrue("加号位于标题右侧", action.left > before.right)
                assertTrue("触控宽度", action.width >= 48f)
                assertTrue("触控高度", action.height >= 48f)
                button.performClick()
                rule.runOnIdle { assertEquals(destination, imports.last()); busy = true }
                button.assertIsNotEnabled()
            } else rule.onNodeWithContentDescription(add).assertDoesNotExist()
            rule.onNodeWithTag("management-list").performScrollToIndex(50)
            assertEquals("滚动不能移动或缩小标题", before, rule.onNodeWithText(title).fetchSemanticsNode().boundsInRoot)
            rule.onNodeWithContentDescription("返回").assertIsDisplayed()
        }
    }

    @Test fun settingsCategoryReturnsToItsOverviewBeforeLeavingSettings() {
        var page by mutableStateOf(true)
        rule.setContent {
            KiyoriImageGenerationChrome.Theme {
                if (page) KiyoriImageGenerationChrome.Page("设置", { page = false }, {}) {
                    KiyoriImageGenerationChrome.SettingsCategories(listOf("界面", "提示词", "模型", "性能", "高级"), 0) {
                        Text("分类内容 $it")
                    }
                }
            }
        }
        rule.onNodeWithText("提示词").performClick()
        rule.onNodeWithText("分类内容 1").assertIsDisplayed()
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.onNodeWithText("图片生成偏好").assertIsDisplayed()
        rule.runOnIdle { assertTrue(page) }
        rule.onNodeWithText("高级").performClick()
        rule.onNodeWithText("分类内容 4").assertIsDisplayed()
        // 顶栏 Back 和系统 Back 应有相同层级。
        rule.onNodeWithContentDescription("返回").performClick()
        rule.onNodeWithText("图片生成偏好").assertIsDisplayed()
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.runOnIdle { assertFalse(page) }
    }

    @Test fun deviceReadingsDistinguishUnavailableBatteryDataFromZeroAndChipTemperature() {
        val context = com.abrah.nightmare.embedded.NightmareContext.wrap(org.robolectric.RuntimeEnvironment.getApplication())
        val rows = readDeviceMetrics(context).toMap()
        assertTrue(rows.containsKey(context.getString(com.abrah.nightmare.R.string.kiyori_gen_device_metric_memory)))
        assertTrue(rows.containsKey(context.getString(com.abrah.nightmare.R.string.kiyori_gen_device_metric_pss)))
        assertEquals(
            context.getString(com.abrah.nightmare.R.string.kiyori_gen_device_unavailable),
            rows[context.getString(com.abrah.nightmare.R.string.kiyori_gen_device_metric_battery_temp)],
        )
        assertFalse(rows.containsKey(context.getString(com.abrah.nightmare.R.string.kiyori_gen_device_temp_cpu)))
        assertTrue(rows.containsKey(context.getString(com.abrah.nightmare.R.string.kiyori_gen_device_metric_thermal)))
    }

    @Test fun dialogBackClosesNavigationBeforeDismissingItsUnderlyingSheet() {
        var drawer by mutableStateOf(true)
        var sheet by mutableStateOf(true)
        rule.setContent {
            KiyoriImageGenerationChrome.Theme {
                if (sheet) KiyoriImageGenerationChrome.Sheet(
                    onDismiss = { sheet = false },
                    overlay = {
                        KiyoriImageGenerationChrome.Drawer(drawer, { drawer = false }, {}, {}, {},
                            "测试工作流", false, 1, 2, 3, {})
                    }, onMenu = { drawer = true },
                ) { Text("底部面板内容") }
            }
        }
        rule.onNodeWithText("测试工作流").assertIsDisplayed()
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.runOnIdle { assertFalse(drawer); assertTrue(sheet) }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("测试工作流").assertDoesNotExist()
        rule.onNodeWithText("底部面板内容").assertIsDisplayed()
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.mainClock.advanceTimeBy(1000)
        rule.runOnIdle { assertFalse(sheet) }
    }

    @Test fun newLaunchAppearanceUpdatesThemeWithoutReplacingWorkbenchState() {
        var launch by mutableStateOf(Intent().putExtra("kiyori.appearance.dark", false))
        var background: Color? = null
        var creations = 0
        rule.setContent {
            KiyoriImageGenerationChrome.Theme(intent = launch) {
                androidx.compose.runtime.remember { creations++ }
                val color = MaterialTheme.colorScheme.background
                androidx.compose.runtime.SideEffect { background = color }
                Text("工作台")
            }
        }
        rule.runOnIdle { assertEquals(resolveKiyoriColorScheme(false).background, background) }
        rule.runOnIdle { launch = Intent().putExtra("kiyori.appearance.dark", true) }
        rule.runOnIdle { assertEquals(resolveKiyoriColorScheme(true).background, background); assertEquals(1, creations) }
    }
}
