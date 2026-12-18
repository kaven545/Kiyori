package com.kiyori.data.agent

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.runtime.tools.builtin.standard.ConversationPlanTools
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 验证 Room v31 新领域模型：
 * - 项目绑定 1..N 个文件夹绝对路径、编辑、删除（保留对话 vs 删除未锁定对话、绝不删磁盘文件）
 * - 每个对话至多绑定 1 个 Goal（Codex Goal）
 * - 每个对话 0..N 个 AI 规划任务（Antigravity Steps），支持替换保留稳定 ID、追加、单项状态更新与显式目标终态锁定
 * - 系统提示词上下文构建与 Room 30 -> 31 迁移保留历史项目与路径回填
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class AgentProjectTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun fixture(action: suspend (AppDatabase, ConversationWorkspaceRepository) -> Unit) = runBlocking {
        val context: Context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val now = System.currentTimeMillis()
            db.chatDao().insertChat(ChatEntity(id = "chat-a", title = "日常对话 A", createdAt = now, updatedAt = now))
            db.chatDao().insertChat(
                ChatEntity(
                    id = "chat-b",
                    title = "开发对话 B",
                    createdAt = now,
                    updatedAt = now + 10,
                    workspace = "/storage/emulated/0/Work/Kiyori",
                    workspaceEnv = "android",
                )
            )
            db.chatDao().insertChat(
                ChatEntity(
                    id = "chat-locked",
                    title = "锁定对话",
                    createdAt = now,
                    updatedAt = now + 20,
                    locked = true,
                )
            )
            withTimeout(20_000) { action(db, ConversationWorkspaceRepository(db)) }
        } finally {
            db.close()
        }
    }

    @Test
    fun messageDeletionPrunesOnlyTheMatchingLedgerRows() = fixture { db, _ ->
        val steps = db.conversationTurnStepDao()
        for (chat in listOf("chat-a", "chat-b")) for (time in 1L..4L) {
            steps.upsert(ConversationTurnStepEntity(chatId = chat, turnIndex = time.toInt(), stepIndex = 1,
                triggerMessageTimestamp = time, startedAt = time, completedAt = time))
        }
        db.messageDao().deleteMessageByTimestamp("chat-a", 2L)
        assertEquals(listOf(1L, 3L, 4L), steps.getStepsForChat("chat-a").map { it.triggerMessageTimestamp })
        db.messageDao().deleteMessagesFrom("chat-a", 3L)
        assertEquals(1, steps.countStepsForChat("chat-a"))
        db.messageDao().deleteAllMessagesForChat("chat-a")
        assertEquals(0, steps.countStepsForChat("chat-a"))
        assertEquals(4, steps.countStepsForChat("chat-b"))
    }

    @Test
    fun subagentTurnOwnershipSurvivesApprovalInterruptAndImmediateFollowUp() = fixture { db, _ ->
        val repo = SubagentRepository(db)
        val id = "chat-b"
        repo.registerSubagent(
            SubagentSessionEntity(
                childChatId = id, parentChatId = "chat-a", rootChatId = "chat-a", depth = 1,
                mode = SubagentMode.CONTINUABLE.wire, spawnType = SubagentSpawnType.FRESH.wire,
                taskLabel = "review", status = SubagentRunStatus.IDLE.wire,
                createdAt = 1L, updatedAt = 1L,
            )
        )
        assertEquals(1, repo.markTurnStarted(id, 10L))
        assertEquals(0, repo.markTurnStarted(id, 11L))
        assertEquals(1, repo.markAwaitingApproval(id, 10L, "tool", 12L))
        assertEquals(0, repo.markTurnStarted(id, 13L))
        assertTrue(repo.markTurnFinished(id, SubagentRunStatus.CANCELLED, 10L, finishedAt = 20L))
        assertEquals(1, repo.markTurnStarted(id, 21L))
        assertEquals(1, repo.markAwaitingApproval(id, 21L, "other", 22L))
        assertEquals(0, repo.clearAwaitingApproval(id, 10L))
        assertFalse(repo.markTurnFinished(id, SubagentRunStatus.FAILED, 10L))
        assertEquals(SubagentRunStatus.AWAITING_APPROVAL, repo.getSubagent(id)?.runStatus)
        assertEquals(1, repo.clearAwaitingApproval(id, 21L))
        assertTrue(repo.markTurnFinished(id, SubagentRunStatus.COMPLETED, 21L, finishedAt = 30L))
        assertFalse(repo.markTurnFinished(id, SubagentRunStatus.CANCELLED, 21L))
        val settled = requireNotNull(repo.getSubagent(id))
        assertEquals(SubagentRunStatus.COMPLETED, settled.runStatus)
        assertEquals(19L, settled.settledDurationMs)
        repo.registerSubagent(settled.copy(mode = SubagentMode.ONE_SHOT.wire))
        assertEquals(1, repo.markTurnStarted(id, 40L))
        assertEquals(SubagentMode.CONTINUABLE, repo.getSubagent(id)?.subagentMode)
        assertEquals(0, repo.markTurnStarted(id, 41L))
    }

    @Test
    fun normalizeProjectFolderPathAcceptsUnixAbsolutePathsAndRejectsInvalidOnes() {
        assertEquals("/storage/emulated/0/Work", normalizeProjectFolderPath("  /storage/emulated/0/Work///  "))
        assertEquals("/root/kiyori", normalizeProjectFolderPath("/root//kiyori/"))
        assertEquals("/", normalizeProjectFolderPath("///"))
        assertNull(normalizeProjectFolderPath(""))
        assertNull(normalizeProjectFolderPath("relative/path"))
        assertNull(normalizeProjectFolderPath("/storage/../etc"))
        assertNull(normalizeProjectFolderPath("/storage/bad\npath"))
        assertEquals(
            listOf("/a/b", "/c/d"),
            normalizeProjectFolderPaths(listOf("/a/b/", "relative", "/a/b", "/c/d")),
        )
    }

    @Test
    fun projectRequiresAtLeastOneFolderAndSupportsMultiFolderCrudAndSafeDelete() = fixture { db, repo ->
        assertTrue(runCatching { repo.projects.createProject("无路径项目", emptyList()) }.isFailure)
        assertTrue(runCatching { repo.projects.createProject("非法路径", listOf("relative/dir")) }.isFailure)

        val created = repo.projects.createProject(
            title = "Kiyori",
            folderPaths = listOf("/storage/emulated/0/Kiyori/", "/root/kiyori-tools"),
            description = "Android + Linux 协同开发",
            linkChatId = "chat-b",
        )
        val loaded = repo.projects.getProjectWithFolders(created.projectId)!!
        assertEquals("Kiyori", loaded.project.title)
        assertEquals(listOf("/storage/emulated/0/Kiyori", "/root/kiyori-tools"), loaded.folders.map { it.path })

        val linked = repo.projects.observeProjectForChat("chat-b").first()
        assertEquals(created.projectId, linked?.project?.projectId)
        assertEquals(2, linked?.folders?.size)

        // 更新项目名称与路径列表
        repo.projects.updateProject(
            projectId = created.projectId,
            title = "Kiyori Core",
            folderPaths = listOf("/storage/emulated/0/Kiyori", "/root/kiyori-tools", "/home/ubuntu/remote"),
            description = "含远程目录",
        )
        assertEquals(3, repo.projects.observeFolders(created.projectId).first().size)

        // 归入其他对话
        repo.projects.assignChatToProject("chat-a", created.projectId)
        repo.projects.assignChatToProject("chat-locked", created.projectId)
        val summary = repo.projects.observeProjectSummaries("remote").first().single()
        assertEquals(3, summary.folderCount)
        assertEquals(3, summary.chatCount)

        // 删除项目但保留对话
        repo.projects.deleteProject(created.projectId, deleteChats = false)
        assertNull(repo.projects.getProject(created.projectId))
        assertTrue(repo.projects.observeFolders(created.projectId).first().isEmpty())
        assertNotNull(db.chatDao().getChatById("chat-a"))
        assertNotNull(db.chatDao().getChatById("chat-b"))
        assertNotNull(db.chatDao().getChatById("chat-locked"))

        // 新建第二个项目并测试 deleteChats = true（仅删除未锁定对话，保留锁定对话）
        val p2 = repo.projects.createProject("Temp", listOf("/tmp/demo"), linkChatId = "chat-a")
        repo.projects.assignChatToProject("chat-locked", p2.projectId)
        val deletedIds = repo.projects.deleteProject(p2.projectId, deleteChats = true)
        assertEquals(listOf("chat-a"), deletedIds)
        assertNull(db.chatDao().getChatById("chat-a"))
        assertNotNull(db.chatDao().getChatById("chat-locked"))
    }

    @Test
    fun singleGoalPerChatAndAiPlannedTasksLifecycleWithPromptContext() = fixture { _, repo ->
        assertEquals("", repo.buildPromptContext("chat-a", useEnglish = false))

        repo.projects.createProject(
            title = "Kiyori",
            folderPaths = listOf("/storage/emulated/0/Kiyori", "/root/work"),
            description = "Material 3 Expressive",
            linkChatId = "chat-b",
        )
        val goal1 = repo.setGoal("chat-b", "重构工作台与项目抽屉", "方案 A 三页签", GoalStatus.ACTIVE, PlanAuthor.USER)
        assertEquals("重构工作台与项目抽屉", goal1.title)
        val goal2 = repo.setGoal("chat-b", "重构工作台与左抽屉", "更新细节", GoalStatus.ACTIVE, PlanAuthor.AI)
        assertEquals(goal1.createdAt, goal2.createdAt)
        assertEquals(PlanAuthor.AI, goal2.author)

        val initialTasks = repo.replaceTasks(
            chatId = "chat-b",
            drafts = listOf(
                ChatTaskDraft("升级数据库", ChatTaskStatus.DONE, "v31"),
                ChatTaskDraft("实现规划工具", ChatTaskStatus.IN_PROGRESS, "manage_conversation_plan"),
                ChatTaskDraft("重构界面", ChatTaskStatus.PENDING),
            ),
            author = PlanAuthor.AI,
        )
        assertEquals(3, initialTasks.size)
        val firstId = initialTasks[0].taskId

        // 替换任务列表时对同名任务保留原 taskId，确保 UI 列表稳定
        val updatedTasks = repo.replaceTasks(
            chatId = "chat-b",
            drafts = listOf(
                ChatTaskDraft("升级数据库", ChatTaskStatus.DONE, "v31"),
                ChatTaskDraft("实现规划工具", ChatTaskStatus.DONE),
                ChatTaskDraft("重构界面", ChatTaskStatus.IN_PROGRESS),
                ChatTaskDraft("验证与构建", ChatTaskStatus.PENDING),
            ),
            author = PlanAuthor.AI,
        )
        assertEquals(firstId, updatedTasks[0].taskId)
        assertEquals(4, updatedTasks.size)

        val snapshot = repo.observePlan("chat-b").first()
        assertEquals(2, snapshot.doneTasks)
        assertEquals(4, snapshot.totalTasks)
        assertEquals("重构界面", snapshot.inProgressTask?.title)

        val badges = repo.observePlanBadges().first()
        val badge = badges["chat-b"]!!
        assertTrue(badge.hasGoal)
        assertEquals(4, badge.totalTasks)
        assertEquals(2, badge.doneTasks)
        assertEquals(1, badge.inProgressCount)

        val promptCn = repo.buildPromptContext("chat-b", useEnglish = false)
        assertTrue("Kiyori" in promptCn)
        assertTrue("/storage/emulated/0/Kiyori" in promptCn)
        assertTrue("/root/work" in promptCn)
        assertTrue("重构工作台与左抽屉" in promptCn)
        assertTrue("manage_conversation_plan" in promptCn)

        repo.clearFinishedTasks("chat-b")
        assertEquals(2, repo.getPlan("chat-b").tasks.size)
        repo.clearGoal("chat-b")
        assertNull(repo.getPlan("chat-b").goal)
    }

    @Test
    fun explicitCompletedGoalStatusIsPreservedEvenWithBlockedTasks() = fixture { _, repo ->
        repo.setGoal("chat-b", "完成专项核验", "", GoalStatus.ACTIVE, PlanAuthor.AI)
        val tasks = repo.replaceTasks(
            chatId = "chat-b",
            drafts = listOf(
                ChatTaskDraft("步骤 1", ChatTaskStatus.DONE),
                ChatTaskDraft("步骤 2（外部依赖阻塞）", ChatTaskStatus.BLOCKED, "待上游接口"),
                ChatTaskDraft("步骤 3", ChatTaskStatus.IN_PROGRESS),
            ),
            author = PlanAuthor.AI,
        )

        // 单次原子更新：同时把步骤 3 标为 DONE，并显式将 goal_status 设为 completed
        val updated = repo.applyPlanUpdate(
            chatId = "chat-b",
            explicitGoalStatus = GoalStatus.COMPLETED,
            taskMutation = PlanTaskMutation.UpdateStatus(
                index = 3,
                title = "",
                status = ChatTaskStatus.DONE,
                note = "已完成",
            ),
            author = PlanAuthor.AI,
        )
        assertEquals(GoalStatus.COMPLETED, updated.goal?.goalStatus)
        assertEquals(2, updated.resolvedTasks)
        assertEquals(1, updated.blockedCount)

        // 后续更新阻塞项备注（未新增 PENDING/IN_PROGRESS），也不得把已达成目标打回 ACTIVE
        val afterBlockedNote = repo.updateTask(tasks[1].taskId, note = "记录阻塞结论")
        assertNotNull(afterBlockedNote)
        assertEquals(GoalStatus.COMPLETED, repo.getPlan("chat-b").goal?.goalStatus)

        // 只有重新打开为 PENDING/IN_PROGRESS 时才自动恢复 ACTIVE
        repo.updateTask(tasks[1].taskId, status = ChatTaskStatus.IN_PROGRESS)
        assertEquals(GoalStatus.ACTIVE, repo.getPlan("chat-b").goal?.goalStatus)
    }

    @Test
    fun manageConversationPlanTool_commitsExplicitCompletedGoalWithBlockedTaskAtomically() = fixture { _, repo ->
        repo.setGoal("chat-b", "端到端核验", "", GoalStatus.ACTIVE, PlanAuthor.AI)
        repo.replaceTasks(
            chatId = "chat-b",
            drafts = listOf(
                ChatTaskDraft("步骤 1", ChatTaskStatus.DONE),
                ChatTaskDraft("步骤 2（受限项）", ChatTaskStatus.BLOCKED, "待权限"),
                ChatTaskDraft("步骤 3", ChatTaskStatus.IN_PROGRESS),
            ),
            author = PlanAuthor.AI,
        )

        val result = ConversationPlanTools.executeForChat(
            repo = repo,
            chatId = "chat-b",
            tool = AITool(
                name = ConversationPlanTools.TOOL_NAME,
                parameters = listOf(
                    ToolParameter("mode", "update_status"),
                    ToolParameter("index", "3"),
                    ToolParameter("status", "done"),
                    ToolParameter("note", "验证完成"),
                    ToolParameter("goal_status", "completed"),
                ),
            ),
        )

        assertTrue(result.success)
        val payload = JSONObject(result.result.toString())
        assertEquals("completed", payload.getJSONObject("goal").getString("status"))
        assertEquals(2, payload.getInt("resolvedCount"))
        assertEquals(1, payload.getInt("blockedCount"))
        assertEquals(3, payload.getInt("totalCount"))
    }

    @Test
    fun conversationPlanToolsParsesStructuredJsonAndPlainTextLists() {
        val jsonDrafts = ConversationPlanTools.parseTaskDrafts(
            """[{"title":"Step 1","status":"done","note":"ok"},{"title":"Step 2","status":"in_progress"}]"""
        )
        assertEquals(2, jsonDrafts.size)
        assertEquals(ChatTaskStatus.DONE, jsonDrafts[0].status)
        assertEquals("ok", jsonDrafts[0].note)
        assertEquals(ChatTaskStatus.IN_PROGRESS, jsonDrafts[1].status)

        val textDrafts = ConversationPlanTools.parseTaskDrafts("- First\n* Second\nThird")
        assertEquals(listOf("First", "Second", "Third"), textDrafts.map { it.title })
    }

    private suspend fun runPlanTool(repo: ConversationWorkspaceRepository, vararg params: Pair<String, String>) =
        ConversationPlanTools.executeForChat(
            repo,
            "chat-b",
            AITool(
                name = ConversationPlanTools.TOOL_NAME,
                parameters = params.map { (key, value) -> ToolParameter(key, value) },
            ),
        )

    @Test
    fun invalidTaskOrParametersLeaveTheEntirePlanUntouched() = fixture { _, repo ->
        repo.setGoal("chat-b", "原始目标")
        repo.addTask("chat-b", "原始任务", status = ChatTaskStatus.DONE)
        val initial = repo.getPlan("chat-b")
        val invalidInputs = listOf(
            listOf("mode" to "update_status", "index" to "2", "status" to "done"),
            listOf("mode" to "update_status", "index" to "1", "status" to "typo"),
            listOf("mode" to "update_status", "index" to "1"),
            listOf("mode" to "typo", "tasks" to "[]"),
            listOf("goal_status" to "typo", "clear_tasks" to "true"),
            listOf("tasks" to """["A",{"status":"done"}]"""),
            listOf("tasks" to """["A"] trailing"""),
            listOf("mode" to "append", "tasks" to List(MAX_TASKS_PER_CHAT) { "step" }.joinToString("\n")),
            listOf("tasks" to """[{"title":"A","status":"typo"}]"""),
            // PLAN-08：互斥参数与空数组拒绝
            listOf("mode" to "update_status", "clear_tasks" to "true", "index" to "99", "status" to "done"),
            listOf("mode" to "append", "clear_tasks" to "true"),
            listOf("clear_goal" to "true", "goal" to "冲突目标"),
            listOf("mode" to "replace", "tasks" to "[]"),
            listOf("mode" to "get", "clear_tasks" to "true"),
        )
        for (params in invalidInputs) {
            val result = if (params.any { it.first == "clear_goal" }) {
                runPlanTool(repo, *params.toTypedArray())
            } else {
                runPlanTool(repo, "goal" to "不可提交", *params.toTypedArray())
            }
            assertFalse("Invalid input accepted: $params", result.success)
            assertEquals(initial, repo.getPlan("chat-b"))
        }
    }

    @Test
    fun replacementReusesEachMatchingIdOnlyOnceAndAmbiguousUpdatesFail() = fixture { _, repo ->
        val first = repo.addTask("chat-b", "同名任务", author = PlanAuthor.USER)
        val duplicates = listOf(ChatTaskDraft("同名任务"), ChatTaskDraft("同名任务", ChatTaskStatus.DONE))
        val tasks = repo.replaceTasks("chat-b", duplicates)
        assertEquals(2, tasks.map { it.taskId }.distinct().size)
        assertEquals(first.taskId, tasks.first().taskId)
        assertEquals(first.createdAt, tasks.first().createdAt)
        assertEquals(PlanAuthor.USER, tasks.first().author)
        val repeated = repo.applyPlanUpdate("chat-b", taskMutation = PlanTaskMutation.Replace(duplicates))
        assertEquals(tasks.map { it.taskId }, repeated.tasks.map { it.taskId })
        val ambiguous = runPlanTool(repo, "mode" to "update_status", "title" to "同名任务", "status" to "done")
        assertFalse(ambiguous.success)
        assertEquals(repeated, repo.getPlan("chat-b"))
    }

    @Test
    fun metadataAndHistoricalOpenTasksDoNotUndoExplicitStatus() = fixture { _, repo ->
        val initial = runPlanTool(
            repo,
            "goal" to "复盘",
            "goal_status" to "finished",
            "tasks" to """["保留项",{"title":"已处理","status":"complete"}]""",
        )
        assertTrue(initial.success)
        val saved = repo.getPlan("chat-b")
        assertTrue(saved.isCompleted)
        val note = runPlanTool(repo, "mode" to "update_status", "title" to "已处理", "note" to "补充证据")
        assertTrue(note.success)
        val edited = repo.observePlan("chat-b").first()
        assertTrue(edited.isCompleted)
        assertEquals(ChatTaskStatus.DONE, edited.tasks.last().taskStatus)
        assertEquals("补充证据", edited.tasks.last().note)
        repo.deleteTask(saved.tasks.last().taskId)
        assertTrue(repo.getPlan("chat-b").isCompleted)
        repo.appendTasks("chat-b", listOf(ChatTaskDraft("重新开工")))
        assertEquals(GoalStatus.ACTIVE, repo.getPlan("chat-b").goal?.goalStatus)
    }

    @Test
    fun goalStatusOverridesFinishedTaskDisplayUntilGoalIsCleared() = fixture { _, repo ->
        val initial = runPlanTool(
            repo,
            "goal" to "等待复核",
            "goal_status" to "hold",
            "tasks" to """[{"title":"记录","status":"done"}]""",
        )
        assertTrue(initial.success)
        val paused = repo.getPlan("chat-b")
        assertTrue(paused.allTasksFinished)
        assertEquals(GoalStatus.PAUSED, paused.goal?.goalStatus)
        assertFalse(paused.isCompleted)
        repo.updateGoalStatus("chat-b", GoalStatus.ACTIVE)
        repo.updateTask(paused.tasks.single().taskId, note = "仍需复核")
        assertFalse(repo.getPlan("chat-b").isCompleted)
        repo.clearGoal("chat-b")
        assertTrue(repo.getPlan("chat-b").isCompleted)
    }

    @Test
    fun migration33To34BackfillsPermissionsAndCascadesStepDeletion() {
        val context: Context = RuntimeEnvironment.getApplication()
        val config = androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
            .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(34) {
                override fun onConfigure(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.setForeignKeyConstraintsEnabled(true)
                }

                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE chats (id TEXT NOT NULL PRIMARY KEY)")
                    AppDatabase.MIGRATION_32_33.migrate(db)
                    for (flag in 0..1) {
                        db.execSQL("INSERT INTO chats (id, isSubagent) VALUES ('c$flag', 1)")
                        db.execSQL(
                            """INSERT INTO subagent_sessions
                                (childChatId, parentChatId, rootChatId, depth, mode, spawnType, taskLabel,
                                 status, readOnlyTools, createdAt, updatedAt)
                                VALUES ('c$flag','p','p',1,'one_shot','fresh','task','completed',$flag,1,1)"""
                        )
                    }
                    AppDatabase.ALL_MIGRATIONS.single { it.startVersion == 33 && it.endVersion == 34 }.migrate(db)
                }

                override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                    error("Expected an empty in-memory database")
            }).build()
        androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(config).use { helper ->
            val db = helper.writableDatabase
            db.query("SELECT permissionProfile, approvalMode, allowedToolsJson, deniedToolsJson FROM subagent_sessions ORDER BY childChatId").use { cursor ->
                for (profile in listOf("workspace_write", "read_only")) {
                    assertTrue(cursor.moveToNext())
                    assertEquals(profile, cursor.getString(0))
                    assertEquals("inherit", cursor.getString(1))
                    assertTrue(cursor.isNull(2) && cursor.isNull(3))
                }
            }
            db.execSQL("""INSERT INTO conversation_turn_steps
                (stepId, chatId, turnIndex, stepIndex, triggerMessageTimestamp, stepType, startedAt, completedAt)
                VALUES ('step', 'c1', 1, 1, 10, 'ANSWER', 11, 12)""")
            db.execSQL("DELETE FROM chats WHERE id = 'c1'")
            db.query("SELECT * FROM conversation_turn_steps").use { assertFalse(it.moveToFirst()) }
            db.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
        }
    }

    @Test
    fun migration30To31PreservesProjectsBackfillsWorkspaceFoldersAndValidatesBackupProbe() = runBlocking {
        val context: Context = RuntimeEnvironment.getApplication()
        val dbFile = temporary.newFile("legacy_v30.db")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqlite ->
            sqlite.version = 30
            sqlite.execSQL(
                """CREATE TABLE chats (
                    id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL,
                    inputTokens INTEGER NOT NULL DEFAULT 0, outputTokens INTEGER NOT NULL DEFAULT 0,
                    currentWindowSize INTEGER NOT NULL DEFAULT 0, `group` TEXT, displayOrder INTEGER NOT NULL DEFAULT 0,
                    workspace TEXT, workspaceEnv TEXT, parentChatId TEXT, characterCardName TEXT, characterGroupId TEXT,
                    locked INTEGER NOT NULL DEFAULT 0,
                    providerInputTokens INTEGER NOT NULL DEFAULT 0, providerCachedInputTokens INTEGER NOT NULL DEFAULT 0,
                    providerCacheWriteTokens INTEGER NOT NULL DEFAULT 0, providerOutputTokens INTEGER NOT NULL DEFAULT 0,
                    providerReasoningTokens INTEGER NOT NULL DEFAULT 0, providerUsageRequestCount INTEGER NOT NULL DEFAULT 0,
                    providerUsageExactRequestCount INTEGER NOT NULL DEFAULT 0, providerCacheMetricRequestCount INTEGER NOT NULL DEFAULT 0,
                    providerReasoningMetricRequestCount INTEGER NOT NULL DEFAULT 0, providerCacheWriteMetricRequestCount INTEGER NOT NULL DEFAULT 0
                )"""
            )
            sqlite.execSQL(
                """CREATE TABLE messages (
                    messageId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, chatId TEXT NOT NULL, sender TEXT NOT NULL,
                    content TEXT NOT NULL, timestamp INTEGER NOT NULL, orderIndex INTEGER NOT NULL,
                    roleName TEXT NOT NULL DEFAULT '', provider TEXT NOT NULL DEFAULT '', modelName TEXT NOT NULL DEFAULT '',
                    inputTokens INTEGER NOT NULL DEFAULT 0, outputTokens INTEGER NOT NULL DEFAULT 0,
                    providerInputTokens INTEGER NOT NULL DEFAULT 0, providerCachedInputTokens INTEGER NOT NULL DEFAULT 0,
                    providerCacheWriteTokens INTEGER NOT NULL DEFAULT 0, providerOutputTokens INTEGER NOT NULL DEFAULT 0,
                    providerReasoningTokens INTEGER NOT NULL DEFAULT 0, providerUsageCoverage TEXT NOT NULL DEFAULT 'UNKNOWN',
                    providerUsageRequestCount INTEGER NOT NULL DEFAULT 0, providerUsageExactRequestCount INTEGER NOT NULL DEFAULT 0,
                    providerCacheMetricRequestCount INTEGER NOT NULL DEFAULT 0,
                    providerReasoningMetricRequestCount INTEGER NOT NULL DEFAULT 0, providerCacheWriteMetricRequestCount INTEGER NOT NULL DEFAULT 0,
                    variantCount INTEGER NOT NULL DEFAULT 1, selectedVariantIndex INTEGER NOT NULL DEFAULT 0,
                    completedAt INTEGER,
                    FOREIGN KEY(chatId) REFERENCES chats(id) ON DELETE CASCADE
                )"""
            )
            sqlite.execSQL(
                """CREATE TABLE agent_projects (
                    projectId TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, instructions TEXT NOT NULL,
                    revision INTEGER NOT NULL, archived INTEGER NOT NULL, updatedAt INTEGER NOT NULL, workspaceSource TEXT
                )"""
            )
            sqlite.execSQL(
                """CREATE TABLE agent_project_chats (
                    chatId TEXT NOT NULL PRIMARY KEY, projectId TEXT NOT NULL,
                    FOREIGN KEY(projectId) REFERENCES agent_projects(projectId),
                    FOREIGN KEY(chatId) REFERENCES chats(id) ON DELETE CASCADE
                )"""
            )
            sqlite.execSQL(
                """CREATE TABLE agent_tasks (
                    taskId TEXT NOT NULL PRIMARY KEY, chatId TEXT NOT NULL, revision INTEGER NOT NULL,
                    phase TEXT NOT NULL, checkpoint TEXT NOT NULL, updatedAt INTEGER NOT NULL,
                    projectId TEXT, searchGoal TEXT,
                    FOREIGN KEY(chatId) REFERENCES chats(id) ON DELETE CASCADE
                )"""
            )
            sqlite.execSQL(
                """CREATE TABLE agent_project_materials (
                    chatId TEXT NOT NULL, relativePath TEXT NOT NULL, projectId TEXT NOT NULL,
                    workspace TEXT NOT NULL, environment TEXT, digest TEXT NOT NULL, observedAt INTEGER NOT NULL,
                    PRIMARY KEY(chatId, relativePath)
                )"""
            )
            sqlite.execSQL(
                "INSERT INTO chats (id, title, createdAt, updatedAt, workspace, workspaceEnv) VALUES ('c1', '老对话', 100, 200, '/storage/emulated/0/LegacyRepo/', 'android')"
            )
            sqlite.execSQL(
                "INSERT INTO agent_projects (projectId, title, instructions, revision, archived, updatedAt) VALUES ('p1', '老项目', '原有说明', 2, 0, 300)"
            )
            sqlite.execSQL("INSERT INTO agent_project_chats (chatId, projectId) VALUES ('c1', 'p1')")
        }

        // 执行 MIGRATION_30_31 并核对迁移结果
        SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { sqlite ->
            val supportDb = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
                .create(
                    androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(dbFile.absolutePath)
                        .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(31) {
                            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
                            override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                                AppDatabase.MIGRATION_30_31.migrate(db)
                            }
                        })
                        .build()
                ).writableDatabase
            try {
                supportDb.query("SELECT title, description FROM agent_projects WHERE projectId = 'p1'").use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("老项目", c.getString(0))
                    assertEquals("原有说明", c.getString(1))
                }
                supportDb.query("SELECT path FROM agent_project_folders WHERE projectId = 'p1'").use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("/storage/emulated/0/LegacyRepo", c.getString(0))
                }
                supportDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('agent_tasks','agent_project_materials')").use { c ->
                    assertFalse(c.moveToFirst())
                }
            } finally {
                supportDb.close()
            }
        }
    }
}
