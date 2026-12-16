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
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 单次模型请求 / 工具执行步（Step）的结构化性能账本（Room v34 正交表）。
 * 按 `triggerMessageTimestamp` 归并为「第 N 轮 → 第 M 步」，支撑统计面板的层级化渲染与编队步数统计。
 */
@Entity(
    tableName = "conversation_turn_steps",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["chatId", "triggerMessageTimestamp", "stepIndex"]),
        Index(value = ["chatId", "startedAt"]),
    ],
)
data class ConversationTurnStepEntity(
    @PrimaryKey val stepId: String = UUID.randomUUID().toString(),
    val chatId: String,
    val turnIndex: Int,
    val stepIndex: Int,
    val triggerMessageTimestamp: Long,
    val triggerPreview: String? = null,
    val stepType: String = STEP_TYPE_ANSWER,
    val startedAt: Long,
    val completedAt: Long,
    @ColumnInfo(defaultValue = "0") val contextTokens: Long = 0L,
    @ColumnInfo(defaultValue = "0") val outputTokens: Long = 0L,
    @ColumnInfo(defaultValue = "0") val cachedInputTokens: Long = 0L,
    @ColumnInfo(defaultValue = "0") val reasoningTokens: Long = 0L,
    val firstTokenLatencyMs: Long? = null,
    @ColumnInfo(defaultValue = "0") val modelDurationMs: Long = 0L,
    @ColumnInfo(defaultValue = "0") val toolDurationMs: Long = 0L,
    @ColumnInfo(defaultValue = "0") val totalDurationMs: Long = 0L,
    val outputSpeedTokPerSec: Double? = null,
    @ColumnInfo(defaultValue = "0") val toolCount: Int = 0,
    @ColumnInfo(defaultValue = "0") val failedToolCount: Int = 0,
    val toolsSummaryJson: String? = null,
    val answerPreview: String? = null,
    val providerModel: String? = null,
    val errorMessage: String? = null,
) {
    companion object {
        const val STEP_TYPE_TOOL_CALL = "TOOL_CALL"
        const val STEP_TYPE_ANSWER = "ANSWER"
        const val STEP_TYPE_COMPACTION = "COMPACTION"
        const val STEP_TYPE_ERROR = "ERROR"
    }
}

data class ChatStepCountRow(
    val chatId: String,
    val stepCount: Int,
)

@Dao
interface ConversationTurnStepDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(step: ConversationTurnStepEntity)

    @Query(
        """
        SELECT * FROM conversation_turn_steps
        WHERE chatId = :chatId
        ORDER BY triggerMessageTimestamp ASC, stepIndex ASC, startedAt ASC
        """
    )
    fun observeStepsForChat(chatId: String): Flow<List<ConversationTurnStepEntity>>

    @Query(
        """
        SELECT * FROM conversation_turn_steps
        WHERE chatId = :chatId
        ORDER BY triggerMessageTimestamp ASC, stepIndex ASC, startedAt ASC
        """
    )
    suspend fun getStepsForChat(chatId: String): List<ConversationTurnStepEntity>

    @Query("SELECT COUNT(*) FROM conversation_turn_steps WHERE chatId = :chatId")
    suspend fun countStepsForChat(chatId: String): Int

    @Query("SELECT MAX(turnIndex) FROM conversation_turn_steps WHERE chatId = :chatId")
    suspend fun getMaxTurnIndex(chatId: String): Int?

    @Query(
        """
        SELECT turnIndex FROM conversation_turn_steps
        WHERE chatId = :chatId AND triggerMessageTimestamp = :triggerTimestamp
        LIMIT 1
        """
    )
    suspend fun findTurnIndexForTrigger(chatId: String, triggerTimestamp: Long): Int?

    @Query(
        """
        SELECT chatId, COUNT(*) AS stepCount
        FROM conversation_turn_steps
        WHERE chatId IN (:chatIds)
        GROUP BY chatId
        """
    )
    suspend fun getStepCountsForChats(chatIds: List<String>): List<ChatStepCountRow>
}

