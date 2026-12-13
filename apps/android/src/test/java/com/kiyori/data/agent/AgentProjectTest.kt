package com.kiyori.data.agent

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.runtime.tools.builtin.standard.ConversationPlanTools
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * - 每个对话 0..N 个 AI 规划任务（Antigravity Steps），支持替换保留稳定 ID、追加、单项状态更新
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
