package com.kiyori.feature.chat.details

import android.app.Application
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ToolInvocation
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.extensions.plugins.planmode.extractPlanGoalAndTasks
import com.kiyori.runtime.extensions.plugins.planmode.parsePlanAskXml
import com.kiyori.runtime.extensions.plugins.planmode.parsePlanTodoXml
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NativePlanModeAndChangesTest {
    @Test
    fun parsePlanAskAndPlanTodoAndApproveSyncsGoalAndTasks() {
        val askXml = """
            <planask>
              <title>架构确认</title>
              <description>请选择持久化方案</description>
              <question id="q1">
                <title>归档状态存储位置</title>
                <option id="a">Room chats 独立字段</option>
                <option id="b">复用 group 字符串</option>
              </question>
            </planask>
        """.trimIndent()
        val parsedAsk = parsePlanAskXml(askXml)
        assertTrue(parsedAsk.hasWrapper)
        assertTrue(parsedAsk.closed)
        assertEquals("架构确认", parsedAsk.title)
        assertEquals(1, parsedAsk.questions.size)
        assertEquals(2, parsedAsk.questions[0].options.size)

        val todoXml = """
            <plantodo>
            # 重构工作台与归档流程
            1. 升级 Room 至 v32 增加归档与计划模式字段
            2. 实现原生只读计划模式门禁
            - [x] 核查现有源码
            - [ ] 构建变更页签与人工编辑
            </plantodo>
        """.trimIndent()
        val parsedTodo = parsePlanTodoXml(todoXml)
        assertTrue(parsedTodo.hasWrapper)
        assertTrue(parsedTodo.closed)

        val extracted = extractPlanGoalAndTasks(parsedTodo.body)
        assertEquals("重构工作台与归档流程", extracted.goalTitle)
        assertEquals(4, extracted.tasks.size)
        assertEquals(ChatTaskStatus.PENDING, extracted.tasks[0].status)
        assertEquals(ChatTaskStatus.DONE, extracted.tasks[2].status)

        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val now = System.currentTimeMillis()
            val repo = ConversationWorkspaceRepository(db)
            runBlocking {
                db.chatDao().insertChat(ChatEntity(id = "plan-chat", title = "规划对话", createdAt = now, updatedAt = now))
                assertTrue(repo.setPlanModeEnabled("plan-chat", true))
                assertTrue(repo.isPlanModeEnabled("plan-chat"))

                val snapshot = repo.approvePlanToConversation(
                    chatId = "plan-chat",
                    goalTitle = extracted.goalTitle,
                    goalDetails = extracted.goalDetails,
                    taskDrafts = extracted.tasks,
                )
                assertFalse(repo.isPlanModeEnabled("plan-chat"))
                assertEquals("重构工作台与归档流程", snapshot.goal?.title)
                assertEquals(4, snapshot.tasks.size)
                assertEquals(1, snapshot.doneTasks)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun archivingChatHidesFromProjectCountsAndRestoringBringsItBack() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val now = System.currentTimeMillis()
            val repo = ConversationWorkspaceRepository(db)
            runBlocking {
                db.chatDao().insertChat(ChatEntity(id = "c1", title = "对话1", createdAt = now, updatedAt = now))
                val project = repo.projects.createProject("测试项目", listOf("/root/repo"), linkChatId = "c1")
                assertEquals(1, repo.projects.observeProjectSummaries("").first().single().chatCount)
                assertEquals(1, repo.projects.observeAllProjectChats().first()[project.projectId]?.size)

                // 归档后：项目卡片计数与未归档成员列表排除该对话，但归属关系完整保留
                assertEquals(1, db.chatDao().updateChatArchived("c1", archived = true, archivedAt = now + 100))
                assertEquals(0, repo.projects.observeProjectSummaries("").first().single().chatCount)
                assertTrue(repo.projects.observeAllProjectChats().first()[project.projectId].isNullOrEmpty())
                assertEquals(project.projectId, repo.projects.getProjectForChatWithFolders("c1")?.project?.projectId)

                // 还原后：无损回到原项目
                assertEquals(1, db.chatDao().updateChatArchived("c1", archived = false, archivedAt = null))
                assertEquals(1, repo.projects.observeProjectSummaries("").first().single().chatCount)
                assertEquals(1, repo.projects.observeAllProjectChats().first()[project.projectId]?.size)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun planModeReadOnlyGateBlocksMutatingToolBeforeChecker() = runBlocking {
        var checkerCalled = false
        val invocation = ToolInvocation(
            tool = AITool(name = "write_file", parameters = emptyList()),
            rawText = "",
            responseLocation = IntRange.EMPTY,
        )
        val (allowed, errorResult) = ToolExecutionManager.checkInvocationPermission(
            invocation = invocation,
            checker = {
                checkerCalled = true
                true
            },
            planModeBlockedCheck = { it == "write_file" },
        )
        assertFalse(allowed)
        assertFalse(checkerCalled)
        assertTrue(errorResult?.error.orEmpty().contains("Plan Mode is active"))
    }

    @Test
    fun gitPorcelainNumstatWorktreesAndUnifiedDiffParsersWorkAccurately() {
        val numstat = mergeGitNumstats(
            parseGitNumstat("12\t3\tsrc/Main.kt\n"),
            parseGitNumstat("4\t1\tsrc/Main.kt\n20\t0\tsrc/New.kt\n"),
        )
        assertEquals(16 to 4, numstat["src/Main.kt"])
        assertEquals(20 to 0, numstat["src/New.kt"])

        val status = parseGitPorcelainStatus(
            output = " M src/Main.kt\nA  src/New.kt\n?? docs/note.md\n D old.txt\n",
            workspacePath = "/root/repo",
            numstats = numstat,
        )
        assertEquals(4, status.size)
        val main = status.first { it.relativePath == "src/Main.kt" }
        assertEquals(ChangedFileKind.MODIFIED, main.kind)
        assertEquals(16, main.addedLines)
        assertEquals(4, main.deletedLines)
        val untracked = status.first { it.relativePath == "docs/note.md" }
        assertTrue(untracked.untracked)
        assertEquals(ChangedFileKind.ADDED, untracked.kind)

        val worktrees = parseGitWorktrees(
            output = """
                worktree /root/repo
                HEAD 1234567890abcdef
                branch refs/heads/main

                worktree /root/worktrees/exp
                HEAD fedcba0987654321
                branch refs/heads/wt/exp
            """.trimIndent(),
            currentWorkspacePath = "/root/repo",
        )
        assertEquals(2, worktrees.size)
        assertTrue(worktrees[0].isCurrent)
        assertEquals("main", worktrees[0].branch)
        assertFalse(worktrees[1].isCurrent)
        assertEquals("wt/exp", worktrees[1].branch)

        val diffRows = buildUnifiedDiffRows("line1\nline2\nline3", "line1\nline2-edited\nline3\nline4")
        assertTrue(diffRows.any { it.kind == DiffLineKind.HUNK_HEADER })
        assertTrue(diffRows.any { it.kind == DiffLineKind.DELETED && it.text == "line2" })
        assertTrue(diffRows.any { it.kind == DiffLineKind.ADDED && it.text == "line2-edited" })
        assertTrue(diffRows.any { it.kind == DiffLineKind.ADDED && it.text == "line4" })
    }
}
