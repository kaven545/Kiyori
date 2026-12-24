package com.kiyori.ui.engines

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.BindingLinkClassification
import com.kiyori.capability.engines.BindingSourceClassifier
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ExecutionKind
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.SelectionStamp
import com.kiyori.data.engines.EngineBindingEntity
import com.kiyori.data.engines.ResolvedChatBinding
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.LocalBindingLink
import com.kiyori.platform.services.core.CodexComposerSelection
import com.kiyori.platform.services.core.ExternalEngineComposerSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalConversationExecution = staticCompositionLocalOf<ConversationExecution?> { null }

/**
 * Pure deterministic result of restoring a conversation's execution choice from its Room binding,
 * encrypted device link, saved per-chat draft choice, and runtime defaults (S03 / S04 / S08).
 */
internal sealed interface RestoredConversationChoice {
    data class Resolved(
        val choice: DefaultEnginePreference,
        val executionKind: ExecutionKind,
    ) : RestoredConversationChoice

    data class Quarantined(
        val fallbackDisplayChoice: DefaultEnginePreference,
        val code: String,
        val userFacingReason: String,
    ) : RestoredConversationChoice
}

/**
 * Pure restoration function shared by UI composition and unit tests.
 *
 * Guarantees:
 * - `KIYORI + chatgpt_plan` restores cleanly with link's registration, grantEpoch, actualModelId,
 *   and effortId, NEVER inheriting Codex tools/speed/managed fields and NEVER throwing `UNKNOWN_BOUND_ENGINE`.
 * - `KIYORI + existing_config` restores valid legacy bindings cleanly.
 * - `CODEX + codex_managed` preserves the real positive `link.grantEpoch` (never nulls it out or
 *   guesses `1L`), and compares BOTH `managedLoginId` and `grantEpoch` against saved choices.
 * - Legacy hybrid `chatgpt_plan` bindings carrying a non-null `managedLoginId`, missing epochs,
 *   corrupted links, or unknown engines are quarantined cleanly with history preserved.
 */
