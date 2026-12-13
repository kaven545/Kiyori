package com.kiyori.data.agent

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import com.ai.assistance.operit.data.model.ChatEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** 检查点只保存用户计划和可复核引用。消息、授权、工具结果保留在各自账本。 */
@Entity(
    tableName = "agent_tasks",
    foreignKeys = [ForeignKey(
        entity = ChatEntity::class, parentColumns = ["id"], childColumns = ["chatId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("chatId", "updatedAt"), Index("projectId", "updatedAt"),
        Index(value = ["updatedAt", "taskId"], orders = [Index.Order.DESC, Index.Order.ASC])],
)
data class AgentTaskRow(
    @PrimaryKey val taskId: String,
    val chatId: String,
    val revision: Long,
    val phase: String,
    val checkpoint: String,
    val updatedAt: Long,
    val projectId: String? = null,
    val searchGoal: String? = null,
)

data class TaskPageRow(
    @androidx.room.Embedded val row: AgentTaskRow, val linkedId: String?, val projectTitle: String?,
    val chatTitle: String,
)

internal data class TaskItem(val task: AgentTask, val linkedId: String?, val projectTitle: String?, val chatTitle: String)

/** 只投影候选会话，不读取消息或任务检查点。保存时在创建事务内比对。 */
data class TaskDestination(
    val id: String, val title: String, val projectId: String?, val projectTitle: String?,
    val projectRevision: Long?, val workspace: String?, val workspaceEnv: String?, val characterCardName: String?,
) : java.io.Serializable

data class WorkspaceConversation(
    @Embedded val destination: TaskDestination,
    val createdAt: Long, val updatedAt: Long, val projectArchived: Boolean?, val groupChat: Boolean,
)

internal enum class TaskFilter(vararg val phases: TaskPhase) {
    ALL(*TaskPhase.entries.toTypedArray()),
    RUNNING(TaskPhase.RUNNING, TaskPhase.STOPPING),
    REVIEW(TaskPhase.REVIEW),
    ACTION(TaskPhase.READY, TaskPhase.PAUSED, TaskPhase.BLOCKED, TaskPhase.UNKNOWN),
    CLOSED(TaskPhase.COMPLETED, TaskPhase.CANCELLED),
}

@Dao
interface AgentTaskDao {
    @Insert suspend fun insert(row: AgentTaskRow)
    @Update suspend fun update(row: AgentTaskRow): Int

    @Query("""
        SELECT c.id, c.title, c.createdAt, c.updatedAt, c.workspace, c.workspaceEnv, c.characterCardName,
            c.characterGroupId IS NOT NULL AS groupChat, p.projectId, p.title AS projectTitle,
            p.revision AS projectRevision, p.archived AS projectArchived
        FROM chats c LEFT JOIN agent_project_chats l ON c.id = l.chatId
        LEFT JOIN agent_projects p ON p.projectId = l.projectId WHERE c.id = :chatId
    """)
    fun conversation(chatId: String): Flow<WorkspaceConversation?>

    @Query("SELECT * FROM agent_tasks WHERE taskId = :taskId")
    suspend fun get(taskId: String): AgentTaskRow?

    @Query("""
        SELECT c.id, c.title, l.projectId, p.title AS projectTitle, p.revision AS projectRevision,
            c.workspace, c.workspaceEnv, c.characterCardName FROM chats c
        LEFT JOIN agent_project_chats l ON l.chatId = c.id
        LEFT JOIN agent_projects p ON p.projectId = l.projectId
        WHERE c.characterGroupId IS NULL AND (l.projectId IS NULL OR p.archived = 0)
          AND (:projectId IS NULL OR l.projectId = :projectId)
          AND (instr(lower(c.title), lower(:query)) > 0 OR instr(lower(p.title), lower(:query)) > 0)
          AND NOT EXISTS (SELECT 1 FROM agent_tasks t WHERE t.chatId = c.id AND t.phase NOT IN ('COMPLETED','CANCELLED'))
        ORDER BY c.updatedAt DESC, c.id LIMIT :limit OFFSET :offset
    """)
    fun destinations(query: String, projectId: String?, limit: Int, offset: Int): Flow<List<TaskDestination>>

    // 目标与检查点同一行提交。任意子串不适合 B-tree，先筛选归属和阶段，限页后才取正文。
    @Query("""
        SELECT t.*, slice.linkedId, slice.projectTitle, slice.chatTitle FROM (
            SELECT a.taskId, a.updatedAt,
                CASE WHEN a.phase = 'REVIEW' THEN 0 WHEN a.phase IN ('UNKNOWN','BLOCKED') THEN 1
                  WHEN a.phase IN ('READY','PAUSED') THEN 2 WHEN a.phase IN ('RUNNING','STOPPING') THEN 3
                  ELSE 4 END AS priority, l.projectId AS linkedId, p.title AS projectTitle, c.title AS chatTitle
            FROM agent_tasks a JOIN chats c ON c.id = a.chatId
            LEFT JOIN agent_project_chats l ON l.chatId = a.chatId AND l.projectId = a.projectId
            LEFT JOIN agent_projects p ON l.projectId = p.projectId
            WHERE a.phase IN (:phases)
              AND (:projectId IS NULL OR l.projectId = :projectId)
              AND (:query = '' OR instr(lower(c.title), lower(:query)) > 0
                OR (:projectId IS NULL AND instr(lower(p.title), lower(:query)) > 0)
                OR instr(lower(a.searchGoal), lower(:query)) > 0)
            ORDER BY priority, a.updatedAt DESC, a.taskId LIMIT :limit OFFSET :offset
        ) slice JOIN agent_tasks t ON t.taskId = slice.taskId
        ORDER BY slice.priority, slice.updatedAt DESC, slice.taskId
    """)
    fun page(phases: List<String>, limit: Int, offset: Int, query: String, projectId: String?): Flow<List<TaskPageRow>>

    @Query("""
        SELECT t.* FROM agent_tasks t
        LEFT JOIN agent_project_chats l ON l.chatId = t.chatId AND l.projectId = t.projectId
        WHERE t.taskId = :id AND t.chatId = :chatId AND l.projectId IS :projectId
    """)
    fun detail(id: String, chatId: String, projectId: String?): Flow<AgentTaskRow?>

    @Query("SELECT * FROM agent_tasks WHERE chatId = :chatId AND phase NOT IN ('COMPLETED','CANCELLED') LIMIT 1")
    suspend fun active(chatId: String): AgentTaskRow?

    @Query("SELECT taskId FROM agent_tasks WHERE phase IN ('RUNNING','STOPPING')")
    suspend fun runningIds(): List<String>

    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND timestamp = :timestamp")
    suspend fun messageCount(chatId: String, timestamp: Long): Int

    @Query("""
        SELECT t.operationId FROM tool_invocation_ledger t
        JOIN provider_executions e ON e.localExecutionId = t.localExecutionId
        WHERE e.chatId = :chatId AND e.messageTimestamp = :timestamp AND e.variantIndex = 0
        ORDER BY t.operationId
    """)
    suspend fun completedOperations(chatId: String, timestamp: Long): List<String>

    @Query("""
        SELECT * FROM agent_tasks WHERE chatId = :chatId
          AND (:activeOnly = 0 OR phase NOT IN ('COMPLETED','CANCELLED'))
        ORDER BY phase IN ('COMPLETED','CANCELLED'), updatedAt DESC, taskId LIMIT 20
    """)
    fun observe(chatId: String, activeOnly: Boolean = false): Flow<List<AgentTaskRow>>

    @Query("""
        SELECT EXISTS(SELECT 1 FROM provider_executions e
            LEFT JOIN tool_invocation_ledger t ON t.localExecutionId = e.localExecutionId
            WHERE e.chatId = :chatId AND e.messageTimestamp = :timestamp AND e.variantIndex = 0
            AND (e.status <> 'COMPLETED' OR (t.status IS NOT NULL AND
                (t.status <> 'COMPLETED' OR t.provider <> e.provider OR t.remoteResponseId IS NOT e.remoteResponseId
                OR t.resultJson IS NULL OR t.completedAt IS NULL))))
    """)
    suspend fun hasUnsettledEvidence(chatId: String, timestamp: Long): Boolean
}

enum class TaskPhase { READY, RUNNING, STOPPING, PAUSED, BLOCKED, UNKNOWN, REVIEW, COMPLETED, CANCELLED }

@Serializable
data class TaskStep(
    val id: String,
    val text: String,
    val acceptedRun: String? = null,
    val calculation: CalculationCheck? = null,
    val stage: EvidenceStage? = null,
)

/** v1 只引用本次回合实际登记的 Responses 身份。其他协议没有这种账本。 */
@Serializable
data class TaskEvidence(
    val messageId: Long,
    val completedAt: Long,
    val executions: List<String>,
    val operations: List<String>,
    val wireSha: String? = null,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault val version: Int = 1,
)

@Serializable
data class TaskAttempt(
    val id: String,
    val stepId: String,
    val planVersion: Int,
    val startedAt: Long,
    val submissionId: String? = null,
    val timestamp: Long? = null,
    val messageDigest: String? = null,
    val acceptedChangeReason: String? = null,
    val calls: Int = 0,
    val endedAt: Long? = null,
    val outcome: String? = null,
    val turnId: Long? = null,
    val evidence: TaskEvidence? = null,
    val sessionId: String? = null,
    val reservedCalls: Int = 0,
    val acceptedAt: Long? = null,
    val acceptance: TaskAcceptance? = null,
    val verification: TaskVerification? = null,
    val reportedInput: Long? = null,
    val reportedOutput: Long? = null,
    val directLimit: Int? = null,
    val advice: TaskAdvice? = null,
) {
    fun authorizedCalls(plan: TaskCheckpoint) = directLimit ?: plan.toolLimit
}

/** 仅保存本次人工授权的子审查。未收到终态表示结果未知，不能再领一次。 */
@Serializable
data class TaskAdvice(
    val startedAt: Long,
    val endedAt: Long? = null,
    val reason: String? = null,
    val scopeId: String? = null,
    val text: String? = null,
    @kotlinx.serialization.Required val version: Int = 1,
)

@Serializable
data class TaskCheckpoint(
    val goal: String,
    val criteria: String,
    val workspace: String?,
    val environment: String?,
    val role: String?,
    val artifact: String?,
    val toolLimit: Int,
    val steps: List<TaskStep>,
    val planVersion: Int = 1,
    val attempts: List<TaskAttempt> = emptyList(),
    val cancelRequested: Boolean = false,
    val artifactDigest: String? = null,
    val projectRevision: Long? = null,
    val policy: TaskPolicy? = null,
    val comparison: ComparisonPlan? = null,
) {
    init {
        if (comparison != null) {
            require(steps.map { it.stage } == EvidenceStage.entries && steps.all { it.calculation == null })
            require(toolLimit == 0 && policy == null && projectRevision != null)
        } else require(steps.none { it.stage != null })
    }

    val next get() = steps.firstOrNull { it.acceptedRun == null }
    val autonomous get() = policy?.autonomous == true
    val remainingCalls get() = if (comparison != null) 0 else ((policy?.callLimit ?: Int.MAX_VALUE) -
        attempts.sumOf { maxOf(it.calls, it.reservedCalls) }).coerceAtLeast(0)
    val remainingAttempts get() = ((policy?.attemptLimit ?: if (comparison != null) TaskPolicy.COMPARISON_ATTEMPTS else 64) - attempts.size).coerceAtLeast(0)
    val exhausted get() = remainingAttempts == 0 || (remainingCalls == 0 && comparison == null)
    val runLimit get() = minOf(when {
        !autonomous -> toolLimit
        next?.calculation != null -> 1
        else -> 0
    }, remainingCalls)
}

data class AgentTask(
    val id: String,
    val chatId: String,
    val revision: Long,
    val phase: TaskPhase,
    val plan: TaskCheckpoint,
    val updatedAt: Long,
    val projectId: String? = null,
) {
    val needsReconciliation get() = plan.attempts.lastOrNull()?.let { previous ->
        plan.steps.none { it.acceptedRun == previous.id }
    } == true
    val terminal get() = phase == TaskPhase.COMPLETED || phase == TaskPhase.CANCELLED
    val running get() = phase == TaskPhase.RUNNING || phase == TaskPhase.STOPPING
}

data class TaskDraft(
    val goal: String,
    val criteria: String,
    val pending: String,
    val artifact: String = "",
    val toolLimit: Int = 12,
    val policy: TaskPolicy? = null,
) {
    val lines get() = pending.lineSequence().map(String::trim).filter(String::isNotBlank).toList()
    val valid get() = goal.isNotBlank() && goal.length <= 1200 && criteria.isNotBlank() &&
        criteria.length <= 800 && pending.length <= 2400 && lines.size in 1..12 &&
        lines.all { it.length <= 400 } && lines.distinct().size == lines.size &&
        toolLimit in 1..64 && policy?.valid != false && artifact.length <= 240 &&
        (artifact.isBlank() || artifact.trim().split('/').all { part ->
            part.isNotBlank() && part != "." && part != ".." &&
                part.none { it == '\\' || it == ':' || it.isISOControl() }
        })
}
