package com.kiyori.data.repository

import android.database.Cursor
import androidx.room.withTransaction
import com.ai.assistance.operit.data.dao.AiMessageUsageRecord
import com.ai.assistance.operit.data.dao.TopChatTokenUsageRow
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.saturatedProviderUsageIntSum
import com.ai.assistance.operit.data.model.saturatedProviderUsageLongSum
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 一次加载固定同一时区和截止点，日期桶以本地日界划分，不能用固定 24 小时倒推。 */
internal class UsageWindow(val through: Long, val zone: ZoneId) {
    val today = Instant.ofEpochMilli(through).atZone(zone).toLocalDate()

    fun start(days: Int) = today.minusDays(days - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
}

/** null 表示没有相应证据。合并时只累加已知部分，并保留是否含估算或未报告请求。 */
internal data class UsageAmounts(
    val input: Long?,
    val output: Long?,
    val cached: Long?,
    val cachePrompt: Long?,
    val requests: Int?,
    val estimated: Boolean,
    val incomplete: Boolean,
) {
    val cacheHitRate: Double?
        get() = when {
            cached == null || cachePrompt == null -> null
            cachePrompt == 0L -> 0.0
            else -> cached.toDouble() / cachePrompt
        }

    operator fun plus(other: UsageAmounts): UsageAmounts {
        fun add(a: Long?, b: Long?) = when {
            a == null -> b
            b == null -> a
            else -> saturatedProviderUsageLongSum(a, b)
        }
        return UsageAmounts(
            input = add(input, other.input),
            output = add(output, other.output),
            cached = add(cached, other.cached),
            cachePrompt = add(cachePrompt, other.cachePrompt),
            requests = when {
                requests == null -> other.requests
                other.requests == null -> requests
                else -> saturatedProviderUsageIntSum(requests, other.requests)
            },
            estimated = estimated || other.estimated,
            incomplete = incomplete || other.incomplete,
        )
    }
}

/** 与消息详情共用覆盖口径。旧缓存是本地前缀估算，不能证明供应商命中或请求次数。 */
internal fun projectUsageAmounts(
    localInput: Long,
    localOutput: Long,
    requests: Int,
    reported: Int,
    cacheReports: Int,
    cachePrompt: Long,
    input: Long,
    output: Long,
    cached: Long,
): UsageAmounts? {
    require(requests >= 0 && reported in 0..requests && cacheReports in 0..reported)
    if (requests == 0) {
        require(localInput >= 0 && localOutput >= 0)
        if (localInput == 0L && localOutput == 0L) return null
        return UsageAmounts(localInput, localOutput, null, null, null, estimated = true, incomplete = false)
    }
    require(reported == 0 || (input >= 0 && output >= 0))
    // 逐笔排除矛盾的缓存报告。聚合后才裁剪会把一条消息的超额读取转嫁到另一条。
    val validCache = cacheReports > 0 && cachePrompt in 0L..input && cached in 0L..cachePrompt
    return UsageAmounts(
        input = input.takeIf { reported > 0 },
        output = output.takeIf { reported > 0 },
        cached = cached.takeIf { validCache },
        cachePrompt = cachePrompt.takeIf { validCache },
        requests = requests,
        estimated = false,
        incomplete = reported < requests,
    )
}

internal data class WindowUsageRecord(
    val timestamp: Long,
    val chatId: String,
    val provider: String,
    val modelName: String,
    val amounts: UsageAmounts,
) {
    /** 排行只累加已知量，不能把兼容 DTO 的零反向用于判别覆盖。 */
    fun forRanking() = AiMessageUsageRecord(
        timestamp, chatId, provider, modelName,
        amounts.input ?: 0L, amounts.output ?: 0L, amounts.cached ?: 0L, amounts.requests ?: 0,
    )
}

internal data class UsageHistory(
    val totalChats: Int,
    val totalMessages: Int,
    val records: List<WindowUsageRecord>,
    val topChats: List<TopChatTokenUsageRow>,
    val titles: Map<String, String>,
)

// 两张表共用这些字段。兼容 DAO 已按正数回填过旧量，不能从其结果反推明确的零。
private const val USAGE_COLUMNS = """
    inputTokens, outputTokens, providerRequestCount, providerUsageRequestCount,
    providerCacheMetricRequestCount, providerCacheMetricPromptTokens, providerTotalInputTokens,
    providerOutputTokens, providerCacheReadTokens
"""

private fun Cursor.amounts() = projectUsageAmounts(
    localInput = getLong(0), localOutput = getLong(1), requests = getInt(2),
    reported = getInt(3), cacheReports = getInt(4), cachePrompt = getLong(5),
    input = getLong(6), output = getLong(7), cached = getLong(8),
)

/** 复用原库的一次读事务。只读当前消息投影，不联接变体或读取消息正文。 */
internal suspend fun readUsageHistory(database: AppDatabase, window: UsageWindow): UsageHistory =
    database.withTransaction {
        val context = currentCoroutineContext()
        val db = database.openHelper.readableDatabase
        val records = mutableListOf<WindowUsageRecord>()
        val recentIds = mutableSetOf<String>()
        db.query(
            """SELECT $USAGE_COLUMNS, timestamp, chatId, provider, modelName FROM messages
               WHERE sender = 'ai' AND timestamp >= ? AND timestamp <= ? ORDER BY timestamp""",
            arrayOf(window.start(30), window.through),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                context.ensureActive()
                val amounts = cursor.amounts() ?: continue
                val id = cursor.getString(10)
                recentIds += id
                records += WindowUsageRecord(cursor.getLong(9), id, cursor.getString(11), cursor.getString(12), amounts)
            }
        }
        val titles = mutableMapOf<String, String>()
        val top = mutableListOf<TopChatTokenUsageRow>()
        var chatCount = 0
        db.query("SELECT $USAGE_COLUMNS, id, title, updatedAt FROM chats").use { cursor ->
            while (cursor.moveToNext()) {
                context.ensureActive()
                chatCount++
                val id = cursor.getString(9)
                if (id in recentIds) titles[id] = cursor.getString(10)
                val amounts = cursor.amounts() ?: continue
                val input = amounts.input ?: continue
                val output = amounts.output ?: continue
                val total = saturatedProviderUsageLongSum(input, output)
                if (total == 0L) continue
                // 全时段排行来自会话累计。仅保留前八条，避免加载所有 ChatEntity。
                val index = top.indexOfFirst {
                    saturatedProviderUsageLongSum(it.inputTokens, it.outputTokens) < total
                }.let { if (it < 0) top.size else it }
                if (index >= 8) continue
                top.add(index, TopChatTokenUsageRow(
                    id, cursor.getString(10), input, output, amounts.cached ?: 0L,
                    amounts.requests ?: 0, cursor.getLong(11),
                ))
                if (top.size > 8) top.removeAt(8)
            }
        }
        UsageHistory(chatCount, database.messageDao().getTotalMessageCount(), records, top, titles)
    }
