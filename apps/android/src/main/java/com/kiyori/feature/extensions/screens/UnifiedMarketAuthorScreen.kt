package com.kiyori.feature.extensions.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2PublisherEntrySummary
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.extensions.market.BindMarketSearchToTopBar
import com.kiyori.feature.extensions.market.MarketStatsType
import com.kiyori.feature.extensions.market.UnifiedMarketBrowseConfig
import com.kiyori.feature.extensions.screens.market.viewmodel.UnifiedMarketAuthorViewModel
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.kiyoriIconColor

@Composable
fun UnifiedMarketAuthorScreen(
    authorId: String,
    authorLogin: String,
    authorAvatarUrl: String,
    onNavigateToDetail: (MarketV2Entry) -> Unit
) {
    val context = LocalContext.current
    val isCurrentScreen = LocalIsCurrentScreen.current
    val currentlyVisible by rememberUpdatedState(isCurrentScreen)
    val viewModel: UnifiedMarketAuthorViewModel =
        viewModel(
            key = "market-author-$authorId",
            factory = UnifiedMarketAuthorViewModel.Factory(context.applicationContext, authorId)
        )
    val entries by viewModel.entries.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val openingEntryId by viewModel.openingEntryId.collectAsState()
    val hasLoaded by viewModel.hasLoaded.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val ownedEntries = remember(entries) {
        entries.filter { it.relation.equals("owner", ignoreCase = true) }
    }
    val contributedEntries = remember(entries) {
        entries.filter { it.relation.equals("contributor", ignoreCase = true) }
    }
    val displayName = authorLogin.ifBlank { authorId.removePrefix("gh_") }

    BindMarketSearchToTopBar(
        enabled = false,
        searchQuery = "",
        onSearchQueryChanged = { _ -> },
        searchPlaceholderRes = UnifiedMarketBrowseConfig.searchPlaceholderRes
    )

    LaunchedEffect(authorId) {
        viewModel.loadEntries()
    }

    LaunchedEffect(isCurrentScreen) {
        if (!isCurrentScreen) viewModel.cancelOpeningEntry()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "author_hero", contentType = "author_hero") {
            MarketAuthorHeaderCard(
                authorId = authorId,
                displayName = displayName,
                avatarUrl = authorAvatarUrl,
                ownedCount = ownedEntries.size,
                contributedCount = contributedEntries.size,
                isLoading = isLoading,
                onRefresh = { viewModel.loadEntries(refresh = true) },
            )
        }

        errorMessage?.let { message ->
            item(key = "author_error", contentType = "author_error") {
                com.kiyori.ui.components.KiyoriInlineNotice(
                    title = message,
                    tone = com.kiyori.design.theme.KiyoriSemanticTone.RED,
                    actionLabel = stringResource(R.string.refresh),
                    onAction = { viewModel.loadEntries(refresh = true) },
                )
            }
        }

        if (isLoading && !hasLoaded) {
            item(key = "author_loading", contentType = "author_loading") {
                MarketAuthorLoadingCard()
            }
        } else {
            if (ownedEntries.isNotEmpty()) {
                item(key = "owned_header", contentType = "section_header") {
                    MarketAuthorSectionTitle(text = stringResource(R.string.market_author_profile_owned))
                }
                items(
                    items = ownedEntries,
                    key = { "owned-${it.id}" },
                    contentType = { "author_entry" },
                ) { entry ->
                    MarketAuthorEntryCard(
                        entry = entry,
                        enabled = openingEntryId == null,
                        loading = openingEntryId == entry.id,
                        onClick = { viewModel.openEntryDetail(entry) { if (currentlyVisible) onNavigateToDetail(it) } }
                    )
                }
            }

            if (contributedEntries.isNotEmpty()) {
                item(key = "contributed_header", contentType = "section_header") {
                    MarketAuthorSectionTitle(text = stringResource(R.string.market_author_profile_contributed))
                }
                items(
                    items = contributedEntries,
                    key = { "contributed-${it.id}" },
                    contentType = { "author_entry" },
                ) { entry ->
                    MarketAuthorEntryCard(
                        entry = entry,
                        enabled = openingEntryId == null,
                        loading = openingEntryId == entry.id,
                        onClick = { viewModel.openEntryDetail(entry) { if (currentlyVisible) onNavigateToDetail(it) } }
                    )
                }
            }

            if (hasLoaded && errorMessage == null && ownedEntries.isEmpty() && contributedEntries.isEmpty()) {
                item(key = "author_empty", contentType = "author_empty") {
                    MarketAuthorEmptyCard()
                }
            }
        }
    }
}

