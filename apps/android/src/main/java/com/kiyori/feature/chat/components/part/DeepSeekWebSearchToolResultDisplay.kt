package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchEvidence
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchEvidenceItem
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchEvidenceParseResult

/**
 * Renders the DeepSeek web search result list (not an answer/citations card).
 *
 * Every untrusted field (title, site name, date, URL, snippet, summary, content) is rendered as
 * plain Compose [Text]; no HTML/XML parsing or WebView is involved. Only absolute http(s) URLs
 * become clickable and open through [LocalUriHandler].
 */
@Composable
internal fun DeepSeekWebSearchToolResultDisplay(
    evidence: DeepSeekWebSearchEvidence,
    renderInstanceKey: Any?,
    modifier: Modifier = Modifier,
) {
    val presentationKey =
        DeepSeekWebSearchPresentationKey(
            renderInstanceKey = renderInstanceKey,
            requestId = evidence.requestId,
            schemaRevision = DeepSeekWebSearchContract.RESPONSE_SCHEMA_REVISION,
        )
    var state by remember(presentationKey) {
        mutableStateOf(
            DeepSeekWebSearchPresentationPolicy.initial(
                resultCount = evidence.results.size,
            )
        )
    }
    val uriHandler = LocalUriHandler.current

    DeepSeekWebSearchCard(modifier = modifier) {
        DeepSeekWebSearchHeader(
            title = stringResource(R.string.deepseek_web_search_title),
            expanded = state.listExpanded,
            icon = Icons.Outlined.Search,
            onClick = {
                state = DeepSeekWebSearchPresentationPolicy.toggleList(state)
            },
            trailing = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (evidence.executionDiagnostics.totalElapsedMs > 0L) {
                        SearchMetaPill(
                            text =
                                GenericWebSearchEvidenceParser.formatDuration(
                                    evidence.executionDiagnostics.totalElapsedMs
                                )
                        )
                    }
                    SearchMetaPill(
                        text =
                            stringResource(
                                R.string.deepseek_web_search_results_count,
                                evidence.results.size,
                            ),
                        emphasized = true,
                    )
                }
            },
        )
        if (evidence.query.isNotBlank()) {
            Text(
                text = stringResource(R.string.deepseek_web_search_query, evidence.query),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.listExpanded) {
            if (evidence.results.isEmpty()) {
                DeepSeekWebSearchEmptyState()
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    evidence.results
                        .take(state.visibleResultCount)
                        .forEachIndexed { index, item ->
                            val canOpenUrl =
                                DeepSeekWebSearchPresentationPolicy.isHttpUrl(item.url)
                            DeepSeekWebSearchResultRow(
                                index = index,
                                item = item,
                                textExpanded = index in state.expandedTextIndices,
                                contentExpanded = index in state.expandedContentIndices,
                                canOpenUrl = canOpenUrl,
                                onOpenUrl = {
                                    if (canOpenUrl) {
                                        runCatching {
                                            uriHandler.openUri(item.url.trim())
                                        }.onFailure { error ->
                                            KiyoriLogger.e(
                                                "DeepSeekWebSearch",
                                                "Failed to open search result URL",
                                                error,
                                            )
                                        }
                                    }
                                },
                                onToggleText = {
                                    state =
                                        DeepSeekWebSearchPresentationPolicy.toggleText(
                                            state = state,
                                            index = index,
                                        )
                                },
                                onToggleContent = {
                                    state =
                                        DeepSeekWebSearchPresentationPolicy.toggleContent(
                                            state = state,
                                            index = index,
                                        )
                                },
                            )
                        }
                }

                val hiddenCount = evidence.results.size - state.visibleResultCount
                if (hiddenCount > 0) {
                    TextButton(
                        onClick = {
                            state =
                                DeepSeekWebSearchPresentationPolicy.showMoreResults(
                                    state = state,
                                    resultCount = evidence.results.size,
                                )
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text =
                                stringResource(
                                    R.string.deepseek_web_search_show_more,
                                    hiddenCount,
                                )
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DeepSeekWebSearchEvidenceInvalidDisplay(
    invalid: DeepSeekWebSearchEvidenceParseResult.Invalid,
    renderInstanceKey: Any?,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(
        renderInstanceKey,
        invalid.code,
        invalid.schemaRevision,
        invalid.hasRequestId,
        invalid.fieldName,
    ) {
        mutableStateOf(false)
    }

    DeepSeekWebSearchCard(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
    ) {
        DeepSeekWebSearchHeader(
            title = stringResource(R.string.deepseek_web_search_invalid_title),
            expanded = expanded,
            icon = Icons.Default.ErrorOutline,
            iconTint = MaterialTheme.colorScheme.error,
            onClick = { expanded = !expanded },
        )
        Text(
            text = invalid.sanitizedSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (expanded) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DeepSeekWebSearchDetailLine(
                        label = stringResource(R.string.deepseek_web_search_error_code),
                        value = invalid.code.name,
                    )
                    DeepSeekWebSearchDetailLine(
                        label = stringResource(R.string.deepseek_web_search_schema_revision),
                        value =
                            invalid.schemaRevision?.toString()
                                ?: stringResource(R.string.deepseek_web_search_not_present),
                    )
                    DeepSeekWebSearchDetailLine(
                        label =
                            stringResource(
                                R.string.deepseek_web_search_request_id_present
                            ),
                        value =
                            stringResource(
                                if (invalid.hasRequestId) R.string.yes else R.string.no
                            ),
                    )
                    invalid.fieldName?.let { fieldName ->
                        DeepSeekWebSearchDetailLine(
                            label = stringResource(R.string.deepseek_web_search_invalid_field),
                            value = fieldName,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeepSeekWebSearchCard(
    modifier: Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun DeepSeekWebSearchHeader(
    title: String,
    expanded: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    trailing: @Composable (() -> Unit)? = null,
) {
    val stateLabel = stringResource(if (expanded) R.string.collapse else R.string.expand)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(
                    onClickLabel = stateLabel,
                    role = Role.Button,
                    onClick = onClick,
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke()
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = stateLabel,
        )
    }
}

@Composable
private fun DeepSeekWebSearchEmptyState() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = KiyoriUiShapes.control,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.deepseek_web_search_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DeepSeekWebSearchResultRow(
    index: Int,
    item: DeepSeekWebSearchEvidenceItem,
    textExpanded: Boolean,
    contentExpanded: Boolean,
    canOpenUrl: Boolean,
    onOpenUrl: () -> Unit,
    onToggleText: () -> Unit,
    onToggleContent: () -> Unit,
) {
    val trimmedUrl = item.url.trim()
    val host = remember(trimmedUrl) {
        DeepSeekWebSearchPresentationPolicy.displayHost(trimmedUrl)
    }
    val openLabel = stringResource(R.string.deepseek_web_search_open_link, host)
    val meta = remember(item.siteName, item.date) {
        listOfNotNull(
            item.siteName?.trim()?.takeIf { it.isNotEmpty() },
            item.date?.trim()?.takeIf { it.isNotEmpty() },
        ).joinToString(" · ")
    }
    val snippet = item.snippet.trim()
    val summary = item.summary.trim().takeIf { it.isNotEmpty() && it != snippet }.orEmpty()
    val hasContent = item.content.isNotBlank()
    val hasLongText = remember(snippet, summary) {
        DeepSeekWebSearchPresentationPolicy.hasCollapsibleText(snippet, summary)
    }
    val displayRank = item.rank.takeIf { it > 0 } ?: (index + 1)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = "#$displayRank",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = item.title.ifBlank { host },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (item.authority >= 3) {
                    Spacer(Modifier.width(6.dp))
                    SearchMetaPill(
                        text = if (item.authority >= 4) "权威" else "可信",
                        emphasized = item.authority >= 4,
                    )
                }
            }
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (trimmedUrl.isNotEmpty()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .then(
                                if (canOpenUrl) {
                                    Modifier.clickable(
                                        onClickLabel = openLabel,
                                        role = Role.Button,
                                        onClick = onOpenUrl,
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = null,
                        tint =
                            if (canOpenUrl) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = host,
                            style = MaterialTheme.typography.labelMedium,
                            color =
                                if (canOpenUrl) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        SelectionContainer {
                            Text(
                                text = trimmedUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (snippet.isNotEmpty() || summary.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (snippet.isNotEmpty()) {
                        SelectionContainer {
                            Text(
                                text = snippet,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines =
                                    if (textExpanded) {
                                        Int.MAX_VALUE
                                    } else {
                                        DeepSeekWebSearchPresentationPolicy
                                            .COLLAPSED_TEXT_LINES
                                    },
                                overflow =
                                    if (textExpanded) {
                                        TextOverflow.Clip
                                    } else {
                                        TextOverflow.Ellipsis
                                    },
                            )
                        }
                    }
                    if (summary.isNotEmpty()) {
                        SelectionContainer {
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines =
                                    if (textExpanded) {
                                        Int.MAX_VALUE
                                    } else {
                                        DeepSeekWebSearchPresentationPolicy
                                            .COLLAPSED_TEXT_LINES
                                    },
                                overflow =
                                    if (textExpanded) {
                                        TextOverflow.Clip
                                    } else {
                                        TextOverflow.Ellipsis
                                    },
                            )
                        }
                    }
                    if (hasLongText) {
                        TextButton(
                            onClick = onToggleText,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text =
                                    stringResource(
                                        if (textExpanded) {
                                            R.string.deepseek_web_search_collapse_text
                                        } else {
                                            R.string.deepseek_web_search_expand_text
                                        }
                                    )
                            )
                        }
                    }
                }
            }
            if (hasContent) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = KiyoriUiShapes.control,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val contentStateLabel =
                            stringResource(
                                if (contentExpanded) R.string.collapse else R.string.expand
                            )
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(
                                        onClickLabel = contentStateLabel,
                                        role = Role.Button,
                                        onClick = onToggleContent,
                                    )
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.deepseek_web_search_content_title),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector =
                                    if (contentExpanded) {
                                        Icons.Default.ExpandLess
                                    } else {
                                        Icons.Default.ExpandMore
                                    },
                                contentDescription = contentStateLabel,
                            )
                        }
                        if (contentExpanded) {
                            SelectionContainer {
                                Text(
                                    text = item.content,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeepSeekWebSearchDetailLine(
    label: String,
    value: String,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}
