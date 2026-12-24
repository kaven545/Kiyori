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
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Trusted registry of available execution engines. Rejects duplicate IDs and quarantines
 * conflicted IDs on runtime conflict (never last-write-wins, B01-01). Only exposes
 * production-visible adapters (`kiyori`, `codex`, experimental `deepseek-harness`) to
 * end-user UIs while allowing test suites to register isolated adapters.
 */
class TrustedEngineRegistry {
    private val adapters = ConcurrentHashMap<EngineId, EngineAdapter>()
    private val conflictedIds = java.util.Collections.synchronizedSet(LinkedHashSet<EngineId>())
    private val conflictDiagnostics = java.util.Collections.synchronizedList(mutableListOf<String>())

    fun register(adapter: EngineAdapter) {
        val id = adapter.id
        if (id in conflictedIds) {
            conflictDiagnostics.add("DUPLICATE_ENGINE_QUARANTINED:${id.value}")
            throw IllegalArgumentException("Duplicate engine adapter registration: ${id.value}")
        }
        val previous = adapters.putIfAbsent(id, adapter)
        if (previous != null) {
            adapters.remove(id)
            conflictedIds.add(id)
            conflictDiagnostics.add("DUPLICATE_ENGINE_QUARANTINED:${id.value}")
            throw IllegalArgumentException("Duplicate engine adapter registration: ${id.value}")
        }
    }

    /**
     * Runtime-safe registration variant that disables/quarantines conflicted EngineIds instead
     * of crashing or letting the second registration silently win (Chapter 02.4 / B01-01).
     */
    fun registerSafe(adapter: EngineAdapter): Boolean {
        val id = adapter.id
        if (id in conflictedIds) {
            conflictDiagnostics.add("DUPLICATE_ENGINE_QUARANTINED:${id.value}")
            return false
        }
        val previous = adapters.putIfAbsent(id, adapter)
        if (previous != null) {
            adapters.remove(id)
            conflictedIds.add(id)
            conflictDiagnostics.add("DUPLICATE_ENGINE_QUARANTINED:${id.value}")
            return false
        }
        return true
    }

    fun get(id: EngineId): EngineAdapter? =
        if (id in conflictedIds) null else adapters[id]

    fun isConflicted(id: EngineId): Boolean = id in conflictedIds

    fun conflictReports(): List<String> = synchronized(conflictDiagnostics) { conflictDiagnostics.toList() }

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
        EngineId.ANTIGRAVITY -> 2
        EngineId.DEEPSEEK_HARNESS -> 3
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
    val encryptedQuotaStore: com.kiyori.platform.engines.EncryptedQuotaStore,
    val quotaRepository: com.kiyori.data.engines.CodexQuotaRepository,
    val bindingRepository: EngineBindingRepository,
    val runRepository: EngineRunRepository,
    val runJournal: com.kiyori.data.engines.RunJournal,
    val settlementCoordinator: com.kiyori.platform.services.core.RunSettlementCoordinator,
    val deliveryCoordinator: com.kiyori.data.engines.RunDeliveryCoordinator,
    val deliveryRecovery: com.kiyori.data.engines.DeliveryRecovery,
    val workspaceRootRepository: com.kiyori.data.engines.WorkspaceRootRepository,
    val workspaceAccessResolver: com.kiyori.platform.storage.WorkspaceAccessResolver,
    val artifactIndex: com.kiyori.data.engines.ArtifactIndex,
    val artifactTransferService: ArtifactTransferService,
    val terminalSessionBroker: TerminalSessionBroker,
    val sessionArbiter: com.kiyori.platform.engines.RuntimeSessionArbiter,
    val artifactReceiptRepository: com.kiyori.data.engines.ArtifactReceiptRepository,
    val submitCoordinator: com.kiyori.platform.services.core.ConversationSubmitCoordinator,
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
    private val startupWarmupStarted = java.util.concurrent.atomic.AtomicBoolean(false)
    private val db by lazy { AppDatabase.getDatabase(appContext) }
    private val projectRepository by lazy { AgentProjectRepository(db) }

