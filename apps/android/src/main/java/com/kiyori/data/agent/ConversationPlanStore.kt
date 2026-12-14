package com.kiyori.data.agent

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

internal const val GOAL_TITLE_LIMIT = 240
internal const val GOAL_DETAILS_LIMIT = 2000
internal const val TASK_TITLE_LIMIT = 200
internal const val TASK_NOTE_LIMIT = 600
internal const val MAX_TASKS_PER_CHAT = 40

enum class GoalStatus {
    ACTIVE,
    COMPLETED,
    PAUSED;

    companion object {
        fun parse(raw: String?): GoalStatus = when (raw?.trim()?.lowercase()) {
            "completed", "done", "finished" -> COMPLETED
            "paused", "hold", "on_hold" -> PAUSED
            else -> ACTIVE
        }
    }
}

enum class ChatTaskStatus {
    PENDING,
    IN_PROGRESS,
    DONE,
    BLOCKED,
    SKIPPED;

    companion object {
        fun parse(raw: String?): ChatTaskStatus = when (raw?.trim()?.lowercase()) {
            "in_progress", "in-progress", "running", "active", "working" -> IN_PROGRESS
            "done", "completed", "complete", "finished" -> DONE
            "blocked", "failed", "error" -> BLOCKED
            "skipped", "cancelled", "canceled" -> SKIPPED
            else -> PENDING
        }
    }
}

enum class PlanAuthor {
    USER,
    AI;

    companion object {
        fun parse(raw: String?): PlanAuthor =
            if (raw.equals("AI", ignoreCase = true)) AI else USER
    }
}

@Entity(
    tableName = "chat_goals",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ChatGoal(
    @PrimaryKey val chatId: String,
    val title: String,
    val details: String = "",
    val status: String = GoalStatus.ACTIVE.name,
    val updatedBy: String = PlanAuthor.USER.name,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val goalStatus: GoalStatus get() = GoalStatus.parse(status)
    val author: PlanAuthor get() = PlanAuthor.parse(updatedBy)
}

@Entity(
    tableName = "chat_tasks",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("chatId", "sortOrder"),
        Index("chatId", "status"),
    ],
)
data class ChatTask(
    @PrimaryKey val taskId: String,
    val chatId: String,
    val title: String,
    val note: String = "",
    val status: String = ChatTaskStatus.PENDING.name,
    val sortOrder: Int = 0,
    val createdBy: String = PlanAuthor.AI.name,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val taskStatus: ChatTaskStatus get() = ChatTaskStatus.parse(status)
    val author: PlanAuthor get() = PlanAuthor.parse(createdBy)
}

data class ChatTaskDraft(
    val title: String,
    val status: ChatTaskStatus = ChatTaskStatus.PENDING,
    val note: String = "",
)

data class ChatPlanSnapshot(
    val chatId: String,
    val goal: ChatGoal? = null,
    val tasks: List<ChatTask> = emptyList(),
) {
    val totalTasks: Int get() = tasks.size
    val doneTasks: Int get() = tasks.count { it.taskStatus == ChatTaskStatus.DONE }
    val skippedTasks: Int get() = tasks.count { it.taskStatus == ChatTaskStatus.SKIPPED }
    val resolvedTasks: Int get() = doneTasks + skippedTasks
    val inProgressTask: ChatTask? get() = tasks.firstOrNull { it.taskStatus == ChatTaskStatus.IN_PROGRESS }
    val nextPendingTask: ChatTask? get() = tasks.firstOrNull { it.taskStatus == ChatTaskStatus.PENDING }
    val blockedCount: Int get() = tasks.count { it.taskStatus == ChatTaskStatus.BLOCKED }
    val hasContent: Boolean get() = goal != null || tasks.isNotEmpty()
    val allTasksFinished: Boolean get() = tasks.isNotEmpty() && resolvedTasks == totalTasks
    val progressFraction: Float
        get() = if (totalTasks == 0) 0f else (resolvedTasks.toFloat() / totalTasks.toFloat()).coerceIn(0f, 1f)
}

data class ChatPlanBadgeRow(
    val chatId: String,
    val hasGoal: Boolean,
    val totalTasks: Int,
    val doneTasks: Int,
    val inProgressCount: Int,
    val blockedCount: Int,
)

data class ChatWorkspaceHeaderRow(
    val id: String,
    val title: String,
    val workspace: String?,
    val workspaceEnv: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val characterCardName: String?,
    val characterGroupId: String?,
)

