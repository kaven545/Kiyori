package com.ai.assistance.operit.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.ai.assistance.operit.data.model.ChatMessageLocatorPreview
import com.ai.assistance.operit.data.model.MessageEntity

data class LocatorSource(
    val messageId: Long, val timestamp: Long, val sender: String, val body: String,
    val size: Int, val displayMode: String, val isFavorite: Boolean,
)

/** 消息DAO接口，定义对消息表的数据访问方法 */
@Dao
interface MessageDao {
    // Keep each CursorWindow row bounded. Hidden placeholders never yield their original body.
    @Query("""
        SELECT messageId, timestamp, sender, displayMode, isFavorite,
            CASE WHEN sender = 'user' AND displayMode = 'HIDDEN_PLACEHOLDER' THEN ''
                 ELSE SUBSTR(content, 1, :chunk) END AS body,
            CASE WHEN sender = 'user' AND displayMode = 'HIDDEN_PLACEHOLDER' THEN 0
                 ELSE LENGTH(content) END AS size
        FROM messages WHERE chatId = :chatId AND
            (:afterTime IS NULL OR timestamp > :afterTime OR (timestamp = :afterTime AND messageId > :afterId))
        ORDER BY timestamp, messageId LIMIT 32
    """)
    suspend fun locatorPage(chatId: String, afterTime: Long?, afterId: Long, chunk: Int): List<LocatorSource>

    @Query("""SELECT SUBSTR(content, :start, :chunk) FROM messages
        WHERE chatId = :chatId AND messageId = :id AND NOT (sender = 'user' AND displayMode = 'HIDDEN_PLACEHOLDER')""")
    suspend fun locatorChunk(chatId: String, id: Long, start: Int, chunk: Int): String?

    /** null 表示目标已不存在；0 只表示目标确实是该对话的第一条消息。 */
    @Query("""
        SELECT COALESCE((SELECT MAX(previous.timestamp) FROM messages AS previous
            WHERE previous.chatId = :chatId AND previous.timestamp < :targetTimestamp), 0)
        FROM messages WHERE chatId = :chatId AND timestamp = :targetTimestamp LIMIT 1
    """)
    suspend fun getPredecessorTimestamp(chatId: String, targetTimestamp: Long): Long?

    /** 获取消息总数 */
    @Query("SELECT COUNT(*) FROM messages")
    suspend fun getTotalMessageCount(): Int

    @Query(
        "SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND (:upToTimestampInclusive IS NULL OR timestamp <= :upToTimestampInclusive)"
    )
    suspend fun countMessagesForChatUpToTimestamp(
        chatId: String,
        upToTimestampInclusive: Long?,
    ): Int

    @Query(
        """
        SELECT
            (
                SELECT COUNT(*)
                FROM messages AS earlier
                WHERE earlier.chatId = messages.chatId
                    AND earlier.timestamp < messages.timestamp
            ) AS messageIndex,
            timestamp AS timestamp,
            sender AS sender,
            CASE
                WHEN sender = 'user' AND displayMode = 'HIDDEN_PLACEHOLDER' THEN ''
                ELSE SUBSTR(content, 1, :previewCharCount)
            END AS previewContent,
            CASE
                WHEN sender = 'user' AND displayMode = 'HIDDEN_PLACEHOLDER' THEN 0
                ELSE LENGTH(content)
            END AS contentLength,
            displayMode AS displayMode,
            isFavorite AS isFavorite
        FROM messages
        WHERE chatId = :chatId
        ORDER BY timestamp ASC
        """
    )
    suspend fun getLocatorPreviewsForChat(
        chatId: String,
        previewCharCount: Int,
    ): List<ChatMessageLocatorPreview>

