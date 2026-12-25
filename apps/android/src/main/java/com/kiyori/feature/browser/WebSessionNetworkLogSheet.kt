package com.kiyori.feature.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil.compose.SubcomposeAsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserNetworkEntry
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.BrowserDownloadEngine
import com.kiyori.runtime.browser.browser.BrowserDownloadSettingsStore
import com.kiyori.runtime.browser.browser.BrowserImageViewerItem
import com.kiyori.runtime.browser.browser.BrowserImageViewerSnapshot
import com.kiyori.runtime.browser.browser.BrowserNetworkLogEntryKind
import com.kiyori.runtime.browser.browser.BrowserNetworkRequestCategory
import com.kiyori.runtime.browser.browser.browserNetworkHost
import com.kiyori.runtime.browser.browser.browserNetworkUrlExtension
import com.kiyori.runtime.browser.browser.buildBrowserNetworkImageViewerSnapshot
import com.kiyori.runtime.browser.browser.compactBrowserNetworkLogUrl
import com.kiyori.runtime.browser.browser.filterBrowserNetworkLogEntries
import com.kiyori.runtime.browser.browser.isThirdPartyBrowserNetworkRequest
import com.kiyori.runtime.browser.browser.normalizeBrowserResourceIdentityUrl
import com.kiyori.runtime.browser.browser.resolveManualBrowserDownloadFileName
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.util.Locale

private const val NETWORK_LOG_TAG = "WebSessionNetworkLog"

internal enum class BrowserNetworkLogFilter(
    val category: BrowserNetworkRequestCategory?,
    val blockedOnly: Boolean = false,
) {
    ALL(null),
    VIDEO(BrowserNetworkRequestCategory.VIDEO),
    AUDIO(BrowserNetworkRequestCategory.AUDIO),
    IMAGE(BrowserNetworkRequestCategory.IMAGE),
    WEB(BrowserNetworkRequestCategory.WEB),
    SCRIPT(BrowserNetworkRequestCategory.SCRIPT),
    STYLE(BrowserNetworkRequestCategory.STYLE),
    DATA(BrowserNetworkRequestCategory.DATA),
    FONT(BrowserNetworkRequestCategory.FONT),
    OTHER(BrowserNetworkRequestCategory.OTHER),
    BLOCKED(null, blockedOnly = true),
}

