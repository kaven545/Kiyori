package com.kiyori.feature.toolbox

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.kiyori.app.ai.navigation.LocalAppNavigationModel
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.integration.ai.navigation.AppRouteCatalog
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h760dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProjectShortcutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun projectPrecedesMemoryAndLongPressOpensOnlyTheSharedShortcutSheet() {
        val opened = mutableListOf<String>()
        val model = AppRouteCatalog.buildStatic(RuntimeEnvironment.getApplication())
        val toolbox = mutableStateOf(false)
        compose.setContent {
            KiyoriTheme(resolveKiyoriColorScheme(false)) {
                CompositionLocalProvider(LocalAppNavigationModel provides model) {
                    Surface {
                        if (toolbox.value) {
                            ToolboxPage({ fail() }, { fail() }, { opened += it.entryId }, { fail() },
                                null, active = true, searching = true, onSearchChange = {})
                        } else Column {
                            AiDrawerToolShortcuts(true, "main.projects", { opened += it.id }, { fail() }, { fail() })
                        }
                    }
                }
            }
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithText("项目").fetchSemanticsNodes().isNotEmpty() }
        val project = compose.onNodeWithText("项目").assertIsDisplayed().assertIsSelected()
        val memory = compose.onNodeWithText("记忆库").assertIsDisplayed()
        assertTrue(project.fetchSemanticsNode().boundsInRoot.bottom <= memory.fetchSemanticsNode().boundsInRoot.top)
        project.performTouchInput { longClick() }
        compose.onNodeWithText("从 AI 左抽屉移除").assertIsDisplayed()
        compose.onNodeWithText("置顶").assertIsNotEnabled()
        compose.onNodeWithText("后移").assertIsEnabled()
        compose.onNodeWithText("设置颜色").assertIsEnabled()
        assertTrue(opened.isEmpty())
        val bitmap = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        val file = File("build/outputs/agent-task-qa/project-shortcut.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        compose.onNodeWithText("打开工具").performClick()
        compose.waitUntil(5_000) { opened.isNotEmpty() }
        compose.onNodeWithText("从 AI 左抽屉移除").assertDoesNotExist()
        assertEquals(listOf("main.projects"), opened)
        project.performClick()
        compose.runOnIdle { assertEquals(listOf("main.projects", "main.projects"), opened) }
        fun choose(label: String) {
            project.performTouchInput { longClick() }
            compose.onNodeWithText(label).assertIsEnabled().performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        }
        choose("后移")
        assertTrue(memory.fetchSemanticsNode().boundsInRoot.bottom <= project.fetchSemanticsNode().boundsInRoot.top)
        choose("从 AI 左抽屉移除")
        project.assertDoesNotExist()
        memory.assertIsDisplayed()
        compose.runOnIdle { toolbox.value = true }
        compose.onNode(hasSetTextAction()).performTextReplacement("项目与任务")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("找到 1 个工具").fetchSemanticsNodes().isNotEmpty() }
        val result = compose.onNodeWithText("项目").assertIsDisplayed()
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        File(file.parentFile, "project-toolbox.png").outputStream().use {
            assertTrue(screen.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
        result.performClick()
        compose.runOnIdle { assertEquals(List(3) { "main.projects" }, opened) }
        result.performTouchInput { longClick() }
        compose.onNodeWithText("添加到 AI 左抽屉").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.runOnIdle { toolbox.value = false }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("项目").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(memory.fetchSemanticsNode().boundsInRoot.bottom <= project.fetchSemanticsNode().boundsInRoot.top)
        assertEquals(3, opened.size)
    }
}