    /**
     * Best-effort silent background warmup for installed Codex & Antigravity companion runtimes
     * after the first frame. Never blocks cold start, never shows dialogs, and never mutates
     * any conversation's model selection.
     */
    fun warmupInstalledCompanionRuntimes(scope: kotlinx.coroutines.CoroutineScope) {
        if (!startupWarmupStarted.compareAndSet(false, true)) return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val staticCodex = runtimeConnector.inspectInstalledStatic()
                if (staticCodex.state == RuntimeInstallState.VERIFYING) {
                    componentDiagnostics.checkComponent(
                        source = com.kiyori.platform.engines.ProbeSource.DETAIL_AUTO,
                        force = false,
                    )
                    val probeAfter = componentDiagnostics.inspection.value.result
                    val defaultCodexId = managedCodexOwner.overview.value.active?.partitionId
                    if (probeAfter.state == RuntimeInstallState.READY &&
                        "codex_managed" in probeAfter.supportedCapabilities &&
                        !defaultCodexId.isNullOrBlank() &&
                        managedCodexOwner.overview.value.catalogFor(defaultCodexId) == null
                    ) {
                        runCatching { managedCodexOwner.checkConnection(defaultCodexId) }
                    }
                }
            }
        }
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val owner = connectionDirectory.antigravityOwner
                val installed = owner.connector.inspectInstallation()
                val cur = owner.overview.value
                val hasActiveAgyTurn = externalTurnRunner.activityByChat.value.values.any {
                    it.engineId == EngineId.ANTIGRAVITY.value && !it.phase.isTerminal
                }
                if (installed.issue == null && installed.supportsSession &&
                    !hasActiveAgyTurn && !cur.report.busy && !cur.catalogLoading &&
                    cur.checkedAtMillis == null
                ) {
                    owner.refreshCatalog(forceRefresh = false)
                }
            }
        }
    }

    /**
     * Authoritative root resolver for [com.kiyori.integration.ai.navigation.WorkspaceOpenCoordinator]:
     * resolves `chat_gallery` to Kiyori's private generated-image folder, resolves registered stable
     * workspace `rootKey`s via [workspaceRootRepository], and returns `null` for legacy unmapped
     * sequential keys (`root_0`) so UI triggers `ROOT_RELOCATE_REQUIRED` instead of a broken path (F06).
     */
    fun resolveArtifactOpenRoot(rootKey: String): String? {
        if (rootKey == "chat_gallery") return tools.images.rootDir.absolutePath
        return workspaceRootRepository.resolveHostAbsolutePath(rootKey)
    }

    /**
     * Authoritative UI target for observing/refreshing quota for a specific Codex conversation.
     * Derived strictly from that conversation's verified binding or draft choice — NEVER falls back
     * to another account or the global Codex default preset (S01 / S02 / Q01).
     */
    data class VerifiedQuotaTarget(
        val chatId: String,
        val source: com.kiyori.capability.engines.CodexSource,
        val key: com.kiyori.capability.engines.QuotaKey,
        val sourceLabel: String,
        val workspaceLabel: String?,
        val bindingId: String?,
        val bindingRevision: Long,
        val choiceRevision: Long,
    )

    suspend fun resolveQuotaTargetForChat(
        chatId: String,
        fallbackChoice: com.kiyori.platform.engines.DefaultEnginePreference? = null,
    ): VerifiedQuotaTarget? {
        val restoreGen = localLinkStore.currentRestoreGeneration()
        val resolvedBinding = bindingRepository.getResolvedBinding(chatId)
        if (resolvedBinding != null) {
            val link = resolvedBinding.localLink ?: return null
            if (resolvedBinding.corrupted || link.engineId != EngineId.CODEX.value) return null
            val funding = fundingFromLink(resolvedBinding.entity, link, resolvedBinding.corrupted) ?: return null
            val source = com.kiyori.capability.engines.CodexSource.resolveOrNull(funding) ?: return null
            val (label, workspace) = describeSourceForUi(source)
            return VerifiedQuotaTarget(
                chatId = chatId,
                source = source,
                key = source.toQuotaKey(restoreGen),
                sourceLabel = label,
                workspaceLabel = workspace,
                bindingId = link.bindingId,
                bindingRevision = resolvedBinding.entity.revision,
                choiceRevision = fallbackChoice?.revision ?: 0L,
            )
        }
        val choice = fallbackChoice ?: runCatching { localLinkStore.choice(chatId) }.getOrNull() ?: return null
        if (choice.engineId != EngineId.CODEX.value) return null
        val epoch = choice.grantEpoch?.takeIf { it > 0L } ?: return null
        val funding: FundingRef = when (choice.fundingKind) {
            "codex_managed" -> {
                val part = choice.managedLoginId?.takeIf { it.isNotBlank() } ?: return null
                FundingRef.CodexManaged(part, epoch, choice.managedIdentity ?: "Codex 官方登录")
            }
            "chatgpt_plan" -> {
                val reg = choice.registrationId?.takeIf { it.isNotBlank() } ?: return null
                FundingRef.ChatGptPlan(com.kiyori.capability.accounts.ConnectionId(reg), epoch, "ChatGPT")
            }
            else -> return null
        }
        val source = com.kiyori.capability.engines.CodexSource.resolveOrNull(funding) ?: return null
        val (label, workspace) = describeSourceForUi(source)
        return VerifiedQuotaTarget(
            chatId = chatId,
            source = source,
            key = source.toQuotaKey(restoreGen),
            sourceLabel = label,
            workspaceLabel = workspace,
            bindingId = null,
            bindingRevision = 0L,
            choiceRevision = choice.revision,
        )
    }

    private fun describeSourceForUi(source: com.kiyori.capability.engines.CodexSource): Pair<String, String?> =
        when (val f = source.funding) {
            is FundingRef.CodexManaged -> {
                val rec = managedCodexOwner.overview.value.directory.find(f.partitionId)?.takeIf {
                    it.partitionId == f.partitionId && it.grantEpoch == f.grantEpoch
                }
                "Codex 官方登录" to (rec?.workspaceName ?: rec?.displayLabel)
            }
            is FundingRef.ChatGptPlan -> {
                val reg = connectionDirectory.chatGpt.value.registrations.firstOrNull {
                    it.connectionId == f.registration && it.grantEpoch == f.grantEpoch
                }
                "ChatGPT 套餐" to (reg?.workspaceLabel ?: reg?.displayLabel)
            }
            else -> source.displayAlias to null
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
        val funding = fundingFromLink(binding.entity, link) ?: return null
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
        return compactionCoordinator.requestManualCompaction(
            chatId = chatId,
            bindingId = com.kiyori.capability.engines.BindingId(link.bindingId),
            usageBefore = link.usage,
            execute = { _, onPhase ->
                adapter.executeThreadCompaction(
                    funding = funding,
                    threadId = threadId,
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
            EngineId.ANTIGRAVITY -> prepareAntigravity(input)
            else -> error("UNSUPPORTED_EXTERNAL_ENGINE")
        }
    }

    suspend fun prepareAntigravity(input: com.kiyori.platform.services.core.FrozenComposerSubmission): TurnPlan {
        val current = bindingRepository.getResolvedBinding(input.chatId)
        val extSel = input.resolvedExternalSelection
        val funding: FundingRef.HostAccount
        val requestedModelId: String
        val requestedEffortId: String?
        if (current == null) {
            check(input.selectionStamp == null) { "BINDING_STALE" }
            requireNotNull(extSel) { "ANTIGRAVITY_SELECTION_REQUIRED" }
            val candidateFunding = extSel.funding as? FundingRef.HostAccount
                ?: error("FUNDING_COMBINATION_UNSUPPORTED")
            check(candidateFunding.runtime == RuntimeId.ACP_ANTIGRAVITY) { "FUNDING_COMBINATION_UNSUPPORTED" }
            funding = candidateFunding
            requestedModelId = extSel.modelId.trim()
            requestedEffortId = extSel.effortId?.trim()?.takeIf { it.isNotEmpty() }
            check(requestedModelId.isNotBlank()) { "MODEL_REQUIRED" }
        } else {
            val link = requireNotNull(current.localLink) { "BINDING_CORRUPTED" }
            check(
                !current.corrupted &&
                    current.entity.engineId == EngineId.ANTIGRAVITY.value &&
                    link.fundingKind == "host_account" &&
                    input.selectionStamp?.bindingId?.value == link.bindingId &&
                    input.selectionStamp.revision == current.entity.revision,
            ) { "BINDING_STALE" }
            funding = FundingRef.HostAccount(
                runtime = RuntimeId.ACP_ANTIGRAVITY,
                registration = com.kiyori.capability.accounts.ConnectionId(requireNotNull(link.registrationId) { "BINDING_CORRUPTED" }),
                grantEpoch = requireNotNull(link.grantEpoch) { "BINDING_CORRUPTED" },
                displayAlias = "Antigravity",
            )
            requestedModelId = extSel?.modelId?.takeIf { it.isNotBlank() }
                ?: input.execution?.modelId?.takeIf { it.isNotBlank() }
                ?: link.actualModelId
            requestedEffortId = when {
                extSel != null -> extSel.effortId
                input.execution?.modelId != null -> input.execution.effortId
                else -> link.effortId
            }
        }
        check(requestedModelId.isNotBlank()) { "MODEL_REQUIRED" }
        check(input.text.toByteArray().size <= 128 * 1024) { "PROMPT_LIMIT" }
        val decision = prepareTurnUseCase.prepare(
            com.kiyori.platform.services.core.PrepareTurnRequest(
                chatId = input.chatId,
                origin = input.entryOrigin,
                requestedEngine = EngineId.ANTIGRAVITY,
                requestedFunding = funding,
                requestedModelId = requestedModelId,
                requestedEffortId = requestedEffortId,
                hasHistory = current != null,
                expectedSelectionStamp = input.selectionStamp,
                currentChoiceRevision = input.execution?.revision,
                hasUnsupportedAttachments = input.attachments.isNotEmpty(),
            ),
        )
        val choice = input.execution
        check(choice == null || (choice.engineId == EngineId.ANTIGRAVITY.value && choice.fundingKind == "host_account" &&
            choice.registrationId == funding.registration.value && choice.grantEpoch == funding.grantEpoch)) { "BINDING_STALE" }
        val permission = CodexPermissionPreset.parse(choice?.permissionPreset)
        val directory = connectionDirectory.antigravityOwner.overview.value.catalog?.takeIf {
            it.registrationId == funding.registration.value && it.grantEpoch == funding.grantEpoch
        }
        val model = directory?.models?.singleOrNull { it.value == requestedModelId }
        val bridge = bindingRepository.antigravityPreset.value
        val catalog = EngineToolCatalog.resolveSnapshot(
            engineId = EngineId.ANTIGRAVITY,
            modelSupportsTools = true,
            requestedGroups = AntigravityConnectionPlugin.enabled(bridge, funding),
            permissionPreset = permission,
            officialWebSearchMode = "live",
            imageSourceMode = CodexImageSourceMode.DISABLED,
            supportsReverseHostTools = true,
            hasValidSelectionGrant = false,
        )
        val roots = if ("files" in catalog.effectiveGroups || "terminal" in catalog.effectiveGroups) {
            resolveWorkspaceBindings(input.chatId)
        } else emptyList()
        return when (decision) {
            is com.kiyori.capability.engines.PlanDecision.Ready -> decision.plan.copy(
                parentChatId = input.execution?.parentChatId,
                effortId = requestedEffortId ?: model?.defaultEffort,
                enabledTools = catalog.effectiveGroups,
                allowedToolIds = catalog.visibleToolIds,
                toolDeclarationFingerprint = catalog.declarationFingerprint,
                workspaceBindings = roots,
                workspaceRoots = roots.map { it.hostPath },
                permissionPreset = permission,
                webSearch = "live",
                nativeImages = true,
                modelSupportsVision = model != null && directory.promptImageSupported,
            )
            is com.kiyori.capability.engines.PlanDecision.Blocked -> error(decision.reason.name)
            is com.kiyori.capability.engines.PlanDecision.NeedsConfirmation -> error("CONFIRMATION_REQUIRED")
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
            requestedModelId = extSel.modelId.trim()
            check(requestedModelId.isNotBlank()) { "MODEL_REQUIRED" }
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
        // F03: Never silently fabricate a hardcoded default model ("deepseek-chat") when none was selected
        check(requestedModelId.isNotBlank()) { "MODEL_REQUIRED" }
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

    internal fun fundingFromLink(
        entity: com.kiyori.data.engines.EngineBindingEntity,
        link: com.kiyori.platform.engines.LocalBindingLink,
        corrupted: Boolean = false,
    ): FundingRef? {
        val classification = com.kiyori.capability.engines.BindingSourceClassifier.classify(
            entityEngineId = entity.engineId,
            entityFundingKind = entity.fundingKind,
            linkEngineId = link.engineId,
            linkFundingKind = link.fundingKind,
            registrationId = link.registrationId,
            managedLoginId = link.managedLoginId,
            grantEpoch = link.grantEpoch,
            configId = link.configId,
            committed = link.committed,
            corrupted = corrupted,
        )
        return (classification as? com.kiyori.capability.engines.BindingLinkClassification.Valid)?.funding
    }

    suspend fun syncThreadLifecycle(chatId: String, method: String, extraParams: JSONObject? = null): Boolean {
        val binding = bindingRepository.getResolvedBinding(chatId) ?: return false
        if (binding.entity.engineId != EngineId.CODEX.value) return false
        val link = binding.localLink ?: return false
        val threadId = link.remoteThreadId?.takeIf { it.isNotBlank() } ?: return false
        val funding = fundingFromLink(binding.entity, link, binding.corrupted) ?: return false
        val adapter = registry.get(EngineId.CODEX) as? CodexEngineAdapter ?: return false
        val params = (extraParams ?: JSONObject()).put("threadId", threadId)
        return adapter.executeThreadMaintenance(
            funding = funding,
            method = method,
            params = params,
        )
    }

    /**
     * Read-only status check for either an active live Codex run (reusing the active peer without
     * competing for `singleSessionGate`) or a disconnected/uncertain stored run from Room.
     *
     * S07 / J08:
     * - If [expectedRunId] is provided and differs from the chat's active live run, NEVER use the
     *   new live run's status to settle the older stored run!
     * - Standalone reconcile settles through the SAME shared [settlementCoordinator] and delivers
     *   verified `finalText` back to the original assistant message via [deliveryCoordinator].
     * - Never re-submits `turn/start`.
     */
    suspend fun reconcileChatStatus(
        chatId: String,
        expectedRunId: com.kiyori.capability.engines.RunId? = null,
    ): com.kiyori.capability.engines.ReconcileResult? {
        val activeRun = externalTurnRunner.activeRunId(chatId)
        if (activeRun != null && (expectedRunId == null || expectedRunId == activeRun)) {
            return externalTurnRunner.reconcileActiveRun(chatId)
        }
        val binding = bindingRepository.getResolvedBinding(chatId) ?: return null
        val link = binding.localLink ?: return null
        if (binding.corrupted) return null
        if (link.engineId == EngineId.ANTIGRAVITY.value) {
            val pendingRuns = runJournal.getOrderedRunsNeedingReconciliation()
                .filter { it.bindingId == link.bindingId }
            val target = if (expectedRunId != null) {
                pendingRuns.firstOrNull { it.runId == expectedRunId.value }
            } else {
                pendingRuns.firstOrNull()
            } ?: return null
            return com.kiyori.capability.engines.ReconcileResult(
                runId = com.kiyori.capability.engines.RunId(target.runId),
                status = com.kiyori.capability.engines.ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
                terminalCode = "ACP_NO_REMOTE_RECONCILE",
            )
        }
        if (link.engineId != EngineId.CODEX.value) return null
        val pendingRuns = runJournal.getOrderedRunsNeedingReconciliation()
            .filter { it.bindingId == link.bindingId }
        val target = if (expectedRunId != null) {
            pendingRuns.firstOrNull { it.runId == expectedRunId.value }
        } else {
            pendingRuns.firstOrNull()
        } ?: return null
        val targetRunId = com.kiyori.capability.engines.RunId(target.runId)
        val runLink = localLinkStore.readRunLink(targetRunId, target.localCommitId)
        if (runLink == null || runLink.restoreGeneration != localLinkStore.currentRestoreGeneration()) {
            return com.kiyori.capability.engines.ReconcileResult(
                runId = targetRunId,
                status = com.kiyori.capability.engines.ReconcileStatus.UNCERTAIN_MANUAL_CHECK,
                terminalCode = "MISSING_OR_STALE_RUN_MAPPING",
            )
        }
        val funding = fundingFromLink(binding.entity, link, binding.corrupted) ?: return null
        val adapter = registry.get(EngineId.CODEX) as? CodexEngineAdapter ?: return null
        val res = adapter.reconcileRunStandalone(
            funding = funding,
            runId = targetRunId,
            threadId = runLink.remoteThreadId ?: link.remoteThreadId.orEmpty(),
            remoteTurnId = runLink.remoteTurnId,
        )
        val currentPhase = runCatching { com.kiyori.capability.engines.EngineRunPhase.valueOf(target.phase) }.getOrNull()
            ?: com.kiyori.capability.engines.EngineRunPhase.UNCERTAIN
        val settled = settlementCoordinator.settleFromReconcile(
            result = res,
            expectedPhase = currentPhase,
            messageTimestamp = target.messageTimestamp,
        )
        if (settled != null && settled.phase.isTerminal && settled.phase != com.kiyori.capability.engines.EngineRunPhase.UNCERTAIN) {
            runCatching {
                deliveryCoordinator.deliverReconciledOutput(
                    runId = targetRunId,
                    expectedChatId = chatId,
                    expectedBindingId = link.bindingId,
                    confirmedFinalText = res.finalText,
                    terminalPhase = settled.phase,
                    terminalCode = settled.errorCode,
                )
            }
        }
        return res
    }

    /** Non-blocking local scan of chats with pending/uncertain stored runs (no companion launch). */
    fun observeChatsWithPendingReconciliation(): kotlinx.coroutines.flow.Flow<List<String>> =
        db.engineDao().observeChatIdsWithPendingRuns()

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
            val lockedFunding = when (
                val classification = com.kiyori.capability.engines.BindingSourceClassifier.classify(
                    entityEngineId = current.entity.engineId,
                    entityFundingKind = current.entity.fundingKind,
                    linkEngineId = link.engineId,
                    linkFundingKind = link.fundingKind,
                    registrationId = link.registrationId,
                    managedLoginId = link.managedLoginId,
                    grantEpoch = link.grantEpoch,
                    configId = link.configId,
                    committed = link.committed,
                    corrupted = current.corrupted,
                )
            ) {
                is com.kiyori.capability.engines.BindingLinkClassification.Valid -> classification.funding
                is com.kiyori.capability.engines.BindingLinkClassification.Quarantined -> error(classification.code)
            }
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

        check(current != null || resolvedFunding is FundingRef.CodexManaged) { "CODEX_MANAGED_SIGN_IN_REQUIRED" }
        val defaults = bindingRepository.codexPreset.value
        val preset = CodexPermissionPreset.parse(access?.permissionPreset ?: defaults.permissionPreset)

        // Branch cleanly by funding source so standalone Codex Official Login NEVER requires SIWC/Plan!
        val modelSlug: String
        val modelSupportsTools: Boolean
        val modelSupportsVision: Boolean
        val modelSupportsWebSearch: Boolean
        val modelSupportsNativeImageGen: Boolean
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
                if (managedCodexOwner.overview.value.catalogFor(managedId) == null) {
                    managedCodexOwner.checkConnection(managedId)
                }
                val snap = managedCodexOwner.toConnectionSnapshot(resolvedFunding.partitionId)
                    ?: error("CODEX_MANAGED_SIGN_IN_REQUIRED")
                check(snap.grantEpoch == grantEpoch) { "BINDING_STALE" }
                managedSnapshot = snap
                val cachedModels = managedCodexOwner.overview.value.catalogFor(managedId)?.models.orEmpty()
                val matchedMeta = cachedModels.firstOrNull { !it.hidden && it.model == requestedModelId }
                    ?: error("MODEL_UNAVAILABLE")
                if (requestedEffortId != null &&
                    matchedMeta.supportedEfforts.isNotEmpty() && requestedEffortId !in matchedMeta.supportedEfforts
                ) {
                    error("MODEL_UNAVAILABLE")
                }
                modelSlug = requestedModelId
                modelSupportsTools = true
                // F04: Never optimistically infer vision/webSearch/nativeImageGen from missing metadata.
                modelSupportsVision = "image" in matchedMeta.inputModalities
                modelSupportsWebSearch = snap.ready
                modelSupportsNativeImageGen = snap.ready &&
                    defaults.imageSourceMode == CodexImageSourceMode.CODEX_OFFICIAL.id
                modelOfferedServiceTiers = matchedMeta.serviceTiers.toSet()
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
                // F04: Require explicit declaration for search; never assume undeclared search or native image gen.
                modelSupportsVision = model.visionDeclared && model.supportsVision
                modelSupportsWebSearch = model.searchDeclared && model.supportsWebSearch
                modelSupportsNativeImageGen = false
                modelOfferedServiceTiers = emptySet()
                grantEpoch = account.grantEpoch
                // S04: Strictly refuse hybrid legacy chatgpt_plan bindings carrying managedLoginId;
                // verified ChatGptPlan turns MUST NEVER inherit a managed partition.
                check(current?.localLink?.managedLoginId.isNullOrBlank()) { "HYBRID_LEGACY_MANAGED_LINK" }
                managedId = null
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
        // Separate native image generation capability from image input (F04 / B03-13):
        // vision input NEVER implies image generation authorization.
        val nativeImages = CodexConnectionPlugin.nativeImages(
            preset = defaults,
            loginId = managedId,
            permission = preset,
            vision = modelSupportsVision,
            nativeImageCapabilityProven = resolvedFunding is FundingRef.CodexManaged && modelSupportsNativeImageGen,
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
                    val quotaStore = com.kiyori.platform.engines.EncryptedQuotaStore(appCtx)
                    val artifactReceiptRepository = com.kiyori.data.engines.ArtifactReceiptRepository(appCtx, db, linkStore)
                    val runtimeSupportDao = db.runtimeSupportDao()
                    val workspaceRootRepository = com.kiyori.data.engines.WorkspaceRootRepository(runtimeSupportDao = runtimeSupportDao)
                    val workspaceAccessResolver = com.kiyori.platform.storage.WorkspaceAccessResolver(
                        rootRepository = workspaceRootRepository,
                        currentEmulatedStorageRootProvider = { PRootMountMapping.currentEmulatedStoragePath() },
                    )
                    val artifactIndex = com.kiyori.data.engines.ArtifactIndex(
                        storageRootDir = java.io.File(appCtx.noBackupFilesDir, "artifacts"),
                        runtimeSupportDao = runtimeSupportDao,
                    )
                    val artifactTransferService = ArtifactTransferService(
                        artifactIndex = artifactIndex,
                        accessResolver = workspaceAccessResolver,
                        runtimeSupportDao = runtimeSupportDao,
                    )
                    val terminalSessionBroker = TerminalSessionBroker(
                        backend = object : TerminalBackendPort {
                            private val toolHandler by lazy {
                                com.kiyori.runtime.tools.AIToolHandler.getInstance(appCtx)
                            }
                            override suspend fun createSession(shortName: String, workingDirectory: String): Result<String> = runCatching {
                                if (toolHandler.getAllToolNames().isEmpty()) {
                                    runCatching { toolHandler.registerDefaultTools() }
                                }
                                val res = toolHandler.executeTool(
                                    com.ai.assistance.operit.data.model.AITool(
                                        name = "create_terminal_session",
                                        parameters = listOf(
                                            com.ai.assistance.operit.data.model.ToolParameter("session_name", shortName),
                                            com.ai.assistance.operit.data.model.ToolParameter("working_directory", workingDirectory),
                                        ),
                                    ),
                                )
                                check(res.success) { res.error ?: res.result.toString().ifBlank { "CREATE_TERMINAL_FAILED" } }
                                Regex("""session[_\s-]*id["':=\s]+([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE)
                                    .find(res.result.toString())?.groupValues?.getOrNull(1)
                                    ?: error("TERMINAL_SESSION_ID_MISSING")
                            }

                            override suspend fun queryPhysicalCwd(backendHandleId: String): Result<String> = runCatching {
                                val res = toolHandler.executeTool(
                                    com.ai.assistance.operit.data.model.AITool(
                                        name = "execute_in_terminal_session",
                                        parameters = listOf(
                                            com.ai.assistance.operit.data.model.ToolParameter("session_id", backendHandleId),
                                            com.ai.assistance.operit.data.model.ToolParameter("command", "pwd -P"),
                                            com.ai.assistance.operit.data.model.ToolParameter("timeout_ms", "10000"),
                                        ),
                                    ),
                                )
                                check(res.success) { res.error ?: "PWD_QUERY_FAILED" }
                                val rawOutput = (res.result as? com.ai.assistance.operit.core.tools.TerminalCommandResultData)?.output
                                    ?: res.result.toString().substringAfter("Output:", res.result.toString())
                                rawOutput.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("/") }
                                    ?: error("PWD_UNPARSEABLE")
                            }

                            override suspend fun probeRipgrepVersion(environmentKey: String): String? = null

                            override suspend fun closeSession(backendHandleId: String): Boolean = runCatching {
                                val res = toolHandler.executeTool(
                                    com.ai.assistance.operit.data.model.AITool(
                                        name = "close_terminal_session",
                                        parameters = listOf(
                                            com.ai.assistance.operit.data.model.ToolParameter("session_id", backendHandleId),
                                        ),
                                    ),
                                )
                                res.success
                            }.getOrDefault(false)
                        },
                    )
                    val sessionArbiter = com.kiyori.platform.engines.RuntimeSessionArbiter(maxCapacity = 1)
                    val bindingRepo = EngineBindingRepository(
                        database = db,
                        localLinkStore = linkStore,
                        onChatDeletedHook = { chatId ->
                            artifactReceiptRepository.onChatDeleted(chatId)
                            artifactIndex.onChatDeleted(chatId)
                        },
                    )
                    val runRepo = EngineRunRepository(db, linkStore)
                    val runJournal = com.kiyori.data.engines.RunJournal(runRepo, linkStore)
                    val settlementCoordinator = com.kiyori.platform.services.core.RunSettlementCoordinator(runJournal)
                    val deliveryCoordinator = com.kiyori.data.engines.RunDeliveryCoordinator(db)
                    val deliveryRecovery = com.kiyori.data.engines.DeliveryRecovery(
                        database = db,
                        runJournal = runJournal,
                        deliveryCoordinator = deliveryCoordinator,
                    )
                    val submitCoordinator = com.kiyori.platform.services.core.ConversationSubmitCoordinator()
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
                    lateinit var quotaRepository: com.kiyori.data.engines.CodexQuotaRepository
                    var assemblyRef: EngineAssembly? = null
                    val tools = ConversationTools(
                        context = appCtx,
                        broker = broker,
                        grants = grantStore,
                        patchProposals = patchRepo,
                        connection = { bindingRepo.codexPreset.value },
                        antigravityConnection = { bindingRepo.antigravityPreset.value },
                        authorized = { funding ->
                            when (funding) {
                                is FundingRef.HostAccount -> directory.antigravityOwner.overview.value.let { account ->
                                    funding.runtime == RuntimeId.ACP_ANTIGRAVITY && account.hasValidSessionIdentity &&
                                        account.registrationId == funding.registration.value && account.grantEpoch == funding.grantEpoch
                                }
                                is FundingRef.ChatGptPlan -> directory.chatGpt.value.registrations.any {
                                    it.connectionId == funding.registration && it.grantEpoch == funding.grantEpoch && it.hasInferenceGrant
                                }
                                is FundingRef.CodexManaged ->
                                    managedOwner.isPartitionAuthorized(funding.partitionId, funding.grantEpoch)
                                else -> false
                            }
                        },
                        workspaceRootRepository = workspaceRootRepository,
                        workspaceAccessResolver = workspaceAccessResolver,
                        artifactIndex = artifactIndex,
                        artifactTransferService = artifactTransferService,
                        terminalSessionBroker = terminalSessionBroker,
                    )
                    codexAdapter = CodexEngineAdapter(
                        runtimeConnector = connector,
                        chatGptOwner = directory.chatGptOwner,
                        toolHandler = tools,
                        proxyRelayFactory = { HostCodexProxyRelay(appCtx) },
                        managedRelayFactory = managedRelayFactory,
                        sessionArbiter = sessionArbiter,
                        restoreGenerationProvider = { linkStore.currentRestoreGeneration() },
                        onSparseQuotaPush = { lease, source, sparse ->
                            quotaRepository.onPushAsync(lease, source, sparse)
                        },
                        onSessionLeaseClosed = { sessionInstanceId ->
                            quotaRepository.invalidateSessionLease(sessionInstanceId)
                        },
                    )
                    quotaRepository = com.kiyori.data.engines.CodexQuotaRepository(
                        store = quotaStore,
                        isAuthorized = { source, key ->
                            key.restoreGeneration == linkStore.currentRestoreGeneration() &&
                                when (val f = source.funding) {
                                    is FundingRef.ChatGptPlan -> directory.chatGpt.value.registrations.any {
                                        it.connectionId == f.registration &&
                                            it.grantEpoch == f.grantEpoch &&
                                            it.hasInferenceGrant
                                    }
                                    is FundingRef.CodexManaged ->
                                        managedOwner.isPartitionAuthorized(f.partitionId, f.grantEpoch)
                                    else -> false
                                }
                        },
                        readFromSource = { source, _ ->
                            codexAdapter.readQuotaResponseForSource(source)
                        },
                        isRuntimeBusy = {
                            assemblyRef?.externalTurnRunner?.activityByChat?.value?.values?.any {
                                it.engineId == EngineId.CODEX.value && !it.phase.isTerminal
                            } == true
                        },
                    )
                    managedOwner = com.kiyori.integration.ai.accounts.CodexManagedConnectionOwner(
                        isRuntimeBusy = {
                            assemblyRef?.externalTurnRunner?.activityByChat?.value?.values?.any {
                                it.engineId == EngineId.CODEX.value && !it.phase.isTerminal
                            } == true
                        },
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
                            val activeRec = managedOwner.overview.value.directory.find(partitionId)?.takeIf { it.authorized }
                            val epoch = activeRec?.grantEpoch ?: error("CODEX_MANAGED_SIGN_IN_REQUIRED")
                            codexAdapter.listRuntimeModelCatalogWithCompleteness(
                                funding = FundingRef.CodexManaged(partitionId, epoch, "Codex"),
                                managedLoginId = partitionId,
                            ).getOrThrow()
                        },
                        fetchRateLimits = { partitionId ->
                            val activeRec = managedOwner.overview.value.directory.find(partitionId)?.takeIf { it.authorized }
                            val epoch = activeRec?.grantEpoch?.takeIf { it > 0L } ?: return@CodexManagedConnectionOwner null
                            val source = com.kiyori.capability.engines.CodexSource.resolve(
                                FundingRef.CodexManaged(partitionId, epoch, activeRec.displayLabel),
                            )
                            val key = source.toQuotaKey(linkStore.currentRestoreGeneration())
                            quotaRepository.refresh(source, key, com.kiyori.data.engines.QuotaRefreshReason.ACCOUNT_CHECK)
                            val state = quotaRepository.currentState(key) as? com.kiyori.data.engines.QuotaUiState.Available
                            state?.data?.let { v ->
                                com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot(
                                    limitId = v.primaryLimitId,
                                    primary = v.primary?.let { com.kiyori.runtime.engines.codex.CodexRateLimitWindow(it.usedPercent, it.windowDurationMins, it.resetsAtEpochSeconds) },
                                    secondary = v.secondary?.let { com.kiyori.runtime.engines.codex.CodexRateLimitWindow(it.usedPercent, it.windowDurationMins, it.resetsAtEpochSeconds) },
                                    creditsBalance = v.creditsBalance,
                                    observedAtMillis = v.observedAtWallMillis,
                                    ordinaryUsageAllowed = v.ordinaryUsageAllowed,
                                    bucketsByLimitId = v.bucketsByLimitId.mapValues { (_, b) ->
                                        com.kiyori.runtime.engines.codex.CodexRateLimitBucket(
                                            limitId = b.limitId,
                                            primary = b.primary?.let { com.kiyori.runtime.engines.codex.CodexRateLimitWindow(it.usedPercent, it.windowDurationMins, it.resetsAtEpochSeconds) },
                                            secondary = b.secondary?.let { com.kiyori.runtime.engines.codex.CodexRateLimitWindow(it.usedPercent, it.windowDurationMins, it.resetsAtEpochSeconds) },
                                            ordinaryUsageAllowed = b.ordinaryUsageAllowed,
                                        )
                                    },
                                    planType = v.planType,
                                    creditsUnlimited = v.creditsUnlimited,
                                )
                            }
                        },
                        onPartitionRevoked = { partitionId, _ ->
                            bindingRepo.revokeManagedPreset(partitionId)
                            quotaRepository.revoke(
                                com.kiyori.data.engines.QuotaRevokeScope.ByAccountRef(
                                    fundingKind = "codex_managed",
                                    opaqueAccountRef = partitionId,
                                ),
                            )
                        },
                        onPartitionActivated = { partitionId, _ ->
                            quotaRepository.allowNewEpoch("codex_managed", partitionId)
                        },
                    )
                    val compactionCoordinator = CodexCompactionCoordinator()
                    val dshClient = DshSessionClient(transportProvider = { directory.deepSeekBridge.sessionTransport() })
                    directory.antigravityOwner.onIdentityRevoked = { regId ->
                        linkStore.invalidateLinksForRegistration(regId)
                    }
                    val antigravityAdapter = com.kiyori.runtime.engines.acp.AntigravityEngineAdapter(
                        accountOwner = directory.antigravityOwner,
                        toolHandler = tools,
                        saveImage = { chatId, input, length ->
                            tools.images.importVerifiedStream(chatId, input, length)?.file?.absolutePath
                        },
                        clientVersion = com.ai.assistance.operit.BuildConfig.VERSION_NAME,
                    )
                    val registry = TrustedEngineRegistry().apply {
                        register(BuiltInKiyoriEngineAdapter())
                        register(codexAdapter)
                        register(DeepSeekHarnessAdapter(sessionClient = dshClient))
                        register(antigravityAdapter)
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
                        settlementCoordinator = settlementCoordinator,
                        artifactIndex = artifactIndex,
                        deliveryCoordinator = deliveryCoordinator,
                        sessionArbiter = sessionArbiter,
                        onArtifactPersisted = { receipt, msgTs, varIdx ->
                            artifactReceiptRepository.recordReceipt(
                                receipt = receipt,
                                messageTimestamp = msgTs,
                                variantIndex = varIdx,
                                actionKey = receipt.callId.ifBlank { receipt.receiptId },
                            )
                        },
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
                        onEngineAuditEvent = { engineId, chatId, category, summary, detail, terminalState ->
                            runCatching {
                                val profile = com.kiyori.capability.engines.RuntimeProfiles.forEngine(engineId)
                                val payloads = detail?.takeIf { it.isNotBlank() }?.let {
                                    listOf(
                                        ConversationAuditPayloadInput(
                                            label = profile.auditPayloadLabel,
                                            role = "detail",
                                            bytes = it.toByteArray(Charsets.UTF_8),
                                            mediaType = "text/plain",
                                            encoding = "utf-8",
                                            isText = true,
                                        ),
                                    )
                                }.orEmpty()
                                val isTurnTerminal = category.equals("PROVIDER", ignoreCase = true) && !terminalState.isNullOrBlank()
                                auditRepo.appendEvent(
                                    ConversationAuditEventRequest(
                                        chatId = chatId,
                                        category = category,
                                        eventType = "${profile.auditEventPrefix}_${category.uppercase()}",
                                        actor = profile.auditActor,
                                        summary = summary.take(240),
                                        terminalState = terminalState,
                                        completeness = if (isTurnTerminal) {
                                            com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus.COMPLETE
                                        } else {
                                            com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus.IN_PROGRESS
                                        },
                                        payloads = payloads,
                                    ),
                                )
                            }
                        },
                        onTurnSettled = { chatId, _, status ->
                            runCatching {
                                val reason = when (status) {
                                    com.kiyori.capability.engines.EngineTerminalStatus.COMPLETED -> "TURN_COMPLETED"
                                    com.kiyori.capability.engines.EngineTerminalStatus.INTERRUPTED -> "TURN_INTERRUPTED"
                                    com.kiyori.capability.engines.EngineTerminalStatus.FAILED -> "TURN_FAILED"
                                    else -> "TURN_SETTLED"
                                }
                                auditRepo.seal(chatId, reason = reason)
                            }
                        },
                        saveGeneratedImage = { chatId, rawBase64 ->
                            tools.images.saveBase64Image(chatId, rawBase64)?.absolutePath
                        },
                    )
                    // S16: Bridge ConversationTools verified file receipts into BOTH persistent
                    // Room+encrypted storage (anchored to assistant messageTimestamp) AND live activity!
                    val backgroundScope = kotlinx.coroutines.CoroutineScope(
                        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
                    )
                    // F11: Recover terminal runs whose Room delivery was interrupted before completion.
                    backgroundScope.launch {
                        runCatching { deliveryRecovery.recoverPendingTerminalDeliveries() }
                    }
                    // S01: Revoke ChatGPT Plan quota slots immediately when a registration is logged out,
                    // revoked, or rotated to a new grantEpoch.
                    backgroundScope.launch {
                        var lastAuthorizedEpochs = emptyMap<String, Long>()
                        directory.chatGpt.collect { overview ->
                            val currentAuthorized = overview.registrations
                                .filter { it.hasInferenceGrant }
                                .associate { it.connectionId.value to it.grantEpoch }
                            for ((connId, oldEpoch) in lastAuthorizedEpochs) {
                                val newEpoch = currentAuthorized[connId]
                                if (newEpoch == null || newEpoch != oldEpoch) {
                                    quotaRepository.revoke(
                                        com.kiyori.data.engines.QuotaRevokeScope.ByAccountRef(
                                            fundingKind = "chatgpt_plan",
                                            opaqueAccountRef = connId,
                                        ),
                                    )
                                    if (newEpoch != null) {
                                        quotaRepository.allowNewEpoch("chatgpt_plan", connId)
                                    }
                                }
                            }
                            for ((connId, _) in currentAuthorized) {
                                if (connId !in lastAuthorizedEpochs) {
                                    quotaRepository.allowNewEpoch("chatgpt_plan", connId)
                                }
                            }
                            lastAuthorizedEpochs = currentAuthorized
                        }
                    }
                    tools.onArtifactCommitted = { receipt ->
                        runner.recordCommittedArtifact(receipt)
                        val msgTs = runner.activeAssistantMessageTimestamp(receipt.chatId)
                        val varIdx = runner.activeAssistantVariantIndex(receipt.chatId)
                        backgroundScope.launch {
                            val runEntity = runRepo.getRun(receipt.runId)
                            val resolvedMsgTs = msgTs ?: runEntity?.messageTimestamp
                            val resolvedVarIdx = if (msgTs != null) varIdx else (runEntity?.variantIndex ?: 0)
                            artifactReceiptRepository.recordReceipt(
                                receipt = receipt,
                                messageTimestamp = resolvedMsgTs,
                                variantIndex = resolvedVarIdx,
                                actionKey = receipt.callId.ifBlank { receipt.receiptId },
                            )
                        }
                    }
                    EngineAssembly(
                        appContext = appCtx,
                        connectionDirectory = directory,
                        registry = registry,
                        localLinkStore = linkStore,
                        encryptedQuotaStore = quotaStore,
                        quotaRepository = quotaRepository,
                        bindingRepository = bindingRepo,
                        runRepository = runRepo,
                        runJournal = runJournal,
                        settlementCoordinator = settlementCoordinator,
                        deliveryCoordinator = deliveryCoordinator,
                        deliveryRecovery = deliveryRecovery,
                        workspaceRootRepository = workspaceRootRepository,
                        workspaceAccessResolver = workspaceAccessResolver,
                        artifactIndex = artifactIndex,
                        artifactTransferService = artifactTransferService,
                        terminalSessionBroker = terminalSessionBroker,
                        sessionArbiter = sessionArbiter,
                        artifactReceiptRepository = artifactReceiptRepository,
                        submitCoordinator = submitCoordinator,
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
