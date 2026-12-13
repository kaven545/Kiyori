package com.kiyori.feature.toolbox

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.kiyori.app.ai.navigation.LocalAppNavigationModel
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.integration.ai.navigation.AppRouteCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

    @Test fun projectsIsAbsentByDefaultFromAiDrawerAndCanBePinnedFromToolbox() {
        val opened = mutableListOf<String>()
        val model = AppRouteCatalog.buildStatic(RuntimeEnvironment.getApplication())
        val toolbox = mutableStateOf(false)
        compose.setContent {
            KiyoriTheme(resolveKiyoriColorScheme(false)) {
                CompositionLocalProvider(LocalAppNavigationModel provides model) {
                    Surface {
                        if (toolbox.value) {
                            ToolboxPage(
                                { fail() },
                                { fail() },
                                { opened += it.entryId },
                                { fail() },
                                null,
                                active = true,
                                searching = true,
                                onSearchChange = {},
                            )
                        } else {
                            Column {
                                AiDrawerToolShortcuts(true, "main.projects", { opened += it.id }, { fail() }, { fail() })
                            }
                        }
                    }
                }
            }
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithText("记忆库").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("项目").assertDoesNotExist()
        val memory = compose.onNodeWithText("记忆库").assertIsDisplayed()

        // 用户仍可从工具箱搜索打开项目，或长按手动固定回 AI 左抽屉
        compose.runOnIdle { toolbox.value = true }
        compose.onNode(hasSetTextAction()).performTextReplacement("项目与任务")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("找到 1 个工具").fetchSemanticsNodes().isNotEmpty() }
        val result = compose.onNodeWithText("项目").assertIsDisplayed()
        result.performClick()
        compose.runOnIdle { assertEquals(listOf("main.projects"), opened) }

        result.performTouchInput { longClick() }
        compose.onNodeWithText("添加到 AI 左抽屉").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }

        compose.runOnIdle { toolbox.value = false }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("项目").fetchSemanticsNodes().isNotEmpty() }
        val project = compose.onNodeWithText("项目").assertIsDisplayed().assertIsSelected()
        assertTrue(memory.fetchSemanticsNode().boundsInRoot.bottom <= project.fetchSemanticsNode().boundsInRoot.top)

        project.performTouchInput { longClick() }
        compose.onNodeWithText("从 AI 左抽屉移除").assertIsDisplayed()
        compose.onNodeWithText("前移").assertIsEnabled()
        compose.onNodeWithText("后移").assertIsNotEnabled()
        compose.onNodeWithText("从 AI 左抽屉移除").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        project.assertDoesNotExist()
        memory.assertIsDisplayed()
    }
}
