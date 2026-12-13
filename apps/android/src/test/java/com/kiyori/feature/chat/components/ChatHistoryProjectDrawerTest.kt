package com.kiyori.feature.chat.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h740dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatHistoryProjectDrawerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dualModeSwitcherAndProjectsPaneExpandSwitchAndCreateProject() {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val db =
            Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        try {
            val repo = AgentTaskRepository(db)
            runBlocking {
                db.chatDao().insertChat(ChatEntity("chat-1", "架构讨论", updatedAt = 1000L))
                db.chatDao().insertChat(ChatEntity("chat-2", "独立日常", updatedAt = 2000L))
                repo.projects.create("chat-1", "Kiyori 重构", "遵循 Material 3 规范")
            }
            var mode by mutableStateOf(HistoryDrawerMode.CHATS)
            val selectedChats = mutableListOf<String>()
            val openedProjects = mutableListOf<String>()
            compose.setContent {
                KiyoriTheme(resolveKiyoriColorScheme(false)) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            HistoryDrawerModeSwitcher(
                                mode = mode,
                                projectCount = 1,
                                pendingReviewCount = 0,
                                onModeChange = { mode = it },
                            )
                            if (mode == HistoryDrawerMode.PROJECTS) {
                                ChatHistoryProjectsPane(
                                    repository = repo,
                                    currentChatId = "chat-2",
                                    currentChatBoundToProject = false,
                                    activeStreamingChatIds = emptySet(),
                                    nowMillis = 60_000L,
                                    searchQuery = "",
                                    onSelectChat = {
                                        selectedChats += it
                                        true
                                    },
                                    onCreateProjectChat = { "created-chat" },
                                    onOpenProjectCenter = {},
                                    onOpenProjectDetails = { openedProjects += it },
                                    onOpenTaskDetails = { _, _, _ -> },
                                    onCloseDrawer = {},
                                    onNotify = {},
                                )
                            }
                        }
                    }
                }
            }
            compose.onNodeWithText("项目").assertIsDisplayed().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Kiyori 重构").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Kiyori 重构").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("架构讨论").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("架构讨论").performClick()
            compose.waitUntil(5_000) { selectedChats == listOf("chat-1") }
            assertEquals(listOf("chat-1"), selectedChats)

            // 抽屉内直接新建项目并自动归入当前对话
            compose.onNodeWithText("新建项目").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("项目名称").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("项目名称").performTextReplacement("前端优化")
            compose.onNodeWithText("创建").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("前端优化").fetchSemanticsNodes().isNotEmpty() }
            val links = runBlocking { repo.projects.chatProjectLinks().first() }
            assertTrue(links.any { it.chatId == "chat-2" && it.projectTitle == "前端优化" })
        } finally {
            db.close()
        }
    }
}
