package com.ai.assistance.operit.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "message_variants",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["chatId", "messageTimestamp"]),
        Index(value = ["chatId", "messageTimestamp", "variantIndex"], unique = true),
    ],
)
data class MessageVariantEntity(
    @PrimaryKey(autoGenerate = true) val variantId: Long = 0,
    val chatId: String,
    val messageTimestamp: Long,
    val variantIndex: Int,
    val content: String,
    val roleName: String = "",
    val provider: String = "",
    val modelName: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedInputTokens: Int = 0,
    val providerRequestCount: Int = 0,
    val providerUsageRequestCount: Int = 0,
    val providerCacheMetricRequestCount: Int = 0,
    val providerCacheMetricPromptTokens: Long = 0L,
    val providerTotalInputTokens: Long = 0L,
    val providerUncachedInputTokens: Long = 0L,
    val providerCacheReadTokens: Long = 0L,
    val providerCacheWriteTokens: Long = 0L,
    val providerOutputTokens: Long = 0L,
    val providerReasoningTokens: Long = 0L,
    @androidx.room.ColumnInfo(defaultValue = "0") val providerReasoningMetricRequestCount: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val providerCacheWriteMetricRequestCount: Int = 0,
    val sentAt: Long = 0L,
    val outputDurationMs: Long = 0L,
    val waitDurationMs: Long = 0L,
    val completedAt: Long = 0L,
    @androidx.room.ColumnInfo(defaultValue = "0") val contentRevision: Long = 0L,
) {
    fun applyTo(baseMessage: ChatMessage, variantCount: Int): ChatMessage {
        return baseMessage.copy(
            content = content,
            roleName = roleName.ifBlank { baseMessage.roleName },
            selectedVariantIndex = variantIndex,
            variantCount = variantCount,
            provider = provider,
            modelName = modelName,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            cachedInputTokens = cachedInputTokens,
            providerRequestCount = providerRequestCount,
            providerUsageRequestCount = providerUsageRequestCount,
            providerCacheMetricRequestCount = providerCacheMetricRequestCount,
            providerCacheMetricPromptTokens = providerCacheMetricPromptTokens,
            providerTotalInputTokens = providerTotalInputTokens,
            providerUncachedInputTokens = providerUncachedInputTokens,
            providerCacheReadTokens = providerCacheReadTokens,
            providerCacheWriteTokens = providerCacheWriteTokens,
            providerOutputTokens = providerOutputTokens,
            providerReasoningTokens = providerReasoningTokens,
            providerReasoningMetricRequestCount = providerReasoningMetricRequestCount,
            providerCacheWriteMetricRequestCount = providerCacheWriteMetricRequestCount,
            sentAt = sentAt,
            outputDurationMs = outputDurationMs,
            waitDurationMs = waitDurationMs,
            completedAt = completedAt,
        )
    }

    /**
     * Promotes this candidate variant to replace the base [MessageEntity] when variant 0 is deleted.
     * Preserves base row identity, order, favorite status, and displayMode while replacing all
     * content, timing, legacy token, and provider usage fields (including explicit zeros).
     */
    fun promoteToBaseEntity(baseMessage: MessageEntity): MessageEntity {
        return baseMessage.copy(
            content = content,
            roleName = roleName.ifBlank { baseMessage.roleName },
            selectedVariantIndex = 0,
            provider = provider,
            modelName = modelName,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            cachedInputTokens = cachedInputTokens,
            providerRequestCount = providerRequestCount,
            providerUsageRequestCount = providerUsageRequestCount,
            providerCacheMetricRequestCount = providerCacheMetricRequestCount,
            providerCacheMetricPromptTokens = providerCacheMetricPromptTokens,
            providerTotalInputTokens = providerTotalInputTokens,
            providerUncachedInputTokens = providerUncachedInputTokens,
            providerCacheReadTokens = providerCacheReadTokens,
            providerCacheWriteTokens = providerCacheWriteTokens,
            providerOutputTokens = providerOutputTokens,
            providerReasoningTokens = providerReasoningTokens,
            providerReasoningMetricRequestCount = providerReasoningMetricRequestCount,
            providerCacheWriteMetricRequestCount = providerCacheWriteMetricRequestCount,
            sentAt = sentAt,
            outputDurationMs = outputDurationMs,
            waitDurationMs = waitDurationMs,
            completedAt = completedAt,
            contentRevision = baseMessage.contentRevision + 1L,
        )
    }

    companion object {
        fun fromChatMessage(
            chatId: String,
            messageTimestamp: Long,
            variantIndex: Int,
            message: ChatMessage,
            variantId: Long = 0,
        ): MessageVariantEntity {
            return MessageVariantEntity(
                variantId = variantId,
                chatId = chatId,
                messageTimestamp = messageTimestamp,
                variantIndex = variantIndex,
                content = message.content,
                roleName = message.roleName,
                provider = message.provider,
                modelName = message.modelName,
                inputTokens = message.inputTokens,
                outputTokens = message.outputTokens,
                cachedInputTokens = message.cachedInputTokens,
                providerRequestCount = message.providerRequestCount,
                providerUsageRequestCount = message.providerUsageRequestCount,
                providerCacheMetricRequestCount =
                    message.providerCacheMetricRequestCount,
                providerCacheMetricPromptTokens =
                    message.providerCacheMetricPromptTokens,
                providerTotalInputTokens = message.providerTotalInputTokens,
                providerUncachedInputTokens = message.providerUncachedInputTokens,
                providerCacheReadTokens = message.providerCacheReadTokens,
                providerCacheWriteTokens = message.providerCacheWriteTokens,
                providerOutputTokens = message.providerOutputTokens,
                providerReasoningTokens = message.providerReasoningTokens,
                providerReasoningMetricRequestCount = message.providerReasoningMetricRequestCount,
                providerCacheWriteMetricRequestCount = message.providerCacheWriteMetricRequestCount,
                sentAt = message.sentAt,
                outputDurationMs = message.outputDurationMs,
                waitDurationMs = message.waitDurationMs,
                completedAt = message.completedAt,
            )
        }
    }
}
