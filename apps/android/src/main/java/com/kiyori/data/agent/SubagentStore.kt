package com.kiyori.data.agent

import androidx.room.ColumnInfo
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

const val SUBAGENT_TASK_LABEL_LIMIT = 120
const val SUBAGENT_NAME_LIMIT = 48
const val SUBAGENT_SUMMARY_LIMIT = 600
const val SUBAGENT_ERROR_LIMIT = 400
const val SUBAGENT_TREE_HARD_DEPTH_CAP = 8

/** 所有托管子对话创建、继承删除与批量清理共享的谱系写锁。 */
internal val subagentTreeMutationMutex = Mutex()

enum class SubagentMode(val wire: String) {
    ONE_SHOT("one_shot"),
    CONTINUABLE("continuable");

    companion object {
        fun parseStrictOrNull(raw: String?): SubagentMode? = when (raw?.trim()?.lowercase()) {
            "continuable", "resumable", "persistent" -> CONTINUABLE
            "one_shot", "oneshot", "one-shot" -> ONE_SHOT
            else -> null
        }

        fun parse(raw: String?): SubagentMode = parseStrictOrNull(raw) ?: ONE_SHOT
    }
}

enum class SubagentSpawnType(val wire: String) {
    FRESH("fresh"),
    FORK("fork");

    companion object {
        fun parse(raw: String?): SubagentSpawnType = when (raw?.trim()?.lowercase()) {
            "fork", "forked" -> FORK
            else -> FRESH
        }
    }
}

enum class SubagentRunStatus(val wire: String) {
    IDLE("idle"),
    RUNNING("running"),
    AWAITING_APPROVAL("awaiting_approval"),
    COMPLETED("completed"),
    FAILED("failed"),
    CANCELLED("cancelled");

    val isActive: Boolean
        get() = this == RUNNING || this == AWAITING_APPROVAL

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED

    companion object {
        fun parse(raw: String?): SubagentRunStatus = when (raw?.trim()?.lowercase()) {
            "running", "queued" -> RUNNING
            "awaiting_approval" -> AWAITING_APPROVAL
            "completed", "done", "succeeded" -> COMPLETED
            "failed", "error" -> FAILED
            "cancelled", "canceled", "interrupted" -> CANCELLED
            else -> IDLE
        }
    }
}

/**
 * 协调器内存态实时执行阶段（零 Room 迁移扩展排队/取消中细粒度语义）。
 */
enum class SubagentLivePhase(val wire: String) {
    IDLE("idle"),
    QUEUED("queued"),
    RUNNING("running"),
    AWAITING_APPROVAL("awaiting_approval"),
    CANCELLING("cancelling");

    val isBusy: Boolean
        get() = this != IDLE
}

/**
 * 结构化繁忙原因码，供父智能体与内联工具卡精准决策（等待、审批或避让人工交互）。
 */
enum class SubagentBusyReason(val wire: String) {
    QUEUED("queued"),
    RUNNING("running"),
    AWAITING_APPROVAL("awaiting_approval"),
    USER_INTERACTING("user_interacting");
}

/**
 * `message_subagent` 遇到目标仍在执行时的处理策略。
 */
enum class SubagentOnBusyPolicy(val wire: String) {
    REJECT("reject"),
    WAIT("wait"),
    INTERRUPT_AND_SEND("interrupt_and_send");

    companion object {
        fun parse(raw: String?): SubagentOnBusyPolicy = when (raw?.trim()?.lowercase()) {
            null, "", "reject" -> REJECT
            "wait" -> WAIT
            "interrupt_and_send" -> INTERRUPT_AND_SEND
            else -> throw IllegalArgumentException("on_busy must be reject, wait or interrupt_and_send")
        }
    }
}

enum class SubagentPermissionProfile(val wire: String, val rank: Int) {
    NO_TOOLS("no_tools", 0),
    READ_ONLY("read_only", 1),
    WORKSPACE_WRITE("workspace_write", 2),
    FULL("full", 3);

    /** 单调递减交集：子智能体权限绝不超过父智能体或策略上限。 */
    fun intersect(other: SubagentPermissionProfile): SubagentPermissionProfile =
        if (this.rank <= other.rank) this else other

    val isReadOnlyOrLower: Boolean
        get() = rank <= READ_ONLY.rank

    companion object {
        fun parseStrictOrNull(raw: String?): SubagentPermissionProfile? = when (raw?.trim()?.lowercase()) {
            "no_tools", "none", "pure", "reasoning", "disabled" -> NO_TOOLS
            "read_only", "readonly", "read-only", "inspect" -> READ_ONLY
            "workspace_write", "workspace", "write", "scoped", "standard" -> WORKSPACE_WRITE
            "full", "inherit", "all", "unrestricted" -> FULL
            else -> null
        }

        fun parse(
            raw: String?,
            fallback: SubagentPermissionProfile = READ_ONLY,
        ): SubagentPermissionProfile = parseStrictOrNull(raw) ?: fallback
    }
}

enum class SubagentApprovalMode(val wire: String, val strictnessRank: Int) {
    INHERIT("inherit", 2),
    ASK_WRITES_ONLY("ask_writes_only", 1),
    AUTO_ALLOW("auto_allow", 0);