@Composable
internal fun WebSessionBrowserNetworkLog(
    entries: List<WebSessionBrowserNetworkEntry>,
    currentPageUrl: String,
    onClear: () -> Unit,
    onBlockUrl: (String) -> Unit,
    onStartDownload: (String, String, String, BrowserDownloadEngine) -> Boolean,
    onPlayMediaCandidate: (String) -> Boolean,
    onDownloadMediaCandidate: (String) -> Boolean,
    onOpenPageSource: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val downloadSettingsStore = remember(context) { BrowserDownloadSettingsStore.getInstance(context) }
    var selectedFilter by rememberSaveable { mutableStateOf(BrowserNetworkLogFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var actionEntry by remember { mutableStateOf<WebSessionBrowserNetworkEntry?>(null) }
    var detailEntry by remember { mutableStateOf<WebSessionBrowserNetworkEntry?>(null) }
    var imageViewerSnapshot by remember { mutableStateOf<BrowserImageViewerSnapshot?>(null) }
    var pendingImageSaveItem by remember { mutableStateOf<BrowserImageViewerItem?>(null) }
    // 单趟后台计算全部 11 个筛选桶计数与过滤条目，消除组合期 O(11 × N) 重复遍历与主线程搜索卡顿。
    val logSnapshot by produceState(
        initialValue = computeBrowserNetworkLogSnapshot(entries, selectedFilter, query),
        key1 = entries,
        key2 = selectedFilter,
        key3 = query,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            computeBrowserNetworkLogSnapshot(entries, selectedFilter, query)
        }
    }
    val filteredEntries = logSnapshot.filteredEntries
    val filterCounts = logSnapshot.filterCounts
    val copiedMessage = stringResource(R.string.web_session_network_log_copied)
    val externalOpenFailedMessage = stringResource(R.string.web_session_network_log_external_open_failed)
    val startDownloadUrl: (String, String?) -> Unit = { url, mediaCandidateId ->
        val fileName = resolveManualBrowserDownloadFileName("", url, "")
        val accepted =
            mediaCandidateId?.let(onDownloadMediaCandidate)
                ?: onStartDownload(
                    fileName,
                    url,
                    "",
                    downloadSettingsStore.current.defaultEngine,
                )
        if (accepted) {
            snackbarFeedback.show(resources.getString(R.string.download_started, fileName))
        }
    }
    val startDownload: (WebSessionBrowserNetworkEntry) -> Unit = { entry ->
        startDownloadUrl(entry.url, entry.mediaCandidateId)
    }
    LaunchedEffect(pendingImageSaveItem) {
        pendingImageSaveItem?.let { item ->
            startDownloadUrl(item.url, item.mediaCandidateId)
            pendingImageSaveItem = null
        }
    }

    val mist = kiyoriMistBackdropColors()
    val headerCountText =
        if (entries.isEmpty()) {
            null
        } else if (filteredEntries.size == entries.size) {
            "${entries.size} 条"
        } else {
            "${filteredEntries.size}/${entries.size}"
        }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            WebSessionDrawerHeader(
                title = stringResource(R.string.web_session_network_log),
                leadingIcon = KiyoriActionIcons.networkLog,
                tone = WebSessionBrowserMenuTone.NETWORK_LOG,
                countText = headerCountText,
                keepActionsWithTitle = true,
                actions = {
                    WebSessionHeaderOutlinedActionButton(
                        title = stringResource(R.string.web_session_network_log_clear),
                        enabled = entries.isNotEmpty(),
                        tone = KiyoriSemanticTone.RED,
                        onClick = onClear,
                    )
                },
            )

            BrowserNetworkLogSearchField(
                value = query,
                onValueChange = { query = it },
                onClear = { query = "" },
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
            )

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrowserNetworkLogFilter.entries.forEach { filter ->
                    BrowserNetworkLogFilterChip(
                        label = browserNetworkLogFilterLabel(filter),
                        count = filterCounts[filter] ?: 0,
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                    )
                }
            }

            Text(
                text = stringResource(R.string.web_session_network_log_third_party_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
            )

            HorizontalDivider(
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.chromeHairline,
            )

            if (filteredEntries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WebSessionEmptyState(
                        icon = if (entries.isEmpty()) Icons.Outlined.Public else Icons.Outlined.Search,
                        title =
                            if (entries.isEmpty()) {
                                stringResource(R.string.web_session_network_log_empty)
                            } else {
                                stringResource(R.string.web_session_network_log_empty_filter)
                            },
                        tone = WebSessionBrowserMenuTone.NETWORK_LOG,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        top = 10.dp,
                        end = 14.dp,
                        bottom = 20.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = filteredEntries,
                        key = { _, entry ->
                            "${entry.documentToken}_${entry.kind}_${entry.resourceIdentity}_${entry.elementSelector}"
                        },
                        contentType = { _, _ -> "network_log_row" },
                    ) { _, entry ->
                        val canViewCurrentPageSource =
                            entry.kind == BrowserNetworkLogEntryKind.REQUEST &&
                                entry.isMainFrame &&
                                entry.category == BrowserNetworkRequestCategory.WEB &&
                                normalizeBrowserResourceIdentityUrl(entry.url) ==
                                normalizeBrowserResourceIdentityUrl(currentPageUrl)
                        BrowserNetworkLogRow(
                            entry = entry,
                            currentPageUrl = currentPageUrl,
                            canViewCurrentPageSource = canViewCurrentPageSource,
                            onClick = { actionEntry = entry },
                            onCopy = {
                                copyNetworkLogUrl(context, entry.url)
                                snackbarFeedback.show(copiedMessage)
                            },
                            onBlock = { onBlockUrl(entry.url) },
                            onDownload = { startDownload(entry) },
                            onPlay = { entry.mediaCandidateId?.let(onPlayMediaCandidate) },
                            onViewImage = {
                                imageViewerSnapshot =
                                    buildBrowserNetworkImageViewerSnapshot(
                                        entries = filteredEntries,
                                        selectedResourceIdentity = entry.resourceIdentity,
                                    )
                            },
                            onViewPageSource = onOpenPageSource,
                        )
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarFeedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }

    actionEntry?.let { entry ->
        val canViewCurrentPageSource =
            entry.kind == BrowserNetworkLogEntryKind.REQUEST &&
                entry.isMainFrame &&
                entry.category == BrowserNetworkRequestCategory.WEB &&
                normalizeBrowserResourceIdentityUrl(entry.url) ==
                normalizeBrowserResourceIdentityUrl(currentPageUrl)
        BrowserNetworkLogActionDialog(
            entry = entry,
            canViewCurrentPageSource = canViewCurrentPageSource,
            onDismiss = { actionEntry = null },
            onCopy = {
                copyNetworkLogUrl(context, entry.url)
                snackbarFeedback.show(copiedMessage)
                actionEntry = null
            },
            onDownload = {
                startDownload(entry)
                actionEntry = null
            },
            onPlay = {
                entry.mediaCandidateId?.let(onPlayMediaCandidate)
                actionEntry = null
            },
            onViewImage = {
                imageViewerSnapshot =
                    buildBrowserNetworkImageViewerSnapshot(
                        entries = filteredEntries,
                        selectedResourceIdentity = entry.resourceIdentity,
                    )
                actionEntry = null
            },
            onViewPageSource = {
                actionEntry = null
                onOpenPageSource()
            },
            onOpenExternal = {
                openNetworkLogUrlExternally(
                    context = context,
                    url = entry.url,
                    failureMessage = externalOpenFailedMessage,
                    onFeedback = snackbarFeedback::show,
                )
                actionEntry = null
            },
            onBlock = {
                // 浏览器规则所有者负责报告实际保存结果，包括重复规则或写入失败。
                onBlockUrl(entry.url)
                actionEntry = null
            },
            onViewDetails = {
                detailEntry = entry
                actionEntry = null
            },
        )
    }

    detailEntry?.let { entry ->
        BrowserNetworkLogDetailsDialog(
            entry = entry,
            onDismiss = { detailEntry = null },
            onCopy = {
                copyNetworkLogUrl(context, entry.url)
                snackbarFeedback.show(copiedMessage)
            },
        )
    }

    imageViewerSnapshot?.let { snapshot ->
        WebSessionBrowserImageViewer(
            snapshot = snapshot,
            onDismiss = { imageViewerSnapshot = null },
            onSave = { item ->
                pendingImageSaveItem = item
                imageViewerSnapshot = null
            },
        )
    }
}

@Composable
private fun BrowserNetworkLogSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriSearchField(
        value = value, onValueChange = onValueChange, modifier = modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.web_session_network_log_search_hint),
        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
        trailingIcon = { if (value.isNotBlank()) IconButton(onClick = onClear) {
            Icon(Icons.Outlined.Close, stringResource(R.string.clear), Modifier.size(18.dp))
        } },
    )
}

