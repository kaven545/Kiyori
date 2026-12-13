package com.kiyori.feature.chat.details

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.platform.services.core.ChatTurnAdmissionCoordinator
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h680dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgentTaskPanelTest {
    @get:Rule val compose = createComposeRule()

    @Test fun reviewRequiresConfirmationAndLeavesAcceptanceToTheUser() {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val repo = AgentTaskRepository(db)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val controller = AgentTaskController(repo, scope, { _, _, _ -> error("no submit") }, { _, _ -> fail() },
            reviewer = { _, _, gate ->
                gate()
                calls.incrementAndGet()
                val state = com.kiyori.runtime.api.chat.enhance.SubtaskExecutionState(1).apply { restrictToReview() }
                state.stop(com.kiyori.runtime.api.chat.enhance.SubtaskExecutionState.Reason.MODEL_FINISHED,
                    finalText = "请核对来源")
                checkNotNull(state.takeOutcomeJson())
            })
        try {
            runBlocking {
                db.chatDao().insertChat(ChatEntity(id = "a", title = "test"))
                val task = repo.create("a", com.kiyori.data.agent.TaskDraft("准备文档", "核实数据", "查对表格"))
                repo.claim(task, "run")
                repo.bind(task.id, "run", "receipt", 7)
                val reply = com.ai.assistance.operit.data.model.ChatMessage("ai", "文档预览", timestamp = 7, completedAt = 8)
                db.messageDao().insertMessage(com.ai.assistance.operit.data.model.MessageEntity.fromChatMessage("a", reply, 1))
                repo.finish(task.id, "run", com.kiyori.runtime.chat.AgentTaskRun.Progress(), reply, "COMPLETED")
            }
            compose.setContent {
                KiyoriSettingsTheme { Surface(Modifier.fillMaxSize()) { AgentTaskPanel("a", controller, {}, true) } }
            }
            waitFor("委派只读审查")
            compose.onNodeWithText("委派只读审查").performScrollTo().performClick()
            compose.onNode(hasText("文档预览", substring = true) and hasAnyAncestor(isDialog()))
                .performScrollTo().assertIsDisplayed()
            assertEquals(0, calls.get())
            compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(com.ai.assistance.operit.R.string.confirm))
                .performClick()
            waitFor("请核对来源")
            compose.onNodeWithText("请核对来源").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("委派只读审查").assertDoesNotExist()
            assertEquals(1, calls.get())
            assertEquals("REVIEW", runBlocking { db.agentTaskDao().active("a")?.phase })
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test fun automaticPlanPreviewsAuthorityAndDoesNotSubmitUntilConfirmed() {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val submissions = java.util.concurrent.atomic.AtomicInteger()
        val controller = AgentTaskController(AgentTaskRepository(db), scope, { task, _, _ ->
            submissions.incrementAndGet()
            ChatTurnSubmissionResult.Busy(task.chatId, 1)
        }, { _, _ -> fail() })
        try {
            runBlocking { db.chatDao().insertChat(ChatEntity(id = "a", title = "test")) }
            compose.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                    KiyoriSettingsTheme {
                        Surface(Modifier.fillMaxSize()) { AgentTaskPanel("a", controller, {}, true) }
                    }
                }
            }
            waitFor("创建任务")
            compose.onNodeWithText("创建任务").performScrollTo().performClick()
            compose.onNodeWithText("目标").performTextInput("核对合计")
            compose.onNodeWithText("验收条件").performTextInput("核对算式后再检查说明")
            compose.onNodeWithText("下一步").assertIsEnabled().performClick()
            compose.onNodeWithText("待执行步骤，每行一步").performTextReplacement("检查说明\n6*7=42")
            compose.onNodeWithText("逐步编辑与排序").performScrollTo().performClick()
            compose.onNodeWithText("上移 · 步骤 2").performScrollTo().performClick()
            compose.onNodeWithText("逐步编辑与排序").performScrollTo().performClick()
            compose.onNodeWithText("下一步").assertIsEnabled().performClick()
            compose.onNodeWithText("有界自主执行").performScrollTo().performClick()
            compose.onNodeWithText("1. 6*7=42 · 核对算式").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("2. 检查说明 · 需要人工验收").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("下一步").assertIsEnabled().performClick()
            compose.onNodeWithText("保存").assertIsDisplayed().performClick()
            waitFor("确认并执行计划")
            compose.onNodeWithText("确认并执行计划").performScrollTo().performClick()
            compose.onNodeWithText("6*7=42 · 核对算式").performScrollTo().assertIsDisplayed()
            assertEquals(0, submissions.get())
            compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(com.ai.assistance.operit.R.string.confirm))
                .performClick()
            waitFor("对话正在处理其他请求")
            assertEquals(1, submissions.get())
        } finally {
            scope.cancel()
            db.close()
        }
    }

    private fun waitFor(text: String) {
        compose.waitUntil(timeoutMillis = 15000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w960dp-h600dp-land-mdpi")
    fun projectCanBeCreatedAndArchivedInLandscapeWithoutTakingOverOrdinaryChat() {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val controller = AgentTaskController(
            AgentTaskRepository(db), scope, { _, _, _ -> error("unexpected run") }, { _, _ -> fail() },
        )
        try {
            runBlocking { db.chatDao().insertChat(ChatEntity(id = "a", title = "项目会话")) }
            compose.setContent {
                KiyoriSettingsTheme {
                    Surface(Modifier.fillMaxSize()) {
                        ConversationDetailsScreen(
                            audit = null, events = emptyList(), messages = emptyList(), storedPayloadBytes = 0L,
                            hasOlderEvents = false, isLoadingOlderEvents = false, isGenerating = false,
                            onEditMessage = { _, _ -> error("edit") }, onLoadPayloads = { error("read") },
                            onSearchEvents = { _, _ -> error("search") }, onLoadOlderEvents = {},
                            onExport = { error("export") }, onAddAnnotation = { error("note") },
                            onClose = { fail() }, isLoading = false, loadError = null, onRetryLoading = {},
                            taskChatId = "a", taskController = controller,
                            createProjectChat = { error("unexpected creation") }, switchProjectChat = { false },
                        )
                    }
                }
            }
            compose.onNodeWithText("任务").performClick()
            waitFor("协作项目")
            compose.onNodeWithText("协作项目").performClick()
            waitFor("创建并关联当前对话")
            compose.onNodeWithText("创建并关联当前对话").performClick()
            compose.onNodeWithText("项目名称").performTextInput("阅读清单")
            compose.onNodeWithText("项目指令（可选）").performTextInput("记录作者与来源")
            compose.onNodeWithText("保存").assertIsDisplayed().performClick()
            waitFor("阅读清单")
            compose.onNodeWithContentDescription("设置").performClick()
            waitFor("归档项目")
            compose.onNodeWithText("归档项目").performScrollTo().performClick()
            compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(com.ai.assistance.operit.R.string.confirm))
                .performClick()
            waitFor("恢复项目")
            compose.onNodeWithText("新对话").assertDoesNotExist()
            compose.onNodeWithText("恢复项目").performScrollTo().performClick()
            compose.onNodeWithContentDescription("设置").performClick()
            waitFor("新对话")
            compose.onNodeWithText("对话").performClick()
            waitFor("项目会话")
            compose.onNodeWithText("项目会话").performScrollTo().assertIsDisplayed()
            val output = File("build/outputs/agent-task-qa/project-landscape.png")
            output.parentFile!!.mkdirs()
            val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
            output.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            compose.onNodeWithText("概览").performClick()
            compose.onNodeWithText("任务").performClick()
            waitFor("搜索目标或对话")
            compose.onNodeWithContentDescription("返回").performClick()
            waitFor("搜索项目名称")
            compose.onNodeWithContentDescription("返回").performClick()
            waitFor("创建任务")
            compose.onNodeWithText("协作项目 · 阅读清单").assertIsDisplayed()
            compose.onNodeWithText("协作项目 · 阅读清单").performClick()
            waitFor("阅读清单")
            compose.onNodeWithText("概览").assertIsSelected()
            compose.onNodeWithText("搜索项目名称").assertDoesNotExist()
            compose.onNodeWithContentDescription("返回").performClick()
            waitFor("协作项目 · 阅读清单")
            compose.onNodeWithText("任务").assertIsSelected()
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test fun createEditRunAndPauseAtLargeFontNeedsExplicitReconciliation() {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val slots = ChatTurnAdmissionCoordinator()
        val controller = AgentTaskController(AgentTaskRepository(db), scope, { task, run, _ ->
            val accepted = slots.tryAdmit(task.chatId) as ChatTurnSubmissionResult.Accepted
            run.beforeProvider(accepted.receipt, 61)
            accepted
        }, { chat, turn -> slots.releaseIfMatches(chat, turn, InputProcessingState.Idle) })
        try {
            runBlocking { db.chatDao().insertChat(ChatEntity(id = "a", title = "test")) }
            val scale = mutableFloatStateOf(1f)
            compose.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, scale.floatValue)) {
                    KiyoriSettingsTheme {
                        Surface(Modifier.fillMaxSize()) { AgentTaskPanel("a", controller, {}, true) }
                    }
                }
            }
            waitFor("创建任务")
            compose.onNodeWithText("创建任务").performClick()
            compose.onNodeWithText("保存").assertDoesNotExist()
            compose.onNodeWithText("下一步").assertIsNotEnabled()
            compose.onNodeWithText("目标").performTextInput("核对来源")
            compose.onNodeWithText("验收条件").performTextInput("列出每条引用")
            compose.onNodeWithText("下一步").assertIsEnabled().performClick()
            compose.onNodeWithText("下一步").assertIsEnabled().performClick()
            compose.onNodeWithText("下一步").assertIsEnabled().performClick()
            compose.onNodeWithText("保存").assertIsDisplayed().performClick()
            waitFor("等待执行")
            compose.onNodeWithText("编辑").performScrollTo().performClick()
            compose.onNodeWithText("下一步").assertIsEnabled().performClick()
            compose.onNodeWithText("待执行步骤，每行一步").performTextReplacement("核对数据\n检查引文")
            compose.onNodeWithText("下一步").assertIsEnabled().performClick()
            compose.onNodeWithText("下一步").assertIsEnabled().performClick()
            compose.onNodeWithText("保存").assertIsDisplayed().performClick()
            waitFor("核对数据")
            compose.onNodeWithText("核对数据").assertIsDisplayed()
            compose.onNodeWithText("检查引文").assertDoesNotExist()
            compose.onNodeWithText("执行计划").performScrollTo().performClick()
            compose.onAllNodesWithText("核对数据").assertCountEquals(2)
            compose.onNodeWithText("检查引文").assertExists()
            compose.onNodeWithText("执行计划").performClick()
            compose.onNodeWithText("执行当前步骤").performScrollTo().performClick()
            waitFor("执行中")
            compose.onNodeWithText("暂停").performScrollTo().performClick()
            waitFor("已暂停")
            compose.runOnIdle { scale.floatValue = 1.5f }
            compose.onNodeWithText("执行当前步骤").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("已核实结果与下一步").performTextInput("核对已保存的引用")
            compose.onNodeWithText("执行当前步骤").performScrollTo().assertIsEnabled().assertIsDisplayed()
            val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
            val output = File("build/outputs/agent-task-qa/pause-large-font.png")
            output.parentFile!!.mkdirs()
            output.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
