package com.kiyori.data.engines

import androidx.room.withTransaction
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.MessageVariantEntity
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.MessageTarget
import com.kiyori.capability.engines.RunId
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class RunDeliveryState {
    LEGACY_UNKNOWN,
    PENDING,
    DELIVERED,
    PARTIAL_UNVERIFIED,
    CONFLICT_SKIPPED,
    CHAT_OR_MESSAGE_MISSING,
}

sealed interface RunDeliveryOutcome {
    data object Delivered : RunDeliveryOutcome
    data object AlreadyDelivered : RunDeliveryOutcome
    data object PartialPreserved : RunDeliveryOutcome
    data class Skipped(val reason: String) : RunDeliveryOutcome
}

private class DeliveryCasConflictException(val code: String) : RuntimeException(code)

/**
 * Idempotent single-transaction coordinator that reconciles settled external-engine output back
 * into the exact original assistant [com.ai.assistance.operit.data.model.MessageEntity] or
 * [com.ai.assistance.operit.data.model.MessageVariantEntity] (Chapter 08.3 / F10 / B01-09..B01-11).
 *
 * Guarantees:
 * - When a [TurnTargetEntity] exists, enforces strict primary-key + `contentRevision` CAS:
 *   - Manual user edits (even sharing identical prefix or XML tail) bump `contentRevision`,
 *     forcing rollback and [RunDeliveryState.CONFLICT_SKIPPED].
 *   - Variant switches while generating update ONLY the originally targeted `variantId` without
 *     hijacking the user's currently displayed `selectedVariantIndex`.
 * - Base message materialization ([materializeBaseVariantForActiveTarget]) safely promotes a
 *   base message into variant 0 and re-anchors any active [TurnTargetEntity] inside one transaction.
 * - Legacy fallback without [TurnTargetEntity] refuses ambiguous multi-row timestamps (`B01-06`).
 * - Never creates a second assistant reply row and never revives a deleted chat or message.
 */