data class ConversationWorkspaceSnapshot(
    val chatId: String,
    val chatTitle: String,
    val workspace: String?,
    val workspaceEnv: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val characterCardName: String?,
    val isGroupChat: Boolean,
    val projectWithFolders: ProjectWithFolders?,
    val plan: ChatPlanSnapshot,
)

@Dao
interface ConversationPlanDao {
    @Query(
        """
        SELECT id, title, workspace, workspaceEnv, createdAt, updatedAt, characterCardName, characterGroupId
        FROM chats WHERE id = :chatId LIMIT 1
        """
    )
    fun observeChatHeader(chatId: String): Flow<ChatWorkspaceHeaderRow?>

    @Query("SELECT * FROM chat_goals WHERE chatId = :chatId LIMIT 1")
    fun observeGoal(chatId: String): Flow<ChatGoal?>

    @Query("SELECT * FROM chat_goals WHERE chatId = :chatId LIMIT 1")
    suspend fun getGoal(chatId: String): ChatGoal?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGoal(goal: ChatGoal)

    @Query("DELETE FROM chat_goals WHERE chatId = :chatId")
    suspend fun deleteGoal(chatId: String): Int

    @Query("SELECT * FROM chat_tasks WHERE chatId = :chatId ORDER BY sortOrder ASC, createdAt ASC, taskId ASC")
    fun observeTasks(chatId: String): Flow<List<ChatTask>>

    @Query("SELECT * FROM chat_tasks WHERE chatId = :chatId ORDER BY sortOrder ASC, createdAt ASC, taskId ASC")
    suspend fun getTasks(chatId: String): List<ChatTask>

    @Query("SELECT * FROM chat_tasks WHERE taskId = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: String): ChatTask?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTasks(tasks: List<ChatTask>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: ChatTask)

    @Query("DELETE FROM chat_tasks WHERE taskId = :taskId")
    suspend fun deleteTaskById(taskId: String): Int

    @Query("DELETE FROM chat_tasks WHERE chatId = :chatId")
    suspend fun clearTasks(chatId: String): Int

    @Query("DELETE FROM chat_tasks WHERE chatId = :chatId AND status IN ('DONE', 'SKIPPED')")
    suspend fun clearFinishedTasks(chatId: String): Int

    @Query(
        """
        SELECT c.id AS chatId,
          EXISTS(SELECT 1 FROM chat_goals g WHERE g.chatId = c.id) AS hasGoal,
          (SELECT COUNT(*) FROM chat_tasks t WHERE t.chatId = c.id) AS totalTasks,
          (SELECT COUNT(*) FROM chat_tasks t WHERE t.chatId = c.id AND t.status IN ('DONE', 'SKIPPED')) AS doneTasks,
          (SELECT COUNT(*) FROM chat_tasks t WHERE t.chatId = c.id AND t.status = 'IN_PROGRESS') AS inProgressCount,
          (SELECT COUNT(*) FROM chat_tasks t WHERE t.chatId = c.id AND t.status = 'BLOCKED') AS blockedCount
        FROM chats c
        WHERE EXISTS(SELECT 1 FROM chat_goals g WHERE g.chatId = c.id)
           OR EXISTS(SELECT 1 FROM chat_tasks t WHERE t.chatId = c.id)
        """
    )
    fun observePlanBadges(): Flow<List<ChatPlanBadgeRow>>
}

class ConversationWorkspaceRepository(private val database: AppDatabase) {
    private val dao get() = database.conversationPlanDao()
    val projects = AgentProjectRepository(database)

    fun observePlan(chatId: String): Flow<ChatPlanSnapshot> =
        combine(dao.observeGoal(chatId), dao.observeTasks(chatId)) { goal, tasks ->
            ChatPlanSnapshot(chatId = chatId, goal = goal, tasks = tasks)
        }.flowOn(Dispatchers.IO)

    fun observePlanBadges(): Flow<Map<String, ChatPlanBadgeRow>> =
        dao.observePlanBadges().flowOn(Dispatchers.IO).let { flow ->
            combine(flow) { array -> array[0].associateBy { it.chatId } }
        }

