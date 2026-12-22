package com.kiyori.data.engines

import androidx.room.withTransaction
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.ExistingChatBindingSnapshot
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.LocalBindingLink
import com.kiyori.platform.engines.LocalEngineLinkStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ResolvedChatBinding(
    val entity: EngineBindingEntity,
    val localLink: LocalBindingLink?,
    val corrupted: Boolean,
)

/**
 * Sole owner of per-chat engine bindings and new-chat default engine preferences.
 * Coordinates two-phase commit between Room (`engine_bindings`) and device-local
 * `LocalEngineLinkStore` so restored backups never silently revive live thread pointers.
 */
class EngineBindingRepository(
    private val database: AppDatabase,
    private val localLinkStore: LocalEngineLinkStore,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.engineDao()
    private val _defaultPreference = MutableStateFlow(localLinkStore.readDefaultPreference())
    val defaultPreference: StateFlow<DefaultEnginePreference> = _defaultPreference.asStateFlow()

    fun observeBinding(chatId: String): Flow<EngineBindingEntity?> =
        dao.observeBindingByChatId(chatId)

    suspend fun getResolvedBinding(chatId: String): ResolvedChatBinding? {
        val entity = dao.getBindingByChatId(chatId) ?: return null
        val link = localLinkStore.readBindingLink(BindingId(entity.bindingId))
        val corrupted = link == null ||
            !link.committed ||
            link.revision != entity.revision ||
            link.engineId != entity.engineId ||
            link.fundingKind != entity.fundingKind
        return ResolvedChatBinding(entity = entity, localLink = link, corrupted = corrupted)
    }

    suspend fun toSnapshot(chatId: String, hasHistory: Boolean): ExistingChatBindingSnapshot? {
        val resolved = getResolvedBinding(chatId) ?: return null
        val uncertainRuns = dao.getRunsByPhases(
            bindingId = resolved.entity.bindingId,
            phases = listOf(EngineRunPhase.UNCERTAIN.name, EngineRunPhase.START_INTENT.name,
                EngineRunPhase.RUNNING.name, EngineRunPhase.WAITING_APPROVAL.name),
        )
        return ExistingChatBindingSnapshot(
            bindingId = BindingId(resolved.entity.bindingId),
            revision = resolved.entity.revision,
            engineId = EngineId(resolved.entity.engineId),
            fundingKind = resolved.entity.fundingKind,
            modelId = resolved.localLink?.actualModelId ?: resolved.entity.modelLabel,
            hasHistory = hasHistory,
            corrupted = resolved.corrupted,
            hasUncertainPreviousRun = uncertainRuns.isNotEmpty(),
        )
    }

    suspend fun bindChat(
        chatId: String,
        engineId: EngineId,
        runtimeId: RuntimeId,
        funding: FundingRef,
        modelId: String,
        modelLabel: String,
        effortId: String? = null,
        workspaceGrantId: String? = null,
        parentChatId: String? = null,
        initialId: BindingId? = null,
    ): ResolvedChatBinding {
        val existing = dao.getBindingByChatId(chatId)
        check(initialId == null || existing == null) { "BINDING_ALREADY_EXISTS" }
        val bindingId = existing?.bindingId ?: initialId?.value ?: UUID.randomUUID().toString()
        val nextRevision = (existing?.revision ?: 0L) + 1L
        val txnId = UUID.randomUUID().toString()
        val restoreGen = localLinkStore.currentRestoreGeneration()
        val existingLink = existing?.let { localLinkStore.readBindingLink(BindingId(it.bindingId)) }

        val pendingLink = LocalBindingLink(
            bindingId = bindingId,
            revision = nextRevision,
            restoreGeneration = restoreGen,
            engineId = engineId.value,
            runtimeId = runtimeId.value,
            fundingKind = funding.kindId,
            registrationId = when (funding) {
                is FundingRef.ChatGptPlan -> funding.registration.value
                is FundingRef.HostAccount -> funding.registration.value
                is FundingRef.ExistingConfig -> null
            },
            grantEpoch = when (funding) {
                is FundingRef.ChatGptPlan -> funding.grantEpoch
                is FundingRef.HostAccount -> funding.grantEpoch
                is FundingRef.ExistingConfig -> null
            },
            configId = (funding as? FundingRef.ExistingConfig)?.configId,
            actualModelId = modelId,
            effortId = effortId,
            workspaceGrantId = workspaceGrantId ?: existingLink?.workspaceGrantId,
            remoteThreadId = if (existingLink?.engineId == engineId.value && existingLink.fundingKind == funding.kindId &&
                funding is FundingRef.ChatGptPlan && existingLink.registrationId == funding.registration.value &&
                existingLink.grantEpoch == funding.grantEpoch) {
                existingLink.remoteThreadId
            } else {
                null
            },
            commitTxnId = txnId,
            committed = false,
        )
        // Phase 1: Stage pending device-local link before Room transaction.
        localLinkStore.saveBindingLink(pendingLink)

        // Phase 2: Commit non-secret projection in Room.
        val entity = EngineBindingEntity(
            chatId = chatId,
            bindingId = bindingId,
            engineId = engineId.value,
            fundingKind = funding.kindId,
            modelLabel = modelLabel,
            revision = nextRevision,
            parentChatId = parentChatId ?: existing?.parentChatId,
            updatedAt = clockMillis(),
        )
        database.withTransaction {
            if (existing == null) {
                dao.insertBinding(entity)
            } else {
                check(dao.updateBinding(entity) == 1) { "Failed to update engine binding for $chatId" }
            }
        }

        // Phase 3: Finalize device-local pointer as committed.
        val committedLink = pendingLink.copy(committed = true)
        localLinkStore.saveBindingLink(committedLink)
        return ResolvedChatBinding(entity = entity, localLink = committedLink, corrupted = false)
    }

    suspend fun attachRemoteThread(bindingId: BindingId, remoteThreadId: String) {
        val current = localLinkStore.readBindingLink(bindingId) ?: return
        localLinkStore.saveBindingLink(current.copy(remoteThreadId = remoteThreadId))
    }

    suspend fun updateDefaultPreference(transform: (DefaultEnginePreference) -> DefaultEnginePreference) {
        val next = transform(_defaultPreference.value)
        localLinkStore.saveDefaultPreference(next)
        _defaultPreference.value = next
    }

    suspend fun onChatDeleted(chatId: String) {
        val existing = dao.getBindingByChatId(chatId)
        localLinkStore.removeChoice(chatId)
        database.withTransaction {
            dao.clearDeletedParentReferences(chatId)
            dao.deleteBindingByChatId(chatId)
        }
        if (existing != null) {
            localLinkStore.deleteBindingLink(BindingId(existing.bindingId))
        }
    }
}