    /** 审批策略只能趋严，子智能体不可自行降级为更宽松的免审批模式。 */
    fun restrictWith(parent: SubagentApprovalMode): SubagentApprovalMode =
        if (this.strictnessRank >= parent.strictnessRank) this else parent

    companion object {
        fun parseStrictOrNull(raw: String?): SubagentApprovalMode? = when (raw?.trim()?.lowercase()) {
            "ask_writes_only", "writes_only", "ask_writes" -> ASK_WRITES_ONLY
            "auto_allow", "auto", "allow" -> AUTO_ALLOW
            "inherit", "follow_parent", "default" -> INHERIT
            else -> null
        }

        fun parse(
            raw: String?,
            fallback: SubagentApprovalMode = INHERIT,
        ): SubagentApprovalMode = parseStrictOrNull(raw) ?: fallback
    }
}

/**
 * 子智能体显式有限状态机（Explicit FSM）：
 * - 默认所有子智能体在终态后均支持无缝续聊（用户直接发送或主智能体 `message_subagent`）；
 * - 若原记录标记为 `ONE_SHOT`，再次进入 `RUNNING` 时会自动升级为 `CONTINUABLE`，不再锁死底部输入框。
 */
object SubagentStateMachine {
    fun canTransition(
        from: SubagentRunStatus,
        to: SubagentRunStatus,
        @Suppress("UNUSED_PARAMETER") mode: SubagentMode,
    ): Boolean {
        return when (from) {
            SubagentRunStatus.IDLE -> to == SubagentRunStatus.RUNNING || to == SubagentRunStatus.CANCELLED
            SubagentRunStatus.RUNNING -> to == SubagentRunStatus.AWAITING_APPROVAL || to.isTerminal
            SubagentRunStatus.AWAITING_APPROVAL -> to == SubagentRunStatus.RUNNING || to.isTerminal
            SubagentRunStatus.COMPLETED,
            SubagentRunStatus.FAILED,
            SubagentRunStatus.CANCELLED -> to == SubagentRunStatus.RUNNING
        }
    }

    // 审批结束后恢复 RUNNING 仍属原回合，不能借此重置计时或占用另一个执行槽位。
    fun canStartTurn(session: SubagentSessionEntity): Boolean =
        !session.runStatus.isActive && canTransition(session.runStatus, SubagentRunStatus.RUNNING, session.subagentMode)
}

/**
 * 子智能体可选模型路由（对应 ModelConfigManager 中的配置 ID + 模型列表索引）。
 */
data class SubagentModelRoute(
    val configId: String,
    val modelIndex: Int = 0,
) {
    val routeKey: String
        get() = "$configId:$modelIndex"

    companion object {
        fun parseList(rawJson: String?): List<SubagentModelRoute> {
            val trimmed = rawJson?.trim().orEmpty()
            if (trimmed.isEmpty() || !trimmed.startsWith("[")) return emptyList()
            return runCatching {
                val array = JSONArray(trimmed)
                val seen = LinkedHashSet<String>()
                val routes = mutableListOf<SubagentModelRoute>()
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val configId = obj.optString("configId").trim()
                    if (configId.isEmpty()) continue
                    val modelIndex = obj.optInt("modelIndex", 0).coerceAtLeast(0)
                    val route = SubagentModelRoute(configId = configId, modelIndex = modelIndex)
                    if (seen.add(route.routeKey)) {
                        routes += route
                    }
                }
                routes
            }.getOrDefault(emptyList())
        }

        fun serializeList(routes: List<SubagentModelRoute>): String {
            val array = JSONArray()
            val seen = LinkedHashSet<String>()
            routes.forEach { route ->
                val cleanConfigId = route.configId.trim()
                if (cleanConfigId.isNotEmpty()) {
                    val normalized = SubagentModelRoute(cleanConfigId, route.modelIndex.coerceAtLeast(0))
                    if (seen.add(normalized.routeKey)) {
                        array.put(
                            JSONObject().apply {
                                put("configId", normalized.configId)
                                put("modelIndex", normalized.modelIndex)
                            }
                        )
                    }
                }
            }
            return array.toString()
        }
    }
}

enum class SubagentModelSelectionResult {
    APPLIED,
    UNCHANGED,
    REJECTED_LAST_AVAILABLE,
    REJECTED_NO_AVAILABLE,
    REJECTED_UNAVAILABLE,
}

data class SubagentModelSelectionState(
    val enabled: Boolean = false,
    val routes: List<SubagentModelRoute> = emptyList(),
)

/**
 * 模型白名单的纯状态机：唯一合法性条件是“开启时至少保留一个当前可用模型”。
 * ApiPreferences 在 DataStore edit 内基于最新持久值调用本函数，快速连点不会互相覆盖。
 */
internal fun applySubagentModelToggle(
    state: SubagentModelSelectionState,
    enabled: Boolean,
    validRouteKeys: Set<String>,
): Pair<SubagentModelSelectionState, SubagentModelSelectionResult> {
    if (!enabled) {
        return if (state.enabled) {
            state.copy(enabled = false) to SubagentModelSelectionResult.APPLIED
        } else {
            state to SubagentModelSelectionResult.UNCHANGED
        }
    }
    if (state.routes.none { it.routeKey in validRouteKeys }) {
        return state to SubagentModelSelectionResult.REJECTED_NO_AVAILABLE
    }
    return if (state.enabled) {
        state to SubagentModelSelectionResult.UNCHANGED
    } else {
        state.copy(enabled = true) to SubagentModelSelectionResult.APPLIED
    }
}