    fun observeWorkspaceSnapshot(chatId: String): Flow<ConversationWorkspaceSnapshot?> =
        combine(
            dao.observeChatHeader(chatId),
            projects.observeProjectForChat(chatId),
            observePlan(chatId),
        ) { header, projectWithFolders, plan ->
            header?.let {
                ConversationWorkspaceSnapshot(
                    chatId = it.id,
                    chatTitle = it.title,
                    workspace = it.workspace,
                    workspaceEnv = it.workspaceEnv,
                    createdAt = it.createdAt,
                    updatedAt = it.updatedAt,
                    characterCardName = it.characterCardName,
                    isGroupChat = it.characterGroupId != null,
                    projectWithFolders = projectWithFolders,
                    plan = plan,
                )
            }
        }.flowOn(Dispatchers.IO)

    suspend fun getPlan(chatId: String): ChatPlanSnapshot = withContext(Dispatchers.IO) {
        ChatPlanSnapshot(
            chatId = chatId,
            goal = dao.getGoal(chatId),
            tasks = dao.getTasks(chatId),
        )
    }

    suspend fun setGoal(
        chatId: String,
        title: String,
        details: String = "",
        status: GoalStatus = GoalStatus.ACTIVE,
        author: PlanAuthor = PlanAuthor.USER,
    ): ChatGoal = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanDetails = details.trim()
        require(cleanTitle.isNotEmpty() && cleanTitle.length <= GOAL_TITLE_LIMIT) {
            "Goal title must be 1..$GOAL_TITLE_LIMIT characters"
        }
        require(cleanDetails.length <= GOAL_DETAILS_LIMIT) {
            "Goal details exceed $GOAL_DETAILS_LIMIT characters"
        }
        val now = System.currentTimeMillis()
        database.withTransaction {
            requireNotNull(database.chatDao().getChatById(chatId)) { "Chat not found: $chatId" }
            val existing = dao.getGoal(chatId)
            val goal = ChatGoal(
                chatId = chatId,
                title = cleanTitle,
                details = cleanDetails,
                status = status.name,
                updatedBy = author.name,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            )
            dao.upsertGoal(goal)
            goal
        }
    }

