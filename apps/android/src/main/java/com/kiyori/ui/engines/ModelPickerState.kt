package com.kiyori.ui.engines

import com.kiyori.capability.engines.ChoiceImpact
import com.kiyori.capability.engines.ChoiceKey
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ModelRow

enum class ModelPickerSubpage {
    LIST,
    CONSENT,
    BRANCH,
    DIAGNOSTICS,
    CURRENT_INFO,
}

/**
 * Pure UI state for the unified Model & Runtime Picker shared by Agent input bar,
 * Classic input bar, and `/model` slash command (Chapter 04.2 & 04.3).
 *
 * Critical invariant: [browseEngine] and [activeEngine] are strictly separate.
 * Switching tabs, searching, refreshing, rotating, or dismissing NEVER mutates [activeEngine],
 * [selectedRowKey], or persistence (`writeCount == 0`).
 */
data class ModelPickerState(
    val isOpen: Boolean = false,
    val chatId: String = "",
    val openGeneration: Long = 0L,
    val activeEngine: EngineId = EngineId.KIYORI,
    val browseEngine: EngineId = EngineId.KIYORI,
    val subpage: ModelPickerSubpage = ModelPickerSubpage.LIST,
    val searchExpanded: Boolean = false,
    val query: String = "",
    val scrollIndexByTab: Map<EngineId, Int> = emptyMap(),
    val selectedRowKey: ChoiceKey? = null,
    val selectedEffort: String? = null,
    val selectedServiceTier: String? = null,
    val pendingRow: ModelRow? = null,
    val pendingImpact: ChoiceImpact? = null,
    val saving: Boolean = false,
    val notice: String? = null,
    val commitRequestedCount: Int = 0,
)

sealed interface ModelPickerEvent {
    data class Open(
        val chatId: String,
        val activeEngine: EngineId,
        val selectedRowKey: ChoiceKey?,
        val selectedEffort: String? = null,
        val selectedServiceTier: String? = null,
        val initialQuery: String = "",
    ) : ModelPickerEvent

    data class SelectTab(val engineId: EngineId) : ModelPickerEvent
    data class UpdateScroll(val engineId: EngineId, val firstVisibleIndex: Int) : ModelPickerEvent
    data object ToggleSearch : ModelPickerEvent
    data class UpdateQuery(val query: String) : ModelPickerEvent
    data object ClearQuery : ModelPickerEvent

    data class ClickRow(
        val row: ModelRow,
        val impact: ChoiceImpact,
    ) : ModelPickerEvent

    data class ChangeEffort(val effort: String?) : ModelPickerEvent
    data class ChangeServiceTier(val serviceTier: String) : ModelPickerEvent
    data object ConfirmPending : ModelPickerEvent
    data class CommitSucceeded(
        val newActiveEngine: EngineId,
        val newSelectedKey: ChoiceKey,
        val newEffort: String?,
        val newServiceTier: String?,
        val notice: String? = null,
    ) : ModelPickerEvent

    data class CommitFailed(val reason: String) : ModelPickerEvent
    data class OpenSubpage(val subpage: ModelPickerSubpage) : ModelPickerEvent
    data object Back : ModelPickerEvent
    data object Dismiss : ModelPickerEvent
    data object AccountOrGrantChanged : ModelPickerEvent
    data class ChatChanged(val newChatId: String) : ModelPickerEvent
    data class LateCatalogArrived(val forChatId: String, val engineId: EngineId) : ModelPickerEvent
}

/**
 * Side-effect command emitted by [ModelPickerReducer] only on explicit user commitment.
 */
sealed interface ModelPickerEffect {
    data class CommitSelection(
        val chatId: String,
        val row: ModelRow,
        val effort: String?,
        val serviceTier: String?,
        val consentTokenId: String?,
    ) : ModelPickerEffect

    data class CreateBranchAndCommit(
        val chatId: String,
        val row: ModelRow,
    ) : ModelPickerEffect

    data class CommitEffortOnly(
        val chatId: String,
        val effort: String?,
    ) : ModelPickerEffect

    data class CommitServiceTierOnly(
        val chatId: String,
        val serviceTier: String,
    ) : ModelPickerEffect

    data class ShowRemediation(val row: ModelRow, val reason: String) : ModelPickerEffect
}

data class ModelPickerTransition(
    val state: ModelPickerState,
    val effect: ModelPickerEffect? = null,
)

/**
 * Deterministic zero-I/O reducer implementing the exact state table in Chapter 04.3.
 */
object ModelPickerReducer {