internal fun applySubagentModelRouteSelection(
    state: SubagentModelSelectionState,
    route: SubagentModelRoute,
    selected: Boolean,
    validRouteKeys: Set<String>,
    enableAfterSelect: Boolean,
): Pair<SubagentModelSelectionState, SubagentModelSelectionResult> {
    val isSelected = state.routes.any { it.routeKey == route.routeKey }
    if (selected == isSelected) {
        if (selected && enableAfterSelect && !state.enabled && route.routeKey in validRouteKeys) {
            return applySubagentModelToggle(state, true, validRouteKeys)
        }
        return state to SubagentModelSelectionResult.UNCHANGED
    }
    if (selected) {
        if (route.routeKey !in validRouteKeys) {
            return state to SubagentModelSelectionResult.REJECTED_UNAVAILABLE
        }
        val updated = state.routes + route
        val next = if (enableAfterSelect) state.copy(enabled = true, routes = updated) else state.copy(routes = updated)
        return next to SubagentModelSelectionResult.APPLIED
    }
    val remaining = state.routes.filterNot { it.routeKey == route.routeKey }
    if (state.enabled && remaining.none { it.routeKey in validRouteKeys }) {
        return state to SubagentModelSelectionResult.REJECTED_LAST_AVAILABLE
    }
    return state.copy(routes = remaining) to SubagentModelSelectionResult.APPLIED
}

/**
 * 子智能体会话元数据（Room v33 正交表，与 ChatEntity.parentChatId 对话分支互不冲突）。
 * - `childChatId` 指向 `chats(id)` 并启用 `ON DELETE CASCADE`。
 * - `teamId` / `teamRole` 预留给未来智能体团队扩展，一期恒为 null。
 */
@Entity(
    tableName = "subagent_sessions",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["childChatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["parentChatId"]),
        Index(value = ["rootChatId"]),
        Index(value = ["rootChatId", "createdAt"]),
        Index(value = ["status"]),
    ],
)
data class SubagentSessionEntity(
    @PrimaryKey val childChatId: String,
    val parentChatId: String,
    val rootChatId: String,
    val depth: Int,
    val mode: String,
    val spawnType: String,
    val taskLabel: String,
    val agentName: String? = null,
    val status: String = SubagentRunStatus.IDLE.wire,
    @ColumnInfo(defaultValue = "0") val readOnlyTools: Boolean = false,
    // 保留 Room 34 的列定义以兼容已有数据库。新实体由应用显式写入只读默认值。
    @ColumnInfo(defaultValue = "'workspace_write'")
    val permissionProfile: String = SubagentPermissionProfile.READ_ONLY.wire,
    @ColumnInfo(defaultValue = "'inherit'")
    val approvalMode: String = SubagentApprovalMode.INHERIT.wire,
    val allowedToolsJson: String? = null,
    val deniedToolsJson: String? = null,
    val assignedModelConfigId: String? = null,
    val assignedModelIndex: Int? = null,
    val assignedModelLabel: String? = null,
    val forkFromMessageTimestamp: Long? = null,
    @ColumnInfo(defaultValue = "0") val settledDurationMs: Long = 0L,
    val activeTurnStartedAt: Long? = null,
    val lastTurnSummary: String? = null,
    val lastError: String? = null,
    val pendingApprovalTool: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val teamId: String? = null,
    val teamRole: String? = null,
) {
    val subagentMode: SubagentMode
        get() = SubagentMode.parse(mode)

    val subagentSpawnType: SubagentSpawnType
        get() = SubagentSpawnType.parse(spawnType)

    val runStatus: SubagentRunStatus
        get() = SubagentRunStatus.parse(status)

    val effectivePermissionProfile: SubagentPermissionProfile
        get() {
            val parsed = SubagentPermissionProfile.parse(permissionProfile)
            return if (readOnlyTools) parsed.intersect(SubagentPermissionProfile.READ_ONLY) else parsed
        }

    val effectiveApprovalMode: SubagentApprovalMode
        get() = SubagentApprovalMode.parse(approvalMode)

    val parsedAllowedTools: Set<String>
        get() = parseToolNameListJson(allowedToolsJson)

    val parsedDeniedTools: Set<String>
        get() = parseToolNameListJson(deniedToolsJson)

    /** 默认始终支持直接续聊，不再锁定底部输入框。 */
    val isReadOnlyLocked: Boolean
        get() = false
}