data class TurnStepToolRecord(
    val name: String,
    val brief: String = "",
    val success: Boolean = true,
    val durationMs: Long = 0L,
    val chars: Int = 0,
) {
    companion object {
        fun serializeList(items: List<TurnStepToolRecord>): String? {
            if (items.isEmpty()) return null
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("name", item.name)
                        if (item.brief.isNotBlank()) put("brief", item.brief.take(120))
                        put("success", item.success)
                        put("durationMs", item.durationMs.coerceAtLeast(0L))
                        put("chars", item.chars.coerceAtLeast(0))
                    }
                )
            }
            return arr.toString()
        }

        fun parseList(rawJson: String?): List<TurnStepToolRecord> {
            val trimmed = rawJson?.trim().orEmpty()
            if (trimmed.isEmpty() || !trimmed.startsWith("[")) return emptyList()
            return runCatching {
                val arr = JSONArray(trimmed)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name").trim()
                        if (name.isEmpty()) continue
                        add(
                            TurnStepToolRecord(
                                name = name,
                                brief = obj.optString("brief").trim(),
                                success = obj.optBoolean("success", true),
                                durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                                chars = obj.optInt("chars", 0).coerceAtLeast(0),
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}

data class ConversationTurnStepView(
    val entity: ConversationTurnStepEntity,
    val tools: List<TurnStepToolRecord>,
    val contextDeltaTokens: Long?,
    val cacheHitRate: Double?,
)

data class ConversationTurnGroup(
    val turnNumber: Int,
    val triggerMessageTimestamp: Long,
    val startedAt: Long,
    val triggerPreview: String,
    val steps: List<ConversationTurnStepView>,
    val latestContextTokens: Long,
    val cumulativeContextTokens: Long,
    val totalOutputTokens: Long,
    val totalCachedInputTokens: Long,
    val cacheHitRate: Double?,
    val totalFirstTokenLatencyMs: Long?,
    val totalModelDurationMs: Long,
    val totalToolDurationMs: Long,
    val totalDurationMs: Long,
    val averageOutputSpeedTokPerSec: Double?,
    val toolCounts: List<Pair<String, Int>>,
    val totalToolChars: Int,
    val failedToolCount: Int,
)

/**
 * 纯函数：将扁平步骤流按 `triggerMessageTimestamp` 聚合为「第 1 轮 / 第 2 轮 …」层级结构，
 * 计算每步上下文增量（+Δ）、缓存命中率、工具计数汇总与加权生成速度。
 */
fun groupConversationTurnSteps(
    steps: List<ConversationTurnStepEntity>,
    includeEventSteps: Boolean = true,
): List<ConversationTurnGroup> {
    val filtered = if (includeEventSteps) {
        steps
    } else {
        steps.filterNot { it.stepType == ConversationTurnStepEntity.STEP_TYPE_COMPACTION }
    }
    if (filtered.isEmpty()) return emptyList()

    val ordered = filtered.sortedWith(
        compareBy<ConversationTurnStepEntity>(
            { it.triggerMessageTimestamp },
            { it.stepIndex },
            { it.startedAt },
        )
    )
    val grouped = linkedMapOf<Long, MutableList<ConversationTurnStepEntity>>()
    ordered.forEach { step ->
        grouped.getOrPut(step.triggerMessageTimestamp) { mutableListOf() }.add(step)
    }

    var previousContextTokens: Long? = null
    return grouped.entries.mapIndexed { idx, (triggerTs, rawSteps) ->
        val toolCountMap = linkedMapOf<String, Int>()
        var totalToolChars = 0
        var totalFailedTools = 0

        val stepViews = rawSteps.map { step ->
            val tools = TurnStepToolRecord.parseList(step.toolsSummaryJson)
            tools.forEach { record ->
                toolCountMap[record.name] = (toolCountMap[record.name] ?: 0) + 1
                totalToolChars += record.chars
            }
            totalFailedTools += step.failedToolCount
            val delta = if (step.contextTokens > 0L && previousContextTokens != null) {
                step.contextTokens - previousContextTokens!!
            } else {
                null
            }
            if (step.contextTokens > 0L) {
                previousContextTokens = step.contextTokens
            }
            val cacheRate = if (step.contextTokens > 0L && step.cachedInputTokens >= 0L) {
                (step.cachedInputTokens.toDouble() / step.contextTokens.toDouble()).coerceIn(0.0, 1.0)
            } else {
                null
            }
            ConversationTurnStepView(
                entity = step,
                tools = tools,
                contextDeltaTokens = delta,
                cacheHitRate = cacheRate,
            )
        }

        val latestContext = rawSteps.lastOrNull { it.contextTokens > 0L }?.contextTokens ?: 0L
        val cumulativeContext = rawSteps.sumOf { it.contextTokens.coerceAtLeast(0L) }
        val totalOutput = rawSteps.sumOf { it.outputTokens.coerceAtLeast(0L) }
        val totalCached = rawSteps.sumOf { it.cachedInputTokens.coerceAtLeast(0L) }
        val cacheRate = if (cumulativeContext > 0L) {
            (totalCached.toDouble() / cumulativeContext.toDouble()).coerceIn(0.0, 1.0)
        } else {
            null
        }
        val ttftSamples = rawSteps.mapNotNull { it.firstTokenLatencyMs?.takeIf { v -> v >= 0L } }
        val totalTtft = if (ttftSamples.isNotEmpty()) ttftSamples.sum() else null
        val totalModelMs = rawSteps.sumOf { it.modelDurationMs.coerceAtLeast(0L) }
        val totalToolMs = rawSteps.sumOf { it.toolDurationMs.coerceAtLeast(0L) }
        val totalMs = rawSteps.sumOf {
            it.totalDurationMs.coerceAtLeast(it.modelDurationMs + it.toolDurationMs)
        }
        val genActiveMs = rawSteps.sumOf { step ->
            val ttft = step.firstTokenLatencyMs?.coerceAtLeast(0L) ?: 0L
            (step.modelDurationMs - ttft).coerceAtLeast(0L)
        }
        val avgSpeed = when {
            totalOutput > 0L && genActiveMs > 0L -> totalOutput.toDouble() * 1000.0 / genActiveMs.toDouble()
            else -> rawSteps.mapNotNull { it.outputSpeedTokPerSec }.takeIf { it.isNotEmpty() }?.average()
        }
        val firstTrigger = rawSteps.firstNotNullOfOrNull { it.triggerPreview?.takeIf(String::isNotBlank) }
            ?: "对话轮次"

        ConversationTurnGroup(
            turnNumber = idx + 1,
            triggerMessageTimestamp = triggerTs,
            startedAt = rawSteps.minOf { it.startedAt },
            triggerPreview = firstTrigger,
            steps = stepViews,
            latestContextTokens = latestContext,
            cumulativeContextTokens = cumulativeContext,
            totalOutputTokens = totalOutput,
            totalCachedInputTokens = totalCached,
            cacheHitRate = cacheRate,
            totalFirstTokenLatencyMs = totalTtft,
            totalModelDurationMs = totalModelMs,
            totalToolDurationMs = totalToolMs,
            totalDurationMs = totalMs,
            averageOutputSpeedTokPerSec = avgSpeed,
            toolCounts = toolCountMap.entries.sortedByDescending { it.value }.map { it.key to it.value },
            totalToolChars = totalToolChars,
            failedToolCount = totalFailedTools,
        )
    }
}

class ConversationTurnStepRepository(
    private val database: AppDatabase,
) {
    private val dao: ConversationTurnStepDao = database.conversationTurnStepDao()

    fun observeSteps(chatId: String): Flow<List<ConversationTurnStepEntity>> =
        dao.observeStepsForChat(chatId).flowOn(Dispatchers.IO)

    suspend fun getSteps(chatId: String): List<ConversationTurnStepEntity> = withContext(Dispatchers.IO) {
        dao.getStepsForChat(chatId)
    }

    suspend fun getStepCountsByChatIds(chatIds: List<String>): Map<String, Int> = withContext(Dispatchers.IO) {
        val clean = chatIds.distinct().filter { it.isNotBlank() }
        if (clean.isEmpty()) return@withContext emptyMap()
        dao.getStepCountsForChats(clean).associate { it.chatId to it.stepCount }
    }

    suspend fun recordStep(step: ConversationTurnStepEntity) = withContext(Dispatchers.IO) {
        database.withTransaction {
            val resolvedTurnIndex = if (step.turnIndex > 0) {
                step.turnIndex
            } else {
                dao.findTurnIndexForTrigger(step.chatId, step.triggerMessageTimestamp)
                    ?: ((dao.getMaxTurnIndex(step.chatId) ?: 0) + 1)
            }
            dao.upsert(step.copy(turnIndex = resolvedTurnIndex))
        }
    }
}