    fun reduce(state: ModelPickerState, event: ModelPickerEvent): ModelPickerTransition = when (event) {
        is ModelPickerEvent.Open -> ModelPickerTransition(
            state = ModelPickerState(
                isOpen = true,
                chatId = event.chatId,
                openGeneration = state.openGeneration + 1L,
                activeEngine = event.activeEngine,
                browseEngine = event.activeEngine,
                subpage = ModelPickerSubpage.LIST,
                searchExpanded = event.initialQuery.isNotBlank(),
                query = event.initialQuery,
                scrollIndexByTab = emptyMap(),
                selectedRowKey = event.selectedRowKey,
                selectedEffort = event.selectedEffort,
                selectedServiceTier = event.selectedServiceTier,
                pendingRow = null,
                pendingImpact = null,
                saving = false,
                notice = null,
                commitRequestedCount = state.commitRequestedCount,
            ),
        )

        is ModelPickerEvent.SelectTab -> {
            if (!state.isOpen) ModelPickerTransition(state)
            else ModelPickerTransition(
                // Strictly browse-only: NEVER changes activeEngine, selectedRowKey, or commitRequestedCount!
                state = state.copy(
                    browseEngine = event.engineId,
                    subpage = ModelPickerSubpage.LIST,
                    searchExpanded = false,
                    query = "",
                    pendingRow = null,
                    pendingImpact = null,
                    notice = null,
                ),
            )
        }

        is ModelPickerEvent.UpdateScroll -> ModelPickerTransition(
            state = state.copy(
                scrollIndexByTab = state.scrollIndexByTab + (event.engineId to event.firstVisibleIndex.coerceAtLeast(0)),
            ),
        )

        ModelPickerEvent.ToggleSearch -> ModelPickerTransition(
            state = state.copy(
                searchExpanded = !state.searchExpanded,
                query = if (state.searchExpanded) "" else state.query,
            ),
        )

        is ModelPickerEvent.UpdateQuery -> ModelPickerTransition(
            state = state.copy(query = event.query),
        )

        ModelPickerEvent.ClearQuery -> ModelPickerTransition(
            state = state.copy(query = ""),
        )

        is ModelPickerEvent.ClickRow -> {
            if (!state.isOpen || state.saving) {
                // Ignore duplicate double-taps while a commit transaction is in flight (B04-02)
                ModelPickerTransition(state)
            } else {
                when (val impact = event.impact) {
                    ChoiceImpact.AlreadySelected -> ModelPickerTransition(
                        // No-op close with zero writes (Chapter 04.3 ClickSelected)
                        state = state.copy(
                            isOpen = false,
                            subpage = ModelPickerSubpage.LIST,
                            searchExpanded = false,
                            query = "",
                            pendingRow = null,
                            pendingImpact = null,
                        ),
                    )

                    is ChoiceImpact.Blocked -> ModelPickerTransition(
                        state = state.copy(notice = impact.message),
                        effect = ModelPickerEffect.ShowRemediation(event.row, impact.message),
                    )

                    is ChoiceImpact.RequiresConsent -> ModelPickerTransition(
                        state = state.copy(
                            subpage = ModelPickerSubpage.CONSENT,
                            pendingRow = event.row,
                            pendingImpact = impact,
                            notice = null,
                        ),
                    )

                    is ChoiceImpact.BranchRequired -> ModelPickerTransition(
                        state = state.copy(
                            subpage = ModelPickerSubpage.BRANCH,
                            pendingRow = event.row,
                            pendingImpact = impact,
                            notice = null,
                        ),
                    )

                    ChoiceImpact.Allowed -> ModelPickerTransition(
                        state = state.copy(
                            saving = true,
                            pendingRow = event.row,
                            pendingImpact = impact,
                            commitRequestedCount = state.commitRequestedCount + 1,
                        ),
                        effect = ModelPickerEffect.CommitSelection(
                            chatId = state.chatId,
                            row = event.row,
                            effort = state.selectedEffort?.takeIf {
                                event.row.supportedEfforts.isEmpty() || it in event.row.supportedEfforts
                            },
                            serviceTier = if (event.row.supportsPriorityTier) state.selectedServiceTier else "standard",
                            consentTokenId = null,
                        ),
                    )
                }
            }
        }

        ModelPickerEvent.ConfirmPending -> {
            if (!state.isOpen || state.saving) {
                ModelPickerTransition(state)
            } else {
                val row = state.pendingRow
                val impact = state.pendingImpact
                when {
                    row == null || impact == null -> ModelPickerTransition(
                        state.copy(subpage = ModelPickerSubpage.LIST, pendingRow = null, pendingImpact = null),
                    )
                    impact is ChoiceImpact.RequiresConsent -> ModelPickerTransition(
                        state = state.copy(
                            saving = true,
                            commitRequestedCount = state.commitRequestedCount + 1,
                        ),
                        effect = ModelPickerEffect.CommitSelection(
                            chatId = state.chatId,
                            row = row,
                            effort = state.selectedEffort?.takeIf {
                                row.supportedEfforts.isEmpty() || it in row.supportedEfforts
                            },
                            serviceTier = if (row.supportsPriorityTier) state.selectedServiceTier else "standard",
                            consentTokenId = impact.token.tokenId,
                        ),
                    )
                    impact is ChoiceImpact.BranchRequired -> ModelPickerTransition(
                        state = state.copy(
                            saving = true,
                            commitRequestedCount = state.commitRequestedCount + 1,
                        ),
                        effect = ModelPickerEffect.CreateBranchAndCommit(
                            chatId = state.chatId,
                            row = row,
                        ),
                    )
                    else -> ModelPickerTransition(state.copy(subpage = ModelPickerSubpage.LIST))
                }
            }
        }

        is ModelPickerEvent.ChangeEffort -> {
            if (!state.isOpen || state.saving || state.selectedEffort == event.effort) {
                ModelPickerTransition(state)
            } else {
                ModelPickerTransition(
                    state = state.copy(
                        selectedEffort = event.effort,
                        commitRequestedCount = state.commitRequestedCount + 1,
                    ),
                    effect = ModelPickerEffect.CommitEffortOnly(state.chatId, event.effort),
                )
            }
        }

        is ModelPickerEvent.ChangeServiceTier -> {
            if (!state.isOpen || state.saving || state.selectedServiceTier == event.serviceTier) {
                ModelPickerTransition(state)
            } else {
                ModelPickerTransition(
                    state = state.copy(
                        selectedServiceTier = event.serviceTier,
                        commitRequestedCount = state.commitRequestedCount + 1,
                    ),
                    effect = ModelPickerEffect.CommitServiceTierOnly(state.chatId, event.serviceTier),
                )
            }
        }

        is ModelPickerEvent.CommitSucceeded -> ModelPickerTransition(
            state = state.copy(
                isOpen = false,
                saving = false,
                activeEngine = event.newActiveEngine,
                browseEngine = event.newActiveEngine,
                selectedRowKey = event.newSelectedKey,
                selectedEffort = event.newEffort,
                selectedServiceTier = event.newServiceTier,
                subpage = ModelPickerSubpage.LIST,
                searchExpanded = false,
                query = "",
                pendingRow = null,
                pendingImpact = null,
                notice = event.notice,
            ),
        )

        is ModelPickerEvent.CommitFailed -> ModelPickerTransition(
            state = state.copy(
                saving = false,
                subpage = ModelPickerSubpage.LIST,
                pendingRow = null,
                pendingImpact = null,
                notice = event.reason,
            ),
        )

        is ModelPickerEvent.OpenSubpage -> ModelPickerTransition(
            state = state.copy(subpage = event.subpage),
        )

        ModelPickerEvent.Back -> when {
            !state.isOpen -> ModelPickerTransition(state)
            state.subpage != ModelPickerSubpage.LIST -> ModelPickerTransition(
                // Step back inside the same single-layer sheet preserving scroll & query (B04-05)
                state = state.copy(
                    subpage = ModelPickerSubpage.LIST,
                    pendingRow = null,
                    pendingImpact = null,
                ),
            )
            state.query.isNotEmpty() -> ModelPickerTransition(
                state = state.copy(query = ""),
            )
            state.searchExpanded -> ModelPickerTransition(
                state = state.copy(searchExpanded = false),
            )
            else -> ModelPickerTransition(
                state = state.copy(
                    isOpen = false,
                    pendingRow = null,
                    pendingImpact = null,
                ),
            )
        }

        ModelPickerEvent.Dismiss -> ModelPickerTransition(
            state = state.copy(
                isOpen = false,
                subpage = ModelPickerSubpage.LIST,
                searchExpanded = false,
                query = "",
                pendingRow = null,
                pendingImpact = null,
                saving = false,
            ),
        )

        ModelPickerEvent.AccountOrGrantChanged -> ModelPickerTransition(
            state = state.copy(
                subpage = ModelPickerSubpage.LIST,
                pendingRow = null,
                pendingImpact = null,
                saving = false,
                notice = "账号或授权已变化，请重新确认选择。",
            ),
        )

        is ModelPickerEvent.ChatChanged -> {
            if (event.newChatId == state.chatId) {
                ModelPickerTransition(state)
            } else {
                ModelPickerTransition(
                    state = ModelPickerState(
                        isOpen = false,
                        chatId = event.newChatId,
                        openGeneration = state.openGeneration + 1L,
                        commitRequestedCount = state.commitRequestedCount,
                    ),
                )
            }
        }

        is ModelPickerEvent.LateCatalogArrived -> {
            // Late catalog arrival when closed or for another chat MUST NEVER open sheet or change choice!
            ModelPickerTransition(state)
        }
    }
}