internal fun parseToolNameListJson(rawJson: String?): Set<String> {
    val trimmed = rawJson?.trim().orEmpty()
    if (trimmed.isEmpty() || !trimmed.startsWith("[")) return emptySet()
    return runCatching {
        val arr = JSONArray(trimmed)
        buildSet {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }.getOrDefault(emptySet())
}

internal fun serializeToolNameListJson(names: Collection<String>?): String? {
    val clean = names?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()
    if (clean.isEmpty()) return null
    return JSONArray().apply { clean.forEach { put(it) } }.toString()
}

@Dao
interface SubagentSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SubagentSessionEntity)

    @Query("SELECT * FROM subagent_sessions WHERE childChatId = :childChatId LIMIT 1")
    suspend fun getByChildChatId(childChatId: String): SubagentSessionEntity?

    @Query("SELECT * FROM subagent_sessions WHERE childChatId = :childChatId LIMIT 1")
    fun observeByChildChatId(childChatId: String): Flow<SubagentSessionEntity?>

    @Query("SELECT * FROM subagent_sessions WHERE parentChatId = :parentChatId ORDER BY createdAt ASC")
    suspend fun getByParentChatId(parentChatId: String): List<SubagentSessionEntity>

    @Query("SELECT * FROM subagent_sessions WHERE rootChatId = :rootChatId ORDER BY createdAt ASC")
    suspend fun getByRootChatId(rootChatId: String): List<SubagentSessionEntity>

    @Query("SELECT * FROM subagent_sessions WHERE rootChatId = :rootChatId ORDER BY createdAt ASC")
    fun observeByRootChatId(rootChatId: String): Flow<List<SubagentSessionEntity>>

    @Query("SELECT * FROM subagent_sessions ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<SubagentSessionEntity>>

    @Query(
        """
        UPDATE subagent_sessions
        SET status = :status,
            activeTurnStartedAt = :activeTurnStartedAt,
            pendingApprovalTool = NULL,
            lastError = NULL,
            updatedAt = :updatedAt
        WHERE childChatId = :childChatId
        """
    )
    suspend fun markTurnStarted(
        childChatId: String,
        status: String,
        activeTurnStartedAt: Long,
        updatedAt: Long,
    ): Int

    @Query(
        """
        UPDATE subagent_sessions
        SET status = :status,
            settledDurationMs = :settledDurationMs,
            activeTurnStartedAt = NULL,
            pendingApprovalTool = NULL,
            lastTurnSummary = :lastTurnSummary,
            lastError = :lastError,
            updatedAt = :updatedAt
        WHERE childChatId = :childChatId
        """
    )
    suspend fun markTurnFinished(
        childChatId: String,
        status: String,
        settledDurationMs: Long,
        lastTurnSummary: String?,
        lastError: String?,
        updatedAt: Long,
    ): Int

    @Query(
        """
        UPDATE subagent_sessions
        SET status = :status,
            pendingApprovalTool = :pendingApprovalTool,
            updatedAt = :updatedAt
        WHERE childChatId = :childChatId
          AND activeTurnStartedAt = :startedAt
          AND status IN (:runningStatus, :awaitingStatus)
        """
    )
    suspend fun updateApprovalState(
        childChatId: String,
        startedAt: Long,
        status: String,
        pendingApprovalTool: String?,
        updatedAt: Long,
        runningStatus: String = SubagentRunStatus.RUNNING.wire,
        awaitingStatus: String = SubagentRunStatus.AWAITING_APPROVAL.wire,
    ): Int

    @Query(
        """
        UPDATE subagent_sessions
        SET status = :runningStatus,
            pendingApprovalTool = NULL,
            updatedAt = :updatedAt
        WHERE childChatId = :childChatId
          AND activeTurnStartedAt = :startedAt
          AND status = :awaitingStatus
        """
    )
    suspend fun clearAwaitingApprovalState(
        childChatId: String,
        startedAt: Long,
        runningStatus: String = SubagentRunStatus.RUNNING.wire,
        awaitingStatus: String = SubagentRunStatus.AWAITING_APPROVAL.wire,
        updatedAt: Long,
    ): Int

    @Query("UPDATE subagent_sessions SET mode = :mode, updatedAt = :updatedAt WHERE childChatId = :childChatId")
    suspend fun updateMode(childChatId: String, mode: String, updatedAt: Long): Int

    @Query(
        """
        UPDATE subagent_sessions
        SET readOnlyTools = :readOnlyTools,
            permissionProfile = :permissionProfile,
            approvalMode = :approvalMode,
            allowedToolsJson = :allowedToolsJson,
            deniedToolsJson = :deniedToolsJson,
            updatedAt = :updatedAt
        WHERE childChatId = :childChatId
        """
    )
    suspend fun updatePermissionPolicy(
        childChatId: String,
        readOnlyTools: Boolean,
        permissionProfile: String,
        approvalMode: String,
        allowedToolsJson: String?,
        deniedToolsJson: String?,
        updatedAt: Long,
    ): Int

    @Query(
        """
        UPDATE subagent_sessions
        SET status = :cancelledStatus,
            settledDurationMs = settledDurationMs +
                CASE
                    WHEN activeTurnStartedAt IS NOT NULL AND updatedAt > activeTurnStartedAt
                    THEN updatedAt - activeTurnStartedAt
                    ELSE 0
                END,
            activeTurnStartedAt = NULL,
            pendingApprovalTool = NULL,
            lastError = COALESCE(lastError, :reason),
            updatedAt = :now
        WHERE status IN (:runningStatus, :awaitingStatus)
          AND (activeTurnStartedAt IS NULL OR activeTurnStartedAt < :cutoffTimestamp)
        """
    )
    suspend fun reconcileStaleRunningStates(
        cancelledStatus: String = SubagentRunStatus.CANCELLED.wire,
        runningStatus: String = SubagentRunStatus.RUNNING.wire,
        awaitingStatus: String = SubagentRunStatus.AWAITING_APPROVAL.wire,
        reason: String,
        now: Long,
        cutoffTimestamp: Long = now,
    ): Int

    @Query("DELETE FROM subagent_sessions WHERE childChatId = :childChatId")
    suspend fun deleteByChildChatId(childChatId: String): Int
}

