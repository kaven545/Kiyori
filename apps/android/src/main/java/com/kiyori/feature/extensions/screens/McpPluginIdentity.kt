package com.kiyori.feature.extensions.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.ui.components.KiyoriStatusBadge

/** 名称与状态分层，标签自行换行，避免窄屏或大字时挤掉插件名称。 */
@Composable
internal fun McpPluginIdentity(
    displayName: String,
    isOfficial: Boolean,
    isRemote: Boolean,
    isDeployed: Boolean,
    invalidConfigReason: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(displayName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (isOfficial || isRemote || isDeployed || !invalidConfigReason.isNullOrBlank()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isOfficial) KiyoriStatusBadge(stringResource(R.string.official),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
                if (isRemote) KiyoriStatusBadge(stringResource(R.string.remote))
                if (isDeployed && !isRemote) KiyoriStatusBadge(stringResource(R.string.deployed),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer)
                if (!invalidConfigReason.isNullOrBlank()) KiyoriStatusBadge(stringResource(R.string.mcp_config_invalid_tag),
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        if (!invalidConfigReason.isNullOrBlank()) Text(invalidConfigReason,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
