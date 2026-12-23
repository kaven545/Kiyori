package com.kiyori.data.engines

import androidx.room.withTransaction
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.RunId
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

/**
 * Idempotent single-transaction coordinator that reconciles settled external-engine output back
 * into the original assistant [com.ai.assistance.operit.data.model.MessageEntity] (S07 / §4.2 #6–#7).
 *
 * Guarantees:
 * - Never creates a second assistant reply row.
 * - Never revives a deleted chat or deleted message.
 * - Never overwrites a message if the user manually edited it after the original placeholder/stream.
 * - If terminal status is known but final prose is missing/partial (`finalText == null`), preserves
 *   existing rendered content and records [RunDeliveryState.PARTIAL_UNVERIFIED].
 * - Updating the message and stamping `engine_runs.deliveryState` happen atomically in one Room
 *   transaction so crash recovery replays idempotently without re-querying the model.
 */
class RunDeliveryCoordinator(
    private val database: AppDatabase,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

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
        val chatDao = database.chatDao()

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

            val existingMessage = messageDao.getMessageByTimestamp(expectedChatId, msgTs)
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
                // Terminal status is known, but final text was absent or partial_unknown_phase_only:
                // preserve any already-displayed prose without inventing or wiping it.
                engineDao.updateRunDeliveryState(
                    runId = runId.value,
                    deliveryState = RunDeliveryState.PARTIAL_UNVERIFIED.name,
                    projectionRevision = run.projectionRevision + 1L,
                    updatedAt = clockMillis(),
                )
                return@withTransaction RunDeliveryOutcome.PartialPreserved
            }

            val currentContent = existingMessage.content
            // Guard against overwriting manual user edits: allow update if empty, identical,
            // a prefix of the reconciled final text, or containing only trace XML without conflicting prose.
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
                // Preserve existing `<think>` / `<tool>` trace XML prefix and append confirmed prose.
                "$currentContent\n\n$cleanedFinal"
            }

            if (mergedContent != currentContent) {
                messageDao.updateMessageContentByTimestamp(expectedChatId, msgTs, mergedContent)
            }
            engineDao.updateRunDeliveryState(
                runId = runId.value,
                deliveryState = RunDeliveryState.DELIVERED.name,
                projectionRevision = run.projectionRevision + 1L,
                updatedAt = clockMillis(),
            )
            RunDeliveryOutcome.Delivered
        }
    }
}