data class SubagentChatUsageSnapshot(
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val uncachedInputTokens: Long = 0L,
    val cacheMetricPromptTokens: Long = 0L,
    val cacheMetricRequestCount: Int = 0,
) {
    val totalTokens: Long get() = (inputTokens + outputTokens).coerceAtLeast(0L)

    val cacheHitRate: Double?
        get() = if (
            cacheMetricRequestCount > 0 &&
                cacheMetricPromptTokens > 0L &&
                cacheReadTokens in 0L..cacheMetricPromptTokens
        ) {
            cacheReadTokens.toDouble() / cacheMetricPromptTokens.toDouble()
        } else {
            null
        }
}

data class SubagentLineageNode(
    val entity: SubagentSessionEntity,
    val chatTitle: String,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val currentWindowSize: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val cacheMetricPromptTokens: Long = 0L,
    val cacheMetricRequestCount: Int = 0,
    val children: List<SubagentLineageNode> = emptyList(),
) {
    val childChatId: String get() = entity.childChatId
    val parentChatId: String get() = entity.parentChatId
    val rootChatId: String get() = entity.rootChatId
    val depth: Int get() = entity.depth
    val mode: SubagentMode get() = entity.subagentMode
    val spawnType: SubagentSpawnType get() = entity.subagentSpawnType
    val status: SubagentRunStatus get() = entity.runStatus
    val isRunning: Boolean get() = status == SubagentRunStatus.RUNNING
    val isAwaitingApproval: Boolean get() = status == SubagentRunStatus.AWAITING_APPROVAL
    val isActive: Boolean get() = status.isActive
    val totalTokens: Long get() = (inputTokens + outputTokens).coerceAtLeast(0L)
    val cacheHitRate: Double?
        get() = if (
            cacheMetricRequestCount > 0 &&
                cacheMetricPromptTokens > 0L &&
                cacheReadTokens in 0L..cacheMetricPromptTokens
        ) {
            cacheReadTokens.toDouble() / cacheMetricPromptTokens.toDouble()
        } else {
            null
        }

    fun flattened(): List<SubagentLineageNode> {
        val result = mutableListOf<SubagentLineageNode>()
        fun walk(node: SubagentLineageNode) {
            result += node
            node.children.forEach(::walk)
        }
        walk(this)
        return result
    }
}

data class SubagentLineageSnapshot(
    val rootChatId: String,
    val rootTitle: String,
    val currentChatId: String,
    val currentRecord: SubagentSessionEntity?,
    val parentChatId: String?,
    val parentTitle: String?,
    val nodes: List<SubagentLineageNode>,
    val subagentModeEnabled: Boolean,
    /** 当前打开对话自身的模式开关；子对话不再被根对话的 OR 状态覆盖。 */
    val currentChatModeEnabled: Boolean = subagentModeEnabled,
    val rootInputTokens: Long = 0L,
    val rootOutputTokens: Long = 0L,
    val rootWindowSize: Long = 0L,
) {
    val allNodes: List<SubagentLineageNode> by lazy {
        nodes.flatMap { it.flattened() }
    }
    val totalCount: Int get() = allNodes.size
    val directChildCount: Int get() = nodes.size
    val runningCount: Int get() = allNodes.count { it.isRunning }
    val awaitingApprovalCount: Int get() = allNodes.count { it.isAwaitingApproval }
    val activeCount: Int get() = allNodes.count { it.isActive }
    val failedCount: Int get() = allNodes.count { it.status == SubagentRunStatus.FAILED }
    val completedCount: Int get() = allNodes.count { it.status == SubagentRunStatus.COMPLETED }
    val cancelledCount: Int get() = allNodes.count { it.status == SubagentRunStatus.CANCELLED }
    val totalTokens: Long get() = allNodes.sumOf { it.totalTokens }
    val isViewingSubagent: Boolean get() = currentRecord != null
    val shouldShowHeaderEntry: Boolean
        get() = subagentModeEnabled || totalCount > 0 || isViewingSubagent
}

/**
 * 纯函数：按父子关系递归构建谱系树，带环检测与最大深度防线。
 */
internal fun buildSubagentLineageTree(
    rootChatId: String,
    records: List<SubagentSessionEntity>,
    chatsById: Map<String, ChatEntity>,
    maxDepthCap: Int = SUBAGENT_TREE_HARD_DEPTH_CAP,
): List<SubagentLineageNode> {
    if (records.isEmpty()) return emptyList()
    val childrenByParent = records
        .sortedBy { it.createdAt }
        .groupBy { it.parentChatId }
    val visited = mutableSetOf(rootChatId)

    fun buildLevel(parentId: String, level: Int): List<SubagentLineageNode> {
        if (level > maxDepthCap) return emptyList()
        val direct = childrenByParent[parentId].orEmpty()
        if (direct.isEmpty()) return emptyList()
        val result = mutableListOf<SubagentLineageNode>()
        for (entity in direct) {
            if (!visited.add(entity.childChatId)) continue
            val chat = chatsById[entity.childChatId]
            val inputTokens = chat?.let {
                if (it.providerTotalInputTokens > 0L) it.providerTotalInputTokens else it.inputTokens.toLong()
            } ?: 0L
            val outputTokens = chat?.let {
                if (it.providerOutputTokens > 0L) it.providerOutputTokens else it.outputTokens.toLong()
            } ?: 0L
            val windowSize = chat?.currentWindowSize?.toLong()?.coerceAtLeast(0L) ?: 0L
            result += SubagentLineageNode(
                entity = entity,
                chatTitle = chat?.title?.takeIf { it.isNotBlank() } ?: entity.taskLabel,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                currentWindowSize = windowSize,
                cacheReadTokens = chat?.providerCacheReadTokens?.coerceAtLeast(0L) ?: 0L,
                cacheWriteTokens = chat?.providerCacheWriteTokens?.coerceAtLeast(0L) ?: 0L,
                cacheMetricPromptTokens = chat?.providerCacheMetricPromptTokens?.coerceAtLeast(0L) ?: 0L,
                cacheMetricRequestCount = chat?.providerCacheMetricRequestCount?.coerceAtLeast(0) ?: 0,
                children = buildLevel(entity.childChatId, level + 1),
            )
        }
        return result
    }

    return buildLevel(rootChatId, 1)
}

