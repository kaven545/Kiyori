package com.kiyori.feature.chat.details

import android.app.Application
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ToolInvocation
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.GoalStatus
import com.kiyori.feature.chat.components.computeConversationTokenBreakdown
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.extensions.plugins.planmode.NativePlanAskCard
import com.kiyori.runtime.extensions.plugins.planmode.NativePlanModePlugin
import com.kiyori.runtime.extensions.plugins.planmode.PlanCardIdentity
import com.kiyori.runtime.extensions.plugins.planmode.PlanDispatchOutcome
import com.kiyori.runtime.extensions.plugins.planmode.PlanTodoCardState
import com.kiyori.runtime.extensions.plugins.planmode.buildPlanAskReplyMessage
import com.kiyori.runtime.extensions.plugins.planmode.extractPlanGoalAndTasks
import com.kiyori.runtime.extensions.plugins.planmode.parsePlanAskXml
import com.kiyori.runtime.extensions.plugins.planmode.parsePlanTodoXml
import com.kiyori.ui.common.markdown.XmlRenderHostContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class NativePlanModeAndChangesTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun parsePlanAskAndPlanTodoAndApproveSyncsGoalAndTasks() {
        val askXml = """
            <planask>
              <title>架构确认</title>
              <description>请选择持久化方案</description>
              <question id='q1'>
                <title>归档状态存储位置</title>
                <option id="dup">Room chats 独立字段</option>
                <option id="dup">复用 group 字符串</option>
              </question>
            </planask>
        """.trimIndent()
        val parsedAsk = parsePlanAskXml(askXml)
        assertTrue(parsedAsk.hasWrapper)
        assertTrue(parsedAsk.closed)
        assertEquals("架构确认", parsedAsk.title)
        assertEquals(1, parsedAsk.questions.size)
        assertEquals(2, parsedAsk.questions[0].options.size)
        assertNotEquals(parsedAsk.questions[0].options[0].id, parsedAsk.questions[0].options[1].id)

        val todoXml = """
            <plantodo>
            # 重构工作台与归档流程
            1. 升级 Room 至 v32 增加归档与计划模式字段
            2. 实现原生计划模式与任务追踪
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
                // 同步计划后保持用户的计划模式开关不被静默关闭
                assertTrue(repo.isPlanModeEnabled("plan-chat"))
                assertEquals("重构工作台与归档流程", snapshot.goal?.title)
                assertEquals(4, snapshot.tasks.size)
                assertEquals(1, snapshot.doneTasks)
            }
        } finally {
            db.close()
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun planAskCardOptionsAreClickableInsideCombinedClickableMessageContainer() {
        val askXml = """
            <planask>
              <title>交互确认</title>
              <description>请选择执行策略</description>
              <question id="q1">
                <title>更新范围</title>
                <option id="a">仅重构当前模块</option>
                <option id="b">联动重构相关子页面</option>
              </question>
            </planask>
        """.trimIndent()
        val parsed = parsePlanAskXml(askXml)
        var dispatched: String? = null

        compose.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(darkTheme = false)) {
                Box(
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onLongClick = {},
                    )
                ) {
                    NativePlanAskCard(
                        parsed = parsed,
                        hostContextOverride = XmlRenderHostContext(
                            runtimeSlot = "MAIN",
                            chatId = "chat-ask-1",
                            messageId = 1001L,
                        ),
                        onDispatchMessage = { msg ->
                            dispatched = msg
                            PlanDispatchOutcome.Accepted(
                                chatId = "chat-ask-1",
                                turnId = 1L,
                                submissionId = "sub-1",
                            )
                        },
                    )
                }
            }
        }

        compose.onNodeWithText("联动重构相关子页面").performClick()
        compose.onNodeWithText("提交并继续").performClick()
        compose.waitForIdle()

        assertTrue(dispatched.orEmpty().contains("联动重构相关子页面"))
    }

    @Test
    fun planCardIdentityIsolatesIdenticalCardsAcrossChatsAndClearsOnChatEviction() {
        NativePlanModePlugin.clearAllCardStateForTest()
        val cardA = PlanCardIdentity("MAIN", "chat-a", 100L, 0, "plantodo:0")
        val cardB = PlanCardIdentity("MAIN", "chat-b", 100L, 0, "plantodo:0")
        NativePlanModePlugin.putPlanCardState(
            cardA,
            contentVersion = "v1",
            state = PlanTodoCardState.Saved("chat-a", "目标", 2),
        )
        NativePlanModePlugin.putAskDraftSelection(cardA, "v1", "q1", "opt_a")
        NativePlanModePlugin.putAskDraftCustomAnswer(cardA, "v1", "不要覆盖原件")

        assertTrue(NativePlanModePlugin.getPlanCardState(cardA, "v1") is PlanTodoCardState.Saved)
        assertEquals(PlanTodoCardState.Idle, NativePlanModePlugin.getPlanCardState(cardB, "v1"))
        assertEquals(emptyMap<String, String>(), NativePlanModePlugin.getAskDraft(cardB, "v1").selections)
        assertEquals("不要覆盖原件", NativePlanModePlugin.getAskDraft(cardA, "v1").customAnswer)
        // 内容版本变化时旧草稿自动失效
        assertEquals("", NativePlanModePlugin.getAskDraft(cardA, "v2").customAnswer)

        NativePlanModePlugin.clearCachedState("chat-a")
        assertEquals(PlanTodoCardState.Idle, NativePlanModePlugin.getPlanCardState(cardA, "v1"))
        assertEquals("", NativePlanModePlugin.getAskDraft(cardA, "v1").customAnswer)
    }

    @Test
    fun planAskReplyBuilderPreservesSelectionsAndCustomNotesWhenLettingAiSuggestRemaining() {
        val askXml = """
            <planask>
              <title>策略确认</title>
              <question id="q1">
                <title>原件处理</title>
                <option id="keep">保留原件</option>
                <option id="replace">直接覆盖</option>
              </question>
              <question id="q2">
                <title>输出格式</title>
                <option id="md">Markdown</option>
                <option id="json">JSON</option>
              </question>
            </planask>
        """.trimIndent()
        val parsed = parsePlanAskXml(askXml)
        val reply = buildPlanAskReplyMessage(
            parsed = parsed,
            selections = mapOf("q1" to "keep"),
            customAnswer = "先别覆盖原件",
            letAiSuggestRemaining = true,
            english = false,
        )
        assertTrue(reply.contains("原件处理 -> 保留原件"))
        assertTrue(reply.contains("输出格式 -> 未指定，请由 AI 给出推荐建议"))
        assertTrue(reply.contains("补充说明：先别覆盖原件"))
        assertFalse(reply.contains("立刻按步骤执行"))
    }

    @Test
    fun extractPlanGoalAndTasksSkipsCodeFencesAndReportsOverflowAndSurrogateSafeTruncation() {
        val longEmojiStep = "检查边界 " + "😀".repeat(120)
        val markdown = buildString {
            appendLine("# 核对账单")
            appendLine("```markdown")
            appendLine("# 示例代码标题不应成为目标")
            appendLine("- 示例代码中的步骤不应入库")
            appendLine("1. 示例代码中的编号不应入库")
            appendLine("```")
            appendLine("1. $longEmojiStep")
            for (i in 2..42) {
                appendLine("$i. 真实步骤 $i")
            }
        }
        val doc = extractPlanGoalAndTasks(markdown)
        assertEquals("核对账单", doc.goalTitle)
        assertEquals(40, doc.tasks.size)
        assertEquals(2, doc.overflowTaskCount)
        assertTrue(doc.inCodeFenceSkippedCount >= 3)
        assertTrue(doc.truncatedFields.any { it.field == "task_title" && it.stepIndex == 1 })
        val firstTitle = doc.tasks.first().title
        assertTrue(firstTitle.length <= 200)
        assertFalse(Character.isHighSurrogate(firstTitle.last()))
    }

    @Test
    fun approvePlanUnifiedWithApplyPlanUpdateCompletesAllDonePlanAndRespectsZeroStepPolicy() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val now = System.currentTimeMillis()
            val repo = ConversationWorkspaceRepository(db)
            runBlocking {
                db.chatDao().insertChat(ChatEntity(id = "plan-uni", title = "统一规则", createdAt = now, updatedAt = now))
                val initial = repo.approvePlanToConversation(
                    chatId = "plan-uni",
                    goalTitle = "导出账单",
                    goalDetails = "v1",
                    taskDrafts = listOf(
                        ChatTaskDraft("步骤 A", ChatTaskStatus.DONE, note = "已有备注"),
                        ChatTaskDraft("步骤 B", ChatTaskStatus.DONE),
                    ),
                )
                assertEquals(GoalStatus.COMPLETED, initial.goal?.goalStatus)

                // 同目标重复采纳复用 taskId 与原备注
                val reapplied = repo.approvePlanToConversation(
                    chatId = "plan-uni",
                    goalTitle = "导出账单",
                    goalDetails = "v2",
                    taskDrafts = listOf(
                        ChatTaskDraft("步骤 A", ChatTaskStatus.DONE),
                        ChatTaskDraft("步骤 B", ChatTaskStatus.PENDING),
                    ),
                )
                assertEquals(initial.tasks[0].taskId, reapplied.tasks[0].taskId)
                assertEquals("已有备注", reapplied.tasks[0].note)
                assertEquals(GoalStatus.ACTIVE, reapplied.goal?.goalStatus)

                // 零步骤且显式清空旧步骤
                val cleared = repo.approvePlanToConversation(
                    chatId = "plan-uni",
                    goalTitle = "仅核对余额",
                    goalDetails = "",
                    taskDrafts = emptyList(),
                    clearTasksWhenEmpty = true,
                )
                assertEquals("仅核对余额", cleared.goal?.title)
                assertTrue(cleared.tasks.isEmpty())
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
    fun autonomousPlanModeDelegatesWriteToolsToStandardPermissionChecker() = runBlocking {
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
        )
        assertTrue(allowed)
        assertTrue(checkerCalled)
        assertEquals(null, errorResult)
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

    @Test
    fun goalAutoCompletesWhenAllTasksFinishAndClearPlanResetsAll() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val now = System.currentTimeMillis()
            val repo = ConversationWorkspaceRepository(db)
            runBlocking {
                db.chatDao().insertChat(ChatEntity(id = "c_goal", title = "目标测试", createdAt = now, updatedAt = now))
                repo.setGoal("c_goal", title = "交付统计面板")
                val tasks = repo.replaceTasks(
                    "c_goal",
                    listOf(
                        ChatTaskDraft("步骤 1", ChatTaskStatus.IN_PROGRESS),
                        ChatTaskDraft("步骤 2", ChatTaskStatus.PENDING),
                    ),
                )
                assertEquals(GoalStatus.ACTIVE, repo.getPlan("c_goal").goal?.goalStatus)

                // 所有任务完成后，目标自动转为 COMPLETED 且不被静默清除
                repo.updateTask(tasks[0].taskId, status = ChatTaskStatus.DONE)
                repo.updateTask(tasks[1].taskId, status = ChatTaskStatus.SKIPPED)
                val completedPlan = repo.getPlan("c_goal")
                assertTrue(completedPlan.allTasksFinished)
                assertEquals(GoalStatus.COMPLETED, completedPlan.goal?.goalStatus)
                assertEquals(2, completedPlan.tasks.size)

                // 重新打开某一步后，目标自动恢复为 ACTIVE
                repo.updateTask(tasks[1].taskId, status = ChatTaskStatus.IN_PROGRESS)
                assertEquals(GoalStatus.ACTIVE, repo.getPlan("c_goal").goal?.goalStatus)

                // 手动一键清空后，目标与任务均清零
                repo.clearPlan("c_goal")
                val empty = repo.getPlan("c_goal")
                assertEquals(null, empty.goal)
                assertTrue(empty.tasks.isEmpty())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun conversationTokenBreakdownAggregatesModulesAndToolsDescending() {
        val messages = listOf(
            ChatMessage(sender = "user", content = "帮我分析一下整个项目目录结构并重构统计页", timestamp = 1L),
            ChatMessage(
                sender = "ai",
                content = """
                    <think>先检查目录，然后读取统计页面代码。</think>
                    <tool_Ab3kX name="read_file"><param name="path">TokenUsageStatisticsScreen.kt</param></tool_Ab3kX>
                    <tool_result_Ab3kX name="read_file">${"line_content ".repeat(80)}</tool_result_Ab3kX>
                    <tool name="web_search"><param name="q">codex usage dashboard</param></tool>
                    <tool_result name="web_search">summary result</tool_result>
                    已完成详细分析与重构建议。
                """.trimIndent(),
                timestamp = 2L,
            ),
        )
        val breakdown = computeConversationTokenBreakdown(
            messages = messages,
            staticSnapshot = com.kiyori.feature.chat.components.ContextStaticPromptSnapshot(
                systemToolItems = listOf(
                    com.kiyori.feature.chat.components.ContextBreakdownItem("sys_read", "read_file", 320L),
                ),
                memoryItems = listOf(
                    com.kiyori.feature.chat.components.ContextBreakdownItem("mem_profile", "user.md", 64L),
                ),
                ruleItems = listOf(
                    com.kiyori.feature.chat.components.ContextBreakdownItem("rule_plan", "项目与目标计划", 48L),
                ),
            ),
        )
        assertEquals(2, breakdown.activeMessageCount)
        assertEquals(2, breakdown.totalToolCalls)
        assertTrue(breakdown.groups.size >= 5)
        // 验证严格按 Token 从高到低排序，且带随机后缀的 <tool_Ab3kX> / <tool_result_Ab3kX> 精准计入
        assertEquals(breakdown.groups.sortedByDescending { it.tokens }, breakdown.groups)
        assertEquals("read_file", breakdown.toolUsageItems.first().label)
        assertEquals(1, breakdown.toolUsageItems.first().callCount)
        assertTrue(breakdown.toolUsageItems.first().resultTokens > breakdown.toolUsageItems.first().callTokens)
        assertTrue(breakdown.toolUsageItems.any { it.label == "web_search" })

        // 验证存在 summary 摘要消息时仅统计摘要之后的消息，并把摘要归入记忆文件
        val withSummary = listOf(
            ChatMessage(sender = "user", content = "早期的旧消息 ".repeat(200), timestamp = 1L),
            ChatMessage(sender = "summary", content = "已压缩的上下文摘要内容", timestamp = 2L),
            ChatMessage(sender = "user", content = "压缩后的最新问题", timestamp = 3L),
        )
        val summaryBreakdown = computeConversationTokenBreakdown(withSummary)
        assertTrue(summaryBreakdown.hasActiveSummaryBoundary)
        assertEquals(1, summaryBreakdown.activeMessageCount)
        assertTrue(summaryBreakdown.groups.any {
            it.category == com.kiyori.feature.chat.components.ContextBreakdownCategory.MEMORY_FILES
        })
    }

    @Test
    fun workspaceEnvironmentNormalizesAndroidAndInfersPathsCorrectly() {
        assertEquals(null, com.kiyori.platform.storage.WorkspaceEnvironment.normalize(null))
        assertEquals(null, com.kiyori.platform.storage.WorkspaceEnvironment.normalize(""))
        assertEquals(null, com.kiyori.platform.storage.WorkspaceEnvironment.normalize("android"))
        assertEquals(null, com.kiyori.platform.storage.WorkspaceEnvironment.normalize("ANDROID"))
        assertEquals("linux", com.kiyori.platform.storage.WorkspaceEnvironment.normalize("Linux"))
        assertEquals("linux", com.kiyori.platform.storage.WorkspaceEnvironment.normalize("remote"))
        assertEquals("linux", com.kiyori.platform.storage.WorkspaceEnvironment.normalize("ssh"))
        assertEquals(
            com.kiyori.platform.storage.WorkspaceEnvironmentKind.LINUX,
            com.kiyori.platform.storage.WorkspaceEnvironment.classify("/root/project", "ssh"),
        )
        assertEquals("repo:docs", com.kiyori.platform.storage.WorkspaceEnvironment.normalize("repo:docs"))

        assertEquals(
            null,
            com.kiyori.platform.storage.WorkspaceEnvironment.inferForPath("/storage/emulated/0/Download/Kiyori/workspace/demo"),
        )
        assertEquals(
            "linux",
            com.kiyori.platform.storage.WorkspaceEnvironment.inferForPath("/workspace/my-app"),
        )
        assertEquals(
            "repo:work",
            com.kiyori.platform.storage.WorkspaceEnvironment.inferForPath("repo:work/subdir"),
        )
    }

    @Test
    fun assignChatToProjectAutoDerivesPrimaryWorkspaceWithoutOverwritingSameProjectFocus() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val repo = ConversationWorkspaceRepository(db)
                val now = 1_788_160_000_000L
                db.chatDao().insertChat(ChatEntity(id = "p-chat-1", title = "项目自动派生测试", createdAt = now, updatedAt = now))
                val project = repo.projects.createProject(
                    title = "Kiyori 多目录项目",
                    folderPaths = listOf("/storage/emulated/0/Download/Kiyori/workspace/app", "/workspace/backend"),
                )
                repo.projects.assignChatToProject("p-chat-1", project.projectId)
                val afterAssign = db.chatDao().getChatById("p-chat-1")!!
                assertEquals("/storage/emulated/0/Download/Kiyori/workspace/app", afterAssign.workspace)
                assertEquals(null, afterAssign.workspaceEnv)

                // 手动切换到同项目的第二个目录后，再次关联同一项目不覆盖当前焦点目录
                db.chatDao().updateChatWorkspace(
                    chatId = "p-chat-1",
                    workspace = "/workspace/backend",
                    workspaceEnv = "linux",
                    expectedWorkspace = afterAssign.workspace,
                    expectedEnvironment = afterAssign.workspaceEnv,
                )
                repo.projects.assignChatToProject("p-chat-1", project.projectId)
                val afterReassign = db.chatDao().getChatById("p-chat-1")!!
                assertEquals("/workspace/backend", afterReassign.workspace)
                assertEquals("linux", afterReassign.workspaceEnv)
            }
        } finally {
            db.close()
        }
    }
}
