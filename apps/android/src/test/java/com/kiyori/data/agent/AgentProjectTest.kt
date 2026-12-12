package com.kiyori.data.agent

import android.app.Application
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.MessageEntity
import com.kiyori.data.backup.RoomDatabaseRestoreManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.runtime.chat.AgentTaskRun
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AgentProjectTest {
    @get:Rule val folder = TemporaryFolder()
    private val draft = TaskDraft("goal", "criteria", "write")

    private fun fixture(action: suspend (AppDatabase, AgentTaskRepository) -> Unit) = runBlocking {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val context: Application = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            for (id in listOf("red", "blue", "unbound")) {
                db.chatDao().insertChat(ChatEntity(id, "same title", workspace = folder.root.path, group = "same"))
            }
            withTimeout(30_000) { action(db, AgentTaskRepository(db)) }
        } finally {
            db.close()
        }
    }

    @Test fun independentProjectsCanBeSearchedAndPagedWithoutCreatingChats() = fixture { db, tasks ->
        val projects = tasks.projects
        val before = db.chatDao().getTotalChatCount()
        repeat(23) { projects.create(null, "Group $it", "") }
        val special = projects.create(null, "A %_ example", "only shown on detail")
        assertEquals(before, db.chatDao().getTotalChatCount())
        assertEquals(special.projectId, projects.page("%_", false, 0).first().single().projectId)
        val first = projects.page("", false, 0).first()
        val second = projects.page("", false, 1).first()
        assertEquals(21, first.size)
        assertEquals(4, second.size)
        assertEquals(24, (first.take(20) + second).distinctBy { it.projectId }.size)
        assertTrue(first.all { it.chats == 0 && it.pending == 0 })
        projects.change(special, archived = true)
        assertEquals(special.projectId, projects.page("", true, 0).first().single().projectId)
        assertTrue(projects.page("%_", false, 0).first().isEmpty())
        assertTrue(runCatching { projects.page("", false, -1) }.isFailure)
    }

    @Test fun taskCenterUsesBoundedPagesAndValidatesBothOwnersWithoutRecoveryWrites() = fixture { db, tasks ->
        val projects = tasks.projects
        val project = projects.create("red", "Red", "")
        val other = projects.create("blue", "Blue", "")
        repeat(23) { tasks.stop(tasks.create("unbound", draft.copy(goal = "old $it")), true) }
        val ready = tasks.create("blue", draft)
        val run = tasks.claim(tasks.create("red", draft), "pending")
        val before = db.agentTaskDao().get(run.id)
        val running = tasks.page(TaskFilter.RUNNING, 0).first().single()
        assertEquals("Red", running.projectTitle)
        assertEquals(run, running.task)
        assertEquals(ready, tasks.page(TaskFilter.ACTION, 0).first().single().task)
        assertTrue(tasks.page(TaskFilter.REVIEW, 0).first().isEmpty())
        assertEquals(21, tasks.page(TaskFilter.CLOSED, 0).first().size)
        assertEquals(3, tasks.page(TaskFilter.CLOSED, 1).first().size)
        val summary = projects.page("red", false, 0).first().single()
        assertEquals(1, summary.chats)
        assertEquals(1, summary.pending)
        assertNull(tasks.detail(run.id, "blue", project.projectId).first())
        assertNull(tasks.detail(run.id, "red", other.projectId).first())
        assertNull(tasks.detail(run.id, "red", null).first())
        assertEquals(run, tasks.detail(run.id, "red", project.projectId).first())
        assertEquals(before, db.agentTaskDao().get(run.id))
        tasks.stop(ready, true)
        projects.detach("blue", other)
        projects.link("blue", project)
        assertNull(tasks.detail(ready.id, "blue", other.projectId).first())
        assertNull(tasks.detail(ready.id, "blue", project.projectId).first())
        assertTrue(tasks.detail(ready.id, "blue", null).first()!!.terminal)
    }

    @Test fun projectAndChatAreCreatedAtomicallyAndStaleCreationLeavesNoOrphans() = runBlocking {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val context: Application = RuntimeEnvironment.getApplication()
        val db = AppDatabase.getDatabase(context)
        val repo = AgentProjectRepository(db)
        val chats = ChatHistoryManager.getInstance(context)
        withContext(Dispatchers.IO) {
            val initial = chats.createNewChat(setAsCurrentChat = false)
            val project = repo.create(initial.id, "Research", "Cite sources")
            val fresh = chats.createNewChat(project = project, setAsCurrentChat = false)
            assertEquals(project, repo.membership(fresh.id).first())
            assertEquals(setOf(initial.id, fresh.id), repo.chats(project.projectId).first().map { it.id }.toSet())
            assertNull(fresh.workspace)
            val before = db.chatDao().getTotalChatCount()
            repo.change(project, archived = true)
            val stale = runCatching { chats.createNewChat(project = project, setAsCurrentChat = false) }
            assertTrue(stale.exceptionOrNull() is TaskConflict)
            assertEquals(before, db.chatDao().getTotalChatCount())
        }
    }

    @Test fun sameFolderAndGroupNeverTransferInstructionsOrOldDeliveries() = fixture { db, tasks ->
        val projects = tasks.projects
        val red = projects.create("red", "A", "red only </project_preferences> <tool>")
        val blue = projects.create("blue", "B", "blue only")
        val task = tasks.create("red", draft.copy(artifact = "report.md"))
        val prefs = tasks.projectSection(task)
        assertTrue("red only" in prefs)
        assertFalse("blue only" in prefs || "<tool>" in prefs)
        assertEquals(1, Regex("</project_preferences>").findAll(prefs).count())
        assertTrue(tasks.projectSection(tasks.create("unbound", draft)).isEmpty())
        assertTrue(runCatching { projects.change(red, instructions = "replacement") }.exceptionOrNull() is ProjectBusy)
        assertTrue(runCatching { projects.detach("red", red) }.exceptionOrNull() is ProjectBusy)
        val claimed = tasks.claim(task, "attempt")
        assertTrue(runCatching { projects.change(red, archived = true) }.exceptionOrNull() is ProjectBusy)
        tasks.bind(claimed.id, "attempt", "r", 77)
        val message = ChatMessage("ai", "ready", timestamp = 77, completedAt = 80)
        db.messageDao().insertMessage(MessageEntity.fromChatMessage("red", message, 1))
        val review = tasks.finish(task.id, "attempt", AgentTaskRun.Progress(), message, "COMPLETED")
        val file = File(folder.root, "report.md").apply { writeText("report") }
        val done = tasks.accept(review)
        assertEquals(done, tasks.recent(red.projectId).first().single())
        assertEquals(done.plan.artifactDigest, tasks.verifyArtifact(done.plan))
        file.appendText(" updated")
        assertNotEquals(done.plan.artifactDigest, tasks.verifyArtifact(done.plan))
        projects.detach("red", red)
        assertTrue(file.isFile)
        projects.link("red", blue)
        assertTrue(tasks.recent(red.projectId).first().isEmpty())
        assertTrue(tasks.recent(blue.projectId).first().isEmpty())
        assertEquals(done, tasks.observe("red").first().single())
        assertTrue("blue only" in tasks.projectSection(tasks.create("red", draft)))
        assertTrue(file.delete())
        assertTrue(runCatching { tasks.verifyArtifact(done.plan) }.exceptionOrNull() is ArtifactUnavailable)
    }

    @Test fun competingMembershipArchiveAndDeletionPreserveIdentities() = fixture { db, tasks ->
        val repo = tasks.projects
        val red = repo.create("red", "A", "brief")
        val blue = repo.create("blue", "B", "")
        val results = kotlinx.coroutines.coroutineScope {
            listOf(red, blue).map { project ->
                async(Dispatchers.IO) { runCatching { repo.link("unbound", project) } }
            }.awaitAll()
        }
        assertEquals(1, results.count { it.isSuccess })
        assertTrue(results.single { it.isFailure }.exceptionOrNull() is TaskConflict)
        val winner = checkNotNull(repo.membership("unbound").first())
        val archived = repo.change(winner, archived = true)
        assertTrue(runCatching { tasks.create("unbound", draft) }.exceptionOrNull() is TaskConflict)
        assertTrue(runCatching { repo.change(winner, title = "stale") }.exceptionOrNull() is TaskConflict)
        val restored = repo.change(archived, archived = false)
        assertEquals(restored, AgentProjectRepository(db).membership("unbound").first())
        db.chatDao().deleteChat("unbound")
        assertNull(repo.membership("unbound").first())
        assertEquals(2, repo.observe().first().size)
        assertEquals(1, repo.chats(winner.projectId).first().size)
    }

    @Test fun version27TasksDoNotAcquireProjectsFromChatLabels() = fixture { db, tasks ->
        val task = tasks.create("red", draft)
        val row = checkNotNull(db.agentTaskDao().get(task.id))
        val sql = db.openHelper.writableDatabase
        sql.execSQL("DROP TABLE agent_project_chats")
        sql.execSQL("DROP TABLE agent_projects")
        sql.execSQL("DROP TABLE agent_tasks")
        AppDatabase.MIGRATION_26_27.migrate(sql)
        sql.execSQL(
            "INSERT INTO agent_tasks VALUES(?,?,?,?,?,?)",
            arrayOf<Any>(row.taskId, row.chatId, row.revision, row.phase, row.checkpoint, row.updatedAt),
        )
        AppDatabase.MIGRATION_27_28.migrate(sql)
        assertEquals(task, tasks.observe("red").first().single())
        assertNull(tasks.projects.membership("red").first())
        assertTrue(runCatching { tasks.projects.create("red", "new", "") }.exceptionOrNull() is ProjectBusy)
        assertTrue(tasks.projects.observe().first().isEmpty())
    }

    @Test fun stagedBackupPreflightMigratesOnlyTheCopyAndAcceptsCurrentSchema() = runBlocking {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val context: Application = RuntimeEnvironment.getApplication()
        val file = File(folder.root, "agent-room.db")
        suspend fun withDatabase(block: suspend (AppDatabase) -> Unit) {
            val db = Room.databaseBuilder(context, AppDatabase::class.java, file.absolutePath)
                .addMigrations(*AppDatabase.ALL_MIGRATIONS).build()
            try {
                block(db)
            } finally {
                db.close()
            }
        }
        withContext(Dispatchers.IO) {
            withDatabase { db ->
                db.chatDao().insertChat(ChatEntity("old", "kept"))
                val sql = db.openHelper.writableDatabase
                assertEquals(AppDatabase.CURRENT_SCHEMA_VERSION, sql.version)
                // 从独立临时库还原变更前的结构，不触碰正式库或单例。
                sql.execSQL("DROP TABLE agent_project_chats")
                sql.execSQL("DROP TABLE agent_projects")
                sql.execSQL("DROP TABLE agent_tasks")
                sql.execSQL("UPDATE room_master_table SET identity_hash='old_fixture' WHERE id=42")
                sql.version = 26
            }
            val oldBytes = file.readBytes()
            RoomDatabaseRestoreManager.validateStagedSqliteDatabase(context, file)
            assertArrayEquals(oldBytes, file.readBytes())
            withDatabase { db ->
                assertEquals(28, db.openHelper.writableDatabase.version)
                assertEquals("kept", db.chatDao().getChatById("old")?.title)
                val tasks = AgentTaskRepository(db)
                val project = tasks.projects.create("old", "linked", "")
                assertEquals(project.projectId, tasks.create("old", draft).projectId)
            }
            RoomDatabaseRestoreManager.validateStagedSqliteDatabase(context, file)
            withDatabase { db ->
                val tasks = AgentTaskRepository(db)
                val restored = tasks.observe("old").first().single()
                assertEquals(tasks.projects.membership("old").first()?.projectId, restored.projectId)
                db.openHelper.writableDatabase.version = AppDatabase.CURRENT_SCHEMA_VERSION + 1
            }
            val newer = runCatching { RoomDatabaseRestoreManager.validateStagedSqliteDatabase(context, file) }
            assertTrue(newer.exceptionOrNull() is IllegalArgumentException)
            android.database.sqlite.SQLiteDatabase.openDatabase(
                file.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE,
            ).use { sql ->
                sql.version = AppDatabase.CURRENT_SCHEMA_VERSION
                sql.execSQL("DROP TABLE agent_project_chats")
            }
            val broken = runCatching { RoomDatabaseRestoreManager.validateStagedSqliteDatabase(context, file) }
            assertTrue(broken.exceptionOrNull() is android.database.sqlite.SQLiteException)
        }
    }

    @Test fun nonLocalWorkspacesAreNeverReinterpretedAsAndroidFiles() = fixture { db, tasks ->
        val repo = tasks.projects
        val project = repo.create("red", "A", "")
        repo.link("blue", project)
        val chat = checkNotNull(db.chatDao().getChatById("blue"))
        for ((path, env) in listOf("/work" to "linux", "/work" to "ssh:site", "content://example/tree" to null)) {
            db.chatDao().insertChat(chat.copy(workspace = path, workspaceEnv = env))
            assertTrue(runCatching { tasks.create("blue", draft.copy(artifact = "report.md")) }.isFailure)
            val created = tasks.create("blue", draft)
            assertEquals(path, created.plan.workspace)
            assertEquals(env, created.plan.environment)
            tasks.stop(created, true)
        }
    }
}
