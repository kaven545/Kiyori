package com.kiyori.feature.chat.components

import android.app.Application
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.GoalStatus
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatHistoryProjectDrawerTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun referenceRowDistinguishesTapMenuAndDragWithoutSwiping() {
        val events = mutableListOf<String>()
        val controller = ConversationDragController(1f) { events += it.chatId }
        controller.updateDropZoneBounds(Rect(0f, 500f, 360f, 640f))
        compose.setContent {
            KiyoriTheme(resolveKiyoriColorScheme(isSystemInDarkTheme())) {
                CompositionLocalProvider(LocalConversationDragController provides controller) {
                    UnifiedHistoryChatRow(
                        chatId = "ref", title = "历史对话", subtitle = "今天", isSelected = false,
                        isDragging = false, isStreaming = false, pinned = false, locked = false,
                        rowDescription = "历史对话", onClick = { events += "tap" },
                        onLongClick = { events += "menu" }, onEditSwipe = { events += "edit" },
                        onDeleteSwipe = { events += "delete" }, onMoreClick = {},
                    )
                }
            }
        }
        val row = compose.onNodeWithText("历史对话")
        row.performTouchInput { click() }
        compose.waitForIdle()
        row.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(700L)
        row.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("tap", "menu"), events)
        row.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(700L)
        row.performTouchInput {
            moveBy(Offset(50f, 0f))
            moveBy(Offset(50f, 0f))
            moveBy(Offset(0f, 420f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("tap", "menu", "ref"), events)
        assertNull(controller.activePayload)
    }

    @Test
    fun referenceDropZoneUsesDensityAndCancellationNeverAttaches() {
        val drops = mutableListOf<String>()
        val controller = ConversationDragController(3f) { drops += it.chatId }
        val payload = DraggedConversationPayload("source", "Title")
        controller.updateDropZoneBounds(Rect(0f, 1200f, 1080f, 1500f))
        controller.startDrag(payload, Offset(100f, 839f))
        assertTrue(!controller.isOverDropZone)
        assertTrue(controller.updatePosition(Offset(100f, 840f)))
        controller.cancelDrag()
        assertTrue(!controller.finishDrag())
        assertTrue(drops.isEmpty())
        controller.startDrag(payload, Offset(100f, 1000f))
        controller.updatePosition(Offset(100f, 500f))
        assertTrue(!controller.finishDrag())
        assertTrue(drops.isEmpty())
    }

    @Test
    fun modeSwitcherCreateProjectWithMultipleFoldersAndManageProjectChats() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val now = System.currentTimeMillis()
            val repo = ConversationWorkspaceRepository(db)
            runBlocking {
                db.chatDao().insertChat(ChatEntity(id = "c1", title = "现有对话", createdAt = now, updatedAt = now))
            }

            var mode by mutableStateOf(HistoryDrawerMode.RECENT)
            val createdProjectChats = mutableListOf<String>()
            val deletedChats = mutableListOf<String>()
            val deletedProjects = mutableListOf<Pair<String, Boolean>>()
            val selectedChats = mutableListOf<String>()

            compose.setContent {
                KiyoriTheme(resolveKiyoriColorScheme(isSystemInDarkTheme())) {
                    if (mode == HistoryDrawerMode.RECENT) {
                        HistoryDrawerModeSwitcher(
                            mode = mode,
                            projectCount = 0,
                            archivedCount = 1,
                            onModeChange = { mode = it },
                        )
                    } else {
                        ChatHistoryProjectsPane(
                            repository = repo,
                            currentChatId = "c1",
                            currentChatWorkspace = null,
                            currentChatBoundToProject = false,
                            activeStreamingChatIds = emptySet(),
                            planBadgesByChatId = emptyMap(),
                            nowMillis = now,
                            searchQuery = "",
                            onSelectChat = {
                                selectedChats += it
                                true
                            },
                            onCreateProjectChat = { pid ->
                                val newId = "chat-in-$pid"
                                db.chatDao().insertChat(ChatEntity(id = newId, title = "新项目对话", createdAt = now + 5, updatedAt = now + 5))
                                repo.projects.assignChatToProject(newId, pid)
                                createdProjectChats += pid
                                newId
                            },
                            onDeleteChat = { cid ->
                                db.chatDao().deleteChat(cid)
                                deletedChats += cid
                                true
                            },
                            onDeleteProject = { pid, delChats ->
                                repo.projects.deleteProject(pid, delChats)
                                deletedProjects += (pid to delChats)
                                true
                            },
                            onCloseDrawer = {},
                            onNotify = {},
                        )
                    }
                }
            }

            // 1. 验证三段切换（最近 / 项目 / 归档）并切换到项目模式
            compose.onNodeWithText("最近").assertIsDisplayed()
            compose.onNodeWithText("归档").assertIsDisplayed()
            compose.onNodeWithText("项目").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("还没有项目").assertIsDisplayed()

            // 2. 新建项目并绑定 2 个文件夹绝对路径
            compose.onAllNodesWithText("新建项目")[0].performClick()
            compose.waitForIdle()
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextInput("Kiyori 主仓")
            fields[1].performTextInput("/storage/emulated/0/Kiyori")
            compose.onNodeWithText("添加").performClick()
            compose.waitForIdle()
            fields[1].performTextInput("/root/kiyori-tools")
            compose.onNodeWithText("添加").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("创建").performScrollTo().assertIsEnabled().performClick()

            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Kiyori 主仓").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Kiyori 主仓").assertIsDisplayed()
            compose.onNodeWithText("/storage/emulated/0/Kiyori").assertIsDisplayed()
            compose.onNodeWithText("/root/kiyori-tools").assertIsDisplayed()

            // 3. 在该项目下新建对话
            compose.onNodeWithContentDescription("在「Kiyori 主仓」下新建对话").performClick()
            compose.waitUntil(5_000) { createdProjectChats.size == 1 }
            compose.onNodeWithText("新项目对话").assertIsDisplayed()

            // 4. 删除项目（默认保留对话）
            compose.onNodeWithContentDescription("更多项目操作：Kiyori 主仓").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("删除项目").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("删除").performClick()

            compose.waitUntil(5_000) { deletedProjects.size == 1 }
            assertEquals(false, deletedProjects.single().second)
            runBlocking {
                assertTrue(repo.projects.observeAllProjects().first().isEmpty())
                assertNull(repo.projects.observeProjectForChat("c1").first())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun fullPlanKeepsMessagePositionAndChangingChatClosesTheDrawer() {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repo = ConversationWorkspaceRepository(db)
            var chatId by mutableStateOf("short")
            val limit = com.kiyori.data.agent.MAX_TASKS_PER_CHAT
            runBlocking {
                for (id in listOf("short", "long")) {
                    db.chatDao().insertChat(ChatEntity(id = id, title = id, createdAt = 1L, updatedAt = 1L))
                }
                repo.replaceTasks("short", listOf(ChatTaskDraft("短计划", ChatTaskStatus.IN_PROGRESS)))
                repo.replaceTasks("long", List(limit) { index ->
                    if (index == limit - 1) ChatTaskDraft("最后一步", ChatTaskStatus.IN_PROGRESS)
                    else ChatTaskDraft("已完成第 ${index + 1} 步", ChatTaskStatus.DONE)
                })
            }
            compose.setContent {
                KiyoriTheme(resolveKiyoriColorScheme(isSystemInDarkTheme())) {
                    androidx.compose.foundation.layout.Column {
                        ChatPlanProgressCapsule(chatId, repo, onOpenWorkbench = { error("意外打开工作台") })
                        androidx.compose.material3.Text("消息起点")
                    }
                }
            }
            fun messageTop(headline: String): Float {
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithText(headline).fetchSemanticsNodes().isNotEmpty()
                }
                compose.waitForIdle()
                return compose.onNodeWithText("消息起点").fetchSemanticsNode().boundsInRoot.top
            }
            val start = messageTop("短计划")
            compose.runOnIdle { chatId = "long" }
            assertEquals(start, messageTop("最后一步"), 0.5f)
            compose.onNodeWithText("最后一步").performClick()
            compose.onNodeWithText("打开工作台").assertIsDisplayed()
            compose.runOnIdle { chatId = "short" }
            assertEquals(start, messageTop("短计划"), 0.5f)
            compose.onNodeWithText("最后一步").assertDoesNotExist()
            compose.onNodeWithText("打开工作台").assertDoesNotExist()
        } finally {
            db.close()
        }
    }

    @Test
    fun progressCapsuleDisplaysGoalAndAiTasksAndAllowsToggleAndWorkbenchOpen() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val now = System.currentTimeMillis()
            val repo = ConversationWorkspaceRepository(db)
            runBlocking {
                db.chatDao().insertChat(ChatEntity(id = "c1", title = "开发会话", createdAt = now, updatedAt = now))
                repo.setGoal("c1", "完成进度条胶囊", "", GoalStatus.ACTIVE)
                repo.replaceTasks(
                    "c1",
                    listOf(
                        ChatTaskDraft("数据层迁移", ChatTaskStatus.DONE),
                        ChatTaskDraft("胶囊交互打磨", ChatTaskStatus.IN_PROGRESS),
                    ),
                )
            }

            var openedWorkbench = 0
            compose.setContent {
                KiyoriTheme(resolveKiyoriColorScheme(isSystemInDarkTheme())) {
                    ChatPlanProgressCapsule(
                        chatId = "c1",
                        repository = repo,
                        onOpenWorkbench = { openedWorkbench++ },
                    )
                }
            }

            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("胶囊交互打磨").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("进行中 1/2").assertIsDisplayed()
            compose.onNodeWithText("完成进度条胶囊").assertDoesNotExist()
            compose.onNodeWithText("打开工作台").assertDoesNotExist()
            compose.onNodeWithText("胶囊交互打磨").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("完成进度条胶囊").assertIsDisplayed()
            compose.onNodeWithText("数据层迁移").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("打开工作台").performClick()
            assertEquals(1, openedWorkbench)
        } finally {
            db.close()
        }
    }
}
