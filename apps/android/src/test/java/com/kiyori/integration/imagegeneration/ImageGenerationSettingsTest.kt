package com.kiyori.integration.imagegeneration

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.abrah.nightmare.*
import com.abrah.nightmare.embedded.ImageGenerationDesign
import com.abrah.nightmare.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageGenerationSettingsTest {
    @get:Rule val rule = createComposeRule()

    @org.junit.Before
    @org.junit.After
    fun clearModuleLocale() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        kotlinx.coroutines.runBlocking {
            com.abrah.nightmare.embedded.NightmareLocales(app).save(android.os.LocaleList.getEmptyLocaleList())
        }
    }

    private fun settings(initial: Int = 0, dark: Boolean = false, scale: Float = 1f) {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        rule.setContent {
            KiyoriImageGenerationChrome.Theme(Intent().putExtra("kiyori.appearance.dark", dark)
                .putExtra("kiyori.appearance.scale", scale)) {
                KiyoriImageGenerationChrome.Page("设置", {}, {}) {
                    SettingsScreen(Prefs.Theme.SYSTEM, {}, initialPage = initial)
                }
            }
        }
    }

    @Test fun appearanceKeepsModuleLanguageAndAccessibleDefaultViewChoices() {
        settings()
        rule.onNodeWithText("外观").performClick()
        rule.onNodeWithText("仅更改图片生成的语言，不影响 Kiyori 主界面和其他工具。").assertIsDisplayed()
        rule.onNodeWithText("中文").assertIsDisplayed()
        rule.onAllNodes(isSelectable()).fetchSemanticsNodes().forEach {
            assertTrue("单选整行至少 48dp: ${it.boundsInRoot}", it.boundsInRoot.height >= 48f)
        }
    }

    @Test fun modelSourceDraftAndScrollSurviveCategoryReturnWithoutSaving() {
        settings()
        rule.onNodeWithText("模型").performClick()
        rule.onNodeWithText("自定义").performScrollTo().performClick()
        rule.onNodeWithText("自定义下载地址").performScrollTo().performTextInput("https://draft.example/prefix")
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.onNodeWithText("图片生成偏好").assertIsDisplayed()
        rule.onNodeWithText("模型").performClick()
        rule.onNodeWithText("自定义下载地址").assertIsDisplayed().assertTextContains("https://draft.example/prefix")
        rule.onNodeWithText("当前生效：https://huggingface.co/").performScrollTo().assertIsDisplayed()
    }

    @Test fun optionalCategoryChangesKeepTheSelectedStableCategory() {
        var performance by mutableStateOf(true)
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            KiyoriImageGenerationChrome.Page("设置", {}, {}) {
                val keys = listOf("APPEARANCE", "PROMPTS", "MODELS") +
                    (if (performance) listOf("PERFORMANCE") else emptyList()) + "ADVANCED"
                KiyoriImageGenerationChrome.SettingsCategories(keys, 0, keys) { Text("当前分类 ${keys[it]}") }
            }
        } }
        rule.onNodeWithText("ADVANCED").performClick()
        rule.onNodeWithText("当前分类 ADVANCED").assertIsDisplayed()
        rule.runOnIdle { performance = false }
        rule.onNodeWithText("当前分类 ADVANCED").assertIsDisplayed()
    }

    @Test fun removingTheOpenOptionalCategoryReturnsToOverview() {
        var performance by mutableStateOf(true)
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            KiyoriImageGenerationChrome.Page("设置", {}, {}) {
                val keys = listOf("APPEARANCE", "MODELS") + if (performance) listOf("PERFORMANCE") else emptyList()
                KiyoriImageGenerationChrome.SettingsCategories(keys, 0, keys) { Text("当前分类 ${keys[it]}") }
            }
        } }
        rule.onNodeWithText("PERFORMANCE").performClick()
        rule.runOnIdle { performance = false }
        rule.onNodeWithText("图片生成偏好").assertIsDisplayed()
    }

    @Test fun toolCategoryExistsEvenWhenOnlyAPoseModelIsAvailable() {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            ModelsScreen(emptyList(), false, null, onInstall = {}, onCancel = {}, onDelete = {}, onSelect = {},
                pose = ToolRow("Pose fixture", 100, installed = false))
        } }
        rule.onNodeWithText("工具").performClick()
        rule.onNodeWithText("Pose fixture").assertIsDisplayed()
    }

    @Test fun rotatingAnApiTokenHidesTheNewTokenEvenWhenTheOldOneWasRevealed() {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        var token by mutableStateOf("fixture-old-token")
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            KiyoriImageGenerationChrome.Page("设置", {}, {}) {
                SettingsScreen(Prefs.Theme.SYSTEM, {}, initialPage = 3,
                    api = ApiState(true, token, emptyList()))
            }
        } }
        rule.onNodeWithText("显示").performClick()
        rule.onNodeWithText("fixture-old-token").assertIsDisplayed()
        rule.runOnIdle { token = "fixture-replaced-token" }
        rule.onNodeWithText("fixture-replaced-token").assertDoesNotExist()
        rule.onNodeWithText("显示").assertIsDisplayed()
    }

    @Test fun aFailedTempScanKeepsDeletionUnavailableAndCanBeRetried() {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        var attempts = 0
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            KiyoriImageGenerationChrome.Page("设置", {}, {}) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val unavailableStorage = remember(context) {
                    object : android.content.ContextWrapper(context) {
                        override fun getExternalFilesDir(type: String?): java.io.File? {
                            attempts++
                            throw java.io.IOException("fixture unavailable storage")
                        }
                    }
                }
                CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides unavailableStorage) {
                    SettingsScreen(Prefs.Theme.SYSTEM, {}, initialPage = 3,
                        onCleanTemp = { fail("a failed scan must not offer deletion") })
                }
            }
        } }
        repeat(2) {
            rule.onNodeWithText("查找临时文件").assertIsEnabled().performClick()
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("无法扫描临时文件，请重试；未删除任何文件。").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("查找临时文件").assertIsEnabled()
        }
        rule.runOnIdle { assertEquals(2, attempts) }
    }

    @Test fun animaSearchWithNoMatchShowsOneEmptyStateAcrossBothRuntimeGroups() {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            ModelsScreen(ModelCatalog.all.filter { it.family == Family.ANIMA || it.family == Family.ANIMA_DIT }
                .map { ModelRow(it, installed = false, selected = false) }, false, null,
                onInstall = {}, onCancel = {}, onDelete = {}, onSelect = {})
        } }
        rule.onNodeWithText("Anima").performClick()
        rule.onNodeWithContentDescription("搜索模型").performTextInput("zz_no_match_in_either_runtime")
        rule.onNodeWithText("没有匹配的模型。").assertIsDisplayed()
    }

    @Test fun settingsModelsLight() { settings(initial = 2); capture("settings-models-light") }
    @Test fun settingsModelsDark() { settings(initial = 2, dark = true); capture("settings-models-dark") }
    @Test @Config(qualifiers = "zh-rCN-w1200dp-h900dp-mdpi")
    fun settingsModelsWideKeepsAReadableFormWidth() {
        settings(initial = 2)
        val options = rule.onAllNodes(isSelectable()).fetchSemanticsNodes()
        assertTrue(options.isNotEmpty())
        options.forEach { assertTrue("宽屏表单不应拉满窗口", it.boundsInRoot.width <= 840f) }
        capture("settings-models-wide")
    }
    @Test fun settingsOverviewLargeFont() { settings(scale = 1.6f); capture("settings-overview-large") }
    @Test @Config(qualifiers = "zh-rCN-w320dp-h700dp-mdpi")
    fun customSourceNarrowLargeFont() {
        settings(initial = 2, scale = 1.5f)
        rule.onNodeWithText("自定义").performScrollTo().performClick()
        rule.onNodeWithText("自定义下载地址").performScrollTo().performTextInput("https://")
        rule.onNodeWithText("保存下载源").performScrollTo().assertIsNotEnabled()
        capture("settings-source-narrow-large")
    }

    private fun capture(name: String) {
        val bitmap = rule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        val file = java.io.File("build/outputs/ui-design/image-generation/$name.png")
        requireNotNull(file.parentFile).mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