@Composable
private fun MarketAuthorHeaderCard(
    authorId: String,
    displayName: String,
    avatarUrl: String,
    ownedCount: Int,
    contributedCount: Int,
    isLoading: Boolean,
    onRefresh: () -> Unit,
) {
    com.kiyori.ui.components.KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.groupCard,
        contentPadding = PaddingValues(0.dp),
    ) {
        com.kiyori.ui.components.KiyoriPageHero(
            title = displayName,
            subtitle = stringResource(R.string.market_author_profile_id, authorId),
            leading = {
                com.kiyori.ui.components.KiyoriIdentityAvatar(
                    identity = authorId,
                    title = displayName,
                    size = 56.dp,
                    imageModel = avatarUrl.takeIf { it.isNotBlank() },
                    contentDescription = stringResource(R.string.user_avatar),
                )
            },
            trailing = {
                IconButton(
                    enabled = !isLoading,
                    onClick = onRefresh,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.refresh),
                    )
                }
            },
            stats = listOf(
                com.kiyori.ui.components.KiyoriHeroStatData(
                    value = ownedCount.toString(),
                    label = stringResource(R.string.market_author_profile_owned),
                ),
                com.kiyori.ui.components.KiyoriHeroStatData(
                    value = contributedCount.toString(),
                    label = stringResource(R.string.market_author_profile_contributed),
                ),
                com.kiyori.ui.components.KiyoriHeroStatData(
                    value = (ownedCount + contributedCount).toString(),
                    label = stringResource(R.string.market_tab_all),
                ),
            ),
            contentPadding = PaddingValues(18.dp),
        )
    }
}

@Composable
private fun MarketAuthorSectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun MarketAuthorEntryCard(
    entry: MarketV2PublisherEntrySummary,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, onClick = onClick),
        shape = KiyoriUiShapes.card,
        color = kiyoriSurfaceColors().card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.marketAuthorEntrySummary(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            MarketAuthorEntryRelationChip(entry.relation)
            if (loading) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            else Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MarketAuthorEntryRelationChip(relation: String) {
    val isContributor = relation.equals("contributor", ignoreCase = true)
    Surface(
        shape = KiyoriUiShapes.pill,
        color =
            if (isContributor) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
        contentColor =
            if (isContributor) {
                MaterialTheme.colorScheme.onTertiaryContainer
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            }
    ) {
        Text(
            text =
                stringResource(
                    if (isContributor) {
                        R.string.market_manage_relation_contributor
                    } else {
                        R.string.market_manage_relation_owner
                    }
                ),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1
        )
    }
}

@Composable
private fun MarketAuthorLoadingCard() {
    com.kiyori.ui.components.KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            Text(
                text = stringResource(R.string.market_author_profile_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MarketAuthorEmptyCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = kiyoriSurfaceColors().card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        KiyoriStateMessage(
            title = stringResource(R.string.market_author_profile_empty),
            icon = Icons.Default.AccountCircle,
        )
    }
}

@Composable
private fun MarketV2PublisherEntrySummary.marketAuthorEntrySummary(): String {
    val typeText =
        when (type.lowercase()) {
            MarketStatsType.SCRIPT.wireValue -> stringResource(R.string.artifact_type_script)
            MarketStatsType.PACKAGE.wireValue -> stringResource(R.string.artifact_type_package)
            MarketStatsType.SKILL.wireValue -> stringResource(R.string.market_category_type_skill)
            MarketStatsType.MCP.wireValue -> stringResource(R.string.market_category_type_mcp)
            else -> type
        }
    val categoryText = categoryId.takeIf { it.isNotBlank() }?.let { marketCategoryLabel(it) }
    val updatedText = updatedAt.take(10).takeIf { it.isNotBlank() }
    return listOfNotNull(typeText, categoryText, updatedText).joinToString(" · ")
}
