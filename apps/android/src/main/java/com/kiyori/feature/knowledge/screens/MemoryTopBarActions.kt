package com.kiyori.feature.knowledge.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.feature.knowledge.viewmodel.MemoryUiState
import com.kiyori.ui.components.KiyoriActionRole
import com.kiyori.ui.components.KiyoriToolbarAction

@Composable
internal fun MemoryTopBarActions(
    state: MemoryUiState,
    isImporting: Boolean,
    onReview: () -> Unit,
    onGraph: () -> Unit,
    onInsights: () -> Unit,
    onSettings: () -> Unit,
) {
    val enabled = !isImporting && !state.isSaving
    KiyoriToolbarAction(
        icon = Icons.AutoMirrored.Outlined.FactCheck,
        label = stringResource(R.string.library_review_center),
        role = KiyoriActionRole.ORGANIZE,
        enabled = enabled,
        badge = state.pendingProposals.isNotEmpty(),
        onClick = onReview,
    )
    KiyoriToolbarAction(
        icon = if (state.showGraph) Icons.Outlined.FolderOpen else Icons.Outlined.AccountTree,
        label = stringResource(if (state.showGraph) R.string.library_folders else R.string.library_graph),
        role = KiyoriActionRole.NAVIGATE,
        enabled = enabled,
        selected = state.showGraph,
        onClick = onGraph,
    )
    KiyoriToolbarAction(
        icon = Icons.Outlined.AutoAwesome,
        label = stringResource(R.string.library_insights_title),
        role = KiyoriActionRole.VIEW,
        enabled = enabled,
        badge = state.insights.governanceAlertCount > 0,
        onClick = onInsights,
    )
    KiyoriToolbarAction(
        icon = Icons.Outlined.Settings,
        label = stringResource(R.string.library_settings),
        role = KiyoriActionRole.CONFIGURE,
        enabled = enabled,
        onClick = onSettings,
    )
}