    suspend fun updateGoalStatus(
        chatId: String,
        status: GoalStatus,
        author: PlanAuthor = PlanAuthor.USER,
    ): ChatGoal? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val existing = dao.getGoal(chatId) ?: return@withTransaction null
            val updated = existing.copy(
                status = status.name,
                updatedBy = author.name,
                updatedAt = now,
            )
            dao.upsertGoal(updated)
            updated
        }
    }

    suspend fun clearGoal(chatId: String) = withContext(Dispatchers.IO) {
        dao.deleteGoal(chatId)
    }

    /** 一次性清空当前对话的目标与全部任务（供用户手动重置已完成计划）。 */
    suspend fun clearPlan(chatId: String) = withContext(Dispatchers.IO) {
        database.withTransaction {
            dao.deleteGoal(chatId)
            dao.clearTasks(chatId)
        }
    }

    /**
     * 任务状态变更后同步目标完成状态：
     * - 当存在任务且全部进入终态（DONE / SKIPPED）时，自动将 ACTIVE 目标标记为 COMPLETED（不静默删除，保留复盘记录）；
     * - 当已完成目标下仍有未结束任务（例如新追加任务或重新打开某项）时，自动恢复为 ACTIVE。
     */
    private suspend fun syncGoalCompletionInTransaction(chatId: String, now: Long) {
        val goal = dao.getGoal(chatId) ?: return
        val tasks = dao.getTasks(chatId)
        if (tasks.isEmpty()) return
        val allFinished = tasks.all {
            val s = it.taskStatus
            s == ChatTaskStatus.DONE || s == ChatTaskStatus.SKIPPED
        }
        val currentStatus = goal.goalStatus
        if (allFinished && currentStatus == GoalStatus.ACTIVE) {
            dao.upsertGoal(goal.copy(status = GoalStatus.COMPLETED.name, updatedAt = now))
        } else if (!allFinished && currentStatus == GoalStatus.COMPLETED) {
            dao.upsertGoal(goal.copy(status = GoalStatus.ACTIVE.name, updatedAt = now))
        }
    }

    /**
     * 原子替换当前对话的任务列表（类似 Antigravity update_steps / Codex plan）。
     * 对标题相同的已有任务保留原 taskId 和 createdAt，保持 UI 动画与列表稳定。
     */
    suspend fun replaceTasks(
        chatId: String,
        drafts: List<ChatTaskDraft>,
        author: PlanAuthor = PlanAuthor.AI,
    ): List<ChatTask> = withContext(Dispatchers.IO) {
        val cleanDrafts = drafts
            .mapNotNull { draft ->
                val cleanTitle = draft.title.trim()
                if (cleanTitle.isEmpty()) null
                else ChatTaskDraft(
                    title = cleanTitle.take(TASK_TITLE_LIMIT),
                    status = draft.status,
                    note = draft.note.trim().take(TASK_NOTE_LIMIT),
                )
            }
            .take(MAX_TASKS_PER_CHAT)
        val now = System.currentTimeMillis()
        database.withTransaction {
            requireNotNull(database.chatDao().getChatById(chatId)) { "Chat not found: $chatId" }
            val existingByTitle = dao.getTasks(chatId).associateBy { it.title }
            val next = cleanDrafts.mapIndexed { index, draft ->
                val reused = existingByTitle[draft.title]
                ChatTask(
                    taskId = reused?.taskId ?: UUID.randomUUID().toString(),
                    chatId = chatId,
                    title = draft.title,
                    note = draft.note,
                    status = draft.status.name,
                    sortOrder = index,
                    createdBy = reused?.createdBy ?: author.name,
                    createdAt = reused?.createdAt ?: now,
                    updatedAt = now,
                )
            }
            dao.clearTasks(chatId)
            if (next.isNotEmpty()) {
                dao.upsertTasks(next)
            }
            syncGoalCompletionInTransaction(chatId, now)
            next
        }
    }

    suspend fun appendTasks(
        chatId: String,
        drafts: List<ChatTaskDraft>,
        author: PlanAuthor = PlanAuthor.AI,
    ): List<ChatTask> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            requireNotNull(database.chatDao().getChatById(chatId)) { "Chat not found: $chatId" }
            val existing = dao.getTasks(chatId)
            val remainingSlots = (MAX_TASKS_PER_CHAT - existing.size).coerceAtLeast(0)
            val startOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val toInsert = drafts
                .mapNotNull { draft ->
                    val cleanTitle = draft.title.trim()
                    if (cleanTitle.isEmpty()) null
                    else ChatTaskDraft(
                        title = cleanTitle.take(TASK_TITLE_LIMIT),
                        status = draft.status,
                        note = draft.note.trim().take(TASK_NOTE_LIMIT),
                    )
                }
                .take(remainingSlots)
                .mapIndexed { offset, draft ->
                    ChatTask(
                        taskId = UUID.randomUUID().toString(),
                        chatId = chatId,
                        title = draft.title,
                        note = draft.note,
                        status = draft.status.name,
                        sortOrder = startOrder + offset,
                        createdBy = author.name,
                        createdAt = now,
                        updatedAt = now,
                    )
                }
            if (toInsert.isNotEmpty()) {
                dao.upsertTasks(toInsert)
            }
            syncGoalCompletionInTransaction(chatId, now)
            dao.getTasks(chatId)
        }
    }

    suspend fun addTask(
        chatId: String,
        title: String,
        note: String = "",
        status: ChatTaskStatus = ChatTaskStatus.PENDING,
        author: PlanAuthor = PlanAuthor.USER,
    ): ChatTask = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty() && cleanTitle.length <= TASK_TITLE_LIMIT) {
            "Task title must be 1..$TASK_TITLE_LIMIT characters"
        }
        val cleanNote = note.trim().take(TASK_NOTE_LIMIT)
        val now = System.currentTimeMillis()
        database.withTransaction {
            requireNotNull(database.chatDao().getChatById(chatId)) { "Chat not found: $chatId" }
            val existing = dao.getTasks(chatId)
            require(existing.size < MAX_TASKS_PER_CHAT) { "Maximum $MAX_TASKS_PER_CHAT tasks per chat" }
            val task = ChatTask(
                taskId = UUID.randomUUID().toString(),
                chatId = chatId,
                title = cleanTitle,
                note = cleanNote,
                status = status.name,
                sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                createdBy = author.name,
                createdAt = now,
                updatedAt = now,
            )
            dao.upsertTask(task)
            syncGoalCompletionInTransaction(chatId, now)
            task
        }
    }

    suspend fun updateTask(
        taskId: String,
        title: String? = null,
        note: String? = null,
        status: ChatTaskStatus? = null,
    ): ChatTask? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val existing = dao.getTaskById(taskId) ?: return@withTransaction null
            val nextTitle = title?.trim()?.takeIf { it.isNotEmpty() }?.take(TASK_TITLE_LIMIT) ?: existing.title
            val nextNote = note?.trim()?.take(TASK_NOTE_LIMIT) ?: existing.note
            val nextStatus = status?.name ?: existing.status
            val updated = existing.copy(
                title = nextTitle,
                note = nextNote,
                status = nextStatus,
                updatedAt = now,
            )
            dao.upsertTask(updated)
            syncGoalCompletionInTransaction(existing.chatId, now)
            updated
        }
    }

    suspend fun deleteTask(taskId: String) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val existing = dao.getTaskById(taskId)
            dao.deleteTaskById(taskId)
            if (existing != null) {
                syncGoalCompletionInTransaction(existing.chatId, now)
            }
        }
    }

    suspend fun clearTasks(chatId: String) = withContext(Dispatchers.IO) {
        dao.clearTasks(chatId)
    }

    suspend fun clearFinishedTasks(chatId: String) = withContext(Dispatchers.IO) {
        dao.clearFinishedTasks(chatId)
    }

    suspend fun isPlanModeEnabled(chatId: String): Boolean = withContext(Dispatchers.IO) {
        database.chatDao().isChatPlanModeEnabled(chatId) == true
    }

    fun observePlanModeEnabled(chatId: String): Flow<Boolean> =
        database.chatDao().observeChatPlanModeEnabled(chatId)
            .let { flow -> combine(flow) { array -> array[0] == true } }
            .flowOn(Dispatchers.IO)

    suspend fun setPlanModeEnabled(chatId: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        database.chatDao().updateChatPlanMode(chatId, enabled) == 1
    }

    /**
     * 将 `<plantodo>` 实施计划原子性写入当前对话的 Goal + Tasks，
     * 使顶部进度胶囊与工作台立即接管执行进度；保持用户的计划模式偏好不被静默关闭。
     */
    suspend fun approvePlanToConversation(
        chatId: String,
        goalTitle: String,
        goalDetails: String,
        taskDrafts: List<ChatTaskDraft>,
        now: Long = System.currentTimeMillis(),
    ): ChatPlanSnapshot = withContext(Dispatchers.IO) {
        val cleanGoalTitle = goalTitle.trim().take(GOAL_TITLE_LIMIT).ifBlank { "执行当前计划" }
        val cleanGoalDetails = goalDetails.trim().take(GOAL_DETAILS_LIMIT)
        val cleanDrafts = taskDrafts
            .mapNotNull { draft ->
                val t = draft.title.trim().take(TASK_TITLE_LIMIT)
                if (t.isEmpty()) null
                else ChatTaskDraft(
                    title = t,
                    status = draft.status,
                    note = draft.note.trim().take(TASK_NOTE_LIMIT),
                )
            }
            .take(MAX_TASKS_PER_CHAT)

        database.withTransaction {
            val existingGoal = dao.getGoal(chatId)
            val goal = ChatGoal(
                chatId = chatId,
                title = cleanGoalTitle,
                details = cleanGoalDetails,
                status = GoalStatus.ACTIVE.name,
                updatedBy = PlanAuthor.AI.name,
                createdAt = existingGoal?.createdAt ?: now,
                updatedAt = now,
            )
            dao.upsertGoal(goal)
            if (cleanDrafts.isNotEmpty()) {
                dao.clearTasks(chatId)
                val entities = cleanDrafts.mapIndexed { index, draft ->
                    ChatTask(
                        taskId = UUID.randomUUID().toString(),
                        chatId = chatId,
                        title = draft.title,
                        note = draft.note,
                        status = draft.status.name,
                        sortOrder = index,
                        createdBy = PlanAuthor.AI.name,
                        createdAt = now + index,
                        updatedAt = now + index,
                    )
                }
                dao.upsertTasks(entities)
            }
        }
        getPlan(chatId)
    }

    /**
     * 为系统提示词构建当前对话的上下文块（项目 + 文件夹绝对路径 + Goal + Tasks）。
     * 日常无项目/无目标/无任务对话返回空串，零额外 Token 消耗。
     */
    suspend fun buildPromptContext(chatId: String, useEnglish: Boolean): String = withContext(Dispatchers.IO) {
        val chatEntity = database.chatDao().getChatById(chatId)
        val projectWithFolders = projects.getProjectForChatWithFolders(chatId)
        val goal = dao.getGoal(chatId)
        val tasks = dao.getTasks(chatId)
        if (projectWithFolders == null && goal == null && tasks.isEmpty()) return@withContext ""
        val activeWorkspace = chatEntity?.workspace?.takeIf { it.isNotBlank() }
        buildString {
            appendLine(if (useEnglish) "CONVERSATION PROJECT & PLAN CONTEXT:" else "当前对话项目与计划上下文：")
            if (projectWithFolders != null) {
                val p = projectWithFolders.project
                appendLine(if (useEnglish) "- Project: ${p.title}" else "- 所属项目：${p.title}")
                if (p.description.isNotBlank()) {
                    appendLine(
                        if (useEnglish) "- Project notes: ${p.description}"
                        else "- 项目说明：${p.description}"
                    )
                }
                if (projectWithFolders.folders.isNotEmpty()) {
                    appendLine(
                        if (useEnglish) "- Project folder absolute paths:"
                        else "- 项目绑定的目录绝对路径："
                    )
                    projectWithFolders.folders.forEachIndexed { index, folder ->
                        val tags = buildList {
                            if (index == 0) add(if (useEnglish) "primary" else "主目录")
                            if (folder.path == activeWorkspace) add(if (useEnglish) "active" else "当前焦点")
                        }
                        val suffix = if (tags.isEmpty()) "" else " (${tags.joinToString(", ")})"
                        appendLine("  - `${folder.path}`$suffix")
                    }
                }
            }
            if (goal != null) {
                appendLine(
                    if (useEnglish) "- Conversation Goal [${goal.status}]: ${goal.title}"
                    else "- 当前对话目标 [${goal.status}]：${goal.title}"
                )
                if (goal.details.isNotBlank()) {
                    appendLine(
                        if (useEnglish) "  Details: ${goal.details}"
                        else "  补充说明：${goal.details}"
                    )
                }
            }
            if (tasks.isNotEmpty()) {
                val done = tasks.count { it.taskStatus == ChatTaskStatus.DONE || it.taskStatus == ChatTaskStatus.SKIPPED }
                appendLine(
                    if (useEnglish) "- Planned Tasks ($done/${tasks.size} resolved):"
                    else "- 已规划任务（$done/${tasks.size} 已完成）："
                )
                tasks.forEachIndexed { index, task ->
                    val noteSuffix = if (task.note.isNotBlank()) " — ${task.note}" else ""
                    appendLine("  ${index + 1}. [${task.status.lowercase()}] ${task.title}$noteSuffix")
                }
            }
            appendLine(
                if (useEnglish) {
                    "- For multi-step goals, call `manage_conversation_plan` to set/update the conversation goal and maintain live task progress (`pending`, `in_progress`, `done`, `blocked`, `skipped`). Treat project paths as user-provided references; follow active workspace environment and tool permissions."
                } else {
                    "- 推进多步骤目标时，请主动调用 `manage_conversation_plan` 工具维护本对话的目标与任务进度（`pending` / `in_progress` / `done` / `blocked` / `skipped`）。项目路径为用户提供的工作目录参考，实际文件与终端操作仍以当前对话工作区环境与权限规则为准。"
                }
            )
        }.trimEnd()
    }

    companion object {
        fun open(context: android.content.Context): ConversationWorkspaceRepository =
            ConversationWorkspaceRepository(AppDatabase.getDatabase(context.applicationContext))
    }
}

/** 仅供 AppDatabase.MIGRATION_29_30 在升级历史 v29 备份时提取旧 checkpoint 中的 goal 字符串。 */
internal fun migratedTaskGoal(raw: String): String? = try {
    var goal: String? = null
    JsonReader(raw.reader()).use { input ->
        input.strictness = Strictness.STRICT
        if (input.peek() != JsonToken.BEGIN_OBJECT) return null
        input.beginObject()
        val seen = hashSetOf<String>()
        while (input.hasNext()) {
            val name = input.nextName()
            if (!seen.add(name)) return null
            if (name == "goal" && input.peek() == JsonToken.STRING) {
                goal = input.nextString()
            } else {
                input.skipValue()
            }
        }
        input.endObject()
    }
    goal?.takeIf { it.isNotBlank() && it.length <= 1200 }
} catch (_: IOException) {
    null
} catch (_: IllegalStateException) {
    null
}