class RunDeliveryCoordinator(
    private val database: AppDatabase,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    /**
     * Resolves an unambiguous persisted assistant [com.ai.assistance.operit.data.model.MessageEntity]
     * by `(chatId, messageTimestamp)` and anchors a durable [TurnTargetEntity] for [hostedRunId].
     */
    suspend fun registerTurnTargetByTimestamp(
        chatId: String,
        messageTimestamp: Long,
        variantIndexAtStart: Int,
        hostedRunId: String,
    ): MessageTarget? = runCatching {
        val matches = database.messageDao().getMessagesByTimestamp(chatId, messageTimestamp)
        val exact = matches.singleOrNull() ?: return null
        registerTurnTarget(
            chatId = chatId,
            messageId = exact.messageId,
            messageTimestamp = messageTimestamp,
            variantIndexAtStart = variantIndexAtStart,
            hostedRunId = hostedRunId,
        )
    }.getOrNull()

    /**
     * Registers a durable [TurnTargetEntity] anchoring [hostedRunId] (or a local turn) to the
     * exact Room primary keys and current `contentRevision` at turn start.
     */
    suspend fun registerTurnTarget(
        chatId: String,
        messageId: Long,
        messageTimestamp: Long,
        variantIndexAtStart: Int,
        hostedRunId: String? = null,
        variantId: Long? = null,
        turnKey: String = hostedRunId?.let { "hosted:$it" } ?: "local:${UUID.randomUUID()}",
    ): MessageTarget = database.withTransaction {
        val message = database.messageDao().getMessageById(messageId)
            ?: throw IllegalStateException("MESSAGE_NOT_FOUND:$messageId")
        require(message.chatId == chatId) { "MESSAGE_CHAT_MISMATCH" }

        val resolvedVariant = when {
            variantId != null -> database.messageVariantDao().getVariantById(variantId)
            else -> database.messageVariantDao().getVariantByKey(chatId, messageTimestamp, variantIndexAtStart)
        }
        val entity = TurnTargetEntity(
            turnKey = turnKey,
            chatId = chatId,
            hostedRunId = hostedRunId,
            messageId = messageId,
            variantId = resolvedVariant?.variantId,
            variantIndexAtStart = variantIndexAtStart,
            messageTimestamp = messageTimestamp,
            generation = 1L,
            lastProjectionRev = 0L,
            expectedMessageRev = message.contentRevision,
            expectedVariantRev = resolvedVariant?.contentRevision,
            ownerState = "ACTIVE",
            updatedAt = clockMillis(),
        )
        database.runtimeSupportDao().insertTurnTarget(entity)
        MessageTarget(
            turnKey = entity.turnKey,
            chatId = entity.chatId,
            messageId = entity.messageId,
            variantId = entity.variantId,
            variantIndexAtStart = entity.variantIndexAtStart,
            messageTimestamp = entity.messageTimestamp,
            generation = entity.generation,
            expectedMessageRev = entity.expectedMessageRev,
            expectedVariantRev = entity.expectedVariantRev,
        )
    }

    /**
     * Materializes the base message content into a [MessageVariantEntity] (variant 0) before the
     * user switches away to another variant while an active turn targets the base row (B01-10).
     * Re-anchors the active [TurnTargetEntity] to the newly created `variantId` in the same Room
     * transaction, or seals it as `CONFLICT` if materialization cannot safely proceed.
     */
    suspend fun materializeBaseVariantForActiveTarget(
        chatId: String,
        messageId: Long,
    ): Long? = database.withTransaction {
        val msg = database.messageDao().getMessageById(messageId) ?: return@withTransaction null
        if (msg.chatId != chatId) return@withTransaction null
        val supportDao = database.runtimeSupportDao()
        val variantDao = database.messageVariantDao()
        val existingVariant0 = variantDao.getVariantByKey(chatId, msg.timestamp, 0)
        val materializedId: Long
        val materializedRev: Long
        if (existingVariant0 != null) {
            materializedId = existingVariant0.variantId
            materializedRev = existingVariant0.contentRevision
        } else {
            val newVariant = MessageVariantEntity(
                chatId = chatId,
                messageTimestamp = msg.timestamp,
                variantIndex = 0,
                content = msg.content,
                roleName = msg.roleName,
                provider = msg.provider,
                modelName = msg.modelName,
                inputTokens = msg.inputTokens,
                outputTokens = msg.outputTokens,
                cachedInputTokens = msg.cachedInputTokens,
                providerRequestCount = msg.providerRequestCount,
                providerUsageRequestCount = msg.providerUsageRequestCount,
                providerCacheMetricRequestCount = msg.providerCacheMetricRequestCount,
                providerCacheMetricPromptTokens = msg.providerCacheMetricPromptTokens,
                providerTotalInputTokens = msg.providerTotalInputTokens,
                providerUncachedInputTokens = msg.providerUncachedInputTokens,
                providerCacheReadTokens = msg.providerCacheReadTokens,
                providerCacheWriteTokens = msg.providerCacheWriteTokens,
                providerOutputTokens = msg.providerOutputTokens,
                providerReasoningTokens = msg.providerReasoningTokens,
                providerReasoningMetricRequestCount = msg.providerReasoningMetricRequestCount,
                providerCacheWriteMetricRequestCount = msg.providerCacheWriteMetricRequestCount,
                sentAt = msg.sentAt,
                outputDurationMs = msg.outputDurationMs,
                waitDurationMs = msg.waitDurationMs,
                completedAt = msg.completedAt,
                contentRevision = msg.contentRevision,
            )
            materializedId = variantDao.insertVariant(newVariant)
            materializedRev = msg.contentRevision
        }
        val activeTargets = supportDao.getTurnTargetsForMessage(chatId, messageId)
            .filter { it.ownerState == "ACTIVE" && it.variantId == null && it.variantIndexAtStart == 0 }
        val now = clockMillis()
        for (target in activeTargets) {
            val bound = supportDao.bindTurnTargetVariantCas(
                turnKey = target.turnKey,
                expectedGeneration = target.generation,
                variantId = materializedId,
                expectedVariantRev = materializedRev,
                updatedAt = now,
            )
            if (bound != 1) {
                supportDao.markActiveTargetsConflictedForMessage(chatId, messageId, "CONFLICT", now)
            }
        }
        materializedId
    }

    suspend fun deliverReconciledOutput(
        runId: RunId,
        expectedChatId: String,
        expectedBindingId: String,
        confirmedFinalText: String?,
        terminalPhase: EngineRunPhase,
        terminalCode: String? = null,
    ): RunDeliveryOutcome = mutex.withLock {
        require(terminalPhase.isTerminal) { "Expected terminal phase, got $terminalPhase" }
        val engineDao = database.engineDao()
        val messageDao = database.messageDao()
        val variantDao = database.messageVariantDao()
        val supportDao = database.runtimeSupportDao()
        val chatDao = database.chatDao()

        try {
            database.withTransaction {
                val run = engineDao.getRun(runId.value)
                    ?: return@withTransaction RunDeliveryOutcome.Skipped("RUN_NOT_FOUND")
                if (run.bindingId != expectedBindingId) {
                    return@withTransaction RunDeliveryOutcome.Skipped("BINDING_MISMATCH")
                }
                if (run.deliveryState == RunDeliveryState.DELIVERED.name) {
                    return@withTransaction RunDeliveryOutcome.AlreadyDelivered
                }
                val chat = chatDao.getChatById(expectedChatId)
                if (chat == null) {
                    engineDao.updateRunDeliveryState(
                        runId = runId.value,
                        deliveryState = RunDeliveryState.CHAT_OR_MESSAGE_MISSING.name,
                        projectionRevision = run.projectionRevision + 1L,
                        updatedAt = clockMillis(),
                    )
                    return@withTransaction RunDeliveryOutcome.Skipped("CHAT_DELETED")
                }

                val target = supportDao.getTurnTargetByRunId(runId.value)
                if (target != null) {
                    return@withTransaction deliverWithAnchoredTarget(
                        run = run,
                        target = target,
                        expectedChatId = expectedChatId,
                        confirmedFinalText = confirmedFinalText,
                    )
                }

                // Legacy fallback path (runs created prior to TurnTargetEntity anchor)
                val msgTs = run.messageTimestamp
                if (msgTs == null || msgTs <= 0L) {
                    engineDao.updateRunDeliveryState(
                        runId = runId.value,
                        deliveryState = RunDeliveryState.CHAT_OR_MESSAGE_MISSING.name,
                        projectionRevision = run.projectionRevision + 1L,
                        updatedAt = clockMillis(),
                    )
                    return@withTransaction RunDeliveryOutcome.Skipped("MISSING_MESSAGE_TIMESTAMP")
                }

                val candidates = messageDao.getMessagesByTimestamp(expectedChatId, msgTs)
                if (candidates.size > 1) {
                    // Chapter 08.3 / B01-06: never guess when multiple rows share the same timestamp.
                    engineDao.updateRunDeliveryState(
                        runId = runId.value,
                        deliveryState = RunDeliveryState.CONFLICT_SKIPPED.name,
                        projectionRevision = run.projectionRevision + 1L,
                        updatedAt = clockMillis(),
                    )
                    return@withTransaction RunDeliveryOutcome.Skipped("AMBIGUOUS_MESSAGE_TIMESTAMP")
                }
                val existingMessage = candidates.singleOrNull()
                if (existingMessage == null || existingMessage.sender != "ai") {
                    engineDao.updateRunDeliveryState(
                        runId = runId.value,
                        deliveryState = RunDeliveryState.CHAT_OR_MESSAGE_MISSING.name,
                        projectionRevision = run.projectionRevision + 1L,
                        updatedAt = clockMillis(),
                    )
                    return@withTransaction RunDeliveryOutcome.Skipped("ASSISTANT_MESSAGE_MISSING")
                }

                val cleanedFinal = confirmedFinalText?.trim()?.takeIf { it.isNotEmpty() }
                if (cleanedFinal == null) {
                    engineDao.updateRunDeliveryState(
                        runId = runId.value,
                        deliveryState = RunDeliveryState.PARTIAL_UNVERIFIED.name,
                        projectionRevision = run.projectionRevision + 1L,
                        updatedAt = clockMillis(),
                    )
                    return@withTransaction RunDeliveryOutcome.PartialPreserved
                }

                val currentContent = existingMessage.content
                val safeToUpdate = currentContent.isBlank() ||
                    currentContent == cleanedFinal ||
                    cleanedFinal.startsWith(currentContent.trim()) ||
                    currentContent.trimEnd().endsWith("</tool_result>") ||
                    currentContent.trimEnd().endsWith("</think>")
                if (!safeToUpdate) {
                    engineDao.updateRunDeliveryState(
                        runId = runId.value,
                        deliveryState = RunDeliveryState.CONFLICT_SKIPPED.name,
                        projectionRevision = run.projectionRevision + 1L,
                        updatedAt = clockMillis(),
                    )
                    return@withTransaction RunDeliveryOutcome.Skipped("MESSAGE_EDITED_CONFLICT")
                }

                val mergedContent = if (currentContent.isBlank() || cleanedFinal.startsWith(currentContent.trim())) {
                    cleanedFinal
                } else if (currentContent == cleanedFinal) {
                    currentContent
                } else {
                    "$currentContent\n\n$cleanedFinal"
                }

                if (mergedContent != currentContent) {
                    val updated = messageDao.updateMessageContentCas(
                        messageId = existingMessage.messageId,
                        chatId = expectedChatId,
                        targetIndex = run.variantIndex,
                        expectedMessageRev = existingMessage.contentRevision,
                        body = mergedContent,
                    )
                    if (updated != 1) {
                        throw DeliveryCasConflictException("MESSAGE_CONCURRENT_CONFLICT")
                    }
                }
                engineDao.updateRunDeliveryState(
                    runId = runId.value,
                    deliveryState = RunDeliveryState.DELIVERED.name,
                    projectionRevision = run.projectionRevision + 1L,
                    updatedAt = clockMillis(),
                )
                RunDeliveryOutcome.Delivered
            }
        } catch (conflict: DeliveryCasConflictException) {
            // Separate CAS transaction records CONFLICT_SKIPPED without modifying user content
            database.withTransaction {
                val run = engineDao.getRun(runId.value)
                if (run != null && run.deliveryState != RunDeliveryState.DELIVERED.name) {
                    engineDao.updateRunDeliveryState(
                        runId = runId.value,
                        deliveryState = RunDeliveryState.CONFLICT_SKIPPED.name,
                        projectionRevision = run.projectionRevision + 1L,
                        updatedAt = clockMillis(),
                    )
                }
                val target = supportDao.getTurnTargetByRunId(runId.value)
                if (target != null && target.ownerState == "ACTIVE") {
                    supportDao.advanceTurnTargetCas(
                        turnKey = target.turnKey,
                        expectedGeneration = target.generation,
                        projectionRev = target.lastProjectionRev + 1L,
                        nextMessageRev = target.expectedMessageRev,
                        nextVariantRev = target.expectedVariantRev,
                        ownerState = "CONFLICT",
                        updatedAt = clockMillis(),
                    )
                }
            }
            RunDeliveryOutcome.Skipped(conflict.code)
        }
    }

    /**
     * Strict primary-key + `contentRevision` CAS delivery (Chapter 08.3 / B01-09..B01-11).
     * Never relies on text-prefix matching to decide whether the user edited the message.
     */
    private suspend fun deliverWithAnchoredTarget(
        run: EngineRunEntity,
        target: TurnTargetEntity,
        expectedChatId: String,
        confirmedFinalText: String?,
    ): RunDeliveryOutcome {
        val engineDao = database.engineDao()
        val messageDao = database.messageDao()
        val variantDao = database.messageVariantDao()
        val supportDao = database.runtimeSupportDao()
        val now = clockMillis()

        if (target.chatId != expectedChatId) {
            throw DeliveryCasConflictException("TARGET_CHAT_MISMATCH")
        }
        if (target.ownerState == "DELIVERED") {
            return RunDeliveryOutcome.AlreadyDelivered
        }
        if (target.ownerState == "CONFLICT") {
            throw DeliveryCasConflictException("TARGET_ALREADY_CONFLICTED")
        }

        val message = messageDao.getMessageById(target.messageId)
        if (message == null || message.chatId != expectedChatId || message.sender != "ai") {
            engineDao.updateRunDeliveryState(
                runId = run.runId,
                deliveryState = RunDeliveryState.CHAT_OR_MESSAGE_MISSING.name,
                projectionRevision = run.projectionRevision + 1L,
                updatedAt = now,
            )
            supportDao.advanceTurnTargetCas(
                turnKey = target.turnKey,
                expectedGeneration = target.generation,
                projectionRev = target.lastProjectionRev + 1L,
                nextMessageRev = target.expectedMessageRev,
                nextVariantRev = target.expectedVariantRev,
                ownerState = "MISSING",
                updatedAt = now,
            )
            return RunDeliveryOutcome.Skipped("ASSISTANT_MESSAGE_MISSING")
        }

        val cleanedFinal = confirmedFinalText?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanedFinal == null) {
            engineDao.updateRunDeliveryState(
                runId = run.runId,
                deliveryState = RunDeliveryState.PARTIAL_UNVERIFIED.name,
                projectionRevision = run.projectionRevision + 1L,
                updatedAt = now,
            )
            return RunDeliveryOutcome.PartialPreserved
        }

        var nextMessageRev = target.expectedMessageRev
        var nextVariantRev = target.expectedVariantRev

        if (target.variantId != null) {
            val expectedVarRev = target.expectedVariantRev
                ?: throw DeliveryCasConflictException("MISSING_EXPECTED_VARIANT_REV")
            val variantRow = variantDao.getVariantById(target.variantId)
                ?: throw DeliveryCasConflictException("VARIANT_MISSING")
            if (variantRow.chatId != expectedChatId ||
                variantRow.messageTimestamp != target.messageTimestamp ||
                variantRow.variantIndex != target.variantIndexAtStart
            ) {
                throw DeliveryCasConflictException("VARIANT_IDENTITY_MISMATCH")
            }
            val mergedVariantBody = mergePreservingTrace(variantRow.content, cleanedFinal)
            val updatedVariant = variantDao.updateVariantContentCas(
                chatId = expectedChatId,
                variantId = target.variantId,
                messageTimestamp = target.messageTimestamp,
                expectedIndex = target.variantIndexAtStart,
                expectedVariantRev = expectedVarRev,
                body = mergedVariantBody,
            )
            if (updatedVariant != 1) {
                throw DeliveryCasConflictException("VARIANT_REVISION_CONFLICT")
            }
            nextVariantRev = expectedVarRev + 1L

            // Only update the base message row if the user is STILL viewing `variantIndexAtStart` (B01-09).
            if (message.selectedVariantIndex == target.variantIndexAtStart) {
                val updatedMsg = messageDao.updateMessageContentCas(
                    messageId = target.messageId,
                    chatId = expectedChatId,
                    targetIndex = target.variantIndexAtStart,
                    expectedMessageRev = target.expectedMessageRev,
                    body = mergedVariantBody,
                )
                if (updatedMsg != 1) {
                    throw DeliveryCasConflictException("MESSAGE_REVISION_CONFLICT")
                }
                nextMessageRev = target.expectedMessageRev + 1L
            }
        } else {
            // Target is the base message with no variant row.
            if (message.selectedVariantIndex != target.variantIndexAtStart) {
                // User switched away before base was materialized -> do NOT overwrite wrong variant! (B01-10)
                throw DeliveryCasConflictException("BASE_VARIANT_SWITCHED_CONFLICT")
            }
            val mergedBaseBody = mergePreservingTrace(message.content, cleanedFinal)
            val updatedMsg = messageDao.updateMessageContentCas(
                messageId = target.messageId,
                chatId = expectedChatId,
                targetIndex = target.variantIndexAtStart,
                expectedMessageRev = target.expectedMessageRev,
                body = mergedBaseBody,
            )
            if (updatedMsg != 1) {
                throw DeliveryCasConflictException("MESSAGE_REVISION_CONFLICT")
            }
            nextMessageRev = target.expectedMessageRev + 1L
        }

        val targetAdvanced = supportDao.advanceTurnTargetCas(
            turnKey = target.turnKey,
            expectedGeneration = target.generation,
            projectionRev = target.lastProjectionRev + 1L,
            nextMessageRev = nextMessageRev,
            nextVariantRev = nextVariantRev,
            ownerState = "DELIVERED",
            updatedAt = now,
        )
        if (targetAdvanced != 1) {
            throw DeliveryCasConflictException("TURN_TARGET_GENERATION_CONFLICT")
        }
        engineDao.updateRunDeliveryState(
            runId = run.runId,
            deliveryState = RunDeliveryState.DELIVERED.name,
            projectionRevision = run.projectionRevision + 1L,
            updatedAt = now,
        )
        return RunDeliveryOutcome.Delivered
    }

    private fun mergePreservingTrace(existingContent: String, cleanedFinal: String): String =
        when {
            existingContent.isBlank() || cleanedFinal.startsWith(existingContent.trim()) -> cleanedFinal
            existingContent == cleanedFinal -> existingContent
            existingContent.trimEnd().endsWith("</tool_result>") ||
                existingContent.trimEnd().endsWith("</think>") -> "$existingContent\n\n$cleanedFinal"
            else -> cleanedFinal
        }
}
