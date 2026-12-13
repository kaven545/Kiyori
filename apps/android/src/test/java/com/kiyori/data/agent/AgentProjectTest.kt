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

    @Test fun comparisonIsScopedReadOnlyUntilExplicitRunAndRejectsStaleBytesAndMissingReceipts() = fixture { db, tasks ->
        val project = tasks.projects.create("red", "比较", "NEVER_IN_REQUEST")
        val source = tasks.projects.chats(project.projectId).first().single()
        val pair = listOf("first.md", "second.txt").map { name ->
            File(folder.root, name).writeText("outside\nselected-$name\n")
            tasks.attachMaterial(project, source, name)
        }
        val allow: FileApproval = { _, _ -> { true } }
        val pages = tasks.readPair(project, pair, allow)
        val refs = pages.mapIndexed { i, page -> page.version(pair[i], 2, 2) }
        assertNull(db.agentTaskDao().active("red"))
        val task = tasks.createComparison(tasks.destinations("", project.projectId, 0).first().single(),
            draft.copy(pending = "locate a\nlocate b\ncompare"), ComparisonPlan(1, refs, "f".repeat(64), "m"), pages)
        val active = requireNotNull(db.agentTaskDao().active("red"))
        assertFalse(active.checkpoint.contains("selected-"))
        assertEquals(0, task.plan.remainingCalls)
        assertFalse(task.plan.exhausted)
        assertTrue(runCatching { tasks.revise(task, draft) }.isFailure)
        assertTrue(runCatching { tasks.claim(task, "not-approved") }.isFailure)
        val window = tasks.comparisonWindow(task, allow)
        val request = checkNotNull(window.request)
        assertTrue("selected-first.md" in request)
        assertFalse("outside" in request || "second.txt" in request || "NEVER_IN_REQUEST" in request)
        val file = File(folder.root, "first.md")
        val saved = file.lastModified()
        file.writeText("outside\nselected-other.md\n")
        assertTrue(file.setLastModified(saved))
        assertTrue(runCatching { window.recheck() }.isFailure)
        assertTrue(runCatching { tasks.comparisonWindow(task, allow) }.isFailure)
        file.writeText("outside\nselected-first.md\n")
        val fresh = tasks.comparisonWindow(task, allow)
        val claimed = tasks.claim(task, "one", "session", fresh)
        assertEquals(8, claimed.plan.remainingAttempts)
        tasks.bind(task.id, "one", "submission", 17L, 1L)
        val ended = tasks.finish(task.id, "one", AgentTaskRun.Progress(), null, "COMPLETED")
        assertEquals(TaskPhase.UNKNOWN, ended.phase)
        assertTrue(ended.needsReconciliation)
        file.writeText("outside\nselected-other.md\n")
        val (current, links, target) = tasks.revisionTarget(ended)
        val latest = tasks.readPair(current, links, allow)
        val changes = latest.mapIndexed { i, page -> page.version(links[i], 1, 2) }
        val update = ComparisonPlan(1, changes, "f".repeat(64), "m")
        val change = draft.copy(goal = "new question", pending = "one\ntwo\nthree")
        assertTrue(runCatching { tasks.reviseComparison(ended, target, change, update, pages) }.isFailure)
        val revised = tasks.reviseComparison(ended, target, change, update, latest)
        assertEquals(8, revised.plan.remainingAttempts)
        assertEquals(ended.plan.attempts, revised.plan.attempts)
        assertEquals(ended.plan.planVersion + 1, revised.plan.planVersion)
        assertTrue(revised.needsReconciliation)
        assertTrue("selected-other.md" in checkNotNull(tasks.comparisonWindow(revised, allow).request))
        assertTrue(runCatching { tasks.reviseComparison(ended, target, change, update, latest) }.isFailure)
        tasks.projects.removeMaterial(project, pair.last())
        assertTrue(runCatching { tasks.comparisonWindow(revised, allow) }.isFailure)
        assertTrue(runCatching { tasks.comparisonWindow(ended, allow) }.isFailure)
    }

    @Test fun choosingAConversationIsReadOnlyAndStaleMembershipCannotCreate() = fixture { db, tasks ->
        val red = tasks.projects.create("red", "Red %_", "")
        val choice = tasks.destinations("%_", null, 0).first().single()
        assertEquals(red.projectId, choice.projectId)
        assertNull(db.agentTaskDao().active("red"))
        tasks.projects.detach("red", red)
        assertTrue(runCatching { tasks.create("red", draft, choice) }.exceptionOrNull() is TaskConflict)
        tasks.projects.link("blue", red)
        val blue = tasks.destinations("", red.projectId, 0).first().single()
        val task = tasks.create("blue", draft, blue)
        assertEquals(TaskPhase.READY, task.phase)
        assertTrue(tasks.destinations("", red.projectId, 0).first().isEmpty())
        assertEquals(task, tasks.page(TaskFilter.ALL, 0, "%_").first().single().task)
        assertTrue(tasks.page(TaskFilter.ALL, 0, "missing").first().isEmpty())
        tasks.stop(task, true)
        tasks.projects.detach("blue", red)
        assertTrue(tasks.page(TaskFilter.ALL, 0, "Red").first().isEmpty())
        assertEquals("same title", tasks.page(TaskFilter.ALL, 0).first().single().chatTitle)
    }

    @Test fun linkingOnlyListsEligibleChatsAndValidatesTheConfirmedSnapshotInTheTransaction() = fixture { db, tasks ->
        val projects = tasks.projects
        val red = projects.create("red", "Red", "")
        val blue = projects.create(null, "Blue", "")
        tasks.create("blue", draft)
        val first = projects.availableChats(folder.root.path, 0).first().single()
        assertEquals("unbound", first.id)
        assertNull(projects.membership(first.id).first())
        db.chatDao().updateChatTitle(first.id, "Team %_")
        assertTrue(runCatching { projects.link(first.id, red, first) }.exceptionOrNull() is TaskConflict)
        val candidate = projects.availableChats("team %_", 0).first().single()
        assertEquals(first.id, candidate.id)
        projects.link(first.id, blue, candidate)
        assertTrue(runCatching { projects.link(first.id, red, candidate) }.exceptionOrNull() is TaskConflict)
        assertEquals(blue, projects.membership(first.id).first())
        assertTrue(projects.availableChats("", 0).first().isEmpty())
        repeat(24) { db.chatDao().insertChat(ChatEntity("pick-$it", "pick", updatedAt = it.toLong())) }
        val page = projects.availableChats("", 0).first()
        assertEquals(CENTER_PAGE_SIZE + 1, page.size)
        assertEquals("pick-23", page.first().id)
        assertEquals(page.last(), projects.availableChats("", 1).first().first())
    }

    @Test fun goalSearchNeverMatchesCriteriaOrStepsAndRanksWorkBeforeHistory() = fixture { _, tasks ->
        val history = tasks.stop(tasks.create("blue", draft.copy(goal = "Old 100%_")), true)
        val ready = tasks.create("red", draft.copy(goal = "A \"报价\" 100%_", criteria = "secret term", pending = "secret term"))
        assertEquals(listOf(ready, history), tasks.page(TaskFilter.ALL, 0, "100%_").first().map { it.task })
        assertEquals(ready, tasks.page(TaskFilter.ALL, 0, "\"报价\"").first().single().task)
        assertTrue(tasks.page(TaskFilter.ALL, 0, "secret term").first().isEmpty())
        assertTrue(tasks.page(TaskFilter.ALL, 0, "criteria").first().isEmpty())
        assertEquals(history, tasks.page(TaskFilter.CLOSED, 0, "old").first().single().task)
    }

    @Test fun searchMatchesTextRatherThanEscapesAndHandlesLegacyGoalOrder() = fixture { db, tasks ->
        val task = tasks.create("red", draft.copy(goal = "甲\n乙 \"🦊\""))
        for (literal in listOf("n", "\\", "\\n", "甲\\n乙", "\\\"")) {
            assertTrue(literal, tasks.page(TaskFilter.ALL, 0, literal).first().isEmpty())
        }
        for (literal in listOf("甲\n乙", "\"🦊\"")) {
            assertEquals(task, tasks.page(TaskFilter.ALL, 0, literal).first().single().task)
        }
        val other = tasks.create("blue", draft.copy(goal = "甲\\n乙"))
        assertEquals(other, tasks.page(TaskFilter.ALL, 0, "\\n").first().single().task)
        val row = checkNotNull(db.agentTaskDao().get(task.id))
        val old = row.checkpoint.replaceFirst("""{"goal":"甲\n乙 \"🦊\"",""", "{")
            .dropLast(1) + ""","goal":"\u7532\n乙 \"🦊\""}"""
        assertEquals(task.plan.goal, migratedTaskGoal(old))
        assertNull(migratedTaskGoal("{"))
        assertNull(migratedTaskGoal(old.replaceFirst("{", """{"goal":"other",""")))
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
        // 全局队列可以按项目查找。项目内的搜索只匹配目标或对话，项目名本身不应命中每一项。
        assertEquals(run, tasks.page(TaskFilter.ALL, 0, "Red").first().single().task)
        assertTrue(tasks.page(TaskFilter.ALL, 0, "Red", project.projectId).first().isEmpty())
        assertEquals(run, tasks.page(TaskFilter.ALL, 0, "same", project.projectId).first().single().task)
        assertEquals(run, tasks.page(TaskFilter.ALL, 0, "goal", project.projectId).first().single().task)
        assertEquals(run, tasks.projectPriority(project.projectId).first().single().task)
        assertEquals(run, tasks.observe("red", activeOnly = true).first().single())
        assertTrue(tasks.observe("unbound", activeOnly = true).first().isEmpty())
        assertEquals(20, tasks.observe("unbound").first().size)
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

    @Test fun materialsBelongToOneMembershipAndNeverMoveOrDeleteFiles() = fixture { db, tasks ->
        val projects = tasks.projects
        val a = projects.create("red", "Red", "")
        val b = projects.create("blue", "Blue", "")
        val chat = projects.chats(a.projectId).first().single()
        val file = File(folder.root, "note.txt").apply { writeText("first") }
        assertTrue(runCatching { tasks.attachMaterial(b, chat, file.name) }.exceptionOrNull() is TaskConflict)
        for (invalid in listOf("../note.txt", "/note.txt", "file://note.txt", "empty.txt", "A\\note.txt")) {
            assertTrue(runCatching { tasks.attachMaterial(a, chat, invalid) }.isFailure)
        }
        val material = tasks.attachMaterial(a, chat, file.name)
        assertTrue(tasks.materialMatches(material))
        assertEquals(folder.root.path, tasks.materialDirectory(material))
        assertEquals(listOf(material), projects.materials(a.projectId).first())
        assertTrue(projects.materials(b.projectId).first().isEmpty())
        assertFalse("note.txt" in tasks.projectSection(tasks.create("red", draft)))
        tasks.stop(tasks.observe("red").first().single(), true)
        file.appendText(" modified")
        assertFalse(tasks.materialMatches(material))
        projects.removeMaterial(a, material)
        assertTrue(file.isFile)
        val relinked = tasks.attachMaterial(a, chat, file.name)
        db.openHelper.writableDatabase.execSQL("UPDATE chats SET workspaceEnv='ssh' WHERE id='red'")
        assertTrue(runCatching { tasks.materialMatches(relinked) }.isFailure)
        assertTrue(runCatching { tasks.attachMaterial(a, chat, file.name) }.isFailure)
        projects.detach("red", a)
        projects.link("red", b)
        assertTrue(runCatching { tasks.materialDirectory(relinked) }.exceptionOrNull() is TaskConflict)
        assertTrue(projects.materials(a.projectId).first().isEmpty())
        assertTrue(projects.materials(b.projectId).first().isEmpty())
        assertTrue(file.exists())
    }

    @Test fun defaultSourceMustStayLinkedAndMatchReviewedPath() = fixture { db, tasks ->
        val projects = tasks.projects
        val project = projects.create("red", "red", "")
        val chat = projects.chats(project.projectId).first().single()
        val other = projects.create("blue", "blue", "")
        assertTrue(runCatching { projects.setWorkspaceSource(other, chat) }.exceptionOrNull() is TaskConflict)
        val updated = projects.setWorkspaceSource(project, chat)
        assertEquals(chat.id, updated.workspaceSource)
        assertEquals(chat.workspace, projects.confirmWorkspace(updated, chat))
        val pending = tasks.create("red", draft)
        assertTrue(runCatching { projects.setWorkspaceSource(updated, null) }.exceptionOrNull() is ProjectBusy)
        tasks.stop(pending, true)
        db.openHelper.writableDatabase.execSQL("UPDATE chats SET workspace=NULL WHERE id='red'")
        assertTrue(runCatching { projects.confirmWorkspace(updated, chat) }.isFailure)
        projects.detach("red", updated)
        assertTrue(runCatching { projects.confirmWorkspace(updated, chat) }.isFailure)
        assertNull(projects.setWorkspaceSource(updated, null).workspaceSource)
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
            chats.updateChatWorkspace(initial.id, folder.root.path, null)
            val source = repo.chats(project.projectId).first().single { it.id == initial.id }
            val configured = repo.setWorkspaceSource(project, source)
            val explicit = chats.createNewChat(project = configured, projectWorkspace = source, setAsCurrentChat = false)
            assertEquals(folder.root.path, explicit.workspace)
            assertEquals(folder.root.path, db.chatDao().getChatById(explicit.id)?.workspace)
            assertNull(db.chatDao().getChatById(fresh.id)?.workspace)
            assertNull(chats.createNewChat(project = configured, setAsCurrentChat = false).workspace)
            val count = db.chatDao().getTotalChatCount()
            assertTrue(runCatching { chats.createNewChat(project = configured,
                projectWorkspace = source.copy(workspace = "different"), setAsCurrentChat = false) }.isFailure)
            assertEquals(count, db.chatDao().getTotalChatCount())
            val before = db.chatDao().getTotalChatCount()
            repo.change(configured, archived = true)
            val stale = runCatching { chats.createNewChat(project = configured, setAsCurrentChat = false) }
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
        assertEquals(folder.root.path, tasks.deliveryDirectory(done))
        assertTrue(tasks.deliveryMatches(done))
        file.appendText(" updated")
        assertNotEquals(done.plan.artifactDigest, tasks.verifyArtifact(done.plan))
        assertFalse(tasks.deliveryMatches(done))
        projects.detach("red", red)
        assertTrue(file.isFile)
        projects.link("red", blue)
        assertTrue(runCatching { tasks.deliveryMatches(done) }.exceptionOrNull() is TaskConflict)
        assertTrue(runCatching { tasks.deliveryDirectory(done) }.exceptionOrNull() is TaskConflict)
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
        sql.execSQL("DROP TABLE agent_project_materials")
        sql.execSQL("DROP TABLE agent_project_chats")
        sql.execSQL("DROP TABLE agent_projects")
        sql.execSQL("DROP TABLE agent_tasks")
        AppDatabase.MIGRATION_26_27.migrate(sql)
        sql.execSQL(
            "INSERT INTO agent_tasks VALUES(?,?,?,?,?,?)",
            arrayOf<Any>(row.taskId, row.chatId, row.revision, row.phase, row.checkpoint, row.updatedAt),
        )
        AppDatabase.MIGRATION_27_28.migrate(sql)
        sql.execSQL("INSERT INTO agent_projects VALUES('old', 'Old', '', 1, 0, 1234)")
        AppDatabase.MIGRATION_28_29.migrate(sql)
        AppDatabase.MIGRATION_29_30.migrate(sql)
        assertEquals(task, tasks.page(TaskFilter.ALL, 0, task.plan.goal).first().single().task)
        assertNull(tasks.projects.project("old").first()!!.workspaceSource)
        assertTrue(tasks.projects.materials("old").first().isEmpty())
        assertEquals(task, tasks.observe("red").first().single())
        assertNull(tasks.projects.membership("red").first())
        assertTrue(runCatching { tasks.projects.create("red", "new", "") }.exceptionOrNull() is ProjectBusy)
        assertEquals("old", tasks.projects.observe().first().single().projectId)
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
                sql.execSQL("DROP TABLE agent_project_materials")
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
                assertEquals(30, db.openHelper.writableDatabase.version)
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
