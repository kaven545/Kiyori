package com.kiyori.integration.ai.engines

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.terminal.provider.filesystem.PRootMountMapping
import com.kiyori.capability.engines.CapabilityEvidence
import com.kiyori.capability.engines.CapabilitySnapshot
import com.kiyori.capability.engines.CloseReason
import com.kiyori.capability.engines.CodexFollowUpMode
import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.capability.engines.CodexOutputVerbosity
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.CodexReasoningSummary
import com.kiyori.capability.engines.CodexServiceTier
import com.kiyori.capability.engines.CodexWorkspaceRoot
import com.kiyori.capability.engines.EngineAdapter
import com.kiyori.capability.engines.EngineDescriptor
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EngineSession
import com.kiyori.capability.engines.EvidenceSource
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.ProbeInput
import com.kiyori.capability.engines.ResumeRef
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.SecurityLevel
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.data.agent.AgentProjectRepository
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.PlanAuthor
import com.kiyori.data.audit.ConversationAuditEventRequest
import com.kiyori.data.audit.ConversationAuditPayloadInput
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.data.engines.EngineBindingRepository
import com.kiyori.data.engines.EngineRunRepository
import com.kiyori.data.engines.PatchProposalRepository
import com.kiyori.data.engines.WorkspaceGrantStore
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.platform.engines.LocalEngineLinkStore
import com.kiyori.platform.engines.RuntimeConnector
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.services.core.ExternalEngineTurnRunner
import com.kiyori.platform.services.core.PrepareTurnUseCase
import com.kiyori.platform.engines.dsh.DshSessionClient
import com.kiyori.runtime.engines.codex.CodexCompactionCoordinator
import com.kiyori.runtime.engines.codex.CodexEngineAdapter
import com.kiyori.runtime.engines.codex.CompactionPhase
import com.kiyori.runtime.engines.codex.CompactionRecord
import com.kiyori.runtime.engines.codex.CompactionTransportOutcome
import com.kiyori.runtime.engines.dsh.DeepSeekHarnessAdapter
import com.kiyori.runtime.engines.tools.EngineToolBroker
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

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
            .sortedWith(
                compareBy<EngineDescriptor>(
                    { if (it.builtIn) 0 else 1 },
                    { productOrder(it.id) },
                    { it.id.value },
                ),
            )

    fun allDescriptors(): List<EngineDescriptor> =
        adapters.values
            .map { it.descriptor }
            .sortedWith(
                compareBy<EngineDescriptor>(
                    { if (it.builtIn) 0 else 1 },
                    { productOrder(it.id) },
                    { it.id.value },
                ),
            )

    private fun productOrder(id: EngineId): Int = when (id) {
        EngineId.KIYORI -> 0
        EngineId.CODEX -> 1
        EngineId.DEEPSEEK_HARNESS -> 2
        else -> 10
    }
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
    private val appContext: Context,
    val connectionDirectory: DefaultConnectionDirectory,
    val registry: TrustedEngineRegistry,
    val localLinkStore: LocalEngineLinkStore,
    val bindingRepository: EngineBindingRepository,
    val runRepository: EngineRunRepository,
    val runJournal: com.kiyori.data.engines.RunJournal,
    val managedCodexOwner: com.kiyori.integration.ai.accounts.CodexManagedConnectionOwner,
    val workspaceGrantStore: WorkspaceGrantStore,
    val patchProposalRepository: PatchProposalRepository,
    val toolBroker: EngineToolBroker,
    val tools: ConversationTools,
    val runtimeConnector: RuntimeConnector,
    val compactionCoordinator: CodexCompactionCoordinator,
    val prepareTurnUseCase: PrepareTurnUseCase,
    val externalTurnRunner: ExternalEngineTurnRunner,
) {
    internal val componentDiagnostics = com.kiyori.platform.engines.CodexComponentDiagnostics(runtimeConnector)
    internal val routeResolver = ConversationRouteResolver(this)
    private val db by lazy { AppDatabase.getDatabase(appContext) }
    private val projectRepository by lazy { AgentProjectRepository(db) }
    private val _codexRateLimits = kotlinx.coroutines.flow.MutableStateFlow<com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot?>(
        localLinkStore.readCodexRateLimits(),
    )
    val codexRateLimits: kotlinx.coroutines.flow.StateFlow<com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot?> =
        _codexRateLimits.asStateFlow()
    private val _codexRateLimitsRefreshing = kotlinx.coroutines.flow.MutableStateFlow(false)
    val codexRateLimitsRefreshing: kotlinx.coroutines.flow.StateFlow<Boolean> =
        _codexRateLimitsRefreshing.asStateFlow()
    private val _codexRateLimitsError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val codexRateLimitsError: kotlinx.coroutines.flow.StateFlow<String?> =
        _codexRateLimitsError.asStateFlow()

    internal fun recordObservedCodexRateLimits(snapshot: com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot) {
        runCatching { localLinkStore.saveCodexRateLimits(snapshot) }
        _codexRateLimits.value = snapshot
        _codexRateLimitsError.value = null
        if (managedCodexOwner.overview.value.isConnected) {
            managedCodexOwner.recordObservedRateLimits(snapshot)
        }
    }

    /**
     * Refreshes Codex 5-hour / weekly rate limits for the active Codex funding source
     * (Codex Official Login or ChatGPT Plan). Returns the cached snapshot without erroring
     * when a turn is actively running (live `account/rateLimits/updated` updates it automatically).
     */
    suspend fun refreshCodexRateLimits(force: Boolean = false): com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val cached = _codexRateLimits.value ?: managedCodexOwner.overview.value.rateLimits
            val now = System.currentTimeMillis()
            if (!force && cached != null && now - cached.observedAtMillis < 120_000L) {
                if (_codexRateLimits.value == null) _codexRateLimits.value = cached
                return@withContext cached
            }
            val anyCodexRunning = externalTurnRunner.activityByChat.value.values.any {
                it.engineId == EngineId.CODEX.value && !it.phase.isTerminal
            }
            if (anyCodexRunning) {
                _codexRateLimitsError.value = if (cached == null) "CODEX_RUNTIME_BUSY" else null
                return@withContext cached
            }
            if (!_codexRateLimitsRefreshing.compareAndSet(false, true)) {
                return@withContext cached
            }
            try {
                _codexRateLimitsError.value = null
                val adapter = registry.get(EngineId.CODEX) as? CodexEngineAdapter
                    ?: return@withContext cached
                val managed = managedCodexOwner.overview.value
                val pref = bindingRepository.codexPreset.value
                val preferManaged = managed.isConnected && managed.active != null &&
                    (pref.fundingKind == "codex_managed" || connectionDirectory.chatGpt.value.activeRegistration?.hasInferenceGrant != true)
                val result = if (preferManaged) {
                    val part = managed.active!!.partitionId
                    adapter.readManagedRateLimits(part)
                } else {
                    val planReg = if (pref.registrationId != null) {
                        connectionDirectory.chatGpt.value.registrations.firstOrNull {
                            it.connectionId.value == pref.registrationId && it.hasInferenceGrant
                        }
                    } else {
                        connectionDirectory.chatGpt.value.activeRegistration?.takeIf { it.hasInferenceGrant }
                    }
                    if (planReg != null) {
                        adapter.readRateLimits(
                            FundingRef.ChatGptPlan(
                                registration = planReg.connectionId,
                                grantEpoch = planReg.grantEpoch,
                                workspaceAlias = planReg.displayLabel,
                            ),
                        )
                    } else if (managed.isConnected && managed.active != null) {
                        adapter.readManagedRateLimits(managed.active.partitionId)
                    } else {
                        Result.failure(IllegalStateException("NO_ACTIVE_CODEX_ACCOUNT"))
                    }
                }
                result.fold(
                    onSuccess = { snap ->
                        recordObservedCodexRateLimits(snap)
                        snap
                    },
                    onFailure = { err ->
                        val code = err.message?.takeIf { it.matches(Regex("[A-Z0-9_]{3,64}")) }
                            ?: "RATE_LIMITS_UNAVAILABLE"
                        _codexRateLimitsError.value = code
                        cached
                    },
                )
            } finally {
                _codexRateLimitsRefreshing.value = false
            }
        }

    private fun resolveSingleWorkspaceBinding(
        rawPath: String,
        explicitEnv: String?,
        allowCreate: Boolean = false,
        isDefaultPolicy: Boolean = false,
    ): CodexWorkspaceRoot? {
        val trimmed = rawPath.trim().replace('\\', '/')
        if (trimmed.isEmpty() || !trimmed.startsWith("/")) return null
        val normalized = trimmed.replace(Regex("/+"), "/").let { if (it.length > 1) it.trimEnd('/') else it }
        if (normalized.split('/').any { it == ".." }) return null

        val emulatedRoot = PRootMountMapping.currentEmulatedStoragePath()
        val androidAliasNormalized = when {
            normalized == "/sdcard" -> emulatedRoot
            normalized.startsWith("/sdcard/") -> emulatedRoot + normalized.removePrefix("/sdcard")
            else -> normalized
        }

        val ubuntuRoot = java.io.File(appContext.filesDir, "usr/var/lib/proot-distro/installed-rootfs/ubuntu")
        val chrootEnabled = appContext.getSharedPreferences("terminal_settings", Context.MODE_PRIVATE)
            .getBoolean("chroot_enabled", false)
        val wantsLinux = explicitEnv?.equals("linux", ignoreCase = true) == true
        val androidDir = java.io.File(androidAliasNormalized)

        // 1. Explicit Linux workspace or Ubuntu rootfs path (e.g. /workspace, /root/myproject)
        val tryLinux = wantsLinux || (!androidDir.isDirectory && ubuntuRoot.isDirectory && !androidAliasNormalized.startsWith(emulatedRoot) && !androidAliasNormalized.startsWith("/data/"))
        if (tryLinux && ubuntuRoot.isDirectory) {
            if (normalized != "/" && listOf("/proc", "/sys", "/dev").none { normalized == it || normalized.startsWith("$it/") }) {
                val mappedHost = runCatching {
                    PRootMountMapping.mapLinuxPathToHostPath(
                        linuxPath = normalized,
                        ubuntuRoot = ubuntuRoot,
                        homeDir = appContext.filesDir.absolutePath,
                        appDataDir = appContext.applicationInfo.dataDir,
                        packageName = appContext.packageName,
                        chrootEnabled = chrootEnabled,
                    )
                }.getOrNull()
                if (mappedHost != null) {
                    val mappedFile = java.io.File(mappedHost)
                    val ok = mappedFile.isDirectory || (allowCreate && runCatching { mappedFile.mkdirs() }.getOrDefault(false))
                    if (ok) {
                        return CodexWorkspaceRoot(
                            displayPath = normalized,
                            hostPath = runCatching { mappedFile.canonicalPath }.getOrDefault(mappedFile.absolutePath),
                            terminalPath = normalized,
                            environment = "linux",
                            isDefaultPolicy = isDefaultPolicy,
                        )
                    }
                }
            }
        }

        // 2. Direct Android path (PRoot bind-mounts /storage/emulated/0 and $filesDir at the exact same path)
        val androidOk = androidDir.isDirectory || (allowCreate && runCatching { androidDir.mkdirs() }.getOrDefault(false))
        if (androidOk) {
            val canonical = runCatching { androidDir.canonicalPath }.getOrDefault(androidDir.absolutePath)
            return CodexWorkspaceRoot(
                displayPath = androidAliasNormalized,
                hostPath = canonical,
                terminalPath = androidAliasNormalized,
                environment = "android",
                isDefaultPolicy = isDefaultPolicy,
            )
        }
        return null
    }

    suspend fun resolveWorkspaceBindings(chatId: String, defaultWorkspaceDir: String = ""): List<CodexWorkspaceRoot> {
        val bindings = LinkedHashMap<String, CodexWorkspaceRoot>()
        val chat = runCatching { db.chatDao().getChatById(chatId) }.getOrNull()
        val chatWorkspace = chat?.workspace?.trim().orEmpty()
        if (chatWorkspace.isNotEmpty()) {
            resolveSingleWorkspaceBinding(chatWorkspace, chat?.workspaceEnv)?.let {
                bindings.putIfAbsent(it.hostPath, it)
            }
        }
        runCatching { projectRepository.getProjectForChatWithFolders(chatId) }
            .getOrNull()
            ?.folders
            ?.forEach { folder ->
                resolveSingleWorkspaceBinding(folder.path, explicitEnv = null)?.let {
                    bindings.putIfAbsent(it.hostPath, it)
                }
            }
        if (bindings.isEmpty() && defaultWorkspaceDir.isNotBlank()) {
            resolveSingleWorkspaceBinding(defaultWorkspaceDir, explicitEnv = null, allowCreate = true)?.let {
                bindings.putIfAbsent(it.hostPath, it)
            }
        }
        // Default: follow Kiyori's sole authoritative AI workspace policy (`KiyoriArtifactStoragePolicy`),
        // mounting Android unified workspace (e.g. /storage/emulated/0/Download/Kiyori/workspace) and
        // Ubuntu unified workspace (e.g. /workspace) when available so files appear directly in Kiyori's
        // File Manager and share exact paths with Kiyori's built-in Ubuntu terminal.
        if (bindings.isEmpty()) {
            val unifiedRoots = runCatching { KiyoriArtifactStoragePolicy.roots(appContext) }.getOrNull()
            if (unifiedRoots != null) {
                resolveSingleWorkspaceBinding(
                    rawPath = unifiedRoots.android,
                    explicitEnv = "android",
                    allowCreate = true,
                    isDefaultPolicy = true,
                )?.takeIf { java.io.File(it.hostPath).canWrite() }?.let {
                    bindings.putIfAbsent(it.hostPath, it)
                }
                resolveSingleWorkspaceBinding(
                    rawPath = unifiedRoots.linux,
                    explicitEnv = "linux",
                    allowCreate = true,
                    isDefaultPolicy = true,
                )?.let {
                    bindings.putIfAbsent(it.hostPath, it)
                }
            }
        }
        return bindings.values.toList()
    }

    suspend fun hasExplicitWorkspaceRoots(chatId: String, defaultWorkspaceDir: String = ""): Boolean =
        resolveWorkspaceBindings(chatId, defaultWorkspaceDir).any { !it.isDefaultPolicy }

    suspend fun resolveWorkspaceRoots(chatId: String, defaultWorkspaceDir: String = ""): List<String> =
        resolveWorkspaceBindings(chatId, defaultWorkspaceDir).map { it.hostPath }

    suspend fun compactCodexChatDetailed(chatId: String): CompactionRecord? {
        val binding = bindingRepository.getResolvedBinding(chatId) ?: return null
        val link = binding.localLink ?: return null
        if (binding.corrupted || link.engineId != EngineId.CODEX.value) return null
        val threadId = link.remoteThreadId?.takeIf { it.isNotBlank() } ?: return null
        val regId = link.registrationId?.takeIf { it.isNotBlank() } ?: return null
        val epoch = link.grantEpoch ?: return null
        if (externalTurnRunner.hasActiveRun(chatId)) {
            return CompactionRecord(
                chatId = chatId,
                bindingId = link.bindingId,
                operationId = "busy",
                phase = CompactionPhase.REJECTED,
                origin = com.kiyori.capability.engines.EngineCompactionOrigin.MANUAL,
                startedAtMillis = System.currentTimeMillis(),
                updatedAtMillis = System.currentTimeMillis(),
                detail = "当前对话正在生成中，生成结束后方可手动压缩",
            )
        }
        val adapter = registry.get(EngineId.CODEX) as? CodexEngineAdapter ?: return null
        val choice = runCatching { localLinkStore.choice(chatId) }.getOrNull()
        val preset = CodexPermissionPreset.parse(choice?.permissionPreset ?: bindingRepository.codexPreset.value.permissionPreset)
        val webSearch = choice?.webSearch ?: bindingRepository.codexPreset.value.webSearch
        val funding = FundingRef.ChatGptPlan(com.kiyori.capability.accounts.ConnectionId(regId), epoch, "ChatGPT")
        return compactionCoordinator.requestManualCompaction(
            chatId = chatId,
            bindingId = com.kiyori.capability.engines.BindingId(link.bindingId),
            usageBefore = link.usage,
            execute = { _, onPhase ->
                adapter.executeThreadCompaction(
                    funding = funding,
                    threadId = threadId,
                    managedLoginId = link.managedLoginId,
                    modelId = link.actualModelId,
                    permissionPreset = preset,
                    webSearch = webSearch,
                    onPhase = onPhase,
                )
            },
            onCompleted = { origin, doneAt ->
                bindingRepository.markCompacted(com.kiyori.capability.engines.BindingId(link.bindingId), origin.name, doneAt)
            },
        )
    }

    suspend fun compactCodexChat(chatId: String): Boolean {
        val rec = compactCodexChatDetailed(chatId) ?: return false
        return rec.phase == CompactionPhase.COMPLETED
    }

    suspend fun resolveConversationRoute(
        input: com.kiyori.platform.services.core.FrozenComposerSubmission,
    ): com.kiyori.capability.engines.ExecutionRoute = routeResolver.resolve(input)

    suspend fun prepareExternalTurn(input: com.kiyori.platform.services.core.FrozenComposerSubmission): TurnPlan {
        val current = bindingRepository.getResolvedBinding(input.chatId)
        val targetEngine = current?.entity?.engineId?.let(::EngineId)
            ?: input.resolvedExternalSelection?.engineId
            ?: error("UNSPECIFIED_EXTERNAL_ENGINE")
        return when (targetEngine) {
            EngineId.CODEX -> prepareCodex(input)
            EngineId.DEEPSEEK_HARNESS -> prepareDsh(input)
            else -> error("UNSUPPORTED_EXTERNAL_ENGINE")
        }
    }

    suspend fun prepareDsh(input: com.kiyori.platform.services.core.FrozenComposerSubmission): TurnPlan {
        val current = bindingRepository.getResolvedBinding(input.chatId)
        val extSel = input.resolvedExternalSelection
        val funding: FundingRef.HostAccount
        val requestedModelId: String
        if (current == null) {
            check(input.selectionStamp == null)
            requireNotNull(extSel)
            funding = extSel.funding as? FundingRef.HostAccount ?: error("FUNDING_COMBINATION_UNSUPPORTED")
            requestedModelId = extSel.modelId.ifBlank { "deepseek-chat" }
        } else {
            val link = requireNotNull(current.localLink)
            check(!current.corrupted && current.entity.engineId == EngineId.DEEPSEEK_HARNESS.value &&
                link.fundingKind == "host_account" &&
                input.selectionStamp?.bindingId?.value == link.bindingId) { "BINDING_STALE" }
            funding = FundingRef.HostAccount(
                runtime = RuntimeId.LOCAL_DSH_HOST,
                registration = com.kiyori.capability.accounts.ConnectionId(requireNotNull(link.registrationId)),
                grantEpoch = requireNotNull(link.grantEpoch),
                displayAlias = "DeepSeek Harness",
            )
            requestedModelId = extSel?.modelId?.takeIf { it.isNotBlank() }
                ?: input.execution?.modelId?.takeIf { it.isNotBlank() }
                ?: link.actualModelId
        }
        val dshAdapter = registry.get(EngineId.DEEPSEEK_HARNESS) as? DeepSeekHarnessAdapter
        if (dshAdapter?.hasPendingCancel(input.chatId) == true) error("DSH_CANCEL_PENDING")
        check(input.text.toByteArray().size <= 128 * 1024) { "PROMPT_LIMIT" }
        val decision = prepareTurnUseCase.prepare(
            com.kiyori.platform.services.core.PrepareTurnRequest(
                chatId = input.chatId,
                origin = input.entryOrigin,
                requestedEngine = EngineId.DEEPSEEK_HARNESS,
                requestedFunding = funding,
                requestedModelId = requestedModelId,
                requestedEffortId = null,
                hasHistory = current != null,
                expectedSelectionStamp = input.selectionStamp,
                currentChoiceRevision = input.execution?.revision,
                hasUnsupportedAttachments = input.attachments.isNotEmpty(),
            ),
        )
        return when (decision) {
            is com.kiyori.capability.engines.PlanDecision.Ready -> decision.plan.copy(
                parentChatId = input.execution?.parentChatId,
                enabledTools = emptySet(),
            )
            is com.kiyori.capability.engines.PlanDecision.Blocked -> error(decision.reason.name)
            is com.kiyori.capability.engines.PlanDecision.NeedsConfirmation -> error("CONFIRMATION_REQUIRED")
        }
    }

    private fun fundingFromLink(link: com.kiyori.platform.engines.LocalBindingLink): FundingRef? {
        val regId = link.registrationId?.takeIf { it.isNotBlank() }
        val epoch = link.grantEpoch ?: return null
        return when (link.fundingKind) {
            "codex_managed" -> {
                val partition = link.managedLoginId?.takeIf { it.isNotBlank() } ?: regId ?: return null
                FundingRef.CodexManaged(partitionId = partition, grantEpoch = epoch, workspaceAlias = "Codex")
            }
            "chatgpt_plan" -> {
                val id = regId ?: return null
                FundingRef.ChatGptPlan(com.kiyori.capability.accounts.ConnectionId(id), epoch, "ChatGPT")
            }
            else -> null
        }
    }

    suspend fun syncThreadLifecycle(chatId: String, method: String, extraParams: JSONObject? = null): Boolean {
        val binding = bindingRepository.getResolvedBinding(chatId) ?: return false
        val link = binding.localLink ?: return false
        val threadId = link.remoteThreadId?.takeIf { it.isNotBlank() } ?: return false
        val funding = fundingFromLink(link) ?: return false
        val adapter = registry.get(EngineId.CODEX) as? CodexEngineAdapter ?: return false
        val params = (extraParams ?: JSONObject()).put("threadId", threadId)
        return adapter.executeThreadMaintenance(
            managedLoginId = (funding as? FundingRef.CodexManaged)?.partitionId ?: link.managedLoginId,
            funding = funding,
            method = method,
            params = params,
        )
    }

    /**
     * Read-only status check for either an active live Codex run (reusing the active peer without
     * competing for `singleSessionGate`) or a disconnected/uncertain stored run from Room.
     * Supports targeting an explicit [expectedRunId] (7.4) and processes oldest pending run first (R05).
     * Never re-submits `turn/start`.
     */
    suspend fun reconcileChatStatus(
        chatId: String,
        expectedRunId: com.kiyori.capability.engines.RunId? = null,
    ): com.kiyori.capability.engines.ReconcileResult? {
        if (externalTurnRunner.isRunningLive(chatId)) {
            return externalTurnRunner.reconcileActiveRun(chatId)
        }
        val binding = bindingRepository.getResolvedBinding(chatId) ?: return null
        val link = binding.localLink ?: return null
        if (binding.corrupted || link.engineId != EngineId.CODEX.value) return null
        val pendingRuns = runJournal.getOrderedRunsNeedingReconciliation()
            .filter { it.bindingId == link.bindingId }
        val target = if (expectedRunId != null) {
            pendingRuns.firstOrNull { it.runId == expectedRunId.value }
        } else {
            pendingRuns.firstOrNull()
        } ?: return null
        val runLink = localLinkStore.readRunLink(com.kiyori.capability.engines.RunId(target.runId))
        if (runLink == null || runLink.restoreGeneration != localLinkStore.currentRestoreGeneration()) {
            return com.kiyori.capability.engines.ReconcileResult(
                runId = com.kiyori.capability.engines.RunId(target.runId),
                status = com.kiyori.capability.engines.ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
                terminalCode = "MISSING_OR_STALE_RUN_MAPPING",
            )
        }
        val funding = fundingFromLink(link) ?: return null
        val adapter = registry.get(EngineId.CODEX) as? CodexEngineAdapter ?: return null
        val res = adapter.reconcileRunStandalone(
            funding = funding,
            runId = com.kiyori.capability.engines.RunId(target.runId),
            threadId = runLink.remoteThreadId ?: link.remoteThreadId.orEmpty(),
            remoteTurnId = runLink.remoteTurnId,
            managedLoginId = (funding as? FundingRef.CodexManaged)?.partitionId ?: link.managedLoginId,
        )
        val currentPhase = runCatching { com.kiyori.capability.engines.EngineRunPhase.valueOf(target.phase) }.getOrNull()
        val nextPhase = when (res.status) {
            com.kiyori.capability.engines.ReconcileStatus.COMPLETED_RECONCILED -> com.kiyori.capability.engines.EngineRunPhase.COMPLETED
            com.kiyori.capability.engines.ReconcileStatus.INTERRUPTED_RECONCILED -> com.kiyori.capability.engines.EngineRunPhase.INTERRUPTED
            com.kiyori.capability.engines.ReconcileStatus.FAILED_RECONCILED -> com.kiyori.capability.engines.EngineRunPhase.FAILED
            else -> null
        }
        if (currentPhase != null && nextPhase != null && currentPhase != nextPhase) {
            runJournal.settleTerminal(
                runId = res.runId,
                expectedPhase = currentPhase,
                nextPhase = nextPhase,
                terminalCode = res.terminalCode,
            )
        }
        return res
    }

    /**
     * R05: Reconciles ALL pending stored runs ordered oldest-first per binding so a stuck recent
     * `UNCERTAIN` run never starves older runs. Never re-issues `turn/start`.
     */
    suspend fun reconcilePendingStoredRuns(): List<com.kiyori.capability.engines.ReconcileResult> {
        val pending = runJournal.getOrderedRunsNeedingReconciliation()
        if (pending.isEmpty()) return emptyList()
        val results = mutableListOf<com.kiyori.capability.engines.ReconcileResult>()
        for (entity in pending) {
            val bindingEntity = db.engineDao().getBindingById(entity.bindingId) ?: continue
            if (externalTurnRunner.hasActiveRun(bindingEntity.chatId)) continue
            reconcileChatStatus(
                chatId = bindingEntity.chatId,
                expectedRunId = com.kiyori.capability.engines.RunId(entity.runId),
            )?.let { results += it }
        }
        return results
    }

    suspend fun prepareCodex(input: com.kiyori.platform.services.core.FrozenComposerSubmission): TurnPlan {
        val current = bindingRepository.getResolvedBinding(input.chatId)
        val access = input.execution
        val extSel = input.resolvedExternalSelection

        // Resolve funding & model strictly from either ChatGPT Plan OR standalone Codex Official Login.
        val resolvedFunding: FundingRef
        val requestedModelId: String
        val requestedEffortId: String?

        if (current == null) {
            check(input.selectionStamp == null) { "BINDING_STALE" }
            if (extSel != null && (extSel.funding is FundingRef.CodexManaged || extSel.funding is FundingRef.ChatGptPlan)) {
                resolvedFunding = extSel.funding
                requestedModelId = extSel.modelId
                requestedEffortId = extSel.effortId
            } else {
                val legacy = requireNotNull(input.codex) { "ACCOUNT_MISSING" }
                resolvedFunding = legacy.funding
                requestedModelId = legacy.modelId
                requestedEffortId = legacy.effortId
            }
        } else {
            val link = requireNotNull(current.localLink) { "BINDING_CORRUPTED" }
            check(
                !current.corrupted &&
                    current.entity.engineId == EngineId.CODEX.value &&
                    link.workspaceGrantId == null &&
                    input.selectionStamp?.bindingId?.value == link.bindingId &&
                    input.selectionStamp.revision == current.entity.revision,
            ) { "BINDING_STALE" }
            val lockedFunding = fundingFromLink(link) ?: error("BINDING_CORRUPTED")
            if (extSel != null) {
                when (lockedFunding) {
                    is FundingRef.ChatGptPlan -> {
                        val f = extSel.funding as? FundingRef.ChatGptPlan ?: error("BINDING_STALE")
                        check(f.registration == lockedFunding.registration && f.grantEpoch == lockedFunding.grantEpoch) { "BINDING_STALE" }
                    }
                    is FundingRef.CodexManaged -> {
                        val f = extSel.funding as? FundingRef.CodexManaged ?: error("BINDING_STALE")
                        check(f.partitionId == lockedFunding.partitionId && f.grantEpoch == lockedFunding.grantEpoch) { "BINDING_STALE" }
                    }
                    else -> error("BINDING_CORRUPTED")
                }
                resolvedFunding = lockedFunding
                requestedModelId = extSel.modelId
                requestedEffortId = extSel.effortId
            } else {
                resolvedFunding = lockedFunding
                requestedModelId = access?.modelId?.takeIf { it.isNotBlank() } ?: link.actualModelId
                requestedEffortId = if (access?.modelId != null) access.effortId else link.effortId
            }
        }

        val defaults = bindingRepository.codexPreset.value
        val preset = CodexPermissionPreset.parse(access?.permissionPreset ?: defaults.permissionPreset)

        // Branch cleanly by funding source so standalone Codex Official Login NEVER requires SIWC/Plan!
        val modelSlug: String
        val modelSupportsTools: Boolean
        val modelSupportsVision: Boolean
        val modelSupportsWebSearch: Boolean
        val modelOfferedServiceTiers: Set<String>
        val grantEpoch: Long
        val managedId: String?
        val managedSnapshot: com.kiyori.capability.engines.ManagedCodexConnectionSnapshot?

        when (resolvedFunding) {
            is FundingRef.CodexManaged -> {
                managedId = resolvedFunding.partitionId
                grantEpoch = resolvedFunding.grantEpoch
                check(managedCodexOwner.isPartitionAuthorized(resolvedFunding.partitionId, resolvedFunding.grantEpoch)) {
                    "CODEX_MANAGED_SIGN_IN_REQUIRED"
                }
                if (managedCodexOwner.overview.value.catalog?.partitionId != resolvedFunding.partitionId) {
                    managedCodexOwner.checkConnection()
                }
                val snap = managedCodexOwner.toConnectionSnapshot() ?: error("CODEX_MANAGED_SIGN_IN_REQUIRED")
                managedSnapshot = snap
                val cachedModels = managedCodexOwner.overview.value.catalog?.models.orEmpty()
                val matchedMeta = cachedModels.firstOrNull { it.id == requestedModelId }
                if (cachedModels.isNotEmpty() && matchedMeta == null) error("MODEL_UNAVAILABLE")
                if (matchedMeta != null && requestedEffortId != null &&
                    matchedMeta.supportedEfforts.isNotEmpty() && requestedEffortId !in matchedMeta.supportedEfforts
                ) {
                    error("MODEL_UNAVAILABLE")
                }
                modelSlug = requestedModelId
                modelSupportsTools = true
                modelSupportsVision = matchedMeta?.supportsVision ?: true
                modelSupportsWebSearch = true
                modelOfferedServiceTiers = matchedMeta?.serviceTiers?.toSet().orEmpty()
            }
            is FundingRef.ChatGptPlan -> {
                managedSnapshot = null
                val account = requireNotNull(
                    connectionDirectory.chatGpt.value.registrations
                        .firstOrNull { it.connectionId == resolvedFunding.registration },
                ) { "ACCOUNT_MISSING" }
                check(
                    account.hasInferenceGrant &&
                        account.connectionId == resolvedFunding.registration &&
                        account.grantEpoch == resolvedFunding.grantEpoch,
                ) { "GRANT_REQUIRED" }
                val cached = connectionDirectory.cachedCatalog(account.connectionId)
                val catalog = if (cached == null || cached.isExpired(System.currentTimeMillis())) {
                    connectionDirectory.chatGptOwner.refreshCatalog(account.connectionId).getOrThrow()
                } else {
                    cached
                }
                val model = catalog.models.singleOrNull { it.slug == requestedModelId } ?: error("MODEL_UNAVAILABLE")
                check(requestedEffortId == null || requestedEffortId in model.supportedEfforts) { "MODEL_UNAVAILABLE" }
                modelSlug = model.slug
                modelSupportsTools = model.supportsTools
                modelSupportsVision = model.supportsVision || !model.visionDeclared
                modelSupportsWebSearch = model.supportsWebSearch || !model.searchDeclared
                modelOfferedServiceTiers = emptySet()
                grantEpoch = account.grantEpoch
                // Legacy hybrid managedLoginId on old bindings remains readable only if still authorized.
                val legacyManaged = if (current != null) current.localLink?.managedLoginId else null
                if (legacyManaged != null) {
                    check(managedCodexOwner.isPartitionAuthorized(legacyManaged, managedCodexOwner.overview.value.active?.grantEpoch ?: -1L) ||
                        legacyManaged == defaults.managedLoginId) { "CODEX_MANAGED_SIGN_IN_REQUIRED" }
                }
                managedId = legacyManaged
            }
            else -> error("FUNDING_COMBINATION_UNSUPPORTED")
        }

        val mode = defaults.webSearch
        val effectiveWebSearch = if (mode != "disabled" && modelSupportsWebSearch && mode in setOf("cached", "live")) {
            mode
        } else {
            "disabled"
        }
        val imageSourceMode = CodexImageSourceMode.parse(defaults.imageSourceMode)
        val imageConfigId = defaults.imageConfigId
        val imageProviderId = defaults.imageProviderId
        val webSearchProviderId = defaults.webSearchProviderId

        // Resolve host diagnostics & character projection BEFORE pure TurnPlan evaluation.
        val webSearchDiag = if (mode == "disabled" && !webSearchProviderId.isNullOrBlank()) {
            tools.diagnoseSearchProviders().firstOrNull {
                it.providerId == webSearchProviderId || it.toolName == webSearchProviderId
            }
        } else null
        val imageDiag = if (imageSourceMode == CodexImageSourceMode.KIYORI_EXTENSION && !imageProviderId.isNullOrBlank()) {
            tools.diagnoseImageProviders().firstOrNull {
                it.providerId == imageProviderId || it.toolName == imageProviderId
            }
        } else null
        val hasValidOpenAiImageConfig = if (imageSourceMode == CodexImageSourceMode.OPENAI_API && !imageConfigId.isNullOrBlank()) {
            val cfg = runCatching { com.kiyori.data.preferences.ModelConfigManager(appContext).getModelConfig(imageConfigId) }.getOrNull()
            cfg != null && tools.images.accepts(
                com.kiyori.platform.engines.CodexImageGeneration.Credentials(
                    cfg.apiProviderType.name, cfg.apiEndpoint, cfg.apiKey, cfg.useMultipleApiKeys,
                ),
            )
        } else false

        // Consented character style projection (never elevated to host control instructions).
        val charCardId = access?.characterCardId?.takeIf { it.isNotBlank() }
        val charProjection = if (charCardId != null && access.characterStyleConsented) {
            runCatching {
                val card = com.kiyori.data.preferences.CharacterCardManager.getInstance(appContext)
                    .getCharacterCard(charCardId)
                EngineCharacterProjector.project(card)
            }.getOrNull()
        } else null

        val requestedTools = CodexConnectionPlugin.groups(defaults, access, current != null)
        val validSelectionGrant = access?.hostGrantId?.let { grantId ->
            workspaceGrantStore.getValidGrant(grantId)?.also { grant ->
                if (grant.chatId != input.chatId || grant.grantEpoch != grantEpoch) {
                    error("WORKSPACE_EXPIRED")
                }
            }
        }
        // Separate native image generation capability from image input (G5 / 6.1):
        // only available on Codex Official Login when explicitly enabled, writable, and supported.
        val nativeImages = CodexConnectionPlugin.nativeImages(
            defaults,
            managedId,
            preset,
            vision = resolvedFunding is FundingRef.CodexManaged && modelSupportsVision,
        )
        val toolCatalog = EngineToolCatalog.resolveSnapshot(
            engineId = EngineId.CODEX,
            modelSupportsTools = modelSupportsTools,
            requestedGroups = requestedTools,
            permissionPreset = preset,
            officialWebSearchMode = effectiveWebSearch,
            imageSourceMode = imageSourceMode,
            webSearchProvider = webSearchDiag,
            imageProvider = imageDiag,
            hasExplicitOpenAiImageConfig = hasValidOpenAiImageConfig,
            supportsReverseHostTools = true,
            hasValidSelectionGrant = validSelectionGrant != null,
        )
        // Enforce 6.2 #3: if resuming an existing thread and new tool declarations expand beyond the
        // remote thread's immutable initial tool set, require a new branch instead of silently failing.
        if (current != null && current.localLink?.remoteThreadId != null) {
            val prevDeclared = current.localLink.declaredToolIds
            val prevFp = current.localLink.toolDeclarationFingerprint
            if (prevDeclared != null) {
                val addedTools = toolCatalog.visibleToolIds - prevDeclared
                if (addedTools.isNotEmpty()) {
                    error("TOOL_DECLARATION_CHANGED")
                }
            } else if (!prevFp.isNullOrBlank() && prevFp != toolCatalog.declarationFingerprint) {
                error("TOOL_DECLARATION_CHANGED")
            }
        }
        val effectiveTools = toolCatalog.effectiveGroups
        val workspaceBindings = resolveWorkspaceBindings(
            chatId = input.chatId,
            defaultWorkspaceDir = access?.defaultWorkspaceDir?.ifBlank { defaults.defaultWorkspaceDir } ?: defaults.defaultWorkspaceDir,
        )
        val workspaceRoots = workspaceBindings.map { it.hostPath }
        val images = if (input.attachments.isEmpty()) emptyList() else {
            check(modelSupportsVision) { "IMAGE_UNSUPPORTED" }
            com.kiyori.platform.engines.CodexImageInput.prepare(
                input.attachments.map {
                    com.kiyori.platform.engines.CodexImageInput.Source(it.filePath, it.mimeType, it.fileSize)
                },
                com.kiyori.platform.services.core.AttachmentDelegate.stagedAttachmentRoot(),
            )
        }
        check(input.text.toByteArray().size <= 128 * 1024) { "PROMPT_LIMIT" }
        val decision = prepareTurnUseCase.prepare(
            com.kiyori.platform.services.core.PrepareTurnRequest(
                chatId = input.chatId,
                origin = input.entryOrigin,
                requestedEngine = EngineId.CODEX,
                requestedFunding = resolvedFunding,
                requestedModelId = modelSlug,
                requestedEffortId = requestedEffortId,
                hasHistory = current != null,
                expectedSelectionStamp = input.selectionStamp,
                currentChoiceRevision = access?.revision,
                firstTimeChatGptPlanConfirmed = (access?.firstChatGptPlanConfirmed == true) ||
                    defaults.firstChatGptPlanConfirmed ||
                    current != null,
                managedCodexConnection = managedSnapshot,
            ),
        )
        val requestedTier = CodexServiceTier.parse(access?.serviceTier ?: defaults.serviceTier)
        val resolvedWireTier = com.kiyori.runtime.engines.codex.tierForNewTurn(
            selected = requestedTier,
            offeredIds = modelOfferedServiceTiers,
            routeAllowsPriority = resolvedFunding is FundingRef.CodexManaged || "priority" in modelOfferedServiceTiers,
        )
        // Distinguish explicit blank guidance from inherited defaults (never ifBlank back to default!).
        val resolvedGuidance = when {
            access != null && access.guidanceExplicitlySet -> access.guidance
            access != null && access.guidance.isNotBlank() -> access.guidance
            else -> defaults.guidance
        }
        return when (decision) {
            is com.kiyori.capability.engines.PlanDecision.Ready -> decision.plan.copy(
                guidance = resolvedGuidance,
                guidanceExplicitlySet = access?.guidanceExplicitlySet == true,
                webSearch = effectiveWebSearch,
                images = images,
                enabledTools = effectiveTools,
                managedLoginId = managedId,
                nativeImages = nativeImages,
                allowedToolIds = toolCatalog.visibleToolIds,
                hostGrantId = access?.hostGrantId,
                imageConfigId = imageConfigId,
                imageProviderId = imageProviderId,
                webSearchProviderId = webSearchProviderId,
                parentChatId = access?.parentChatId,
                permissionPreset = preset,
                reasoningSummary = CodexReasoningSummary.parse(access?.reasoningSummary ?: defaults.reasoningSummary),
                outputVerbosity = CodexOutputVerbosity.parse(access?.outputVerbosity ?: defaults.outputVerbosity),
                serviceTier = requestedTier,
                resolvedServiceTierForTurn = resolvedWireTier,
                followUpMode = CodexFollowUpMode.parse(access?.followUpMode ?: defaults.followUpMode),
                imageSourceMode = imageSourceMode,
                workspaceRoots = workspaceRoots,
                workspaceBindings = workspaceBindings,
                codeModeEnabled = access?.codeModeEnabled ?: defaults.codeModeEnabled,
                toolDeclarationFingerprint = toolCatalog.declarationFingerprint,
                characterCardId = charProjection?.cardId,
                characterCardRevision = charProjection?.cardRevision ?: 0L,
                characterStylePrompt = charProjection?.stylePrompt.orEmpty(),
                modelSupportsVision = modelSupportsVision,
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
                    val runJournal = com.kiyori.data.engines.RunJournal(runRepo, linkStore)
                    val grantStore = WorkspaceGrantStore()
                    val patchRepo = PatchProposalRepository(grantStore)
                    val broker = EngineToolBroker(grantStore, patchRepo, runRepo)
                    val connector = RuntimeConnector(appCtx)
                    val managedRelayFactory: () -> HostCodexProxyRelay = {
                        HostCodexProxyRelay(
                            appCtx,
                            allowedTargets = setOf("auth.openai.com:443", "chatgpt.com:443", "api.openai.com:443"),
                        )
                    }
                    lateinit var codexAdapter: CodexEngineAdapter
                    lateinit var managedOwner: com.kiyori.integration.ai.accounts.CodexManagedConnectionOwner
                    var assemblyRef: EngineAssembly? = null
                    val tools = ConversationTools(appCtx, broker, grantStore, patchRepo, { bindingRepo.codexPreset.value }) { funding ->
                        when (funding) {
                            is FundingRef.ChatGptPlan -> directory.chatGpt.value.registrations.any {
                                it.connectionId == funding.registration && it.grantEpoch == funding.grantEpoch && it.hasInferenceGrant
                            }
                            is FundingRef.CodexManaged ->
                                managedOwner.isPartitionAuthorized(funding.partitionId, funding.grantEpoch)
                            else -> false
                        }
                    }
                    codexAdapter = CodexEngineAdapter(
                        runtimeConnector = connector,
                        chatGptOwner = directory.chatGptOwner,
                        toolHandler = tools,
                        proxyRelayFactory = { HostCodexProxyRelay(appCtx) },
                        managedRelayFactory = managedRelayFactory,
                        onRateLimitsObserved = { snapshot ->
                            val liveAssembly = assemblyRef
                            if (liveAssembly != null) {
                                liveAssembly.recordObservedCodexRateLimits(snapshot)
                            } else {
                                runCatching { linkStore.saveCodexRateLimits(snapshot) }
                                if (managedOwner.overview.value.isConnected) {
                                    managedOwner.recordObservedRateLimits(snapshot)
                                }
                            }
                        },
                    )
                    managedOwner = com.kiyori.integration.ai.accounts.CodexManagedConnectionOwner(
                        linkStore = linkStore,
                        runDeviceLogin = { partitionId, onCode ->
                            com.kiyori.runtime.engines.codex.ManagedCodexLogin.runDetailed(
                                connector = connector,
                                relayFactory = managedRelayFactory,
                                partition = partitionId,
                                logout = false,
                                onChallenge = onCode,
                            ) ?: error("CODEX_LOGIN_FAILED")
                        },
                        runDeviceLogout = { partitionId ->
                            runCatching {
                                com.kiyori.runtime.engines.codex.ManagedCodexLogin.runDetailed(
                                    connector = connector,
                                    relayFactory = managedRelayFactory,
                                    partition = partitionId,
                                    logout = true,
                                    onChallenge = {},
                                )
                                true
                            }.getOrDefault(false)
                        },
                        fetchCatalog = { partitionId ->
                            val activeRec = linkStore.readManagedCodexConnection()
                            val epoch = activeRec?.grantEpoch ?: 1L
                            codexAdapter.listRuntimeModelCatalogWithCompleteness(
                                funding = FundingRef.CodexManaged(partitionId, epoch, "Codex"),
                                managedLoginId = partitionId,
                            ).getOrThrow()
                        },
                        fetchRateLimits = { partitionId ->
                            codexAdapter.readManagedRateLimits(partitionId).getOrNull()
                        },
                    )
                    val compactionCoordinator = CodexCompactionCoordinator()
                    val dshClient = DshSessionClient(transportProvider = { directory.deepSeekBridge.sessionTransport() })
                    val registry = TrustedEngineRegistry().apply {
                        register(BuiltInKiyoriEngineAdapter())
                        register(codexAdapter)
                        register(DeepSeekHarnessAdapter(sessionClient = dshClient))
                    }
                    val prepareUseCase = PrepareTurnUseCase(
                        adapterResolver = registry::get,
                        connectionDirectory = directory,
                        bindingRepository = bindingRepo,
                    )
                    val workspaceRepo = ConversationWorkspaceRepository(db)
                    val auditRepo = ConversationAuditRepository.from(appCtx)
                    val runner = ExternalEngineTurnRunner(
                        adapterResolver = registry::get,
                        bindingRepository = bindingRepo,
                        runRepository = runRepo,
                        runJournal = runJournal,
                        saveUsage = { plan, usage, time ->
                            linkStore.saveUsage(plan.bindingId, plan.revision, usage, time)
                            compactionCoordinator.recordPostCompactionUsage(plan.chatId, usage)
                            val ref = plan.funding as? com.kiyori.capability.engines.FundingRef.ChatGptPlan
                            if (plan.managedLoginId == null && ref != null && usage.lastInputTokens != null && usage.lastOutputTokens != null) {
                                directory.chatGptOwner.recordLastReportedUsage(
                                    ref.registration, ref.grantEpoch,
                                    appCtx.getString(com.ai.assistance.operit.R.string.ex_account_usage,
                                        usage.lastInputTokens.toInt(), usage.lastOutputTokens.toInt()),
                                )
                            }
                        },
                        onCompactionObserved = { chatId, bindingId, origin, summary, usageBefore ->
                            compactionCoordinator.recordObservedAutoCompaction(
                                chatId = chatId,
                                bindingId = bindingId,
                                origin = origin,
                                summary = summary,
                                usageBefore = usageBefore,
                            )
                        },
                        onPlanUpdated = { chatId, steps ->
                            val drafts = steps.mapNotNull { step ->
                                val title = step.title.trim()
                                if (title.isEmpty()) return@mapNotNull null
                                val status = when (step.status.lowercase()) {
                                    "completed", "done" -> ChatTaskStatus.DONE
                                    "in_progress", "inprogress", "running" -> ChatTaskStatus.IN_PROGRESS
                                    "blocked" -> ChatTaskStatus.BLOCKED
                                    "cancelled", "canceled", "skipped" -> ChatTaskStatus.SKIPPED
                                    else -> ChatTaskStatus.PENDING
                                }
                                ChatTaskDraft(title = title, status = status)
                            }
                            if (drafts.isNotEmpty()) {
                                runCatching { workspaceRepo.replaceTasks(chatId, drafts, author = PlanAuthor.AI) }
                            }
                        },
                        onAuditEvent = { chatId, category, summary, detail, terminalState ->
                            runCatching {
                                val payloads = detail?.takeIf { it.isNotBlank() }?.let {
                                    listOf(
                                        ConversationAuditPayloadInput(
                                            label = "codex_detail",
                                            role = "detail",
                                            bytes = it.toByteArray(Charsets.UTF_8),
                                            mediaType = "text/plain",
                                            encoding = "utf-8",
                                            isText = true,
                                        ),
                                    )
                                }.orEmpty()
                                auditRepo.appendEvent(
                                    ConversationAuditEventRequest(
                                        chatId = chatId,
                                        category = category,
                                        eventType = "CODEX_${category.uppercase()}",
                                        actor = "codex",
                                        summary = summary.take(240),
                                        terminalState = terminalState,
                                        payloads = payloads,
                                    ),
                                )
                            }
                        },
                        saveGeneratedImage = { chatId, rawBase64 ->
                            tools.images.saveBase64Image(chatId, rawBase64)?.absolutePath
                        },
                    )
                    EngineAssembly(
                        appContext = appCtx,
                        connectionDirectory = directory,
                        registry = registry,
                        localLinkStore = linkStore,
                        bindingRepository = bindingRepo,
                        runRepository = runRepo,
                        runJournal = runJournal,
                        managedCodexOwner = managedOwner,
                        workspaceGrantStore = grantStore,
                        patchProposalRepository = patchRepo,
                        toolBroker = broker,
                        tools = tools,
                        runtimeConnector = connector,
                        compactionCoordinator = compactionCoordinator,
                        prepareTurnUseCase = prepareUseCase,
                        externalTurnRunner = runner,
                    ).also {
                        assemblyRef = it
                        instance = it
                    }
                }
            }
        }
    }
}
