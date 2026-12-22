package com.kiyori.integration.ai.engines

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.capability.engines.CapabilityEvidence
import com.kiyori.capability.engines.CapabilitySnapshot
import com.kiyori.capability.engines.CloseReason
import com.kiyori.capability.engines.EngineAdapter
import com.kiyori.capability.engines.EngineDescriptor
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EngineSession
import com.kiyori.capability.engines.EvidenceSource
import com.kiyori.capability.engines.ProbeInput
import com.kiyori.capability.engines.ResumeRef
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.SecurityLevel
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.data.engines.EngineBindingRepository
import com.kiyori.data.engines.EngineRunRepository
import com.kiyori.data.engines.PatchProposalRepository
import com.kiyori.data.engines.WorkspaceGrantStore
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.platform.engines.LocalEngineLinkStore
import com.kiyori.platform.engines.RuntimeConnector
import com.kiyori.platform.services.core.ExternalEngineTurnRunner
import com.kiyori.platform.services.core.PrepareTurnUseCase
import com.kiyori.runtime.engines.codex.CodexEngineAdapter
import com.kiyori.runtime.engines.tools.EngineToolBroker
import java.util.concurrent.ConcurrentHashMap

/**
 * Trusted registry of available execution engines. Rejects duplicate IDs and only exposes
 * production-visible adapters (`kiyori`, `codex`) to end-user UIs while allowing test suites
 * to register isolated adapters (`fake`, `fake-dsh`) to prove extensibility.
 */
class TrustedEngineRegistry {
    private val adapters = ConcurrentHashMap<EngineId, EngineAdapter>()

    fun register(adapter: EngineAdapter) {
        val previous = adapters.putIfAbsent(adapter.id, adapter)
        require(previous == null) { "Duplicate engine adapter registration: ${adapter.id.value}" }
    }

    fun get(id: EngineId): EngineAdapter? = adapters[id]

    fun visibleDescriptors(): List<EngineDescriptor> =
        adapters.values
            .map { it.descriptor }
            .filter { it.productionVisible }
            .sortedBy { if (it.builtIn) 0 else 1 }

    fun allDescriptors(): List<EngineDescriptor> =
        adapters.values.map { it.descriptor }
}

/**
 * Thin descriptor adapter representing the built-in Kiyori execution loop.
 * Actual turn execution stays in Kiyori's existing battle-tested [EnhancedAIService] loop.
 */
class BuiltInKiyoriEngineAdapter(
    private val clockMillis: () -> Long = System::currentTimeMillis,
) : EngineAdapter {
    override val descriptor: EngineDescriptor = EngineDescriptor(
        id = EngineId.KIYORI,
        runtimeId = RuntimeId.BUILTIN_KIYORI,
        builtIn = true,
        productionVisible = true,
        supportsUninstall = false,
        defaultMaxSecurityLevel = SecurityLevel.L4_PRIVILEGED_AUTOMATION,
    )

    override suspend fun inspect(input: ProbeInput): CapabilitySnapshot {
        val now = clockMillis()
        fun supported(flag: Boolean) = CapabilityEvidence(flag, EvidenceSource.STATIC_DECLARATION, now)
        return CapabilitySnapshot(
            engineId = EngineId.KIYORI,
            runtimeId = RuntimeId.BUILTIN_KIYORI,
            runtimeState = RuntimeInstallState.BUILTIN,
            cliVersion = "0.1.0",
            protocolDigest = "builtin-kiyori",
            maxSecurityLevel = SecurityLevel.L4_PRIVILEGED_AUTOMATION,
            capabilityRevision = "kiyori:builtin:v1",
            textInput = supported(true),
            streaming = supported(true),
            functionTools = supported(true),
            webSearch = supported(true),
            structuredOutput = supported(true),
            attachments = supported(true),
            interrupt = supported(true),
            resume = supported(true),
            workspaceRead = supported(true),
            patchProposal = supported(true),
            commandExecution = supported(true),
            approvals = supported(true),
            usageReporting = supported(true),
        )
    }

    override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession {
        throw UnsupportedOperationException("Built-in Kiyori turns run on the native EnhancedAIService path")
    }
}

