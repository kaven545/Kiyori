package com.kiyori.feature.extensions.market

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.ui.components.kiyoriIconColor

@Composable
fun MarketBrowseControls(
    searchQuery: String,
    onSearchQueryChanged: (String) -> Unit,
    sortOption: MarketSortOption,
    onSortOptionChanged: (MarketSortOption) -> Unit,
    @StringRes searchPlaceholderRes: Int,
    sortOptions: List<MarketSortOption> = MarketSortOption.entries,
    featuredOnly: Boolean = true,
    onFeaturedOnlyChanged: (Boolean) -> Unit = {},
    compatibleOnly: Boolean = false,
    onCompatibleOnlyChanged: (Boolean) -> Unit = {},
    showCompatibleFilter: Boolean = true,
    modifier: Modifier = Modifier
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        sortOptions.forEach { option ->
            com.kiyori.ui.components.KiyoriCapsuleChip(
                label = stringResource(option.labelRes),
                selected = sortOption == option,
                onClick = { onSortOptionChanged(option) },
                compact = true,
            )
        }
        com.kiyori.ui.components.KiyoriCapsuleChip(
            label = stringResource(R.string.market_filter_featured_only),
            selected = featuredOnly,
            onClick = { onFeaturedOnlyChanged(!featuredOnly) },
            icon = if (featuredOnly) Icons.Default.Check else Icons.Outlined.AutoAwesome,
            compact = true,
        )
        if (showCompatibleFilter) {
            com.kiyori.ui.components.KiyoriCapsuleChip(
                label = stringResource(R.string.market_filter_compatible_only),
                selected = compatibleOnly,
                onClick = { onCompatibleOnlyChanged(!compatibleOnly) },
                icon = if (compatibleOnly) Icons.Default.Check else Icons.Outlined.Verified,
                compact = true,
            )
        }
    }
}

@Composable
fun MarketStatsSummary(
    downloads: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.Download,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = kiyoriIconColor(Icons.Outlined.Download)
            )
            Text(
                text = stringResource(R.string.market_stat_downloads_short, downloads),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