internal fun restoreConversationChoice(
    binding: EngineBindingEntity?,
    link: LocalBindingLink?,
    corrupted: Boolean,
    saved: DefaultEnginePreference?,
    defaults: DefaultEnginePreference,
    activeManagedPartitionId: String? = null,
    activeManagedDisplayLabel: String? = null,
): RestoredConversationChoice {
    if (binding == null) {
        val draftChoice = saved ?: defaults.copy(
            engineId = EngineId.KIYORI.value,
            fundingKind = "existing_config",
            registrationId = null,
            grantEpoch = null,
            managedLoginId = null,
            managedIdentity = null,
            modelId = null,
            effortId = null,
            revision = 0,
            parentChatId = null,
            hostGrantId = null,
        )
        val kind = resolveExecutionKind(draftChoice.engineId, draftChoice.fundingKind)
        return RestoredConversationChoice.Resolved(draftChoice, kind)
    }

    if (link == null || corrupted) {
        return RestoredConversationChoice.Quarantined(
            fallbackDisplayChoice = DefaultEnginePreference(
                engineId = binding.engineId,
                fundingKind = binding.fundingKind,
                modelId = binding.modelLabel,
            ),
            code = "BINDING_CORRUPTED",
            userFacingReason = "这条对话的绑定记录不完整，请核对连接或新建对话。",
        )
    }

    val classification = BindingSourceClassifier.classify(
        entityEngineId = binding.engineId,
        entityFundingKind = binding.fundingKind,
        linkEngineId = link.engineId,
        linkFundingKind = link.fundingKind,
        registrationId = link.registrationId,
        managedLoginId = link.managedLoginId,
        grantEpoch = link.grantEpoch,
        configId = link.configId,
        committed = link.committed,
        corrupted = false,
    )

    return when (classification) {
        is BindingLinkClassification.Quarantined -> RestoredConversationChoice.Quarantined(
            fallbackDisplayChoice = DefaultEnginePreference(
                engineId = binding.engineId,
                fundingKind = binding.fundingKind,
                modelId = link.actualModelId.ifBlank { binding.modelLabel },
                effortId = link.effortId,
            ),
            code = classification.code,
            userFacingReason = classification.userFacingReason,
        )

        is BindingLinkClassification.Valid -> {
            val base = when (val funding = classification.funding) {
                is FundingRef.ExistingConfig -> DefaultEnginePreference(
                    engineId = EngineId.KIYORI.value,
                    fundingKind = "existing_config",
                    configId = funding.configId,
                    modelId = link.actualModelId.takeIf { it.isNotBlank() },
                    effortId = link.effortId,
                    revision = 0,
                )

                is FundingRef.ChatGptPlan -> {
                    if (classification.executionKind == ExecutionKind.BUILTIN_PLAN) {
                        // BuiltInPlan stays strictly native Kiyori: never inherit Codex tools/speed/managed fields.
                        DefaultEnginePreference(
                            engineId = EngineId.KIYORI.value,
                            fundingKind = "chatgpt_plan",
                            registrationId = funding.registration.value,
                            grantEpoch = funding.grantEpoch,
                            configId = null,
                            modelId = link.actualModelId,
                            effortId = link.effortId,
                            managedLoginId = null,
                            managedIdentity = null,
                            firstChatGptPlanConfirmed = true,
                            tools = emptySet(),
                            toolsExplicitlyConfigured = true,
                            revision = 0,
                        )
                    } else {
                        defaults.copy(
                            engineId = EngineId.CODEX.value,
                            fundingKind = "chatgpt_plan",
                            registrationId = funding.registration.value,
                            configId = null,
                            modelId = link.actualModelId,
                            effortId = link.effortId,
                            grantEpoch = funding.grantEpoch,
                            managedLoginId = null,
                            managedIdentity = null,
                            firstChatGptPlanConfirmed = true,
                            revision = 0,
                            parentChatId = null,
                            hostGrantId = null,
                        )
                    }
                }

                is FundingRef.CodexManaged -> {
                    val partition = classification.normalizedManagedLoginId ?: funding.partitionId
                    val identity = defaults.managedIdentity?.takeIf {
                        partition == defaults.managedLoginId
                    } ?: activeManagedDisplayLabel?.takeIf {
                        partition == activeManagedPartitionId
                    }
                    defaults.copy(
                        engineId = EngineId.CODEX.value,
                        fundingKind = "codex_managed",
                        registrationId = null,
                        configId = null,
                        modelId = link.actualModelId,
                        effortId = link.effortId,
                        // S08: Preserve authoritative grantEpoch from the persisted local link; never null or guess 1L.
                        grantEpoch = funding.grantEpoch,
                        managedLoginId = partition,
                        managedIdentity = identity,
                        firstChatGptPlanConfirmed = true,
                        revision = 0,
                        parentChatId = null,
                        hostGrantId = null,
                    )
                }

                is FundingRef.HostAccount -> DefaultEnginePreference(
                    engineId = when (funding.runtime) {
                        RuntimeId.ACP_ANTIGRAVITY -> EngineId.ANTIGRAVITY.value
                        else -> EngineId.DEEPSEEK_HARNESS.value
                    },
                    fundingKind = "host_account",
                    registrationId = funding.registration.value,
                    modelId = link.actualModelId,
                    effortId = link.effortId,
                    grantEpoch = funding.grantEpoch,
                    firstChatGptPlanConfirmed = true,
                    tools = emptySet(),
                    toolsExplicitlyConfigured = true,
                    revision = 0,
                )
            }

            if (saved == null) {
                RestoredConversationChoice.Resolved(base, classification.executionKind)
            } else {
                val sameIdentity = saved.engineId == base.engineId &&
                    saved.fundingKind == base.fundingKind &&
                    when (base.fundingKind) {
                        "codex_managed" ->
                            saved.managedLoginId == base.managedLoginId &&
                                saved.grantEpoch == base.grantEpoch
                        "existing_config" ->
                            saved.configId == base.configId
                        else ->
                            saved.registrationId == base.registrationId &&
                                saved.grantEpoch == base.grantEpoch
                    }
                if (sameIdentity) {
                    RestoredConversationChoice.Resolved(saved, classification.executionKind)
                } else {
                    RestoredConversationChoice.Quarantined(
                        fallbackDisplayChoice = base,
                        code = "SAVED_CHOICE_IDENTITY_CONFLICT",
                        userFacingReason = "这条对话的本地选择与原绑定来源不一致，请核对连接或新建对话。",
                    )
                }
            }
        }
    }
}