@Composable
private fun BrowserNetworkLogFilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    KiyoriCapsuleChip(
        label = "$label $count",
        selected = selected,
        onClick = onClick,
        compact = true,
    )
}

@Composable
private fun BrowserNetworkLogRow(
    entry: WebSessionBrowserNetworkEntry,
    currentPageUrl: String,
    canViewCurrentPageSource: Boolean,
    onClick: () -> Unit,
    onCopy: () -> Unit,
    onBlock: () -> Unit,
    onDownload: () -> Unit,
    onPlay: () -> Unit,
    onViewImage: () -> Unit,
    onViewPageSource: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val isElementEntry = entry.kind == BrowserNetworkLogEntryKind.ELEMENT
    val networkUrl = entry.url.startsWith("http://", true) || entry.url.startsWith("https://", true)
    val reducedMotion = rememberKiyoriReducedMotion()
    val thirdParty = isThirdPartyBrowserNetworkRequest(currentPageUrl, entry.url)
    val thirdPartyColors = KiyoriSemanticTone.ORANGE.resolveColors()
    val blockedColors = KiyoriSemanticTone.RED.resolveColors()
    val host = browserNetworkHost(entry.url).ifBlank { entry.url.substringBefore(':') }
    val timeText = remember(entry.lastSeenAt) { formatBrowserNetworkLogShortTime(entry.lastSeenAt) }

    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 14.dp,
        containerColor = if (entry.blocked) blockedColors.container.copy(alpha = 0.28f) else null,
        borderColor = if (entry.blocked) blockedColors.icon.copy(alpha = 0.28f) else null,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(KiyoriMotion.standardEffectsSpec(reducedMotion)),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (entry.category == BrowserNetworkRequestCategory.IMAGE && !isElementEntry) {
                    BrowserNetworkImageThumbnail(entry)
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BrowserNetworkTypeBadge(entry)
                        Text(
                            text = entry.method,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .background(mist.sunkenFill, KiyoriUiShapes.extraSmall)
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                        Text(
                            text = host,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (thirdParty) {
                            Text(
                                text = stringResource(R.string.web_session_network_log_third_party),
                                color = thirdPartyColors.content,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .background(thirdPartyColors.container, KiyoriUiShapes.extraSmall)
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                        if (entry.blocked) {
                            Text(
                                text = stringResource(R.string.web_session_network_log_filter_blocked),
                                color = blockedColors.content,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .background(blockedColors.container, KiyoriUiShapes.extraSmall)
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                        if (entry.requestCount > 1) {
                            Text(
                                text = "×${entry.requestCount}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = KiyoriTextStyles.tabular(KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall)),
                            )
                        }
                        if (timeText.isNotEmpty()) {
                            Text(
                                text = timeText,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                            )
                        }
                    }
                    Text(
                        text = compactBrowserNetworkLogUrl(entry.url),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isElementEntry) {
                        val selector = checkNotNull(entry.elementSelector) {
                            "Element network-log entry is missing its interception rule"
                        }
                        Text(
                            text = "网页元素 · 拦截规则",
                            color = blockedColors.icon,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = selector,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(mist.sunkenFill, KiyoriUiShapes.extraSmall)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    if (entry.blocked) {
                        Text(
                            text =
                                entry.blockingSourceName
                                    ?.takeIf(String::isNotBlank)
                                    ?: stringResource(R.string.web_session_network_log_blocked_by_custom),
                            color = blockedColors.icon,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            HorizontalDivider(
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.rowDivider,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrowserNetworkQuickActionPill(
                    icon = Icons.Outlined.ContentCopy,
                    label = stringResource(R.string.web_session_network_log_copy_link),
                    onClick = onCopy,
                )
                if (entry.mediaCandidateId != null && entry.category == BrowserNetworkRequestCategory.VIDEO) {
                    BrowserNetworkQuickActionPill(
                        icon = Icons.Filled.PlayArrow,
                        label = "播放",
                        tone = KiyoriSemanticTone.BLUE,
                        onClick = onPlay,
                    )
                }
                if (entry.category == BrowserNetworkRequestCategory.IMAGE && networkUrl) {
                    BrowserNetworkQuickActionPill(
                        icon = Icons.Outlined.Image,
                        label = "查看图片",
                        tone = KiyoriSemanticTone.PINK,
                        onClick = onViewImage,
                    )
                }
                if (canViewCurrentPageSource) {
                    BrowserNetworkQuickActionPill(
                        icon = Icons.Filled.Code,
                        label = stringResource(R.string.web_session_network_log_view_page_source),
                        tone = KiyoriSemanticTone.CYAN,
                        onClick = onViewPageSource,
                    )
                }
                if (!isElementEntry && networkUrl) {
                    BrowserNetworkQuickActionPill(
                        icon = Icons.Outlined.Download,
                        label = stringResource(R.string.web_session_network_log_download_resource),
                        tone = KiyoriSemanticTone.GREEN,
                        onClick = onDownload,
                    )
                    if (!entry.blocked) {
                        BrowserNetworkQuickActionPill(
                            icon = Icons.Filled.Block,
                            label = stringResource(R.string.web_session_network_log_block_url),
                            tone = KiyoriSemanticTone.RED,
                            onClick = onBlock,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserNetworkQuickActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tone: KiyoriSemanticTone? = null,
) {
    val mist = kiyoriMistBackdropColors()
    val toneColors = tone?.resolveColors()
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(KiyoriUiShapes.pill)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.kiyoriPressScale(interaction),
            shape = KiyoriUiShapes.pill,
            color = toneColors?.container?.copy(alpha = 0.55f) ?: mist.pillFill,
            border = BorderStroke(
                KiyoriSurfaceTokens.outlineWidth,
                toneColors?.icon?.copy(alpha = 0.28f) ?: mist.pillHairline,
            ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = toneColors?.icon ?: MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = toneColors?.content ?: MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BrowserNetworkImageThumbnail(
    entry: WebSessionBrowserNetworkEntry,
) {
    val mist = kiyoriMistBackdropColors()
    val context = LocalContext.current
    val request =
        remember(entry.resourceIdentity, entry.requestHeaders) {
            buildBrowserResourceImageRequest(
                context = context,
                url = entry.url,
                requestHeaders = entry.requestHeaders,
                thumbnail = true,
            )
        }
    SubcomposeAsyncImage(
        model = request,
        contentDescription = null,
        modifier =
            Modifier
                .size(52.dp)
                .clip(KiyoriUiShapes.small)
                .background(mist.sunkenFill),
        contentScale = ContentScale.Crop,
        loading = {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "IMG",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
                )
            }
        },
        error = {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = browserNetworkUrlExtension(entry.url).uppercase(Locale.ROOT).ifBlank { "IMG" },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
                )
            }
        },
    )
}

@Composable
private fun BrowserNetworkTypeBadge(entry: WebSessionBrowserNetworkEntry) {
    val colors =
        if (entry.blocked) {
            KiyoriSemanticTone.RED.resolveColors()
        } else {
            browserNetworkTone(entry.category).resolveColors()
        }
    val extension = browserNetworkUrlExtension(entry.url)
    val label =
        if (entry.kind == BrowserNetworkLogEntryKind.ELEMENT) {
            "DOM"
        } else if (entry.blocked) {
            "BLOCK"
        } else {
            extension.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
                ?: when (entry.category) {
                    BrowserNetworkRequestCategory.VIDEO -> "VIDEO"
                    BrowserNetworkRequestCategory.AUDIO -> "AUDIO"
                    BrowserNetworkRequestCategory.IMAGE -> "IMG"
                    BrowserNetworkRequestCategory.WEB -> "WEB"
                    BrowserNetworkRequestCategory.SCRIPT -> "JS"
                    BrowserNetworkRequestCategory.STYLE -> "CSS"
                    BrowserNetworkRequestCategory.DATA -> "DATA"
                    BrowserNetworkRequestCategory.FONT -> "FONT"
                    BrowserNetworkRequestCategory.OTHER -> "REQ"
                }
        }
    Text(
        text = label,
        color = colors.content,
        style = KiyoriTextStyles.mono(MaterialTheme.typography.labelSmall),
        fontWeight = FontWeight.SemiBold,
        modifier =
            Modifier
                .widthIn(min = 34.dp, max = 56.dp)
                .background(colors.container, KiyoriUiShapes.extraSmall)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun BrowserNetworkLogActionDialog(
    entry: WebSessionBrowserNetworkEntry,
    canViewCurrentPageSource: Boolean,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onPlay: () -> Unit,
    onViewImage: () -> Unit,
    onViewPageSource: () -> Unit,
    onDownload: () -> Unit,
    onOpenExternal: () -> Unit,
    onBlock: () -> Unit,
    onViewDetails: () -> Unit,
) {
    val isElementEntry = entry.kind == BrowserNetworkLogEntryKind.ELEMENT
    val networkUrl = entry.url.startsWith("http://", true) || entry.url.startsWith("https://", true)
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = KiyoriActionIcons.networkLog,
            tone = WebSessionBrowserMenuTone.NETWORK_LOG,
            title = stringResource(R.string.web_session_network_log_action_title),
            modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp),
        ) {
            BrowserNetworkLogActionRow(
                icon = Icons.Outlined.ContentCopy,
                title = stringResource(R.string.web_session_network_log_copy_link),
                tone = KiyoriSemanticTone.PURPLE,
                onClick = onCopy,
            )
            if (
                entry.mediaCandidateId != null &&
                    entry.category == BrowserNetworkRequestCategory.VIDEO
            ) {
                BrowserNetworkLogActionRow(
                    icon = Icons.Filled.PlayArrow,
                    title = "播放视频",
                    tone = KiyoriSemanticTone.BLUE,
                    onClick = onPlay,
                )
            } else if (entry.category == BrowserNetworkRequestCategory.AUDIO) {
                BrowserNetworkUnavailableActionRow(
                    title = "播放音乐",
                    description = "内置音乐播放器尚未实现",
                )
            }
            if (entry.category == BrowserNetworkRequestCategory.IMAGE && networkUrl) {
                BrowserNetworkLogActionRow(
                    icon = Icons.Outlined.Image,
                    title = "查看图片",
                    tone = KiyoriSemanticTone.PINK,
                    onClick = onViewImage,
                )
            }
            if (canViewCurrentPageSource) {
                BrowserNetworkLogActionRow(
                    icon = Icons.Filled.Code,
                    title = stringResource(R.string.web_session_network_log_view_page_source),
                    tone = KiyoriSemanticTone.CYAN,
                    onClick = onViewPageSource,
                )
            }
            if (!isElementEntry && networkUrl) {
                BrowserNetworkLogActionRow(
                    icon = Icons.Outlined.Download,
                    title = stringResource(R.string.web_session_network_log_download_resource),
                    tone = KiyoriSemanticTone.GREEN,
                    onClick = onDownload,
                )
                BrowserNetworkLogActionRow(
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    title = stringResource(R.string.web_session_network_log_open_external),
                    tone = KiyoriSemanticTone.BLUE,
                    onClick = onOpenExternal,
                )
                if (!entry.blocked) {
                    BrowserNetworkLogActionRow(
                        icon = Icons.Filled.Block,
                        title = stringResource(R.string.web_session_network_log_block_url),
                        tone = KiyoriSemanticTone.RED,
                        onClick = onBlock,
                    )
                }
            }
            BrowserNetworkLogActionRow(
                icon = Icons.Filled.Info,
                title = stringResource(R.string.web_session_network_log_view_details),
                tone = KiyoriSemanticTone.CYAN,
                onClick = onViewDetails,
                drawDivider = false,
            )
        }
    }
}

@Composable
private fun BrowserNetworkUnavailableActionRow(
    title: String,
    description: String,
) {
    val mist = kiyoriMistBackdropColors()
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = description,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            style = MaterialTheme.typography.labelSmall,
        )
    }
    HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
}

@Composable
private fun BrowserNetworkLogActionRow(
    icon: ImageVector,
    title: String,
    tone: KiyoriSemanticTone,
    onClick: () -> Unit,
    drawDivider: Boolean = true,
) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .kiyoriPressScale(interaction)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 32.dp,
                iconSize = 17.dp,
                shape = KiyoriUiShapes.small,
                toneIsAuthoritative = true,
            )
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        if (drawDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.rowDivider,
            )
        }
    }
}

@Composable
private fun BrowserNetworkLogDetailsDialog(
    entry: WebSessionBrowserNetworkEntry,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = KiyoriActionIcons.networkLog,
            tone = WebSessionBrowserMenuTone.NETWORK_LOG,
            title = stringResource(R.string.web_session_network_log_details_title),
            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).heightIn(max = 560.dp),
        ) {
            Column(
                modifier =
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BrowserNetworkLogDetailRow(
                    stringResource(R.string.web_session_network_log_detail_method),
                    entry.method,
                    monospace = true,
                )
                BrowserNetworkLogDetailRow(
                    stringResource(R.string.web_session_network_log_detail_type),
                    browserNetworkCategoryLabel(entry.category),
                )
                BrowserNetworkLogDetailRow(
                    stringResource(R.string.web_session_network_log_detail_frame),
                    stringResource(
                        if (entry.isMainFrame) {
                            R.string.web_session_network_log_main_frame
                        } else {
                            R.string.web_session_network_log_subresource
                        },
                    ),
                )
                BrowserNetworkLogDetailRow(
                    stringResource(R.string.web_session_network_log_detail_first_seen),
                    formatBrowserNetworkLogDateTime(entry.firstSeenAt),
                    tabular = true,
                )
                BrowserNetworkLogDetailRow(
                    stringResource(R.string.web_session_network_log_detail_last_seen),
                    formatBrowserNetworkLogDateTime(entry.lastSeenAt),
                    tabular = true,
                )
                BrowserNetworkLogDetailRow(
                    stringResource(R.string.web_session_network_log_detail_request_count),
                    entry.requestCount.toString(),
                    tabular = true,
                )
                BrowserNetworkLogDetailRow(
                    stringResource(R.string.web_session_network_log_detail_url),
                    entry.url,
                    monospace = true,
                    codeWell = true,
                )
                if (entry.kind == BrowserNetworkLogEntryKind.ELEMENT) {
                    BrowserNetworkLogDetailRow(
                        "网页元素",
                        "DOM",
                        monospace = true,
                    )
                    BrowserNetworkLogDetailRow(
                        "拦截规则",
                        checkNotNull(entry.elementSelector) {
                            "Element network-log entry is missing its interception rule"
                        },
                        monospace = true,
                        codeWell = true,
                    )
                }
                BrowserNetworkLogDetailRow(
                    stringResource(R.string.web_session_network_log_detail_result),
                    stringResource(
                        if (entry.blocked) {
                            R.string.web_session_network_log_result_blocked
                        } else {
                            R.string.web_session_network_log_result_allowed
                        },
                    ),
                )
                entry.blockingSourceName?.takeIf(String::isNotBlank)?.let { sourceName ->
                    BrowserNetworkLogDetailRow(
                        stringResource(R.string.web_session_network_log_detail_block_source),
                        sourceName,
                    )
                }
                entry.blockingRule?.takeIf(String::isNotBlank)?.let { rule ->
                    BrowserNetworkLogDetailRow(
                        stringResource(R.string.web_session_network_log_detail_block_rule),
                        rule,
                        monospace = true,
                        codeWell = true,
                    )
                }
            }
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
            Row(modifier = Modifier.fillMaxWidth()) {
                val dismissInteraction = remember { MutableInteractionSource() }
                val copyInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .kiyoriPressScale(dismissInteraction)
                            .clickable(
                                interactionSource = dismissInteraction,
                                indication = ripple(),
                                role = Role.Button,
                                onClick = onDismiss,
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .kiyoriPressScale(copyInteraction)
                            .clickable(
                                interactionSource = copyInteraction,
                                indication = ripple(),
                                role = Role.Button,
                                onClick = onCopy,
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.web_session_network_log_copy_link),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private fun browserNetworkTone(category: BrowserNetworkRequestCategory): KiyoriSemanticTone =
    when (category) {
        BrowserNetworkRequestCategory.VIDEO -> KiyoriSemanticTone.CYAN
        BrowserNetworkRequestCategory.AUDIO -> KiyoriSemanticTone.PURPLE
        BrowserNetworkRequestCategory.IMAGE -> KiyoriSemanticTone.PINK
        BrowserNetworkRequestCategory.WEB -> KiyoriSemanticTone.BLUE
        BrowserNetworkRequestCategory.SCRIPT -> KiyoriSemanticTone.PURPLE
        BrowserNetworkRequestCategory.STYLE -> KiyoriSemanticTone.CYAN
        BrowserNetworkRequestCategory.DATA -> KiyoriSemanticTone.GREEN
        BrowserNetworkRequestCategory.FONT -> KiyoriSemanticTone.ORANGE
        BrowserNetworkRequestCategory.OTHER -> KiyoriSemanticTone.ORANGE
    }

@Composable
private fun BrowserNetworkLogDetailRow(
    label: String,
    value: String,
    monospace: Boolean = false,
    tabular: Boolean = false,
    codeWell: Boolean = false,
) {
    val mist = kiyoriMistBackdropColors()
    val baseStyle = MaterialTheme.typography.bodyMedium
    val resolvedStyle = when {
        monospace && tabular -> KiyoriTextStyles.tabular(KiyoriTextStyles.mono(MaterialTheme.typography.bodySmall))
        monospace -> KiyoriTextStyles.mono(MaterialTheme.typography.bodySmall)
        tabular -> KiyoriTextStyles.tabular(baseStyle)
        else -> baseStyle
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
        )
        if (codeWell) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.small,
                color = mist.sunkenFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                SelectionContainer {
                    Text(
                        text = value,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = resolvedStyle,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        } else {
            SelectionContainer {
                Text(
                    text = value,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = resolvedStyle,
                )
            }
        }
    }
}

private val BROWSER_NETWORK_LOG_SHORT_TIME_FORMATTER: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")

private fun formatBrowserNetworkLogShortTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return ""
    return java.time.Instant.ofEpochMilli(epochMillis)
        .atZone(java.time.ZoneId.systemDefault())
        .format(BROWSER_NETWORK_LOG_SHORT_TIME_FORMATTER)
}

@Composable
private fun browserNetworkLogFilterLabel(filter: BrowserNetworkLogFilter): String =
    stringResource(
        when (filter) {
            BrowserNetworkLogFilter.ALL -> R.string.web_session_network_log_filter_all
            BrowserNetworkLogFilter.VIDEO -> R.string.web_session_network_log_filter_video
            BrowserNetworkLogFilter.AUDIO -> R.string.web_session_network_log_filter_audio
            BrowserNetworkLogFilter.IMAGE -> R.string.web_session_network_log_filter_image
            BrowserNetworkLogFilter.WEB -> R.string.web_session_network_log_filter_web
            BrowserNetworkLogFilter.SCRIPT -> R.string.web_session_network_log_filter_script
            BrowserNetworkLogFilter.STYLE -> R.string.web_session_network_log_filter_style
            BrowserNetworkLogFilter.DATA -> R.string.web_session_network_log_filter_data
            BrowserNetworkLogFilter.FONT -> R.string.web_session_network_log_filter_font
            BrowserNetworkLogFilter.OTHER -> R.string.web_session_network_log_filter_other
            BrowserNetworkLogFilter.BLOCKED -> R.string.web_session_network_log_filter_blocked
        },
    )

@Composable
private fun browserNetworkCategoryLabel(category: BrowserNetworkRequestCategory): String =
    stringResource(
        when (category) {
            BrowserNetworkRequestCategory.VIDEO -> R.string.web_session_network_log_filter_video
            BrowserNetworkRequestCategory.AUDIO -> R.string.web_session_network_log_filter_audio
            BrowserNetworkRequestCategory.IMAGE -> R.string.web_session_network_log_filter_image
            BrowserNetworkRequestCategory.WEB -> R.string.web_session_network_log_filter_web
            BrowserNetworkRequestCategory.SCRIPT -> R.string.web_session_network_log_filter_script
            BrowserNetworkRequestCategory.STYLE -> R.string.web_session_network_log_filter_style
            BrowserNetworkRequestCategory.DATA -> R.string.web_session_network_log_filter_data
            BrowserNetworkRequestCategory.FONT -> R.string.web_session_network_log_filter_font
            BrowserNetworkRequestCategory.OTHER -> R.string.web_session_network_log_filter_other
        },
    )

private fun copyNetworkLogUrl(context: Context, url: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Kiyori network request", url))
}

private val BROWSER_NETWORK_LOG_DATETIME_FORMATTER: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

internal fun formatBrowserNetworkLogDateTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return ""
    return java.time.Instant.ofEpochMilli(epochMillis)
        .atZone(java.time.ZoneId.systemDefault())
        .format(BROWSER_NETWORK_LOG_DATETIME_FORMATTER)
}

@Immutable
internal data class BrowserNetworkLogSnapshot(
    val filterCounts: Map<BrowserNetworkLogFilter, Int>,
    val filteredEntries: List<WebSessionBrowserNetworkEntry>,
)

/**
 * 单趟计算全部 11 个网络日志筛选桶计数与当前过滤列表，避免组合期 O(11 × N) 全量扫描。
 */
internal fun computeBrowserNetworkLogSnapshot(
    entries: List<WebSessionBrowserNetworkEntry>,
    selectedFilter: BrowserNetworkLogFilter,
    query: String,
): BrowserNetworkLogSnapshot {
    val categoryCounts = java.util.EnumMap<BrowserNetworkRequestCategory, Int>(BrowserNetworkRequestCategory::class.java)
    var blockedCount = 0
    for (entry in entries) {
        if (entry.blocked) blockedCount++
        categoryCounts[entry.category] = (categoryCounts[entry.category] ?: 0) + 1
    }
    val counts = java.util.EnumMap<BrowserNetworkLogFilter, Int>(BrowserNetworkLogFilter::class.java)
    for (filter in BrowserNetworkLogFilter.entries) {
        counts[filter] = when {
            filter.blockedOnly -> blockedCount
            filter.category == null -> entries.size
            else -> categoryCounts[filter.category] ?: 0
        }
    }
    val filtered = filterBrowserNetworkLogEntries(
        entries = entries,
        category = selectedFilter.category,
        query = query,
        blockedOnly = selectedFilter.blockedOnly,
    )
    return BrowserNetworkLogSnapshot(
        filterCounts = counts,
        filteredEntries = filtered,
    )
}

private fun openNetworkLogUrlExternally(
    context: Context,
    url: String,
    failureMessage: String,
    onFeedback: (String) -> Unit,
) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, url.toUri())
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure { error ->
        AppLogger.e(NETWORK_LOG_TAG, "Failed to open recorded request URL externally", error)
        onFeedback(failureMessage)
    }
}
