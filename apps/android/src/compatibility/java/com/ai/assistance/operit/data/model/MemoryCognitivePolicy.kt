package com.ai.assistance.operit.data.model

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ln
import kotlin.math.pow

/**
 * 认知与双时态记忆策略：唯一真相来源。
 *
 * 扩展元数据持久化在既有 `Memory.properties`（`ToMany<MemoryProperty>`）中，
 * 不改变 ObjectBox 实体 schema 或属性 UID，保证旧库与旧备份零迁移兼容。
 */
object MemoryCognitivePolicy {

    const val PROP_PINNED = "cog.pinned"
    const val PROP_VALID_FROM = "cog.valid_from"
    const val PROP_VALID_UNTIL = "cog.valid_until"
    const val PROP_RECALL_COUNT = "cog.recall_count"
    const val PROP_SUPERSEDES = "cog.supersedes"
    const val PROP_SUPERSEDED_BY = "cog.superseded_by"
    const val PROP_CONFLICT_NOTE = "cog.conflict_note"

    const val TEMPORAL_ACTIVE = "active"
    const val TEMPORAL_EXPIRED = "expired"
    const val TEMPORAL_UPCOMING = "upcoming"
    const val TEMPORAL_SUPERSEDED = "superseded"

    const val DEFAULT_DECAY_HALF_LIFE_DAYS = 30
    const val MIN_DECAY_HALF_LIFE_DAYS = 3
    const val MAX_DECAY_HALF_LIFE_DAYS = 365
    private const val ACT_R_DECAY_EXPONENT = 0.5
    private const val MS_PER_DAY = 86_400_000.0
    private const val MAX_RECALL_FOR_FULL_BOOST = 20.0

    data class Snapshot(
        val pinned: Boolean = false,
        val validFromMs: Long? = null,
        val validUntilMs: Long? = null,
        val recallCount: Int = 0,
        val supersedesUuid: String? = null,
        val supersededByUuid: String? = null,
        val conflictNote: String? = null,
    ) {
        fun temporalStatus(nowMs: Long = System.currentTimeMillis()): String = when {
            !supersededByUuid.isNullOrBlank() -> TEMPORAL_SUPERSEDED
            validUntilMs != null && nowMs > validUntilMs -> TEMPORAL_EXPIRED
            validFromMs != null && nowMs < validFromMs -> TEMPORAL_UPCOMING
            else -> TEMPORAL_ACTIVE
        }

        fun isValidAt(atMs: Long = System.currentTimeMillis()): Boolean {
            if (!supersededByUuid.isNullOrBlank()) return false
            if (validFromMs != null && atMs < validFromMs) return false
            if (validUntilMs != null && atMs > validUntilMs) return false
            return true
        }

        fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
            validUntilMs != null && nowMs > validUntilMs

        fun isSuperseded(): Boolean = !supersededByUuid.isNullOrBlank()

        fun toPropertyMap(): Map<String, String> = buildMap {
            if (pinned) put(PROP_PINNED, "true")
            validFromMs?.let { put(PROP_VALID_FROM, it.toString()) }
            validUntilMs?.let { put(PROP_VALID_UNTIL, it.toString()) }
            if (recallCount > 0) put(PROP_RECALL_COUNT, recallCount.toString())
            supersedesUuid?.takeIf { it.isNotBlank() }?.let { put(PROP_SUPERSEDES, it) }
            supersededByUuid?.takeIf { it.isNotBlank() }?.let { put(PROP_SUPERSEDED_BY, it) }
            conflictNote?.takeIf { it.isNotBlank() }?.let { put(PROP_CONFLICT_NOTE, it) }
        }
    }

    fun read(memory: Memory): Snapshot {
        val props = readPropertyMap(memory)
        return fromPropertyMap(props)
    }