internal fun resolveExecutionKind(engineId: String, fundingKind: String): ExecutionKind = when (engineId) {
    EngineId.KIYORI.value -> when (fundingKind) {
        "chatgpt_plan" -> ExecutionKind.BUILTIN_PLAN
        "existing_config" -> ExecutionKind.BUILTIN_EXISTING
        else -> ExecutionKind.UNKNOWN
    }
    EngineId.CODEX.value -> ExecutionKind.HOSTED_CODEX
    EngineId.DEEPSEEK_HARNESS.value -> ExecutionKind.HOSTED_DSH
    EngineId.ANTIGRAVITY.value -> if (fundingKind == "host_account") ExecutionKind.HOSTED_ACP else ExecutionKind.UNKNOWN
    else -> ExecutionKind.UNKNOWN
}

internal enum class ConversationEditBlockReason {
    NONE,
    RESTORING,
    SAVING,
    RUNNING,
    PENDING_QUEUE,
    QUARANTINED,
    BUSY,
}

internal class ConversationExecution(
    val chatId: String,
    val choice: DefaultEnginePreference,
    val bound: Boolean,
    val bindingId: BindingId? = null,
    val bindingRevision: Long = 0L,
    val history: Boolean,
    val locked: Boolean,
    val editable: Boolean,
    val ready: Boolean,
    val workspace: String? = null,
    val messages: List<com.ai.assistance.operit.data.model.ChatMessage> = emptyList(),
    val branch: ((DefaultEnginePreference, String) -> Unit)? = null,
    val navigate: ((String) -> Unit)? = null,
    val titles: Map<String, String> = emptyMap(),
    val quarantinedCode: String? = null,
    val quarantinedReason: String? = null,
    val actualModelId: String? = null,
    val editBlockReason: ConversationEditBlockReason = if (editable) ConversationEditBlockReason.NONE else ConversationEditBlockReason.BUSY,
    val pendingQueueCount: Int = 0,
    /** Mutates ONLY the current conversation's next-turn choice. Defaults are edited exclusively in Settings. */
    val applyChoice: (DefaultEnginePreference, () -> Unit) -> Unit,
) {
    fun editBlockMessage(): String? = when (editBlockReason) {
        ConversationEditBlockReason.NONE -> null
        ConversationEditBlockReason.RESTORING -> "正在恢复本对话的选择，请稍候"
        ConversationEditBlockReason.SAVING -> "正在保存当前选择，请稍候"
        ConversationEditBlockReason.RUNNING -> "当前任务结束后可切换，可先浏览模型"
        ConversationEditBlockReason.PENDING_QUEUE -> "还有 ${pendingQueueCount.coerceAtLeast(1)} 条待发送消息 · 可浏览模型，队列结束后再切换"
        ConversationEditBlockReason.QUARANTINED -> quarantinedReason ?: "当前对话绑定异常，请核对连接或新建分支"
        ConversationEditBlockReason.BUSY -> "暂时无法修改，请等待当前操作结束"
    }

    val executionKind: ExecutionKind
        get() = resolveExecutionKind(choice.engineId, choice.fundingKind)

    val isQuarantined: Boolean
        get() = quarantinedCode != null

    /** True if the stored engineId is not one of the known supported runtimes (never silently downgrade to Kiyori). */
    val unknownEngine: Boolean
        get() = choice.engineId !in KNOWN_ENGINE_IDS || executionKind == ExecutionKind.UNKNOWN

    val engineId: EngineId
        get() = when (choice.engineId) {
            EngineId.CODEX.value -> EngineId.CODEX
            EngineId.DEEPSEEK_HARNESS.value -> EngineId.DEEPSEEK_HARNESS
            EngineId.ANTIGRAVITY.value -> EngineId.ANTIGRAVITY
            EngineId.KIYORI.value -> EngineId.KIYORI
            else -> EngineId(choice.engineId)
        }

    val isKiyori: Boolean get() = engineId == EngineId.KIYORI
    val isCodex: Boolean get() = engineId == EngineId.CODEX
    val isDsh: Boolean get() = engineId == EngineId.DEEPSEEK_HARNESS
    val isAntigravity: Boolean get() = engineId == EngineId.ANTIGRAVITY
    val isBuiltInPlan: Boolean get() = executionKind == ExecutionKind.BUILTIN_PLAN

    /** True when the conversation already has a persisted binding (may be BuiltInPlan or Hosted!). */
    val hasBinding: Boolean get() = bound

    /**
     * S03: True ONLY when turns execute via an external hosted runner (Codex / DSH / ACP),
     * NEVER true for native `KIYORI + chatgpt_plan` (`BuiltInPlan`) even after binding!
     */
    val usesHostedRunner: Boolean get() = executionKind.usesHostedRunner

    /** True when the conversation bills against a connected account model (ChatGPT Plan, Codex Official, or DSH Host). */
    val usesAccountModel: Boolean
        get() = choice.fundingKind in ACCOUNT_FUNDING_KINDS

    /** True when composer submission must freeze engine/account selection state. */
    val requiresFrozenSelection: Boolean get() = usesHostedRunner || usesAccountModel || hasBinding

    /** Back-compat alias representing hosted external runtime execution (distinct from Kiyori + BuiltInPlan!). */
    val external: Boolean get() = usesHostedRunner

    val engineDisplayName: String
        get() = when (engineId) {
            EngineId.CODEX -> "Codex"
            EngineId.DEEPSEEK_HARNESS -> "DeepSeek Harness"
            EngineId.ANTIGRAVITY -> "Antigravity"
            EngineId.KIYORI -> "Kiyori"
            else -> choice.engineId
        }

    val label: String?
        get() = when {
            usesHostedRunner -> composerModelLabel(
                engine = engineId,
                title = engineDisplayName,
                model = choice.modelId,
                effort = choice.effortId,
                serviceTier = if (isCodex) choice.serviceTier else null,
            )
            isBuiltInPlan && !choice.modelId.isNullOrBlank() ->
                composerModelLabel(
                    engine = EngineId.KIYORI,
                    title = "Kiyori",
                    model = choice.modelId,
                    effort = choice.effortId,
                    serviceTier = null,
                )
            else -> null
        }

    val mapping: FunctionConfigMapping?
        get() = if (choice.fundingKind == "existing_config") {
            choice.configId?.let { FunctionConfigMapping(it, choice.modelIndex) }
        } else {
            null
        }

    val selection: CodexComposerSelection?
        get() {
            if (!isCodex || choice.fundingKind != "chatgpt_plan") return null
            val model = choice.modelId?.takeIf { it.isNotBlank() } ?: return null
            val regId = choice.registrationId?.takeIf { it.isNotBlank() } ?: return null
            val epoch = choice.grantEpoch?.takeIf { it > 0L } ?: return null
            return CodexComposerSelection(
                funding = FundingRef.ChatGptPlan(ConnectionId(regId), epoch, "ChatGPT"),
                modelId = model,
                effortId = choice.effortId,
            )
        }

    val externalSelection: ExternalEngineComposerSelection?
        get() = when (engineId) {
            EngineId.CODEX -> {
                val model = choice.modelId?.takeIf { it.isNotBlank() } ?: return null
                val epoch = choice.grantEpoch?.takeIf { it > 0L } ?: return null
                val funding: FundingRef = when (choice.fundingKind) {
                    "codex_managed" -> {
                        val loginId = choice.managedLoginId?.takeIf { it.isNotBlank() } ?: return null
                        FundingRef.CodexManaged(
                            partitionId = loginId,
                            grantEpoch = epoch,
                            workspaceAlias = choice.managedIdentity ?: "Codex 官方登录",
                        )
                    }
                    "chatgpt_plan" -> {
                        val regId = choice.registrationId?.takeIf { it.isNotBlank() } ?: return null
                        FundingRef.ChatGptPlan(ConnectionId(regId), epoch, "ChatGPT")
                    }
                    else -> return null
                }
                ExternalEngineComposerSelection(EngineId.CODEX, funding, model, choice.effortId)
            }
            EngineId.DEEPSEEK_HARNESS -> {
                val regId = choice.registrationId?.takeIf { it.isNotBlank() } ?: return null
                val epoch = choice.grantEpoch?.takeIf { it > 0L } ?: return null
                val model = choice.modelId?.takeIf { it.isNotBlank() } ?: return null
                ExternalEngineComposerSelection(
                    engineId = EngineId.DEEPSEEK_HARNESS,
                    funding = FundingRef.HostAccount(RuntimeId.LOCAL_DSH_HOST, ConnectionId(regId), epoch, "DeepSeek Harness"),
                    modelId = model,
                    effortId = null,
                )
            }
            EngineId.ANTIGRAVITY -> {
                val regId = choice.registrationId?.takeIf { it.isNotBlank() } ?: return null
                val epoch = choice.grantEpoch?.takeIf { it > 0L } ?: return null
                val model = choice.modelId?.takeIf { it.isNotBlank() } ?: return null
                ExternalEngineComposerSelection(
                    engineId = EngineId.ANTIGRAVITY,
                    funding = FundingRef.HostAccount(RuntimeId.ACP_ANTIGRAVITY, ConnectionId(regId), epoch, "Antigravity"),
                    modelId = model,
                    effortId = choice.effortId,
                )
            }
            else -> null
        }

    val selectionStamp: SelectionStamp?
        get() = bindingId?.let { bid ->
            SelectionStamp(
                bindingId = bid,
                revision = bindingRevision,
                engineId = engineId,
                fundingKind = choice.fundingKind,
                modelId = choice.modelId.orEmpty(),
                choiceRevision = choice.revision,
                grantEpoch = choice.grantEpoch,
            )
        }

    /**
     * Selects a Kiyori native API/local model:
     * - Blank/new conversation or current Kiyori standard conversation: applies in-place.
     * - Already-bound or existing-history external runtime conversation (or legacy ChatGPT plan):
     *   automatically creates a fresh Kiyori conversation while preserving the original conversation.
     */
    fun native(id: String, index: Int, name: String, close: () -> Unit) {
        val next = DefaultEnginePreference(
            engineId = EngineId.KIYORI.value,
            fundingKind = "existing_config",
            configId = id,
            modelIndex = index,
            modelId = name,
        )
        val crossRuntimeWithHistory = (!isKiyori || isBuiltInPlan) && (bound || history)
        if (crossRuntimeWithHistory && branch != null) {
            branch.invoke(next, "")
            close()
        } else {
            applyChoice(next, close)
        }
    }

    /**
     * Unified one-tap commit rule for selecting a model on any runtime:
     * - Blank conversation: directly binds/applies the chosen runtime & model in-place.
     * - Existing conversation on the SAME runtime & account identity: switches model in-place.
     * - Existing conversation on a DIFFERENT runtime or account identity: automatically opens a new
     *   conversation on that runtime/model while preserving the original conversation (even if the
     *   original conversation is currently busy running).
     */
    fun commitModelSelection(
        candidate: DefaultEnginePreference,
        sameRuntimeIdentity: Boolean,
        close: () -> Unit,
    ) {
        val normalized = candidate.copy(firstChatGptPlanConfirmed = true)
        val requiresNewConversation = !sameRuntimeIdentity && (bound || history)
        if (requiresNewConversation && branch != null) {
            branch.invoke(normalized, "")
            close()
        } else {
            applyChoice(normalized, close)
        }
    }

    companion object {
        private val KNOWN_ENGINE_IDS = setOf(
            EngineId.KIYORI.value,
            EngineId.CODEX.value,
            EngineId.DEEPSEEK_HARNESS.value,
            EngineId.ANTIGRAVITY.value,
        )
        private val ACCOUNT_FUNDING_KINDS = setOf(
            "chatgpt_plan",
            "codex_managed",
            "host_account",
        )
    }
}