    @Query(
        """
        SELECT
            (
                SELECT COUNT(*)
                FROM messages AS earlier
                WHERE earlier.chatId = messages.chatId
                    AND earlier.timestamp < messages.timestamp
            ) AS messageIndex,
            timestamp AS timestamp,
            sender AS sender,
            SUBSTR(
                content,
                MAX(1, INSTR(LOWER(content), LOWER(:query)) - (:previewCharCount / 2)),
                :previewCharCount
            ) AS previewContent,
            LENGTH(content) AS contentLength,
            displayMode AS displayMode,
            isFavorite AS isFavorite
        FROM messages
        WHERE chatId = :chatId
            AND NOT (sender = 'user' AND displayMode = 'HIDDEN_PLACEHOLDER')
            AND INSTR(LOWER(content), LOWER(:query)) > 0
        ORDER BY timestamp ASC
        """
    )
    suspend fun searchLocatorPreviewsForChat(
        chatId: String,
        query: String,
        previewCharCount: Int,
    ): List<ChatMessageLocatorPreview>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM messages WHERE chatId = :chatId AND timestamp < :beforeTimestampExclusive LIMIT 1)"
    )
    suspend fun existsMessagesBeforeTimestamp(
        chatId: String,
        beforeTimestampExclusive: Long,
    ): Boolean

    @Query(
        "SELECT EXISTS(SELECT 1 FROM messages WHERE chatId = :chatId AND timestamp > :afterTimestampExclusive LIMIT 1)"
    )
    suspend fun existsMessagesAfterTimestamp(
        chatId: String,
        afterTimestampExclusive: Long,
    ): Boolean

    @Query(
        "SELECT timestamp FROM messages WHERE chatId = :chatId AND sender = 'summary' ORDER BY timestamp DESC LIMIT 1"
    )
    suspend fun getLatestSummaryTimestamp(chatId: String): Long?

    @Query(
        "SELECT timestamp FROM messages WHERE chatId = :chatId AND sender = 'summary' AND timestamp < :beforeTimestampExclusive ORDER BY timestamp DESC LIMIT 1"
    )
    suspend fun getLatestSummaryTimestampBefore(
        chatId: String,
        beforeTimestampExclusive: Long,
    ): Long?

    @Query(
        "SELECT timestamp FROM messages WHERE chatId = :chatId AND sender = 'summary' AND timestamp <= :upToTimestampInclusive ORDER BY timestamp DESC LIMIT 1"
    )
    suspend fun getLatestSummaryTimestampUpTo(
        chatId: String,
        upToTimestampInclusive: Long,
    ): Long?

    @Query(
        "SELECT EXISTS(SELECT 1 FROM messages WHERE chatId = :chatId AND sender = 'user' LIMIT 1)"
    )
    suspend fun existsUserMessage(chatId: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM messages WHERE chatId = :chatId LIMIT 1)")
    suspend fun existsAnyMessage(chatId: String): Boolean

    @Query("SELECT chatId AS chatId, COUNT(*) AS count FROM messages GROUP BY chatId")
    suspend fun getMessageCountsByChatId(): List<ChatMessageCount>

    /** 插入单条消息并返回消息ID */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity): Long

    /** 批量插入消息 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessages(messages: List<MessageEntity>)

    @Query(
        """
        INSERT INTO messages (
            chatId,
            sender,
            content,
            timestamp,
            orderIndex,
            roleName,
            selectedVariantIndex,
            provider,
            modelName,
            inputTokens,
            outputTokens,
            cachedInputTokens,
            sentAt,
            outputDurationMs,
            waitDurationMs,
            completedAt,
            displayMode,
            isFavorite
        )
        SELECT
            :targetChatId,
            sender,
            content,
            timestamp,
            orderIndex,
            roleName,
            selectedVariantIndex,
            provider,
            modelName,
            inputTokens,
            outputTokens,
            cachedInputTokens,
            sentAt,
            outputDurationMs,
            waitDurationMs,
            completedAt,
            displayMode,
            isFavorite
        FROM messages
        WHERE chatId = :sourceChatId
            AND (:upToTimestampInclusive IS NULL OR timestamp <= :upToTimestampInclusive)
        """
    )
    suspend fun copyMessagesToChat(
        sourceChatId: String,
        targetChatId: String,
        upToTimestampInclusive: Long?,
    )

    /** 更新消息内容（递增内容修订号以保护手工编辑不被迟到回调覆盖） */
    @Query("UPDATE messages SET content = :content, contentRevision = contentRevision + 1 WHERE messageId = :messageId")
    suspend fun updateMessageContent(messageId: Long, content: String)

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND timestamp = :timestamp ORDER BY messageId ASC")
    suspend fun getMessagesByTimestamp(
        chatId: String,
        timestamp: Long,
    ): List<MessageEntity>

    @Query(
        "SELECT * FROM messages WHERE chatId = :chatId AND timestamp = :timestamp LIMIT 1"
    )
    suspend fun getMessageByTimestamp(
        chatId: String,
        timestamp: Long,
    ): MessageEntity?

    @Query(
        "UPDATE messages SET content = :content, contentRevision = contentRevision + 1 WHERE chatId = :chatId AND timestamp = :timestamp"
    )
    suspend fun updateMessageContentByTimestamp(
        chatId: String,
        timestamp: Long,
        content: String,
    ): Int

    /** 主键 + 选中版本 + 内容修订号条件更新（Chapter 08.3 / B01-09..B01-11） */
    @Query(
        """
        UPDATE messages
        SET content = :body, contentRevision = contentRevision + 1
        WHERE messageId = :messageId
            AND chatId = :chatId
            AND selectedVariantIndex = :targetIndex
            AND contentRevision = :expectedMessageRev
        """
    )
    suspend fun updateMessageContentCas(
        messageId: Long,
        chatId: String,
        targetIndex: Int,
        expectedMessageRev: Long,
        body: String,
    ): Int

    /** 更新整条消息 */
    @Update
    suspend fun updateMessage(message: MessageEntity)

    /** 获取指定聊天中最大的序号 */
    @Query("SELECT MAX(orderIndex) FROM messages WHERE chatId = :chatId")
    suspend fun getMaxOrderIndex(chatId: String): Int?

    @Query("DELETE FROM provider_executions WHERE chatId = :chatId")
    suspend fun deleteProviderExecutionsForChat(chatId: String)

    @Query("DELETE FROM messages WHERE chatId = :chatId")
    suspend fun deleteAllMessageRowsForChat(chatId: String)

    @Query(
        """
        DELETE FROM conversation_turn_steps
        WHERE chatId = :chatId AND triggerMessageTimestamp = :messageTimestamp
        """
    )
    suspend fun deleteStepsForMessage(chatId: String, messageTimestamp: Long)

    @Query(
        """
        DELETE FROM conversation_turn_steps
        WHERE chatId = :chatId AND triggerMessageTimestamp >= :fromTimestamp
        """
    )
    suspend fun deleteStepsFromTimestamp(chatId: String, fromTimestamp: Long)

    @Query("DELETE FROM conversation_turn_steps WHERE chatId = :chatId")
    suspend fun deleteStepsForChat(chatId: String)

    /** 删除消息前先删除对应 provider execution；其事件、message state 与工具账本由外键级联清理。 */
    @Transaction
    suspend fun deleteAllMessagesForChat(chatId: String) {
        deleteStepsForChat(chatId)
        deleteProviderExecutionsForChat(chatId)
        deleteAllMessageRowsForChat(chatId)
    }

    @Query(
        "DELETE FROM provider_executions WHERE chatId = :chatId AND messageTimestamp >= :timestamp"
    )
    suspend fun deleteProviderExecutionsFrom(chatId: String, timestamp: Long)

    @Query("DELETE FROM messages WHERE chatId = :chatId AND timestamp >= :timestamp")
    suspend fun deleteMessageRowsFrom(chatId: String, timestamp: Long)

    /** 删除指定聊天中从某个时间戳开始的消息及其 provider-private 状态。 */
    @Transaction
    suspend fun deleteMessagesFrom(chatId: String, timestamp: Long) {
        deleteStepsFromTimestamp(chatId, timestamp)
        deleteProviderExecutionsFrom(chatId, timestamp)
        deleteMessageRowsFrom(chatId, timestamp)
    }

    @Query(
        "DELETE FROM provider_executions WHERE chatId = :chatId AND messageTimestamp = :timestamp"
    )
    suspend fun deleteProviderExecutionsByTimestamp(chatId: String, timestamp: Long)

    @Query("DELETE FROM messages WHERE chatId = :chatId AND timestamp = :timestamp")
    suspend fun deleteMessageRowByTimestamp(chatId: String, timestamp: Long)

    @Transaction
    suspend fun deleteMessageByTimestamp(chatId: String, timestamp: Long) {
        deleteStepsForMessage(chatId, timestamp)
        deleteProviderExecutionsByTimestamp(chatId, timestamp)
        deleteMessageRowByTimestamp(chatId, timestamp)
    }

    @Query(
        "UPDATE messages SET selectedVariantIndex = :selectedVariantIndex WHERE chatId = :chatId AND timestamp = :timestamp"
    )
    suspend fun updateSelectedVariantIndex(
        chatId: String,
        timestamp: Long,
        selectedVariantIndex: Int,
    )

    @Query(
        "UPDATE messages SET isFavorite = :isFavorite WHERE chatId = :chatId AND timestamp = :timestamp"
    )
    suspend fun updateMessageFavorite(
        chatId: String,
        timestamp: Long,
        isFavorite: Boolean,
    )

    /** 查找包含特定关键词的聊天ID列表（不重复） */
    @Query("SELECT DISTINCT chatId FROM messages WHERE content LIKE '%' || :query || '%' ESCAPE '\\' COLLATE NOCASE")
    suspend fun searchChatIdsByContent(query: String): List<String>

    /** 批量重命名消息中的角色名 */
    @Query("UPDATE messages SET roleName = :newName WHERE roleName = :oldName")
    suspend fun renameRoleName(oldName: String, newName: String): Int

    /** 统计分析专用只读查询：按时间窗口拉取 AI 消息的真实 Token 与模型记录 */
    @Query(
        """
        SELECT
            timestamp AS timestamp,
            chatId AS chatId,
            provider AS provider,
            modelName AS modelName,
            CASE WHEN providerTotalInputTokens > 0 THEN providerTotalInputTokens ELSE CAST(inputTokens AS INTEGER) END AS inputTokens,
            CASE WHEN providerOutputTokens > 0 THEN providerOutputTokens ELSE CAST(outputTokens AS INTEGER) END AS outputTokens,
            CASE WHEN providerCacheReadTokens > 0 THEN providerCacheReadTokens ELSE CAST(cachedInputTokens AS INTEGER) END AS cachedInputTokens,
            CASE WHEN providerRequestCount > 0 THEN providerRequestCount ELSE 1 END AS requestCount
        FROM messages
        WHERE sender = 'ai'
          AND timestamp >= :sinceTimestamp
          AND (providerTotalInputTokens > 0 OR providerOutputTokens > 0 OR inputTokens > 0 OR outputTokens > 0)
        ORDER BY timestamp ASC
        """
    )
    suspend fun getAiUsageRecordsSince(sinceTimestamp: Long): List<AiMessageUsageRecord>
}

data class AiMessageUsageRecord(
    val timestamp: Long,
    val chatId: String,
    val provider: String,
    val modelName: String,
    val inputTokens: Long,
    val outputTokens: Long,
    val cachedInputTokens: Long,
    val requestCount: Int,
)
