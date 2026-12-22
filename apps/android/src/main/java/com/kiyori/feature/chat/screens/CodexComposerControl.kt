package com.kiyori.feature.chat.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.data.engines.EngineBindingEntity
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.platform.engines.RuntimeConnector
import com.kiyori.platform.services.core.CodexComposerSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CodexComposerControl(
    binding: EngineBindingEntity?,
    selection: CodexComposerSelection?,
    enabled: Boolean,
    onSelection: (CodexComposerSelection?) -> Unit,
) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val account = overview.activeRegistration
    val model = binding?.modelLabel ?: selection?.modelId
    if (binding != null) {
        Text(
            stringResource(R.string.engine_bound, binding.modelLabel),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        return
    }
    if (selection == null && account?.hasInferenceGrant != true) return
    val scope = rememberCoroutineScope()
    var catalog by remember(account?.connectionId, account?.grantEpoch) { mutableStateOf<AccountModelCatalog?>(null) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    Column(modifier = Modifier.padding(horizontal = 12.dp)) {
        TextButton(
            enabled = enabled && !checking,
            modifier = Modifier.heightIn(min = 48.dp),
            onClick = {
                error = null
                if (selection != null) {
                    onSelection(null)
                } else if (account != null) {
                    checking = true
                    scope.launch {
                        try {
                            val probe = RuntimeConnector(context).probeLive()
                            if (probe.state != RuntimeInstallState.READY) {
                                error = if (probe.state == RuntimeInstallState.NOT_INSTALLED) R.string.engine_setup
                                    else R.string.engine_unavailable
                                return@launch
                            }
                            val result = withContext(Dispatchers.IO) {
                                directory.chatGptOwner.refreshCatalog(account.connectionId)
                            }
                            catalog = result.getOrNull()?.takeIf { it.models.isNotEmpty() }
                            if (catalog == null) error = R.string.account_catalog_failed
                        } finally {
                            checking = false
                        }
                    }
                }
            },
        ) {
            Icon(Icons.Outlined.Terminal, null)
            Text(
                when {
                    checking -> stringResource(R.string.engine_checking)
                    model != null -> "Codex · $model · " + stringResource(R.string.clear_selection)
                    else -> stringResource(R.string.engine_select)
                },
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    }
    val models = catalog ?: return
    if (account == null || !account.hasInferenceGrant || models.connectionId != account.connectionId ||
        models.grantEpoch != account.grantEpoch || !enabled) return
    val funding = FundingRef.ChatGptPlan(account.connectionId, account.grantEpoch,
        account.workspaceLabel ?: account.maskedIdentity.orEmpty())
    EngineSelectionSheet(
        models = models.models,
        workspace = funding.workspaceAlias,
        onDismiss = { catalog = null },
        onConfirmSelection = { slug, effort ->
            onSelection(CodexComposerSelection(funding, slug, effort))
            catalog = null
        },
    )
}