@Composable
internal fun rememberConversationExecution(
    chatId: String?,
    binding: EngineBindingEntity?,
    history: Boolean,
    locked: Boolean,
    editable: Boolean,
    workspace: String?,
    messages: List<com.ai.assistance.operit.data.model.ChatMessage>,
    branch: (DefaultEnginePreference, String) -> Unit,
    navigate: (String) -> Unit,
    titles: Map<String, String>,
    isRunning: Boolean = false,
    pendingQueueCount: Int = 0,
): ConversationExecution? {
    val id = chatId?.takeIf(String::isNotBlank) ?: return null
    return key(id, binding?.revision) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val assembly = remember(context) { EngineAssembly.getInstance(context) }
        val observedChoice by remember(assembly, id) {
            assembly.bindingRepository.observeChoice(id)
        }.collectAsStateWithLifecycle(initialValue = null)

        var resolvedChoice by remember { mutableStateOf<DefaultEnginePreference?>(null) }
        var resolvedActualModelId by remember { mutableStateOf<String?>(null) }
        var saving by remember { mutableStateOf(false) }
        var quarantinedCode by remember { mutableStateOf<String?>(null) }
        var quarantinedReason by remember { mutableStateOf<String?>(null) }
        val currentEditable by rememberUpdatedState(editable)

        LaunchedEffect(id, binding, observedChoice) {
            try {
                val result = withContext(Dispatchers.IO) {
                    val codexDefaults = assembly.bindingRepository.codexPreset.value
                    val saved = observedChoice ?: runCatching { assembly.localLinkStore.choice(id) }.getOrNull()
                    val record: ResolvedChatBinding? = assembly.bindingRepository.getResolvedBinding(id)
                    val activeManaged = assembly.managedCodexOwner.overview.value.directory
                        .find(record?.localLink?.managedLoginId)?.takeIf { it.authorized }
                    val restored = restoreConversationChoice(
                        binding = record?.entity,
                        link = record?.localLink,
                        corrupted = record?.corrupted == true,
                        saved = saved,
                        defaults = codexDefaults,
                        activeManagedPartitionId = activeManaged?.partitionId,
                        activeManagedDisplayLabel = activeManaged?.displayLabel,
                    )
                    restored to record?.localLink?.actualModelId
                }
                resolvedActualModelId = result.second
                when (val restored = result.first) {
                    is RestoredConversationChoice.Resolved -> {
                        resolvedChoice = restored.choice
                        quarantinedCode = null
                        quarantinedReason = null
                    }
                    is RestoredConversationChoice.Quarantined -> {
                        resolvedChoice = restored.fallbackDisplayChoice
                        quarantinedCode = restored.code
                        quarantinedReason = restored.userFacingReason
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                quarantinedCode = "RESTORE_FAILED"
                quarantinedReason = context.getString(R.string.ex_bad_binding)
                Toast.makeText(context, R.string.ex_bad_binding, Toast.LENGTH_LONG).show()
            }
        }

        val failed = quarantinedCode != null
        val value = resolvedChoice ?: DefaultEnginePreference(
            engineId = binding?.engineId ?: EngineId.KIYORI.value,
            fundingKind = binding?.fundingKind ?: "existing_config",
            modelId = binding?.modelLabel,
        )
        val effectiveEditable = editable && !saving && resolvedChoice != null && !failed
        val blockReason = when {
            failed -> ConversationEditBlockReason.QUARANTINED
            resolvedChoice == null -> ConversationEditBlockReason.RESTORING
            saving -> ConversationEditBlockReason.SAVING
            pendingQueueCount > 0 -> ConversationEditBlockReason.PENDING_QUEUE
            isRunning -> ConversationEditBlockReason.RUNNING
            !editable -> ConversationEditBlockReason.BUSY
            else -> ConversationEditBlockReason.NONE
        }
        ConversationExecution(
            chatId = id,
            choice = value,
            bound = binding != null,
            bindingId = binding?.bindingId?.let(::BindingId),
            bindingRevision = binding?.revision ?: 0L,
            history = history,
            locked = locked,
            editable = effectiveEditable,
            ready = !saving && !failed && resolvedChoice != null &&
                resolveExecutionKind(value.engineId, value.fundingKind) != ExecutionKind.UNKNOWN,
            workspace = workspace,
            messages = messages,
            branch = branch,
            navigate = navigate,
            titles = titles,
            quarantinedCode = quarantinedCode,
            quarantinedReason = quarantinedReason,
            actualModelId = resolvedActualModelId ?: value.modelId,
            editBlockReason = blockReason,
            pendingQueueCount = pendingQueueCount,
        ) { next, done ->
            if (currentEditable && !saving && resolvedChoice != null && !failed) {
                saving = true
                scope.launch {
                    try {
                        resolvedChoice = withContext(Dispatchers.IO) {
                            val active = assembly.bindingRepository.getResolvedBinding(id)
                            check(active?.entity?.bindingId == binding?.bindingId)
                            if (next.fundingKind == "codex_managed") {
                                check(assembly.managedCodexOwner.isPartitionAuthorized(
                                    requireNotNull(next.managedLoginId), requireNotNull(next.grantEpoch),
                                ))
                            }
                            check(next.fundingKind != "chatgpt_plan" || active != null)
                            if (active != null) {
                                val sameIdentity = next.engineId == active.entity.engineId &&
                                    next.fundingKind == value.fundingKind &&
                                    when (value.fundingKind) {
                                        "codex_managed" ->
                                            next.managedLoginId == value.managedLoginId &&
                                                next.grantEpoch == value.grantEpoch
                                        "existing_config" ->
                                            true
                                        else ->
                                            next.registrationId == value.registrationId &&
                                                next.grantEpoch == value.grantEpoch
                                    }
                                check(sameIdentity)
                            }
                            if (next.engineId != EngineId.KIYORI.value) {
                                check(!locked && (!history || active != null))
                            }
                            val stored = assembly.bindingRepository.selectChoice(
                                chatId = id,
                                expectedRevision = value.revision,
                                next = next.copy(parentChatId = value.parentChatId),
                            )
                            if (value.hostGrantId != null && value.hostGrantId != next.hostGrantId) {
                                assembly.workspaceGrantStore.revokeGrant(value.hostGrantId)
                            }
                            if (value.permissionPreset != next.permissionPreset) {
                                assembly.tools.invalidatePendingForChat(id)
                            }
                            stored
                        }
                        done()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        Toast.makeText(context, R.string.ex_changed, Toast.LENGTH_LONG).show()
                    } finally {
                        saving = false
                    }
                }
            }
        }
    }
}

/** The engine remains explicit in the picker. Keep the compact composer focused on the model. */
internal fun composerModelLabel(
    engine: EngineId,
    title: String,
    model: String?,
    effort: String?,
    serviceTier: String? = null,
): String {
    val name = model?.trim()?.takeIf { it.isNotEmpty() } ?: return title
    val base = if ((engine == EngineId.CODEX || engine == EngineId.ANTIGRAVITY) && !effort.isNullOrBlank()) {
        "$name · $effort"
    } else {
        name
    }
    return if (engine == EngineId.CODEX && serviceTier == "fast") "$base · 快速" else base
}