/**
 * 收集某父对话下的所有后代子智能体 ID（BFS 广度优先，带防环保护，顺序由深到浅适合级联删除）。
 */
internal fun collectDescendantSubagentIds(
    ancestorChatId: String,
    records: List<SubagentSessionEntity>,
): List<String> {
    val byParent = records.groupBy { it.parentChatId }
    val visited = LinkedHashSet<String>()
    val queue = ArrayDeque<String>()
    queue.add(ancestorChatId)
    val ordered = mutableListOf<String>()
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        for (child in byParent[current].orEmpty()) {
            if (visited.add(child.childChatId)) {
                ordered += child.childChatId
                queue.addLast(child.childChatId)
            }
        }
    }
    return ordered
}

/**
 * 子智能体唯一持久化状态所有者。
 */
class SubagentRepository(
    private val database: AppDatabase,
) {
    private val dao: SubagentSessionDao = database.subagentSessionDao()
    private val chatDao = database.chatDao()

    suspend fun isSubagentModeEnabled(chatId: String): Boolean = withContext(Dispatchers.IO) {
        chatDao.isChatSubagentModeEnabled(chatId) == true
    }

    fun observeSubagentModeEnabled(chatId: String): Flow<Boolean> =
        chatDao.observeChatSubagentModeEnabled(chatId).map { it == true }.flowOn(Dispatchers.IO)

    suspend fun setSubagentModeEnabled(chatId: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        chatDao.updateChatSubagentMode(chatId, enabled) == 1
    }

    suspend fun getSubagent(childChatId: String): SubagentSessionEntity? = withContext(Dispatchers.IO) {
        dao.getByChildChatId(childChatId)
    }

    internal suspend fun getChat(chatId: String) = chatDao.getChatById(chatId)

    /** 发出工具声明和实际授权时都重新取谱系，避免父级收紧后沿用旧策略。 */
    internal suspend fun getEffectiveSession(chatId: String): SubagentSessionEntity? = withContext(Dispatchers.IO) {
        val self = dao.getByChildChatId(chatId)
        if (self == null) {
            check(chatDao.isChatSubagent(chatId) != true) { "Missing subagent permission policy" }
            return@withContext null
        }
        if (self.parentChatId == self.rootChatId) return@withContext self

        var current: SubagentSessionEntity = self
        var profile = self.effectivePermissionProfile
        var approval = self.effectiveApprovalMode
        var allowed = self.parsedAllowedTools
        val denied = self.parsedDeniedTools.toMutableSet()
        val visited = mutableSetOf(chatId)
        while (current.parentChatId != self.rootChatId) {
            check(visited.add(current.parentChatId)) { "Cyclic subagent lineage" }
            current = checkNotNull(dao.getByChildChatId(current.parentChatId)) { "Missing parent policy" }
            check(current.rootChatId == self.rootChatId) { "Invalid subagent root" }
            profile = profile.intersect(current.effectivePermissionProfile)
            approval = approval.restrictWith(current.effectiveApprovalMode)
            denied += current.parsedDeniedTools
            val parentAllowed = current.parsedAllowedTools
            if (parentAllowed.isNotEmpty()) {
                allowed = if (allowed.isEmpty()) parentAllowed else allowed.intersect(parentAllowed)
                // 空白名单在存储层表示不限制，交集为空必须显式禁用工具。
                if (allowed.isEmpty()) profile = SubagentPermissionProfile.NO_TOOLS
            }
        }
        self.copy(
            permissionProfile = profile.wire, approvalMode = approval.wire,
            allowedToolsJson = serializeToolNameListJson(allowed), deniedToolsJson = serializeToolNameListJson(denied),
        )
    }

    fun observeSubagent(childChatId: String): Flow<SubagentSessionEntity?> =
        dao.observeByChildChatId(childChatId).flowOn(Dispatchers.IO)

    suspend fun getDirectChildren(parentChatId: String): List<SubagentSessionEntity> = withContext(Dispatchers.IO) {
        dao.getByParentChatId(parentChatId)
    }

    suspend fun getByRootChatId(rootChatId: String): List<SubagentSessionEntity> = withContext(Dispatchers.IO) {
        dao.getByRootChatId(rootChatId)
    }

    suspend fun resolveRootChatId(chatId: String): String = withContext(Dispatchers.IO) {
        dao.getByChildChatId(chatId)?.rootChatId ?: chatId
    }

    suspend fun getDescendantChatIds(ancestorChatId: String): List<String> = withContext(Dispatchers.IO) {
        val rootId = dao.getByChildChatId(ancestorChatId)?.rootChatId ?: ancestorChatId
        val records = dao.getByRootChatId(rootId)
        collectDescendantSubagentIds(ancestorChatId, records)
    }

    suspend fun getDetailedUsageForChat(childChatId: String): SubagentChatUsageSnapshot = withContext(Dispatchers.IO) {
        val chat = chatDao.getChatById(childChatId) ?: return@withContext SubagentChatUsageSnapshot()
        toDetailedUsageSnapshot(chat)
    }

    /** 批量读取多个子对话的用量快照，消除列表快照 N+1 查询（SUB-12）。 */
    suspend fun getDetailedUsageForChats(childChatIds: Collection<String>): Map<String, SubagentChatUsageSnapshot> =
        withContext(Dispatchers.IO) {
            val distinctIds = childChatIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (distinctIds.isEmpty()) return@withContext emptyMap()
            val result = HashMap<String, SubagentChatUsageSnapshot>(distinctIds.size)
            for (chunk in distinctIds.chunked(500)) {
                chatDao.getChatsByIds(chunk).forEach { chat ->
                    result[chat.id] = toDetailedUsageSnapshot(chat)
                }
            }
            result
        }

    private fun toDetailedUsageSnapshot(chat: ChatEntity): SubagentChatUsageSnapshot {
        val inputTokens = if (chat.providerTotalInputTokens > 0L) {
            chat.providerTotalInputTokens
        } else {
            chat.inputTokens.toLong().coerceAtLeast(0L)
        }
        val outputTokens = if (chat.providerOutputTokens > 0L) {
            chat.providerOutputTokens
        } else {
            chat.outputTokens.toLong().coerceAtLeast(0L)
        }
        return SubagentChatUsageSnapshot(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            cacheReadTokens = chat.providerCacheReadTokens.coerceAtLeast(0L),
            cacheWriteTokens = chat.providerCacheWriteTokens.coerceAtLeast(0L),
            uncachedInputTokens = chat.providerUncachedInputTokens.coerceAtLeast(0L),
            cacheMetricPromptTokens = chat.providerCacheMetricPromptTokens.coerceAtLeast(0L),
            cacheMetricRequestCount = chat.providerCacheMetricRequestCount.coerceAtLeast(0),
        )
    }

    suspend fun getTotalUsageForChat(childChatId: String): Pair<Long, Long> {
        val detailed = getDetailedUsageForChat(childChatId)
        return detailed.inputTokens to detailed.outputTokens
    }

    suspend fun registerSubagent(entity: SubagentSessionEntity) = withContext(Dispatchers.IO) {
        dao.upsert(
            entity.copy(
                taskLabel = entity.taskLabel.trim().take(SUBAGENT_TASK_LABEL_LIMIT).ifBlank { "子智能体任务" },
                agentName = entity.agentName?.trim()?.take(SUBAGENT_NAME_LIMIT)?.takeIf { it.isNotEmpty() },
                lastTurnSummary = entity.lastTurnSummary?.trim()?.take(SUBAGENT_SUMMARY_LIMIT),
                lastError = entity.lastError?.trim()?.take(SUBAGENT_ERROR_LIMIT),
            )
        )
    }

    suspend fun markTurnStarted(
        childChatId: String,
        startedAt: Long = System.currentTimeMillis(),
    ): Int = if (claimTurn(childChatId, startedAt) != null) 1 else 0

    /** 返回准入前的同事务快照，只有取得回合的调用方能据此记录升级事件。 */
    internal suspend fun claimTurn(childChatId: String, startedAt: Long): SubagentSessionEntity? =
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val existing = dao.getByChildChatId(childChatId) ?: return@withTransaction null
                if (!SubagentStateMachine.canStartTurn(existing)) return@withTransaction null
                if (existing.runStatus.isTerminal && existing.subagentMode == SubagentMode.ONE_SHOT) {
                    check(dao.updateMode(childChatId, SubagentMode.CONTINUABLE.wire, startedAt) == 1)
                }
                check(dao.markTurnStarted(
                    childChatId = childChatId,
                    status = SubagentRunStatus.RUNNING.wire,
                    activeTurnStartedAt = startedAt,
                    updatedAt = startedAt,
                ) == 1)
                existing
            }
        }

    suspend fun markTurnFinished(
        childChatId: String,
        status: SubagentRunStatus,
        startedAt: Long,
        summary: String? = null,
        error: String? = null,
        finishedAt: Long = System.currentTimeMillis(),
    ): Boolean = withContext(Dispatchers.IO) {
        require(status.isTerminal)
        database.withTransaction {
            val current = dao.getByChildChatId(childChatId) ?: return@withTransaction false
            if (current.activeTurnStartedAt != startedAt ||
                !SubagentStateMachine.canTransition(current.runStatus, status, current.subagentMode)
            ) return@withTransaction false
            val delta = (finishedAt - startedAt).coerceAtLeast(0L)
            dao.markTurnFinished(
                childChatId = childChatId,
                status = status.wire,
                settledDurationMs = (current.settledDurationMs + delta).coerceAtLeast(0L),
                lastTurnSummary = summary?.trim()?.take(SUBAGENT_SUMMARY_LIMIT)?.takeIf { it.isNotEmpty() }
                    ?: current.lastTurnSummary.takeIf { summary == null },
                lastError = error?.trim()?.take(SUBAGENT_ERROR_LIMIT)?.takeIf { it.isNotEmpty() },
                updatedAt = finishedAt,
            ) == 1
        }
    }

    suspend fun markAwaitingApproval(
        childChatId: String,
        startedAt: Long,
        toolDescription: String,
        now: Long = System.currentTimeMillis(),
    ): Int = withContext(Dispatchers.IO) {
        dao.updateApprovalState(
            childChatId = childChatId,
            startedAt = startedAt,
            status = SubagentRunStatus.AWAITING_APPROVAL.wire,
            pendingApprovalTool = toolDescription.trim().take(160),
            updatedAt = now,
        )
    }

    suspend fun clearAwaitingApproval(
        childChatId: String,
        startedAt: Long,
        now: Long = System.currentTimeMillis(),
    ): Int = withContext(Dispatchers.IO) {
        dao.clearAwaitingApprovalState(childChatId = childChatId, startedAt = startedAt, updatedAt = now)
    }

    suspend fun updatePermissionPolicy(
        childChatId: String,
        permissionProfile: SubagentPermissionProfile,
        approvalMode: SubagentApprovalMode? = null,
        allowedTools: Collection<String>? = null,
        deniedTools: Collection<String>? = null,
        preserveCustomToolLists: Boolean = true,
        now: Long = System.currentTimeMillis(),
    ): Boolean = withContext(Dispatchers.IO) {
        val current = dao.getByChildChatId(childChatId) ?: return@withContext false
        val effectiveApproval = approvalMode ?: current.effectiveApprovalMode
        val allowedJson = if (preserveCustomToolLists && allowedTools == null) {
            current.allowedToolsJson
        } else {
            serializeToolNameListJson(allowedTools)
        }
        val deniedJson = if (preserveCustomToolLists && deniedTools == null) {
            current.deniedToolsJson
        } else {
            serializeToolNameListJson(deniedTools)
        }
        dao.updatePermissionPolicy(
            childChatId = childChatId,
            readOnlyTools = permissionProfile.isReadOnlyOrLower,
            permissionProfile = permissionProfile.wire,
            approvalMode = effectiveApproval.wire,
            allowedToolsJson = allowedJson,
            deniedToolsJson = deniedJson,
            updatedAt = now,
        ) > 0
    }

    suspend fun reconcileStaleRunningStates(
        reason: String = "应用已重启，后台子智能体已停止",
        now: Long = System.currentTimeMillis(),
        cutoffTimestamp: Long = now,
    ): Int = withContext(Dispatchers.IO) {
        dao.reconcileStaleRunningStates(
            reason = reason,
            now = now,
            cutoffTimestamp = cutoffTimestamp,
        )
    }

    /**
     * 观察任意对话（根对话或子智能体对话）所属完整谱系树的实时快照。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeLineageForChat(chatId: String?): Flow<SubagentLineageSnapshot?> {
        if (chatId.isNullOrBlank()) return flowOf(null)
        return dao.observeByChildChatId(chatId).flatMapLatest { selfRecord ->
            val rootId = selfRecord?.rootChatId ?: chatId
            combine(
                dao.observeByRootChatId(rootId),
                chatDao.getAllChats(),
            ) { records, allChats ->
                val chatsById = allChats.associateBy { it.id }
                val rootChat = chatsById[rootId]
                val currentChat = chatsById[chatId]
                val parentId = selfRecord?.parentChatId
                val parentRecord = parentId?.let { pid -> records.firstOrNull { it.childChatId == pid } }
                val parentTitle = when {
                    parentId == null -> null
                    parentRecord != null -> parentRecord.taskLabel
                    else -> chatsById[parentId]?.title?.takeIf { it.isNotBlank() } ?: "主对话"
                }
                val tree = buildSubagentLineageTree(
                    rootChatId = rootId,
                    records = records,
                    chatsById = chatsById,
                )
                val rootInputTokens = rootChat?.let {
                    if (it.providerTotalInputTokens > 0L) it.providerTotalInputTokens else it.inputTokens.toLong()
                } ?: 0L
                val rootOutputTokens = rootChat?.let {
                    if (it.providerOutputTokens > 0L) it.providerOutputTokens else it.outputTokens.toLong()
                } ?: 0L
                val rootWindowSize = rootChat?.currentWindowSize?.toLong()?.coerceAtLeast(0L) ?: 0L
                SubagentLineageSnapshot(
                    rootChatId = rootId,
                    rootTitle = rootChat?.title?.takeIf { it.isNotBlank() } ?: "主对话",
                    currentChatId = chatId,
                    currentRecord = selfRecord,
                    parentChatId = parentId,
                    parentTitle = parentTitle,
                    nodes = tree,
                    subagentModeEnabled = currentChat?.subagentModeEnabled == true,
                    currentChatModeEnabled = currentChat?.subagentModeEnabled == true,
                    rootInputTokens = rootInputTokens,
                    rootOutputTokens = rootOutputTokens,
                    rootWindowSize = rootWindowSize,
                )
            }
        }.flowOn(Dispatchers.IO)
    }
}