/**
 * Process-wide assembly root connecting the Account Directory, Trusted Engine Registry,
 * Room 35 repositories, Workspace Grant & Patch Proposal stores, and External Engine Runner.
 */
class EngineAssembly private constructor(
    val connectionDirectory: DefaultConnectionDirectory,
    val registry: TrustedEngineRegistry,
    val localLinkStore: LocalEngineLinkStore,
    val bindingRepository: EngineBindingRepository,
    val runRepository: EngineRunRepository,
    val workspaceGrantStore: WorkspaceGrantStore,
    val patchProposalRepository: PatchProposalRepository,
    val toolBroker: EngineToolBroker,
    val tools: ConversationTools,
    val runtimeConnector: RuntimeConnector,
    val prepareTurnUseCase: PrepareTurnUseCase,
    val externalTurnRunner: ExternalEngineTurnRunner,
) {
    suspend fun prepareCodex(input: com.kiyori.platform.services.core.FrozenComposerSubmission): TurnPlan {
        val current = bindingRepository.getResolvedBinding(input.chatId)
        val selected = if (current == null) {
            check(input.selectionStamp == null)
            requireNotNull(input.codex)
        } else {
            val link = requireNotNull(current.localLink)
            check(!current.corrupted && current.entity.engineId == EngineId.CODEX.value &&
                link.fundingKind == "chatgpt_plan" && link.workspaceGrantId == null &&
                input.selectionStamp?.bindingId?.value == link.bindingId)
            com.kiyori.platform.services.core.CodexComposerSelection(
                com.kiyori.capability.engines.FundingRef.ChatGptPlan(
                    com.kiyori.capability.accounts.ConnectionId(requireNotNull(link.registrationId)),
                    requireNotNull(link.grantEpoch), "ChatGPT",
                ),
                link.actualModelId, link.effortId,
            ).let { original ->
                input.codex?.also {
                    check(it.funding.registration == original.funding.registration &&
                        it.funding.grantEpoch == original.funding.grantEpoch)
                } ?: original
            }
        }
        val account = requireNotNull(connectionDirectory.chatGpt.value.registrations
            .firstOrNull { it.connectionId == selected.funding.registration }) { "ACCOUNT_MISSING" }
        check(account.hasInferenceGrant && account.connectionId == selected.funding.registration &&
            account.grantEpoch == selected.funding.grantEpoch) { "GRANT_REQUIRED" }
        val cached = connectionDirectory.cachedCatalog(account.connectionId)
        val catalog = if (cached == null || cached.isExpired(System.currentTimeMillis())) {
            connectionDirectory.chatGptOwner.refreshCatalog(account.connectionId).getOrThrow()
        } else cached
        val model = catalog.models.singleOrNull { it.slug == selected.modelId } ?: error("MODEL_UNAVAILABLE")
        check(selected.effortId == null || selected.effortId in model.supportedEfforts) { "MODEL_UNAVAILABLE" }
        val mode = input.execution?.webSearch ?: "disabled"
        check(mode == "disabled" || ((model.supportsWebSearch || !model.searchDeclared) && mode in setOf("cached", "live"))) { "SEARCH_UNAVAILABLE" }
        val access = input.execution
        if (access != null && access.tools.isNotEmpty()) {
            check(model.supportsTools) { "TOOLS_UNSUPPORTED" }
            if ("files" in access.tools) {
                val grant = access.hostGrantId?.let(workspaceGrantStore::getValidGrant)
                check(grant != null && grant.chatId == input.chatId && grant.grantEpoch == account.grantEpoch) {
                    "WORKSPACE_EXPIRED"
                }
            }
        }
        val images = if (input.attachments.isEmpty()) emptyList() else {
            check(model.supportsVision || !model.visionDeclared) { "IMAGE_UNSUPPORTED" }
            com.kiyori.platform.engines.CodexImageInput.prepare(input.attachments.map {
                com.kiyori.platform.engines.CodexImageInput.Source(it.filePath, it.mimeType, it.fileSize)
            }, com.kiyori.platform.services.core.AttachmentDelegate.stagedAttachmentRoot())
        }
        check(input.text.toByteArray().size <= 128 * 1024) { "PROMPT_LIMIT" }
        val decision = prepareTurnUseCase.prepare(com.kiyori.platform.services.core.PrepareTurnRequest(
            chatId = input.chatId, origin = input.entryOrigin, requestedEngine = EngineId.CODEX,
            requestedFunding = selected.funding, requestedModelId = model.slug, requestedEffortId = selected.effortId,
            hasHistory = current != null, expectedSelectionStamp = input.selectionStamp,
        ))
        return when (decision) {
            is com.kiyori.capability.engines.PlanDecision.Ready -> decision.plan.copy(
                guidance = input.execution?.guidance.orEmpty(), webSearch = mode, images = images,
                enabledTools = if (model.supportsTools) input.execution?.tools.orEmpty() else emptySet(),
                hostGrantId = input.execution?.hostGrantId, imageConfigId = input.execution?.imageConfigId,
                parentChatId = input.execution?.parentChatId,
            )
            is com.kiyori.capability.engines.PlanDecision.Blocked -> error(decision.reason.name)
            is com.kiyori.capability.engines.PlanDecision.NeedsConfirmation -> error("CONFIRMATION_REQUIRED")
        }
    }

    companion object {
        @Volatile
        private var instance: EngineAssembly? = null

        fun getInstance(context: Context): EngineAssembly {
            val appCtx = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: run {
                    val directory = DefaultConnectionDirectory.getInstance(appCtx)
                    val db = AppDatabase.getDatabase(appCtx)
                    val linkStore = LocalEngineLinkStore(appCtx)
                    val bindingRepo = EngineBindingRepository(db, linkStore)
                    val runRepo = EngineRunRepository(db, linkStore)
                    val grantStore = WorkspaceGrantStore()
                    val patchRepo = PatchProposalRepository(grantStore)
                    val broker = EngineToolBroker(grantStore, patchRepo, runRepo)
                    val tools = ConversationTools(appCtx, broker, grantStore) { funding ->
                        directory.chatGpt.value.registrations.any {
                            it.connectionId == funding.registration && it.grantEpoch == funding.grantEpoch && it.hasInferenceGrant
                        }
                    }
                    val connector = RuntimeConnector(appCtx)
                    val registry = TrustedEngineRegistry().apply {
                        register(BuiltInKiyoriEngineAdapter())
                        register(CodexEngineAdapter(connector, directory.chatGptOwner, toolHandler = tools))
                    }
                    val prepareUseCase = PrepareTurnUseCase(
                        adapterResolver = registry::get,
                        connectionDirectory = directory,
                        bindingRepository = bindingRepo,
                    )
                    val runner = ExternalEngineTurnRunner(
                        adapterResolver = registry::get,
                        bindingRepository = bindingRepo,
                        runRepository = runRepo,
                        saveUsage = { plan, usage, time ->
                            linkStore.saveUsage(plan.bindingId, plan.revision, usage, time)
                            val ref = plan.funding as? com.kiyori.capability.engines.FundingRef.ChatGptPlan
                            if (ref != null && usage.lastInputTokens != null && usage.lastOutputTokens != null) {
                                directory.chatGptOwner.recordLastReportedUsage(
                                    ref.registration, ref.grantEpoch,
                                    appCtx.getString(com.ai.assistance.operit.R.string.ex_account_usage,
                                        usage.lastInputTokens, usage.lastOutputTokens),
                                )
                            }
                        },
                    )
                    EngineAssembly(
                        connectionDirectory = directory,
                        registry = registry,
                        localLinkStore = linkStore,
                        bindingRepository = bindingRepo,
                        runRepository = runRepo,
                        workspaceGrantStore = grantStore,
                        patchProposalRepository = patchRepo,
                        toolBroker = broker, tools = tools,
                        runtimeConnector = connector,
                        prepareTurnUseCase = prepareUseCase,
                        externalTurnRunner = runner,
                    ).also { instance = it }
                }
            }
        }
    }
}
