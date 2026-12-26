package com.kiyori.integration.imagegeneration

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.abrah.nightmare.*
import com.abrah.nightmare.embedded.*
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
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageGenerationRefinementTest {
    @get:Rule val rule = createComposeRule()
    private val specs get() = ModelCatalog.all.take(3)
    private fun rows() = specs.mapIndexed { index, spec ->
        ModelRow(spec, installed = index != 2, selected = index == 0)
    }

    @Test fun allLauncherDestinationsSuppressTheSystemSlide() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        for (settings in listOf(false, true)) {
            val intent = NightmareLauncher.intent(context, settings)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NO_ANIMATION != 0)
            assertEquals("com.abrah.nightmare.MainActivity", intent.component!!.className)
            assertEquals(settings, intent.getStringExtra("nightmare.initial_view") == "settings")
        }
    }

    @Test fun quickPickerOnlyListsInstalledModelsAndHonoursBusyStateAtTheTap() {
        var busy by mutableStateOf(false)
        val picked = mutableListOf<String>()
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            InstalledModelPicker("当前模型", rows(), busy) { picked += it.id }
        } }
        rule.onNodeWithContentDescription("切换模型").performClick()
        rule.onNodeWithText("已安装模型 · 2").assertIsDisplayed()
        rule.onNodeWithText(specs[2].label).assertDoesNotExist()
        rule.runOnIdle { busy = true }
        rule.onNodeWithText(specs[1].label).assertIsNotEnabled()
        rule.onNodeWithText("任务进行中，完成或停止后可切换").assertIsDisplayed()
        rule.runOnIdle { busy = false }
        rule.onNodeWithText(specs[1].label).performClick()
        rule.runOnIdle { assertEquals(listOf(specs[1].id), picked) }
        rule.onNodeWithText("已安装模型 · 2").assertDoesNotExist()
    }

    @Test fun emptyPickerExplainsWhereToInstallWithoutNavigatingAway() {
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            InstalledModelPicker("选择模型", emptyList(), false) { fail("empty picker cannot select") }
        } }
        rule.onNodeWithContentDescription("切换模型").performClick()
        rule.onNodeWithText("暂无已安装的模型，请从左抽屉的模型页下载或导入。").assertIsDisplayed()
    }

    @Test fun quickMenuLight() = captureModelMenu(false, 1f)
    @Test fun quickMenuDark() = captureModelMenu(true, 1f)
    @Test fun quickMenuLargeLight() = captureModelMenu(false, 2f)
    @Test fun quickMenuLargeDark() = captureModelMenu(true, 2f)

    private fun captureModelMenu(dark: Boolean, scale: Float) {
        val appearance = Intent().putExtra("kiyori.appearance.dark", dark).putExtra("kiyori.appearance.scale", scale)
        rule.setContent { KiyoriImageGenerationChrome.Theme(appearance) {
            InstalledModelPicker("Anima Base v1 Turbo", rows(), false) {}
        } }
        rule.onNodeWithContentDescription("切换模型").performClick()
        rule.onNodeWithText(specs[0].label).assertIsDisplayed()
        rule.onNodeWithText(specs[1].label).assertIsDisplayed()
        val popup = rule.onNode(isPopup()).fetchSemanticsNode().boundsInRoot
        assertTrue("菜单不能宽于当前窗口", popup.width <= 360f)
        val bitmap = rule.onNode(isPopup()).captureToImage().asAndroidBitmap()
        val file = java.io.File("build/outputs/ui-design/image-generation/model-menu-$scale-$dark.png")
        checkNotNull(file.parentFile).mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun viewPickerRetainsBothViewsAndOptionalAgentWithSelectedSemantics() {
        var view by mutableStateOf(MainView.GRAPH)
        var hideAgent by mutableStateOf(true)
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            ImageGenerationViewPicker(view, { view = it }, hideChat = hideAgent)
        } }
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val graph = context.getString(com.abrah.nightmare.R.string.nightmare_view_graph)
        rule.onNodeWithText(graph).assertIsSelected()
        val nodes = context.getString(com.abrah.nightmare.R.string.nightmare_view_nodes)
        val agent = context.getString(com.abrah.nightmare.R.string.nightmare_agent_title)
        rule.onNodeWithText(agent).assertDoesNotExist()
        rule.onNodeWithText(nodes).performClick()
        rule.runOnIdle { assertEquals(MainView.NODES, view) }
        rule.onNodeWithText(nodes).assertIsSelected()
        rule.onNodeWithText(graph).assertIsNotSelected()
        rule.runOnIdle { hideAgent = false }
        rule.onNodeWithText(agent).performClick()
        rule.runOnIdle { assertEquals(MainView.AGENT, view) }
        rule.onNodeWithText(agent).assertIsSelected()
    }

    @Test fun modelSearchAndBothFilterRowsRemainFixedWhileTheActualListScrolls() {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            KiyoriImageGenerationChrome.Page("模型", {}, {}, fixedHeader = true) {
                val caps = DeviceProbe.Caps(79, 8, true, "SM8750")
                ModelsScreen(ModelCatalog.all.map { ModelRow(it, it.buildFor(caps), installed = false, selected = false) },
                    false, null, onInstall = {}, onCancel = {}, onDelete = {}, onSelect = {})
            }
        } }
        val controls = listOf("搜索模型", "模型用途", "模型系列")
        val before = controls.map { rule.onNodeWithContentDescription(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex), useUnmergedTree = true).performScrollToIndex(6)
        controls.forEachIndexed { i, label ->
            assertEquals(label, before[i], rule.onNodeWithContentDescription(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
        }
        rule.onNodeWithContentDescription("搜索模型").performTextInput("zz_no_such_model")
        rule.onNodeWithContentDescription("清除搜索").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("搜索模型").assert(SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.EditableText, androidx.compose.ui.text.AnnotatedString("")))
    }

    @Test fun workflowLongPressOpensTheSharedActionsAndBackLeavesTheSideDrawer() {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        var open by mutableStateOf(true)
        val moves = mutableListOf<Int>()
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            KiyoriImageGenerationChrome.Drawer(open, { open = false }, {}, {}, {}, "当前画布", false,
                2, 3, 0, {}, listOf("创作甲", "创作乙", "创作丙"), {},
                onMoveWorkflow = { _, target -> moves += target })
        } }
        rule.onNodeWithText("创作乙").performTouchInput { longClick() }
        rule.mainClock.advanceTimeBy(800)
        rule.onNodeWithText("重命名").assertIsDisplayed()
        rule.onNodeWithText("置顶").performClick()
        rule.runOnIdle { assertEquals(listOf(0), moves) }
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.mainClock.advanceTimeBy(1000)
        rule.runOnIdle { assertTrue(open) }
        rule.onNodeWithText("当前画布").assertIsDisplayed()
    }

    @Test fun fixedModelFiltersStayPutWhenAnImportOrErrorAppears() {
        var error by mutableStateOf<String?>(null)
        var importing by mutableStateOf<String?>(null)
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            ModelsScreen(rows(), false, error, onInstall = {}, onCancel = {}, onDelete = {}, onSelect = {},
                importing = importing)
        } }
        val labels = listOf("搜索模型", "模型用途", "模型系列")
        val before = labels.map { rule.onNodeWithContentDescription(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        rule.runOnIdle { error = "测试导入错误"; importing = "测试模型" }
        labels.forEachIndexed { i, label ->
            assertEquals(label, before[i], rule.onNodeWithContentDescription(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
        }
    }

    @Test fun videoAndWanFamilySearchShowAnExplicitEmptyResult() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val wan = ModelRow(ModelCatalog.WAN22, installed = true, selected = false)
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            ModelsScreen(rows(), false, null, onInstall = {}, onCancel = {}, onDelete = {}, onSelect = {},
                wans = listOf(wan))
        } }
        rule.onNodeWithContentDescription("搜索模型").performTextInput("zz_no_such_model")
        val noMatch = context.getString(com.abrah.nightmare.R.string.nightmare_mb_no_match)
        rule.onNodeWithText(context.getString(com.abrah.nightmare.R.string.nightmare_video)).performScrollTo().performClick()
        rule.onNodeWithText(noMatch).assertIsDisplayed()
        // 同一查询保留到系列页，不能出现完全空白的模型列表。
        rule.onNodeWithText(pageLabel(Family.WAN), useUnmergedTree = true).performScrollTo().performClick()
        rule.onNodeWithText(noMatch).assertIsDisplayed()
    }

    @Test fun renameConflictAndDeleteFailureStayVisibleWithoutClosingTheMenu() {
        var error by mutableStateOf<String?>(null)
        var dismissed = false
        var deleted = 0
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            ImageGenerationWorkflowMenu("原名", listOf("原名", "重名"), error,
                { dismissed = true }, {}, { error = "目标名称已存在"; false }, { deleted++; error = "文件无法删除"; false }, {},
                { error = null }, { if (it.isBlank()) "名称不能为空" else null })
        } }
        expandDrawer()
        rule.onNodeWithText("重命名").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("重名")
        rule.onNodeWithText("保存名称").performClick()
        rule.onNodeWithText("目标名称已存在").assertIsDisplayed()
        rule.onNodeWithText("返回").performClick()
        rule.onNodeWithText("删除工作流").performClick()
        rule.runOnIdle { assertEquals(0, deleted) }
        rule.onNodeWithText("确认删除").performClick()
        rule.onNodeWithText("文件无法删除").assertIsDisplayed()
        rule.runOnIdle { assertFalse(dismissed); assertEquals(1, deleted) }
    }

    @Test fun previewWindowDrawsBehindSystemBarsAndRestoresTheUnderlyingPageOnBack() {
        var preview by mutableStateOf(true)
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            Text("原工作台")
            if (preview) KiyoriImageGenerationChrome.Preview({ preview = false }) { Text("全屏作品") }
        } }
        rule.onNodeWithText("全屏作品").assertIsDisplayed()
        rule.runOnIdle {
            val window = ShadowDialog.getLatestDialog().window!!
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            assertFalse(controller.isAppearanceLightStatusBars)
            assertFalse(controller.isAppearanceLightNavigationBars)
            assertFalse(window.isStatusBarContrastEnforced)
            val view = window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            assertEquals("预览黑底必须延伸至窗口顶端", android.graphics.Color.BLACK, bitmap.getPixel(view.width / 2, 1))
            bitmap.recycle()
            ShadowDialog.getLatestDialog().onBackPressed()
        }
        rule.runOnIdle { assertFalse(preview) }
        rule.onNodeWithText("原工作台").assertIsDisplayed()
    }

    private fun expandDrawer() {
        rule.mainClock.advanceTimeBy(800)
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        rule.onNodeWithContentDescription(context.getString(com.ai.assistance.operit.R.string.expand_verb) + " / " +
            context.getString(com.ai.assistance.operit.R.string.collapse_verb)).performClick()
        rule.mainClock.advanceTimeBy(800)
    }
}