    fun readPropertyMap(memory: Memory): Map<String, String> {
        val relation = runCatching { memory.properties }.getOrNull() ?: return emptyMap()
        return runCatching {
            val map = linkedMapOf<String, String>()
            for (prop in relation) {
                if (prop.key.isNotBlank()) {
                    map[prop.key] = prop.value
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    fun fromPropertyMap(properties: Map<String, String>): Snapshot {
        return Snapshot(
            pinned = properties[PROP_PINNED].equals("true", ignoreCase = true),
            validFromMs = properties[PROP_VALID_FROM]?.toLongOrNull(),
            validUntilMs = properties[PROP_VALID_UNTIL]?.toLongOrNull(),
            recallCount = properties[PROP_RECALL_COUNT]?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            supersedesUuid = properties[PROP_SUPERSEDES]?.trim()?.takeIf { it.isNotEmpty() },
            supersededByUuid = properties[PROP_SUPERSEDED_BY]?.trim()?.takeIf { it.isNotEmpty() },
            conflictNote = properties[PROP_CONFLICT_NOTE]?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    fun isPinned(memory: Memory): Boolean = read(memory).pinned

    fun temporalStatus(memory: Memory, nowMs: Long = System.currentTimeMillis()): String =
        read(memory).temporalStatus(nowMs)

    fun isValidAt(memory: Memory, atMs: Long = System.currentTimeMillis()): Boolean =
        read(memory).isValidAt(atMs)

    /**
     * 计算仿 ACT-R 认知激活度（范围 [0.0, 1.0]）。
     *
     * 综合四个认知维度：
     * 1. 时间近度（幂律遗忘曲线，以最近访问或更新时间中较新者为基准）
     * 2. 回忆频率强化（对数饱和，频繁被 Agent 查阅的记忆更难衰减）
     * 3. 显式重要度与可信度（加权先验）
     * 4. 核心置顶锚点（pinned 抵抗遗忘衰减）与双时态有效性（过期或被替代条目降权）
     */
    fun computeActivation(
        memory: Memory,
        nowMs: Long = System.currentTimeMillis(),
        halfLifeDays: Int = DEFAULT_DECAY_HALF_LIFE_DAYS,
        snapshot: Snapshot = read(memory),
    ): Double {
        val safeHalfLife = halfLifeDays.coerceIn(MIN_DECAY_HALF_LIFE_DAYS, MAX_DECAY_HALF_LIFE_DAYS).toDouble()
        val lastActiveMs = maxOf(memory.lastAccessedAt.time, memory.updatedAt.time, memory.createdAt.time)
        val ageDays = ((nowMs - lastActiveMs).coerceAtLeast(0L)) / MS_PER_DAY

        // ACT-R power-law recency decay: 1.0 at t=0, ~0.707 at halfLifeDays
        val recency = (1.0 + ageDays / safeHalfLife).pow(-ACT_R_DECAY_EXPONENT)

        // Logarithmic frequency boost: 0.0 at 0 recalls -> 1.0 at >=20 recalls
        val frequency = (ln(1.0 + snapshot.recallCount.toDouble()) / ln(1.0 + MAX_RECALL_FOR_FULL_BOOST))
            .coerceIn(0.0, 1.0)

        val importance = memory.importance.coerceIn(0f, 1f).toDouble()
        val credibility = memory.credibility.coerceIn(0f, 1f).toDouble()

        val rawActivation = (0.38 * recency) +
            (0.22 * frequency) +
            (0.25 * importance) +
            (0.15 * credibility)

        val pinnedAdjusted = if (snapshot.pinned) maxOf(rawActivation, 0.85) else rawActivation

        val temporalMultiplier = when (snapshot.temporalStatus(nowMs)) {
            TEMPORAL_SUPERSEDED -> 0.25
            TEMPORAL_EXPIRED -> 0.35
            TEMPORAL_UPCOMING -> 0.70
            else -> 1.0
        }

        return (pinnedAdjusted * temporalMultiplier).coerceIn(0.0, 1.0)
    }

    /**
     * 解析日期/时间戳文本（支持 epoch ms、`YYYY-MM-DD`、`YYYY-MM-DD HH:mm`）。
     * `isEnd = true` 时，纯日期补齐到当天 23:59:59.999；否则为 00:00:00.000。
     */
    fun parseTemporalBound(raw: String?, isEnd: Boolean): Long? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        trimmed.toLongOrNull()?.let { epoch ->
            if (epoch > 0L) return epoch
        }
        val timezone = TimeZone.getDefault()

        fun parseExact(pattern: String): Date? {
            val formatter = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = timezone
            }
            val pos = ParsePosition(0)
            val parsed = formatter.parse(trimmed, pos)
            return if (parsed != null && pos.index == trimmed.length) parsed else null
        }

        parseExact("yyyy-MM-dd HH:mm")?.let { parsed ->
            return Calendar.getInstance(timezone).apply {
                time = parsed
                set(Calendar.SECOND, if (isEnd) 59 else 0)
                set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
            }.timeInMillis
        }

        parseExact("yyyy-MM-dd")?.let { parsed ->
            return Calendar.getInstance(timezone).apply {
                time = parsed
                set(Calendar.HOUR_OF_DAY, if (isEnd) 23 else 0)
                set(Calendar.MINUTE, if (isEnd) 59 else 0)
                set(Calendar.SECOND, if (isEnd) 59 else 0)
                set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
            }.timeInMillis
        }

        return null
    }

    fun formatDate(epochMs: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
        return formatter.format(Date(epochMs))
    }

    fun formatDateTime(epochMs: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
        return formatter.format(Date(epochMs))
    }

    /** 标准语义关系类型表（供 UI 快速选择与 Agent 提示词对齐）。 */
    val standardLinkTypes = listOf(
        "related",
        "causes",
        "explains",
        "part_of",
        "depends_on",
        "supports",
        "supersedes",
        "contradicts",
    )
}
