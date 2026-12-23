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
import com.kiyori.platform.engines.forManagedAccount
import com.kiyori.platform.engines.LocalBindingLink
import com.kiyori.platform.engines.LocalEngineLinkStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    private val onChatDeletedHook: (suspend (String) -> Unit)? = null,
) {
    private val dao = database.engineDao()
    private val defaultWriteMutex = Mutex()
    private val choiceFlows = java.util.concurrent.ConcurrentHashMap<String, MutableStateFlow<DefaultEnginePreference?>>()
    private val _defaultPreference = MutableStateFlow(localLinkStore.readDefaultPreference())
    val defaultPreference: StateFlow<DefaultEnginePreference> = _defaultPreference.asStateFlow()

    private val _antigravityPreset = MutableStateFlow(
        localLinkStore.readEnginePreset(ANTIGRAVITY_SCOPE) ?: DefaultEnginePreference(
            engineId = "antigravity", fundingKind = "host_account", connectionEnabled = false,
            tools = setOf("plan"), toolsExplicitlyConfigured = true,
        ),
    )
    val antigravityPreset = _antigravityPreset.asStateFlow()

    suspend fun updateAntigravityPreset(
        transform: (DefaultEnginePreference) -> DefaultEnginePreference,
    ) = defaultWriteMutex.withLock {
        val old = _antigravityPreset.value
        val next = transform(old)
        check(next.engineId == "antigravity" && next.fundingKind == "host_account")
        _antigravityPreset.value = localLinkStore.saveEnginePreset(ANTIGRAVITY_SCOPE, old.revision, next)
    }

    private val _codexPreset = MutableStateFlow(
        localLinkStore.readEnginePreset(CODEX_DEFAULT_SCOPE)
            ?: DefaultEnginePreference(engineId = "codex", fundingKind = "codex_managed"),
    )
    val codexPreset: StateFlow<DefaultEnginePreference> = _codexPreset.asStateFlow()

    /** Shared per-chat next-turn choice observed by header, model panel, and slash commands (Section 5.2 #5). */
    fun observeChoice(chatId: String): StateFlow<DefaultEnginePreference?> {
        return choiceFlows.computeIfAbsent(chatId) {
            MutableStateFlow(runCatching { localLinkStore.choice(chatId) }.getOrNull())
        }.asStateFlow()
    }

    fun selectChoice(
        chatId: String,
        expectedRevision: Long,
        next: DefaultEnginePreference,
    ): DefaultEnginePreference {
        val stored = localLinkStore.select(chatId, expectedRevision, next)
        choiceFlows.computeIfAbsent(chatId) { MutableStateFlow(stored) }.value = stored
        return stored
    }

    fun clearChoice(chatId: String) {
        localLinkStore.removeChoice(chatId)
        choiceFlows[chatId]?.value = null
    }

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
        managedLoginId: String? = null,
    ): ResolvedChatBinding {
        val existing = dao.getBindingByChatId(chatId)
        check(initialId == null || existing == null) { "BINDING_ALREADY_EXISTS" }
        val bindingId = existing?.bindingId ?: initialId?.value ?: UUID.randomUUID().toString()
        val nextRevision = (existing?.revision ?: 0L) + 1L
        val txnId = UUID.randomUUID().toString()
        val restoreGen = localLinkStore.currentRestoreGeneration()
        val existingLink = existing?.let { localLinkStore.readBindingLink(BindingId(it.bindingId)) }

        val sameIdentityScope = existingLink != null &&
            existingLink.engineId == engineId.value &&
            existingLink.fundingKind == funding.kindId &&
            when (funding) {
                is FundingRef.ChatGptPlan ->
                    existingLink.registrationId == funding.registration.value && existingLink.grantEpoch == funding.grantEpoch
                is FundingRef.CodexManaged ->
                    existingLink.registrationId == funding.partitionId && existingLink.grantEpoch == funding.grantEpoch
                is FundingRef.HostAccount ->
                    existingLink.registrationId == funding.registration.value && existingLink.grantEpoch == funding.grantEpoch
                is FundingRef.ExistingConfig ->
                    existingLink.configId == funding.configId
            }

        val pendingLink = LocalBindingLink(
            bindingId = bindingId,
            revision = nextRevision,
            restoreGeneration = restoreGen,
            engineId = engineId.value,
            runtimeId = runtimeId.value,
            fundingKind = funding.kindId,
            registrationId = when (funding) {
                is FundingRef.ChatGptPlan -> funding.registration.value
                is FundingRef.CodexManaged -> funding.partitionId
                is FundingRef.HostAccount -> funding.registration.value
                is FundingRef.ExistingConfig -> null
            },
            grantEpoch = when (funding) {
                is FundingRef.ChatGptPlan -> funding.grantEpoch
                is FundingRef.CodexManaged -> funding.grantEpoch
                is FundingRef.HostAccount -> funding.grantEpoch
                is FundingRef.ExistingConfig -> null
            },
            configId = (funding as? FundingRef.ExistingConfig)?.configId,
            actualModelId = modelId,
            effortId = effortId,
            // R03: Only carry forward workspaceGrantId, remoteThreadId, and initial tool declarations
            // when identity, funding, and grantEpoch match the previous binding.
            workspaceGrantId = workspaceGrantId ?: if (sameIdentityScope) existingLink?.workspaceGrantId else null,
            remoteThreadId = if (sameIdentityScope) existingLink?.remoteThreadId else null,
            toolDeclarationFingerprint = if (sameIdentityScope) existingLink?.toolDeclarationFingerprint else null,
            declaredToolIds = if (sameIdentityScope) existingLink?.declaredToolIds else null,
            managedLoginId = when (funding) {
                is FundingRef.CodexManaged -> funding.partitionId
                else -> if (sameIdentityScope) existingLink?.managedLoginId else managedLoginId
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

    suspend fun attachRemoteThread(
        bindingId: BindingId,
        remoteThreadId: String,
        confirmedModelId: String? = null,
        confirmedEffortId: String? = null,
        toolDeclarationFingerprint: String? = null,
        declaredToolIds: Set<String>? = null,
    ) {
        val current = localLinkStore.readBindingLink(bindingId) ?: return
        // R03 / 6.2 #3: Initial remote thread tool declarations & fingerprint are immutable once
        // written on first thread creation; resume must never overwrite them with local expectations.
        val immutableFingerprint = current.toolDeclarationFingerprint?.takeIf { it.isNotBlank() }
            ?: toolDeclarationFingerprint?.takeIf { it.isNotBlank() }
        val immutableDeclaredIds = current.declaredToolIds ?: declaredToolIds
        val updated = current.copy(
            remoteThreadId = remoteThreadId,
            actualModelId = confirmedModelId?.takeIf { it.isNotBlank() } ?: current.actualModelId,
            effortId = if (confirmedModelId != null) confirmedEffortId else current.effortId,
            toolDeclarationFingerprint = immutableFingerprint,
            declaredToolIds = immutableDeclaredIds,
        )
        localLinkStore.saveBindingLink(updated)
        if (!confirmedModelId.isNullOrBlank() && confirmedModelId != current.actualModelId) {
            runCatching {
                val entity = dao.getBindingById(bindingId.value)
                if (entity != null) {
                    dao.updateBinding(entity.copy(modelLabel = confirmedModelId, updatedAt = clockMillis()))
                }
            }
        }
    }

    suspend fun markCompacted(bindingId: BindingId, origin: String, now: Long = clockMillis()) {
        localLinkStore.markCompacted(bindingId, origin, now)
    }

    suspend fun updateDefaultPreference(transform: (DefaultEnginePreference) -> DefaultEnginePreference) {
        defaultWriteMutex.withLock {
            val current = _defaultPreference.value
            val next = transform(current).copy(
                schemaVersion = DefaultEnginePreference.CURRENT_SCHEMA_VERSION,
                // Normal new chats always default to Kiyori; external engines keep their own preset.
                engineId = "kiyori",
                fundingKind = "existing_config",
            )
            localLinkStore.saveDefaultPreference(next)
            _defaultPreference.value = next
        }
    }

    suspend fun updateCodexPreset(
        scopeKey: String = CODEX_DEFAULT_SCOPE,
        expectedRevision: Long? = null,
        transform: (DefaultEnginePreference) -> DefaultEnginePreference,
    ): DefaultEnginePreference = defaultWriteMutex.withLock {
        val current = localLinkStore.readEnginePreset(scopeKey) ?: _codexPreset.value
        val candidate = transform(current)
        // R08 / 4.2: Preserve explicit `codex_managed` vs `chatgpt_plan` funding kind instead of
        // forcing `chatgpt_plan`, and NEVER reverse-mirror Codex model/effort/confirm flags into Kiyori defaults.
        val resolvedFundingKind = when (candidate.fundingKind) {
            "codex_managed" -> "codex_managed"
            else -> "chatgpt_plan"
        }
        val next = candidate.copy(
            schemaVersion = DefaultEnginePreference.CURRENT_SCHEMA_VERSION,
            engineId = "codex",
            fundingKind = resolvedFundingKind,
        )
        val stored = localLinkStore.saveEnginePreset(scopeKey, expectedRevision, next)
        if (scopeKey == CODEX_DEFAULT_SCOPE) {
            _codexPreset.value = stored
        }
        stored
    }

    suspend fun revokeManagedPreset(id: String) = defaultWriteMutex.withLock {
        localLinkStore.deleteEnginePreset(codexAccountScope(id))
        val current = _codexPreset.value
        if (current.managedLoginId == id) {
            _codexPreset.value = localLinkStore.saveEnginePreset(
                CODEX_DEFAULT_SCOPE, null, current.forManagedAccount(null),
            )
        }
    }

    fun readScopedPreset(scopeKey: String): DefaultEnginePreference? =
        localLinkStore.readEnginePreset(scopeKey)

    companion object {
        private const val ANTIGRAVITY_SCOPE = "antigravity:default"
        const val CODEX_DEFAULT_SCOPE = "codex:default"
        fun codexAccountScope(registrationId: String): String = "codex:account:$registrationId"
        fun dshHostScope(registrationId: String): String = "dsh:host:$registrationId"
    }

    suspend fun onChatDeleted(chatId: String) {
        val existing = dao.getBindingByChatId(chatId)
        clearChoice(chatId)
        choiceFlows.remove(chatId)
        database.withTransaction {
            dao.clearDeletedParentReferences(chatId)
            dao.deleteBindingByChatId(chatId)
        }
        if (existing != null) {
            localLinkStore.deleteBindingLink(BindingId(existing.bindingId))
        }
        runCatching { onChatDeletedHook?.invoke(chatId) }
    }
}
