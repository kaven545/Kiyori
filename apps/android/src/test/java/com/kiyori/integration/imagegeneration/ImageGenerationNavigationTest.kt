package com.kiyori.integration.imagegeneration

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.abrah.nightmare.Graph
import com.abrah.nightmare.MainView
import com.abrah.nightmare.canvas.CanvasScreen
import com.abrah.nightmare.canvas.CanvasState
import com.abrah.nightmare.canvas.Workflow
import com.abrah.nightmare.embedded.ImageGenerationDesign
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
class ImageGenerationNavigationTest {
    @get:Rule val rule = createComposeRule()

    @org.junit.Before
    @org.junit.After
    fun clearModuleLocale() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        kotlinx.coroutines.runBlocking {
            com.abrah.nightmare.embedded.NightmareLocales(app).save(android.os.LocaleList.getEmptyLocaleList())
        }
    }

    @Test fun allThreeManagementPagesOpenTheSameDrawerAndHomeKeepsWorkbenchIdentity() {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        var current by mutableStateOf(MainView.NODES)
        var drawer by mutableStateOf(false)
        var creations = 0
        val titles = mapOf(MainView.MODELS to "模型", MainView.FLOWS to "工作流", MainView.RESULTS to "作品")
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            remember { creations++ }
            val sidebar: @Composable () -> Unit = {
                KiyoriImageGenerationChrome.Drawer(drawer, { drawer = false }, { current = MainView.MODELS },
                    { current = MainView.FLOWS }, { current = MainView.RESULTS }, "当前草稿与参数", true, 2, 3, 4, {},
                    onHome = { current = MainView.NODES }, currentView = current)
            }
            if (current.isCanvas) {
                KiyoriImageGenerationChrome.TopBar("图片生成", { drawer = true }) {}
                sidebar()
            } else KiyoriImageGenerationChrome.Page(titles.getValue(current), { current = MainView.NODES }, sidebar,
                fixedHeader = true, onMenu = { drawer = true }) { Text("管理内容") }
        } }
        for (destination in listOf(MainView.MODELS, MainView.FLOWS, MainView.RESULTS)) {
            rule.runOnIdle { current = destination }
            rule.onNodeWithContentDescription("返回").assertDoesNotExist()
            rule.onNodeWithContentDescription("打开左抽屉").performClick()
            rule.mainClock.advanceTimeBy(600)
            rule.onNode(hasText(titles.getValue(destination)) and hasClickAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
            // 标题和首页导航文字相同；只命中可点击的单行首页入口。
            rule.onNode(hasText("图片生成") and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button)).performClick()
            rule.mainClock.advanceTimeBy(600)
            rule.runOnIdle { assertEquals(MainView.NODES, current); assertFalse(drawer); assertEquals(1, creations) }
        }
    }

    @Test fun backClosesManagementDrawerBeforeReturningToHome() {
        var drawer by mutableStateOf(false)
        var dismissed = false
        rule.setContent { KiyoriImageGenerationChrome.Theme {
            KiyoriImageGenerationChrome.Page("模型", { dismissed = true }, {
                KiyoriImageGenerationChrome.Drawer(drawer, { drawer = false }, {}, {}, {}, "草稿", false, 1, 2, 3, {},
                    currentView = MainView.MODELS)
            }, fixedHeader = true, onMenu = { drawer = true }) { Text("管理内容") }
        } }
        rule.onNodeWithContentDescription("打开左抽屉").performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.runOnIdle { assertFalse(drawer); assertFalse(dismissed) }
        rule.mainClock.advanceTimeBy(500)
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun logsUseTheRealWorkbenchHeaderAndCannotPassGesturesToTheCanvas() {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        var logs by mutableStateOf(false)
        var gestures = 0
        var menu = 0
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        val state = CanvasState(Workflow(Graph(emptyList()), emptyMap()), framePending = false)
        rule.setContent { KiyoriImageGenerationChrome.Theme(Intent()) {
            val owner = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
            SideEffect { dispatcher = owner?.onBackPressedDispatcher }
            Box(Modifier.fillMaxSize()) { CanvasScreen(state = state, types = emptyMap(), status = emptyMap(), busy = false, image = null,
                onGesture = { gestures++ }, onRun = {}, onBack = {},
                onMenu = { menu++ }, onOpenLogs = { logs = !logs }, onCloseLogs = { logs = false },
                logContent = if (logs) { { Text("诊断内容", Modifier.fillMaxSize()) } } else null) }
        } }
        rule.onNodeWithContentDescription("日志").performTouchInput { click() }
        rule.onNodeWithContentDescription("日志").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        rule.onAllNodesWithText("图片生成").assertCountEquals(1)
        rule.onNodeWithContentDescription("作品").assertDoesNotExist()
        rule.onNodeWithContentDescription("设备信息").assertDoesNotExist()
        val before = gestures
        rule.onNodeWithText("诊断内容").performTouchInput { swipeLeft() }
        rule.runOnIdle { assertEquals(before, gestures) }
        rule.onNodeWithContentDescription("打开左抽屉").performTouchInput { click() }
        rule.runOnIdle { assertEquals(1, menu) }
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/outputs/ui-design/image-generation/logs-shared-workbench.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        rule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        rule.onNodeWithText("诊断内容").assertDoesNotExist()
        rule.onNodeWithContentDescription("设备信息").assertIsDisplayed()
        rule.runOnIdle { assertFalse(logs) }
    }
}
