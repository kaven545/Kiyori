package com.kiyori.feature.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserMediaCandidate
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.browser.browser.BrowserMediaCandidateVideoFormat
import com.kiyori.runtime.browser.browser.BrowserMediaKind
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriEmptyState
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSheetActionRow
import com.kiyori.ui.components.KiyoriSheetBackHandler
import com.kiyori.ui.components.KiyoriStatusChip
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

private const val ALL_MEDIA_FORMATS = "ALL"
private const val AUDIO_MEDIA_FORMAT = "AUDIO"

internal fun resolveBrowserMediaFormatFilter(
    selectedFormat: String,
    availableFormats: List<BrowserMediaCandidateVideoFormat>,
    hasAudio: Boolean,
): String = when {
    selectedFormat == ALL_MEDIA_FORMATS -> ALL_MEDIA_FORMATS
    selectedFormat == AUDIO_MEDIA_FORMAT && hasAudio -> AUDIO_MEDIA_FORMAT
    availableFormats.any { it.name == selectedFormat } -> selectedFormat
    else -> ALL_MEDIA_FORMATS
}

@Composable
internal fun WebSessionMediaCandidateSheet(
    candidates: List<WebSessionBrowserMediaCandidate>,
    onPlay: (String) -> Boolean,
    onDownload: (String) -> Boolean,
    onClear: () -> Unit,
    onPlayWhileDownloading: (String) -> Boolean = { false },
    onPlayFloating: ((String) -> Boolean)? = null,
) {
    val context = LocalContext.current
    val mist = kiyoriMistBackdropColors()
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val reducedMotion = rememberKiyoriReducedMotion()
    var selectedFormat by rememberSaveable { mutableStateOf(ALL_MEDIA_FORMATS) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var orderedFormats by remember {
        mutableStateOf<List<BrowserMediaCandidateVideoFormat>>(emptyList())
    }
    var actionCandidate by remember { mutableStateOf<WebSessionBrowserMediaCandidate?>(null) }
    var linkCandidate by remember { mutableStateOf<WebSessionBrowserMediaCandidate?>(null) }
    val availableFormats =
        remember(candidates) {
            candidates
                .filter { it.mediaKind == BrowserMediaKind.VIDEO }
                .map(WebSessionBrowserMediaCandidate::videoFormat)
                .distinct()
        }
    val hasAudio = candidates.any { it.mediaKind == BrowserMediaKind.AUDIO }
    val effectiveSelectedFormat = resolveBrowserMediaFormatFilter(selectedFormat, availableFormats, hasAudio)
    LaunchedEffect(availableFormats, effectiveSelectedFormat) {
        orderedFormats =
            orderedFormats.filter { it in availableFormats } +
                availableFormats.filterNot { it in orderedFormats }
        selectedFormat = effectiveSelectedFormat
    }
    LaunchedEffect(candidates) {
        // 清空或导航后不能继续操作旧候选的快照。
        if (candidates.isEmpty()) searchQuery = ""
        actionCandidate = actionCandidate?.let { previous -> candidates.find { it.id == previous.id } }
        linkCandidate = linkCandidate?.let { previous -> candidates.find { it.id == previous.id } }
    }
    val visibleCandidates =
        remember(candidates, effectiveSelectedFormat, searchQuery) {
            val byFormat =
                when (effectiveSelectedFormat) {
                    ALL_MEDIA_FORMATS -> candidates
                    AUDIO_MEDIA_FORMAT ->
                        candidates.filter { it.mediaKind == BrowserMediaKind.AUDIO }
                    else ->
                        candidates.filter {
                            it.mediaKind == BrowserMediaKind.VIDEO &&
                                it.videoFormat.name == effectiveSelectedFormat
                        }
                }
            val query = searchQuery.trim().lowercase(Locale.ROOT)
            if (query.isEmpty()) {
                byFormat
            } else {
                byFormat.filter { candidate ->
                    candidate.url.lowercase(Locale.ROOT).contains(query) ||
                        candidate.rankingSummary.lowercase(Locale.ROOT).contains(query) ||
                        candidate.videoFormat.displayName.lowercase(Locale.ROOT).contains(query)
                }
            }
        }

    KiyoriSheetBackHandler(enabled = searchQuery.isNotBlank()) {
        searchQuery = ""
    }

    Box(modifier = Modifier.fillMaxSize().kiyoriMistBackdrop(mist, glow = false)) {
        Column(modifier = Modifier.fillMaxSize()) {
            BrowserMediaCandidateHeader(
                candidateCount = candidates.size,
                onClear = onClear,
            )
            AnimatedVisibility(
                visible = candidates.size >= 4,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    WebSessionSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        onClear = { searchQuery = "" },
                        placeholder = "筛选链接、格式或来源",
                        tone = WebSessionBrowserMenuTone.FLOATING_SNIFFER,
                    )
                }
            }
            if (candidates.isNotEmpty()) {
                BrowserMediaFormatFilters(
                    candidates = candidates,
                    orderedFormats = orderedFormats,
                    selectedFormat = effectiveSelectedFormat,
                    onSelect = { selectedFormat = it },
                )
            }

            if (candidates.isEmpty()) {
                BrowserMediaCandidateEmptyState()
            } else if (visibleCandidates.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WebSessionEmptyState(
                        icon = Icons.Outlined.Search,
                        title = "没有匹配的音视频资源",
                        message = "尝试切换格式筛选或清空关键词后重试。",
                        tone = WebSessionBrowserMenuTone.FLOATING_SNIFFER,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding =
                        PaddingValues(
                            start = 16.dp,
                            top = 10.dp,
                            end = 16.dp,
                            bottom = 24.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(visibleCandidates, key = WebSessionBrowserMediaCandidate::id) { candidate ->
                        BrowserMediaCandidateCard(
                            candidate = candidate,
                            onOpenActions = { actionCandidate = candidate },
                            onPlay = { onPlay(candidate.id) },
                            onPlayFloating =
                                if (candidate.mediaKind == BrowserMediaKind.VIDEO && onPlayFloating != null) {
                                    { onPlayFloating(candidate.id) }
                                } else {
                                    null
                                },
                            onPlayWhileDownloading = { onPlayWhileDownloading(candidate.id) },
                            onDownload = { onDownload(candidate.id) },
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

    actionCandidate?.let { candidate ->
        BrowserMediaCandidateActionDialog(
            candidate = candidate,
            canPlayFloating = candidate.mediaKind == BrowserMediaKind.VIDEO && onPlayFloating != null,
            onDismiss = { actionCandidate = null },
            onPlay = {
                onPlay(candidate.id)
                actionCandidate = null
            },
            onPlayWhileDownloading = {
                onPlayWhileDownloading(candidate.id)
                actionCandidate = null
            },
            onPlayFloating = {
                onPlayFloating?.invoke(candidate.id)
                actionCandidate = null
            },
            onDownload = {
                onDownload(candidate.id)
                actionCandidate = null
            },
            onCopy = {
                copyBrowserMediaCandidateUrl(context, candidate.url, snackbarFeedback::show)
                actionCandidate = null
            },
            onViewLink = {
                linkCandidate = candidate
                actionCandidate = null
            },
        )
    }

    linkCandidate?.let { candidate ->
        BrowserMediaCandidateLinkDialog(
            candidate = candidate,
            onDismiss = { linkCandidate = null },
            onCopy = { copyBrowserMediaCandidateUrl(context, candidate.url, snackbarFeedback::show) },
        )
    }
}

@Composable
private fun BrowserMediaCandidateHeader(
    candidateCount: Int,
    onClear: () -> Unit,
) {
    WebSessionDrawerHeader(
        title = "资源嗅探",
        leadingIcon = KiyoriActionIcons.mediaDiscovery,
        tone = WebSessionBrowserMenuTone.FLOATING_SNIFFER,
        countText = if (candidateCount > 0) "$candidateCount 项" else null,
        keepActionsWithTitle = true,
        actions = {
            WebSessionHeaderOutlinedActionButton(
                title = "清空",
                enabled = candidateCount > 0,
                tone = KiyoriSemanticTone.RED,
                onClick = onClear,
            )
        },
    )
}

@Composable
private fun BrowserMediaFormatFilters(
    candidates: List<WebSessionBrowserMediaCandidate>,
    orderedFormats: List<BrowserMediaCandidateVideoFormat>,
    selectedFormat: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BrowserMediaFormatChip(
            label = "全部",
            count = candidates.size,
            selected = selectedFormat == ALL_MEDIA_FORMATS,
            onClick = { onSelect(ALL_MEDIA_FORMATS) },
        )
        val audioCount = candidates.count { it.mediaKind == BrowserMediaKind.AUDIO }
        if (audioCount > 0) {
            BrowserMediaFormatChip(
                label = "音频",
                count = audioCount,
                selected = selectedFormat == AUDIO_MEDIA_FORMAT,
                onClick = { onSelect(AUDIO_MEDIA_FORMAT) },
            )
        }
        orderedFormats.forEach { format ->
            BrowserMediaFormatChip(
                label = format.displayName,
                count = candidates.count { it.videoFormat == format },
                selected = selectedFormat == format.name,
                onClick = { onSelect(format.name) },
            )
        }
    }
}

@Composable
private fun BrowserMediaFormatChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    KiyoriCapsuleChip(
        label = "$label $count",
        selected = selected,
        compact = true,
        onClick = onClick,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowserMediaCandidateCard(
    candidate: WebSessionBrowserMediaCandidate,
    onOpenActions: () -> Unit,
    onPlay: () -> Unit,
    onPlayFloating: (() -> Unit)?,
    onPlayWhileDownloading: () -> Unit,
    onDownload: () -> Unit,
) {
    val greenColors = KiyoriSemanticTone.GREEN.resolveColors()
    val isAudio = candidate.mediaKind == BrowserMediaKind.AUDIO
    val mediaTone = if (isAudio) KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.BLUE
    val mediaToneColors = mediaTone.resolveColors()
    val mistColors = kiyoriMistBackdropColors()
    val cardInteraction = remember { MutableInteractionSource() }
    val displayTitle = remember(candidate.url) { browserMediaCandidateDisplayTitle(candidate.url) }
    val displayHost = remember(candidate.url) { browserMediaCandidateDisplayHost(candidate.url) }
    val durationText = browserMediaDurationLabel(candidate)
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .kiyoriPressScale(cardInteraction)
                .clip(KiyoriUiShapes.groupCard)
                .combinedClickable(
                    interactionSource = cardInteraction,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = onOpenActions,
                    onLongClick = onOpenActions,
                ),
        shape = KiyoriUiShapes.groupCard,
        color = mistColors.cardFill,
        border = BorderStroke(
            width = KiyoriSurfaceTokens.outlineWidth,
            color = if (candidate.isRecommended) {
                greenColors.icon.copy(alpha = 0.35f)
            } else {
                mistColors.cardHairline
            },
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(mediaToneColors.container),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isAudio) Icons.Filled.MusicNote else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = mediaToneColors.icon,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = displayTitle.ifBlank { displayHost.ifBlank { candidate.url } },
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val metaLine = buildList {
                        if (displayHost.isNotBlank()) add(displayHost)
                        if (durationText.isNotBlank()) add(durationText)
                        val factualSummary = candidate.rankingSummary.trim()
                        if (factualSummary.isNotBlank()) add(factualSummary)
                    }.joinToString(" · ")
                    if (metaLine.isNotBlank()) {
                        Text(
                            text = metaLine,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KiyoriStatusChip(
                        text = if (isAudio) "音频" else candidate.videoFormat.displayName,
                        tone = if (isAudio) KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.ORANGE,
                    )
                    if (candidate.isRecommended) {
                        KiyoriStatusChip(
                            text = "推荐",
                            tone = KiyoriSemanticTone.GREEN,
                            showDot = true,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrowserMediaActionPill(
                    label = "播放",
                    icon = if (isAudio) Icons.Filled.MusicNote else Icons.Filled.PlayArrow,
                    emphasized = true,
                    enabled = candidate.directPlaybackReady,
                    onClick = onPlay,
                    modifier = Modifier.weight(1f),
                )
                BrowserMediaActionPill(
                    label = "边下边播",
                    icon = Icons.Outlined.Downloading,
                    emphasized = false,
                    enabled = candidate.downloadReady && candidate.directPlaybackReady,
                    onClick = onPlayWhileDownloading,
                    modifier = Modifier.weight(1.15f),
                )
                BrowserMediaActionPill(
                    label = "下载",
                    icon = Icons.Outlined.Download,
                    emphasized = false,
                    enabled = candidate.downloadReady,
                    onClick = onDownload,
                    modifier = Modifier.weight(0.95f),
                )
                if (onPlayFloating != null) {
                    val floatInteraction = remember { MutableInteractionSource() }
                    Surface(
                        modifier = Modifier
                            .size(38.dp)
                            .alpha(if (candidate.directPlaybackReady) 1f else 0.4f)
                            .kiyoriPressScale(floatInteraction, enabled = candidate.directPlaybackReady)
                            .clip(CircleShape)
                            .combinedClickable(
                                interactionSource = floatInteraction,
                                indication = ripple(),
                                enabled = candidate.directPlaybackReady,
                                role = Role.Button,
                                onClick = onPlayFloating,
                            ),
                        shape = CircleShape,
                        color = mistColors.pillFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.pillHairline),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.PictureInPictureAlt,
                                contentDescription = "悬浮小窗播放",
                                tint = WebSessionBrowserMenuTone.FLOATING_SNIFFER.resolveColors().icon,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserMediaActionPill(
    label: String,
    icon: ImageVector,
    emphasized: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mist = kiyoriMistBackdropColors()
    val accent = WebSessionBrowserMenuTone.FLOATING_SNIFFER.resolveColors()
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .heightIn(min = 38.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .kiyoriPressScale(interaction, enabled = enabled)
            .clip(KiyoriUiShapes.pill)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = KiyoriUiShapes.pill,
        color = if (emphasized) accent.container else mist.pillFill,
        contentColor = if (emphasized) accent.icon else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            KiyoriSurfaceTokens.outlineWidth,
            if (emphasized) accent.icon.copy(alpha = 0.30f) else mist.pillHairline,
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(15.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BrowserMediaCandidateEmptyState() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        KiyoriGlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 20.dp,
        ) {
            KiyoriEmptyState(
                title = "当前网页暂未发现可识别的音视频资源",
                message = "播放网页中的音视频后，可识别的媒体链接会自动出现在这里。",
                icon = KiyoriActionIcons.mediaDiscovery,
                tone = KiyoriSemanticTone.ORANGE,
            )
        }
    }
}

@Composable
private fun BrowserMediaCandidateActionDialog(
    candidate: WebSessionBrowserMediaCandidate,
    canPlayFloating: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onPlayWhileDownloading: () -> Unit,
    onPlayFloating: () -> Unit,
    onDownload: () -> Unit,
    onCopy: () -> Unit,
    onViewLink: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val isAudio = candidate.mediaKind == BrowserMediaKind.AUDIO
    val displayTitle = remember(candidate.url) { browserMediaCandidateDisplayTitle(candidate.url) }
    val displayHost = remember(candidate.url) { browserMediaCandidateDisplayHost(candidate.url) }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "资源操作",
            onClose = dismissDrawer,
            compact = true,
        ) {
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    WebSessionBrowserMenuIconBadge(
                        imageVector = KiyoriActionIcons.mediaDiscovery,
                        tone = WebSessionBrowserMenuTone.FLOATING_SNIFFER,
                        contentDescription = null,
                        containerSize = 36.dp,
                        iconSize = 18.dp,
                        shape = KiyoriUiShapes.control,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = displayTitle.ifBlank { candidate.url },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (displayHost.isNotBlank()) {
                            Text(
                                text = displayHost,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    KiyoriStatusChip(
                        text = if (isAudio) "音频" else candidate.videoFormat.displayName,
                        tone = if (isAudio) KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.ORANGE,
                    )
                }
            }

            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
            ) {
                KiyoriSheetActionRow(
                    title = if (isAudio) "播放音频" else "播放视频",
                    icon = if (isAudio) Icons.Filled.MusicNote else Icons.Filled.PlayArrow,
                    iconTone = KiyoriSemanticTone.BLUE,
                    enabled = candidate.directPlaybackReady,
                    onClick = onPlay,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                KiyoriSheetActionRow(
                    title = "边下边播",
                    icon = Icons.Outlined.Downloading,
                    iconTone = KiyoriSemanticTone.CYAN,
                    enabled = candidate.downloadReady && candidate.directPlaybackReady,
                    onClick = onPlayWhileDownloading,
                )
                if (canPlayFloating) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        thickness = KiyoriSurfaceTokens.outlineWidth,
                        color = mist.rowDivider,
                    )
                    KiyoriSheetActionRow(
                        title = "悬浮小窗播放",
                        icon = Icons.Outlined.PictureInPictureAlt,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        enabled = candidate.directPlaybackReady,
                        onClick = onPlayFloating,
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                KiyoriSheetActionRow(
                    title = "下载资源",
                    icon = Icons.Outlined.Download,
                    iconTone = KiyoriSemanticTone.GREEN,
                    enabled = candidate.downloadReady,
                    onClick = onDownload,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                KiyoriSheetActionRow(
                    title = "复制链接",
                    icon = Icons.Outlined.ContentCopy,
                    iconTone = KiyoriSemanticTone.PURPLE,
                    onClick = onCopy,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                KiyoriSheetActionRow(
                    title = "查看链接",
                    icon = Icons.Filled.Info,
                    iconTone = KiyoriSemanticTone.CYAN,
                    onClick = onViewLink,
                )
            }
        }
    }
}

@Composable
private fun BrowserMediaCandidateLinkDialog(
    candidate: WebSessionBrowserMediaCandidate,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = KiyoriActionIcons.mediaDiscovery,
            tone = WebSessionBrowserMenuTone.FLOATING_SNIFFER,
            title = "资源链接",
            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).heightIn(max = 520.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(16.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = mist.sunkenFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    SelectionContainer(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = candidate.url,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
            HorizontalDivider(
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.rowDivider,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = KiyoriUiShapes.control,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Text(text = "关闭", style = MaterialTheme.typography.bodySmall)
                }
                KiyoriPrimaryButton(
                    text = "复制",
                    onClick = onCopy,
                    icon = Icons.Outlined.ContentCopy,
                )
            }
        }
    }
}

private fun browserMediaCandidateDisplayHost(url: String): String =
    runCatching { URI(url.trim()).host?.lowercase(Locale.ROOT).orEmpty() }
        .getOrDefault("")

private fun browserMediaCandidateDisplayTitle(url: String): String {
    val rawPath = url.substringBefore('#').substringBefore('?')
    val lastSegment = rawPath.substringAfterLast('/').trim()
    if (lastSegment.isBlank()) return ""
    return runCatching { URLDecoder.decode(lastSegment, Charsets.UTF_8.name()) }
        .getOrDefault(lastSegment)
        .take(80)
}

private fun browserMediaDurationLabel(candidate: WebSessionBrowserMediaCandidate): String =
    when {
        candidate.isLive -> "直播"
        candidate.durationMillis != null -> formatBrowserMediaDuration(candidate.durationMillis)
        else -> ""
    }

private fun formatBrowserMediaDuration(durationMillis: Long): String {
    val totalSeconds = (durationMillis / 1_000L).coerceAtLeast(1L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    } else {
        "%d:%02d".format(Locale.ROOT, minutes, seconds)
    }
}

private fun copyBrowserMediaCandidateUrl(
    context: Context,
    url: String,
    onFeedback: (String) -> Unit,
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("browser_video_url", url))
    onFeedback("链接已复制")
}
