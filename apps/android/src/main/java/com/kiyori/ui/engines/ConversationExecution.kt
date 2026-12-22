package com.kiyori.ui.engines

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.SelectionStamp
import com.kiyori.data.engines.EngineBindingEntity
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.services.core.CodexComposerSelection
import com.kiyori.platform.services.core.ExternalEngineComposerSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalConversationExecution = staticCompositionLocalOf<ConversationExecution?> { null }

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
    /** Mutates ONLY the current conversation's next-turn choice. Defaults are edited exclusively in Settings. */
    val applyChoice: (DefaultEnginePreference, () -> Unit) -> Unit,
) {
    /** True if the stored engineId is not one of the known supported runtimes (never silently downgrade to Kiyori). */
    val unknownEngine: Boolean
        get() = choice.engineId !in KNOWN_ENGINE_IDS

    val engineId: EngineId
        get() = when (choice.engineId) {
            EngineId.CODEX.value -> EngineId.CODEX
            EngineId.DEEPSEEK_HARNESS.value -> EngineId.DEEPSEEK_HARNESS
            EngineId.KIYORI.value -> EngineId.KIYORI
            else -> EngineId(choice.engineId)
        }

    val isKiyori: Boolean get() = engineId == EngineId.KIYORI
    val isCodex: Boolean get() = engineId == EngineId.CODEX
    val isDsh: Boolean get() = engineId == EngineId.DEEPSEEK_HARNESS

    /** True when the conversation already has a persisted external engine binding. */
    val hasBinding: Boolean get() = bound

    /** True when turns execute via an external/hosted runner rather than Kiyori's built-in loop. */
    val usesHostedRunner: Boolean get() = bound || engineId != EngineId.KIYORI

    /** True when the conversation bills against a connected account model (ChatGPT Plan, Codex Official, or DSH Host). */
    val usesAccountModel: Boolean
        get() = choice.fundingKind in ACCOUNT_FUNDING_KINDS

    /** True when composer submission must freeze engine/account selection state. */
    val requiresFrozenSelection: Boolean get() = usesHostedRunner || usesAccountModel

    /** Back-compat alias representing hosted external runtime execution (distinct from Kiyori + BuiltInPlan!). */
    val external: Boolean get() = usesHostedRunner

    val engineDisplayName: String
        get() = when (engineId) {
            EngineId.CODEX -> "Codex"
            EngineId.DEEPSEEK_HARNESS -> "DeepSeek Harness"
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
            isKiyori && choice.fundingKind == "chatgpt_plan" && !choice.modelId.isNullOrBlank() ->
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
            if (!isCodex || choice.fundingKind == "codex_managed") return null
            val model = choice.modelId?.takeIf { it.isNotBlank() } ?: return null
            val regId = choice.registrationId?.takeIf { it.isNotBlank() } ?: return null
            val epoch = choice.grantEpoch ?: return null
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
                val funding: FundingRef = when (choice.fundingKind) {
                    "codex_managed" -> {
                        val loginId = choice.managedLoginId?.takeIf { it.isNotBlank() } ?: return null
                        FundingRef.CodexManaged(
                            partitionId = loginId,
                            grantEpoch = choice.grantEpoch ?: 1L,
                            workspaceAlias = choice.managedIdentity ?: "Codex 官方登录",
                        )
                    }
                    else -> {
                        val regId = choice.registrationId?.takeIf { it.isNotBlank() } ?: return null
                        val epoch = choice.grantEpoch ?: return null
                        FundingRef.ChatGptPlan(ConnectionId(regId), epoch, "ChatGPT")
                    }
                }
                ExternalEngineComposerSelection(EngineId.CODEX, funding, model, choice.effortId)
            }
            EngineId.DEEPSEEK_HARNESS -> {
                val regId = choice.registrationId?.takeIf { it.isNotBlank() } ?: return null
                val epoch = choice.grantEpoch ?: return null
                val model = choice.modelId?.takeIf { it.isNotBlank() } ?: return null
                ExternalEngineComposerSelection(
                    engineId = EngineId.DEEPSEEK_HARNESS,
                    funding = FundingRef.HostAccount(RuntimeId.LOCAL_DSH_HOST, ConnectionId(regId), epoch, "DeepSeek Harness"),
                    modelId = model,
                    effortId = null,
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

    fun native(id: String, index: Int, name: String, close: () -> Unit) {
        applyChoice(
            DefaultEnginePreference(
                engineId = EngineId.KIYORI.value,
                fundingKind = "existing_config",
                configId = id,
                modelIndex = index,
                modelId = name,
            ),
            close,
        )
    }

    companion object {
        private val KNOWN_ENGINE_IDS = setOf(
            EngineId.KIYORI.value,
            EngineId.CODEX.value,
            EngineId.DEEPSEEK_HARNESS.value,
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
        var saving by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        val currentEditable by rememberUpdatedState(editable)

        LaunchedEffect(id, binding, observedChoice) {
            try {
                resolvedChoice = withContext(Dispatchers.IO) {
                    val codexDefaults = assembly.bindingRepository.codexPreset.value
                    val saved = observedChoice ?: assembly.localLinkStore.choice(id)
                    val record = assembly.bindingRepository.getResolvedBinding(id)
                    if (record == null) {
                        return@withContext saved ?: codexDefaults.copy(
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
                    }
                    val link = requireNotNull(record.localLink)
                    check(!record.corrupted)
                    val boundEngineId = link.engineId
                    val base = when (boundEngineId) {
                        EngineId.CODEX.value -> {
                            val isManaged = link.fundingKind == "codex_managed" ||
                                (link.registrationId == null && link.managedLoginId != null)
                            codexDefaults.copy(
                                engineId = EngineId.CODEX.value,
                                fundingKind = if (isManaged) "codex_managed" else "chatgpt_plan",
                                registrationId = if (isManaged) null else requireNotNull(link.registrationId),
                                configId = null,
                                modelId = link.actualModelId,
                                effortId = link.effortId,
                                grantEpoch = if (isManaged) null else requireNotNull(link.grantEpoch),
                                managedLoginId = link.managedLoginId,
                                managedIdentity = codexDefaults.managedIdentity?.takeIf {
                                    link.managedLoginId != null && link.managedLoginId == codexDefaults.managedLoginId
                                } ?: assembly.managedCodexOwner.overview.value.takeIf {
                                    it.isConnected && it.active?.partitionId == link.managedLoginId
                                }?.active?.displayLabel,
                                firstChatGptPlanConfirmed = true,
                                revision = 0,
                                parentChatId = null,
                                hostGrantId = null,
                            )
                        }
                        EngineId.DEEPSEEK_HARNESS.value -> DefaultEnginePreference(
                            engineId = EngineId.DEEPSEEK_HARNESS.value,
                            fundingKind = "host_account",
                            registrationId = requireNotNull(link.registrationId),
                            modelId = link.actualModelId,
                            grantEpoch = requireNotNull(link.grantEpoch),
                            tools = emptySet(),
                            toolsExplicitlyConfigured = true,
                        )
                        else -> error("UNKNOWN_BOUND_ENGINE:$boundEngineId")
                    }
                    if (saved == null) base else {
                        val sameIdentity = saved.engineId == base.engineId &&
                            saved.fundingKind == base.fundingKind &&
                            if (base.fundingKind == "codex_managed") {
                                saved.managedLoginId == base.managedLoginId
                            } else {
                                saved.registrationId == base.registrationId && saved.grantEpoch == base.grantEpoch
                            }
                        check(sameIdentity)
                        saved
                    }
                }
                failed = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failed = true
                Toast.makeText(context, R.string.ex_bad_binding, Toast.LENGTH_LONG).show()
            }
        }

        val value = resolvedChoice ?: DefaultEnginePreference()
        ConversationExecution(
            chatId = id,
            choice = value,
            bound = binding != null,
            bindingId = binding?.bindingId?.let(::BindingId),
            bindingRevision = binding?.revision ?: 0L,
            history = history,
            locked = locked,
            editable = editable && !saving && resolvedChoice != null && !failed,
            ready = !saving && !failed && resolvedChoice != null && !value.engineId.isBlank() &&
                value.engineId in setOf(EngineId.KIYORI.value, EngineId.CODEX.value, EngineId.DEEPSEEK_HARNESS.value),
            workspace = workspace,
            messages = messages,
            branch = branch,
            navigate = navigate,
            titles = titles,
        ) { next, done ->
            if (currentEditable && !saving && resolvedChoice != null && !failed) {
                saving = true
                scope.launch {
                    try {
                        resolvedChoice = withContext(Dispatchers.IO) {
                            val active = assembly.bindingRepository.getResolvedBinding(id)
                            check(active?.entity?.bindingId == binding?.bindingId)
                            if (active != null) {
                                val sameIdentity = next.engineId == active.entity.engineId &&
                                    next.fundingKind == value.fundingKind &&
                                    if (value.fundingKind == "codex_managed") {
                                        next.managedLoginId == value.managedLoginId
                                    } else {
                                        next.registrationId == value.registrationId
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
    val base = if (engine == EngineId.CODEX && !effort.isNullOrBlank()) "$name · $effort" else name
    return if (engine == EngineId.CODEX && serviceTier == "fast") "$base · 快速" else base
}
