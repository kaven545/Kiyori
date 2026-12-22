package com.kiyori.ui.engines

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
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
    val engineId: EngineId
        get() = when (choice.engineId) {
            EngineId.CODEX.value -> EngineId.CODEX
            EngineId.DEEPSEEK_HARNESS.value -> EngineId.DEEPSEEK_HARNESS
            else -> EngineId.KIYORI
        }

    val isCodex: Boolean get() = engineId == EngineId.CODEX
    val isDsh: Boolean get() = engineId == EngineId.DEEPSEEK_HARNESS
    val external: Boolean get() = bound || engineId != EngineId.KIYORI

    val engineDisplayName: String
        get() = when (engineId) {
            EngineId.CODEX -> "Codex"
            EngineId.DEEPSEEK_HARNESS -> "DeepSeek Harness"
            else -> "Kiyori"
        }

    val label: String?
        get() = if (external) composerModelLabel(engineId, engineDisplayName, choice.modelId, choice.effortId) else null

    val mapping: FunctionConfigMapping?
        get() = choice.configId?.let { FunctionConfigMapping(it, choice.modelIndex) }

    val selection: CodexComposerSelection?
        get() = if (!isCodex) null else {
            val regId = choice.registrationId ?: return null
            val epoch = choice.grantEpoch ?: return null
            val model = choice.modelId ?: return null
            CodexComposerSelection(
                FundingRef.ChatGptPlan(ConnectionId(regId), epoch, "ChatGPT"),
                model,
                choice.effortId,
            )
        }

    val externalSelection: ExternalEngineComposerSelection?
        get() = when (engineId) {
            EngineId.CODEX -> selection?.let {
                ExternalEngineComposerSelection(EngineId.CODEX, it.funding, it.modelId, it.effortId)
            }
            EngineId.DEEPSEEK_HARNESS -> {
                val regId = choice.registrationId ?: return null
                val epoch = choice.grantEpoch ?: 0L
                val model = choice.modelId?.takeIf { it.isNotBlank() } ?: "deepseek-chat"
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
        applyChoice(DefaultEnginePreference(configId = id, modelIndex = index, modelId = name), close)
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
        var choice by remember { mutableStateOf<DefaultEnginePreference?>(null) }
        var saving by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        val currentEditable by rememberUpdatedState(editable)
        LaunchedEffect(id, binding) {
            try {
                choice = withContext(Dispatchers.IO) {
                    val assembly = EngineAssembly.getInstance(context)
                    val codexDefaults = assembly.bindingRepository.codexPreset.value
                    val saved = assembly.localLinkStore.choice(id)
                    val record = assembly.bindingRepository.getResolvedBinding(id)
                    if (record == null) {
                        // Normal new chats always default to Kiyori; preserve explicit saved choice if present.
                        return@withContext saved ?: codexDefaults.copy(
                            engineId = EngineId.KIYORI.value,
                            fundingKind = "existing_config",
                            registrationId = null,
                            grantEpoch = null,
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
                        EngineId.CODEX.value -> codexDefaults.copy(
                            engineId = EngineId.CODEX.value,
                            fundingKind = "chatgpt_plan",
                            registrationId = requireNotNull(link.registrationId),
                            configId = null,
                            modelId = link.actualModelId,
                            effortId = link.effortId,
                            grantEpoch = requireNotNull(link.grantEpoch),
                            managedLoginId = link.managedLoginId,
                            managedIdentity = codexDefaults.managedIdentity?.takeIf { link.managedLoginId != null && link.managedLoginId == codexDefaults.managedLoginId },
                            firstChatGptPlanConfirmed = true,
                            revision = 0,
                            parentChatId = null,
                            hostGrantId = null,
                        )
                        EngineId.DEEPSEEK_HARNESS.value -> DefaultEnginePreference(
                            engineId = EngineId.DEEPSEEK_HARNESS.value,
                            fundingKind = "host_account",
                            registrationId = requireNotNull(link.registrationId),
                            modelId = link.actualModelId,
                            grantEpoch = requireNotNull(link.grantEpoch),
                            tools = emptySet(),
                            toolsExplicitlyConfigured = true,
                        )
                        else -> DefaultEnginePreference()
                    }
                    if (saved == null) base else {
                        check(saved.engineId == base.engineId &&
                            saved.registrationId == base.registrationId &&
                            saved.grantEpoch == base.grantEpoch)
                        saved
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failed = true
                Toast.makeText(context, R.string.ex_bad_binding, Toast.LENGTH_LONG).show()
            }
        }
        val value = choice ?: DefaultEnginePreference()
        ConversationExecution(
            chatId = id,
            choice = value,
            bound = binding != null,
            bindingId = binding?.bindingId?.let(::BindingId),
            bindingRevision = binding?.revision ?: 0L,
            history = history,
            locked = locked,
            editable = editable && !saving && choice != null,
            ready = !saving && !failed && choice != null,
            workspace = workspace,
            messages = messages,
            branch = branch,
            navigate = navigate,
            titles = titles,
        ) { next, done ->
            if (currentEditable && !saving && choice != null && !failed) {
                saving = true
                scope.launch {
                    try {
                        choice = withContext(Dispatchers.IO) {
                            val assembly = EngineAssembly.getInstance(context)
                            val active = assembly.bindingRepository.getResolvedBinding(id)
                            check(active?.entity?.bindingId == binding?.bindingId)
                            if (active != null) {
                                check(next.engineId == active.entity.engineId && next.registrationId == value.registrationId)
                            }
                            if (next.engineId != EngineId.KIYORI.value) {
                                check(!locked && (!history || active != null))
                            }
                            val stored = assembly.localLinkStore.select(id, value.revision, next.copy(parentChatId = value.parentChatId))
                            if (value.hostGrantId != null && value.hostGrantId != next.hostGrantId) {
                                assembly.workspaceGrantStore.revokeGrant(value.hostGrantId)
                            }
                            // Invalidate cached session approvals if permission preset changed.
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
internal fun composerModelLabel(engine: EngineId, title: String, model: String?, effort: String?): String {
    val name = model?.trim()?.takeIf { it.isNotEmpty() } ?: return title
    return when (engine) {
        EngineId.CODEX -> listOfNotNull(name, effort?.takeIf { it.isNotBlank() }).joinToString(" · ")
        else -> "$title · $name"
    }
}
