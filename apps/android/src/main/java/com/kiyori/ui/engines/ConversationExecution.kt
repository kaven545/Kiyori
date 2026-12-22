package com.kiyori.ui.engines

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.FundingRef
import com.kiyori.data.engines.EngineBindingEntity
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.services.core.CodexComposerSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalConversationExecution = staticCompositionLocalOf<ConversationExecution?> { null }

internal class ConversationExecution(
    val chatId: String,
    val choice: DefaultEnginePreference,
    val bound: Boolean,
    val history: Boolean,
    val locked: Boolean,
    val editable: Boolean,
    val ready: Boolean,
    val workspace: String? = null,
    val messages: List<com.ai.assistance.operit.data.model.ChatMessage> = emptyList(),
    val branch: ((DefaultEnginePreference, String) -> Unit)? = null,
    val navigate: ((String) -> Unit)? = null,
    val titles: Map<String, String> = emptyMap(),
    val apply: (DefaultEnginePreference, Boolean, () -> Unit) -> Unit,
) {
    val external get() = bound || choice.engineId == "codex"
    val label get() = if (external) listOfNotNull("Codex", choice.modelId).joinToString(" · ") else null
    val mapping get() = choice.configId?.let { FunctionConfigMapping(it, choice.modelIndex) }
    val selection get() = if (!external) null else CodexComposerSelection(
        FundingRef.ChatGptPlan(ConnectionId(requireNotNull(choice.registrationId)),
            requireNotNull(choice.grantEpoch), "ChatGPT"),
        requireNotNull(choice.modelId), choice.effortId,
    )

    fun native(id: String, index: Int, name: String, close: () -> Unit) {
        apply(DefaultEnginePreference(configId = id, modelIndex = index, modelId = name), false, close)
    }
}

@Composable
internal fun rememberConversationExecution(
    chatId: String?, binding: EngineBindingEntity?, history: Boolean, locked: Boolean, editable: Boolean, workspace: String?,
    messages: List<com.ai.assistance.operit.data.model.ChatMessage>,
    branch: (DefaultEnginePreference, String) -> Unit, navigate: (String) -> Unit, titles: Map<String, String>,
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
                    val defaults = assembly.bindingRepository.defaultPreference.value
                    val saved = assembly.localLinkStore.choice(id)
                    val record = assembly.bindingRepository.getResolvedBinding(id)
                    if (record == null) {
                        return@withContext saved ?: defaults.copy(
                            engineId = "kiyori",
                            fundingKind = "existing_config",
                            registrationId = null,
                            grantEpoch = null,
                            modelId = null,
                            effortId = null,
                            revision = 0,
                            parentChatId = null,
                            hostGrantId = null,
                            tools = defaults.tools.ifEmpty { DefaultEnginePreference.DEFAULT_CODEX_TOOL_GROUPS },
                        )
                    }
                    val link = requireNotNull(record.localLink)
                    check(!record.corrupted && link.engineId == "codex")
                    val base = defaults.copy(
                        engineId = "codex",
                        fundingKind = "chatgpt_plan",
                        registrationId = requireNotNull(link.registrationId),
                        configId = null,
                        modelId = link.actualModelId,
                        effortId = link.effortId,
                        grantEpoch = requireNotNull(link.grantEpoch),
                        firstChatGptPlanConfirmed = true,
                        revision = 0,
                        parentChatId = null,
                        hostGrantId = null,
                        tools = defaults.tools.ifEmpty { DefaultEnginePreference.DEFAULT_CODEX_TOOL_GROUPS },
                    )
                    if (saved == null) base else {
                        check(saved.engineId == "codex" && saved.registrationId == base.registrationId &&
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
        ConversationExecution(id, value, binding != null, history, locked,
            editable && !saving && choice != null, !saving && !failed && choice != null, workspace, messages, branch, navigate, titles) { next, makeDefault, done ->
            if (currentEditable && !saving && choice != null && !failed) {
                saving = true
                scope.launch {
                    try {
                        choice = withContext(Dispatchers.IO) {
                            val assembly = EngineAssembly.getInstance(context)
                            val active = assembly.bindingRepository.getResolvedBinding(id)
                            check(active?.entity?.bindingId == binding?.bindingId)
                            if (active != null) check(next.engineId == "codex" && next.registrationId == value.registrationId)
                            if (next.engineId == "codex") check(!locked && (!history || active != null))
                            val stored = assembly.localLinkStore.select(id, value.revision, next.copy(parentChatId = value.parentChatId))
                            if (value.hostGrantId != null && value.hostGrantId != next.hostGrantId) {
                                assembly.workspaceGrantStore.revokeGrant(value.hostGrantId)
                            }
                            if (makeDefault) assembly.bindingRepository.updateDefaultPreference {
                                next.copy(
                                    revision = 0,
                                    parentChatId = null,
                                    tools = next.tools.ifEmpty { DefaultEnginePreference.DEFAULT_CODEX_TOOL_GROUPS },
                                    hostGrantId = null,
                                    imageConfigId = null,
                                )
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
