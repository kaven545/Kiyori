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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal const val GOAL_TITLE_LIMIT = 240
internal const val GOAL_DETAILS_LIMIT = 2000
internal const val TASK_TITLE_LIMIT = 200
internal const val TASK_NOTE_LIMIT = 600
internal const val MAX_TASKS_PER_CHAT = 40

/**
 * 在不超过 [maxChars] 个 UTF-16 码元的前提下安全截断字符串，避免切在代理对（如 emoji）中间。
 */
internal fun safeTakeChars(text: String, maxChars: Int): String {
    if (maxChars <= 0 || text.isEmpty()) return ""
    if (text.length <= maxChars) return text
    var end = maxChars
    if (end > 0 && Character.isHighSurrogate(text[end - 1])) {
        end -= 1
    }
    return text.substring(0, end)
}

enum class GoalStatus {
    ACTIVE,
    COMPLETED,
    PAUSED;

    companion object {
        fun parse(raw: String?): GoalStatus = parseOrNull(raw) ?: ACTIVE

        internal fun parseOrNull(raw: String?): GoalStatus? = when (raw?.trim()?.lowercase()) {
            "active" -> ACTIVE
            "completed", "done", "finished" -> COMPLETED
            "paused", "hold", "on_hold" -> PAUSED
            else -> null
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
        fun parse(raw: String?): ChatTaskStatus = parseOrNull(raw) ?: PENDING

        internal fun parseOrNull(raw: String?): ChatTaskStatus? = when (raw?.trim()?.lowercase()) {
            "pending" -> PENDING
            "in_progress", "in-progress", "running", "active", "working" -> IN_PROGRESS
            "done", "completed", "complete", "finished" -> DONE
            "blocked", "failed", "error" -> BLOCKED
            "skipped", "cancelled", "canceled" -> SKIPPED
            else -> null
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

sealed class PlanTaskMutation {
    data object None : PlanTaskMutation()
    data object Clear : PlanTaskMutation()
    data class Replace(val drafts: List<ChatTaskDraft>) : PlanTaskMutation()
    data class Append(val drafts: List<ChatTaskDraft>) : PlanTaskMutation()
    data class UpdateStatus(
        val index: Int?,
        val title: String,
        val status: ChatTaskStatus?,
        val note: String?,
    ) : PlanTaskMutation()
}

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
    val isCompleted: Boolean get() = goal?.let { it.goalStatus == GoalStatus.COMPLETED } ?: allTasksFinished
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
    suspend fun getGoal(chatId: String): ChatGoal?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGoal(goal: ChatGoal)

    @Query("DELETE FROM chat_goals WHERE chatId = :chatId")
    suspend fun deleteGoal(chatId: String): Int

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

    // 两张表独立发射再 combine 会短暂组合新目标和旧任务。每次失效后统一读取提交快照。
    fun observePlan(chatId: String): Flow<ChatPlanSnapshot> =
        database.invalidationTracker.createFlow("chat_goals", "chat_tasks")
            .map { getPlan(chatId) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    fun observePlanBadges(): Flow<Map<String, ChatPlanBadgeRow>> =
        dao.observePlanBadges().map { rows -> rows.associateBy { it.chatId } }.flowOn(Dispatchers.IO)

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

    suspend fun getPlan(chatId: String): ChatPlanSnapshot =
        database.withTransaction { readPlanInTransaction(chatId) }

    private suspend fun readPlanInTransaction(chatId: String) =
        ChatPlanSnapshot(chatId, dao.getGoal(chatId), dao.getTasks(chatId))

    suspend fun setGoal(
        chatId: String,
        title: String,
        details: String = "",
        status: GoalStatus = GoalStatus.ACTIVE,
        author: PlanAuthor = PlanAuthor.USER,
    ): ChatGoal {
        require(title.isNotBlank()) { "Goal title must be 1..$GOAL_TITLE_LIMIT characters" }
        return checkNotNull(
            applyPlanUpdate(
                chatId = chatId,
                goalTitle = title,
                goalDetails = details,
                explicitGoalStatus = status,
                author = author,
            ).goal
        )
    }

    suspend fun updateGoalStatus(
        chatId: String,
        status: GoalStatus,
        author: PlanAuthor = PlanAuthor.USER,
    ): ChatGoal? = database.withTransaction {
        val existing = dao.getGoal(chatId) ?: return@withTransaction null
        val updated = existing.copy(
            status = status.name,
            updatedBy = author.name,
            updatedAt = System.currentTimeMillis(),
        )
        dao.upsertGoal(updated)
        updated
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

    /** 目标、任务和返回快照共用一次事务。任一任务无效时，目标变更也必须回滚。 */
    suspend fun applyPlanUpdate(
        chatId: String,
        clearGoal: Boolean = false,
        goalTitle: String? = null,
        goalDetails: String? = null,
        explicitGoalStatus: GoalStatus? = null,
        taskMutation: PlanTaskMutation = PlanTaskMutation.None,
        author: PlanAuthor = PlanAuthor.AI,
        reuseExistingTaskIds: Boolean = true,
        now: Long = System.currentTimeMillis(),
    ): ChatPlanSnapshot = database.withTransaction {
        requireNotNull(database.chatDao().getChatById(chatId)) { "Chat not found: $chatId" }
        val existing = dao.getGoal(chatId)
        val goal = when {
            clearGoal -> {
                dao.deleteGoal(chatId)
                null
            }
            !goalTitle.isNullOrBlank() || goalDetails != null || explicitGoalStatus != null -> {
                val title = goalTitle?.trim()?.takeIf { it.isNotEmpty() } ?: existing?.title.orEmpty()
                val details = goalDetails?.trim() ?: existing?.details.orEmpty()
                require(title.isNotEmpty() && title.length <= GOAL_TITLE_LIMIT) {
                    "Goal title must be 1..$GOAL_TITLE_LIMIT characters"
                }
                require(details.length <= GOAL_DETAILS_LIMIT) {
                    "Goal details exceed $GOAL_DETAILS_LIMIT characters"
                }
                val updated = ChatGoal(
                    chatId = chatId,
                    title = title,
                    details = details,
                    status = (explicitGoalStatus ?: existing?.goalStatus ?: GoalStatus.ACTIVE).name,
                    updatedBy = author.name,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now,
                )
                dao.upsertGoal(updated)
                updated
            }
            else -> existing
        }

        val previous = dao.getTasks(chatId)
        when (taskMutation) {
            PlanTaskMutation.None -> return@withTransaction ChatPlanSnapshot(chatId, goal, previous)
            PlanTaskMutation.Clear -> dao.clearTasks(chatId)
            is PlanTaskMutation.UpdateStatus -> {
                val task = taskMutation.resolve(previous)
                dao.upsertTask(
                    task.copy(
                        status = taskMutation.status?.name ?: task.status,
                        note = taskMutation.note?.trim()?.let { safeTakeChars(it, TASK_NOTE_LIMIT) } ?: task.note,
                        updatedAt = now,
                    )
                )
            }
            is PlanTaskMutation.Append -> {
                val tasks = buildTasks(chatId, taskMutation.drafts, previous, false, author, now, reuseExistingTaskIds = false)
                if (tasks.isNotEmpty()) dao.upsertTasks(tasks)
            }
            is PlanTaskMutation.Replace -> {
                val tasks = buildTasks(chatId, taskMutation.drafts, previous, true, author, now, reuseExistingTaskIds = reuseExistingTaskIds)
                dao.clearTasks(chatId)
                if (tasks.isNotEmpty()) dao.upsertTasks(tasks)
            }
        }

        val plan = ChatPlanSnapshot(chatId, goal, dao.getTasks(chatId))
        if (explicitGoalStatus != null) plan else syncGoalCompletionInTransaction(plan, previous, now)
    }

    private fun PlanTaskMutation.UpdateStatus.resolve(tasks: List<ChatTask>): ChatTask {
        require(status != null || note != null) { "Provide a status or note for update_status." }
        if (index != null) {
            require(index in 1..tasks.size) { "Task not found for update_status. Provide a valid 1-based index." }
            return tasks[index - 1]
        }
        require(title.isNotBlank()) { "Provide a 1-based index or title for update_status." }
        val exact = tasks.filter { it.title.equals(title, ignoreCase = true) }
        val matches = exact.ifEmpty { tasks.filter { it.title.contains(title, ignoreCase = true) } }
        return requireNotNull(matches.singleOrNull()) {
            "Task title must match exactly one task. Provide a valid 1-based index."
        }
    }

    private fun buildTasks(
        chatId: String,
        drafts: List<ChatTaskDraft>,
        previous: List<ChatTask>,
        replace: Boolean,
        author: PlanAuthor,
        now: Long,
        reuseExistingTaskIds: Boolean = true,
    ): List<ChatTask> {
        val available = if (replace) MAX_TASKS_PER_CHAT else (MAX_TASKS_PER_CHAT - previous.size).coerceAtLeast(0)
        require(drafts.size <= available) { "Maximum $MAX_TASKS_PER_CHAT tasks per chat" }
        require(drafts.all { it.title.isNotBlank() }) { "Task title cannot be empty" }
        val firstOrder = if (replace) 0 else (previous.maxOfOrNull { it.sortOrder } ?: -1) + 1
        // 同名步骤按原顺序一对一复用，重复使用一个主键会被 Room 的 REPLACE 吞掉前一项。
        val reusable = if (replace && reuseExistingTaskIds) previous.toMutableList() else mutableListOf<ChatTask>()
        return drafts.mapIndexed { index, draft ->
            val title = safeTakeChars(draft.title.trim(), TASK_TITLE_LIMIT)
            val match = reusable.indexOfFirst { it.title == title }
            val reused = if (match >= 0) reusable.removeAt(match) else null
            val cleanNote = safeTakeChars(draft.note.trim(), TASK_NOTE_LIMIT)
            ChatTask(
                taskId = reused?.taskId ?: UUID.randomUUID().toString(),
                chatId = chatId,
                title = title,
                note = cleanNote.ifEmpty { reused?.note.orEmpty() },
                status = draft.status.name,
                sortOrder = firstOrder + index,
                createdBy = reused?.createdBy ?: author.name,
                createdAt = reused?.createdAt ?: now,
                updatedAt = now,
            )
        }
    }

    /** 仅任务集合或状态发生变化才联动，改备注、重排或保留原有未决项不能撤销显式目标状态。 */
    private suspend fun syncGoalCompletionInTransaction(
        plan: ChatPlanSnapshot,
        previous: List<ChatTask>,
        now: Long,
    ): ChatPlanSnapshot {
        val goal = plan.goal ?: return plan
        if (plan.tasks.isEmpty() || goal.goalStatus == GoalStatus.PAUSED) return plan
        val oldStatuses = previous.associate { it.taskId to it.taskStatus }
        val changed = plan.tasks.filter { oldStatuses[it.taskId] != it.taskStatus }
        if (changed.isEmpty() && previous.size == plan.tasks.size) return plan
        val nextStatus = when {
            goal.goalStatus == GoalStatus.ACTIVE && plan.allTasksFinished -> GoalStatus.COMPLETED
            goal.goalStatus == GoalStatus.COMPLETED && changed.any {
                it.taskStatus == ChatTaskStatus.PENDING || it.taskStatus == ChatTaskStatus.IN_PROGRESS
            } -> GoalStatus.ACTIVE
            else -> return plan
        }
        val updated = goal.copy(status = nextStatus.name, updatedAt = now)
        dao.upsertGoal(updated)
        return plan.copy(goal = updated)
    }

    suspend fun replaceTasks(
        chatId: String,
        drafts: List<ChatTaskDraft>,
        author: PlanAuthor = PlanAuthor.AI,
    ): List<ChatTask> = applyPlanUpdate(
        chatId, taskMutation = PlanTaskMutation.Replace(drafts), author = author,
    ).tasks

    suspend fun appendTasks(
        chatId: String,
        drafts: List<ChatTaskDraft>,
        author: PlanAuthor = PlanAuthor.AI,
    ): List<ChatTask> = applyPlanUpdate(
        chatId, taskMutation = PlanTaskMutation.Append(drafts), author = author,
    ).tasks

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
            syncGoalCompletionInTransaction(ChatPlanSnapshot(chatId, dao.getGoal(chatId), existing + task), existing, now)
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
            val previous = if (status != null && status != existing.taskStatus) dao.getTasks(existing.chatId) else null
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
            if (previous != null) {
                syncGoalCompletionInTransaction(readPlanInTransaction(existing.chatId), previous, now)
            }
            updated
        }
    }

    suspend fun deleteTask(taskId: String) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction<Unit> {
            val existing = dao.getTaskById(taskId) ?: return@withTransaction
            val previous = dao.getTasks(existing.chatId)
            dao.deleteTaskById(taskId)
            syncGoalCompletionInTransaction(readPlanInTransaction(existing.chatId), previous, now)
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
     * 将 `<plantodo>` 实施计划原子性写入当前对话的 Goal + Tasks（统一复用 [applyPlanUpdate] 事务规则）：
     * - 同名步骤按同目标一对一复用 taskId、创建时间、作者与备注；
     * - 事务内直接返回提交快照，避免并发写者插队；
     * - 全任务已勾选时由 [syncGoalCompletionInTransaction] 自动同步目标完成态，不再无条件写 ACTIVE；
     * - 零步骤场景由调用方显式决定 [clearTasksWhenEmpty]（false=仅更新目标，true=清空旧步骤）。
     */
    suspend fun approvePlanToConversation(
        chatId: String,
        goalTitle: String,
        goalDetails: String,
        taskDrafts: List<ChatTaskDraft>,
        now: Long = System.currentTimeMillis(),
        clearTasksWhenEmpty: Boolean = false,
        author: PlanAuthor = PlanAuthor.AI,
        explicitGoalStatus: GoalStatus? = null,
    ): ChatPlanSnapshot = withContext(Dispatchers.IO) {
        val cleanGoalTitle = safeTakeChars(goalTitle.trim(), GOAL_TITLE_LIMIT).ifBlank { "执行当前计划" }
        val cleanGoalDetails = safeTakeChars(goalDetails.trim(), GOAL_DETAILS_LIMIT)
        val cleanDrafts = taskDrafts
            .mapNotNull { draft ->
                val t = safeTakeChars(draft.title.trim(), TASK_TITLE_LIMIT)
                if (t.isEmpty()) null
                else ChatTaskDraft(
                    title = t,
                    status = draft.status,
                    note = safeTakeChars(draft.note.trim(), TASK_NOTE_LIMIT),
                )
            }
            .take(MAX_TASKS_PER_CHAT)

        val taskMutation = when {
            cleanDrafts.isNotEmpty() -> PlanTaskMutation.Replace(cleanDrafts)
            clearTasksWhenEmpty -> PlanTaskMutation.Clear
            else -> PlanTaskMutation.None
        }
        val existingGoal = dao.getGoal(chatId)
        val sameGoalFamily = existingGoal != null && existingGoal.title.equals(cleanGoalTitle, ignoreCase = true)
        val resolvedExplicitStatus = explicitGoalStatus ?: when {
            cleanDrafts.isNotEmpty() && cleanDrafts.all {
                it.status == ChatTaskStatus.DONE || it.status == ChatTaskStatus.SKIPPED
            } -> GoalStatus.COMPLETED
            existingGoal?.goalStatus == GoalStatus.PAUSED && cleanDrafts.isEmpty() -> GoalStatus.PAUSED
            else -> null
        }

        applyPlanUpdate(
            chatId = chatId,
            goalTitle = cleanGoalTitle,
            goalDetails = cleanGoalDetails,
            explicitGoalStatus = resolvedExplicitStatus,
            taskMutation = taskMutation,
            author = author,
            reuseExistingTaskIds = sameGoalFamily,
            now = now,
        )
    }

    /**
     * 为系统提示词构建当前对话的上下文块（项目 + 文件夹绝对路径 + Goal + Tasks）。
     * 日常无项目/无目标/无任务对话返回空串，零额外 Token 消耗。
     */
    suspend fun buildPromptContext(chatId: String, useEnglish: Boolean): String = withContext(Dispatchers.IO) {
        val chatEntity = database.chatDao().getChatById(chatId)
        val projectWithFolders = projects.getProjectForChatWithFolders(chatId)
        val (_, goal, tasks) = getPlan(chatId)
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
