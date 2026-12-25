package com.kiyori.feature.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import java.net.URI
import java.net.URLDecoder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.browser.browser.BrowserMediaCandidateVideoFormat
import com.kiyori.runtime.browser.browser.BrowserMediaKind
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriEmptyState
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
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

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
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
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                WebSessionSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    onClear = { searchQuery = "" },
                    placeholder = "筛选链接、格式或来源",
                    tone = WebSessionBrowserMenuTone.FLOATING_SNIFFER,
                )
            }
        }
        BrowserMediaFormatFilters(
            candidates = candidates,
            orderedFormats = orderedFormats,
            selectedFormat = effectiveSelectedFormat,
            onSelect = { selectedFormat = it },
        )

        if (candidates.isEmpty()) {
            BrowserMediaCandidateEmptyState()
        } else if (visibleCandidates.isEmpty()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center,
            ) {
                KiyoriStateMessage(
                    title = "没有匹配的音视频资源",
                )
            }
        } else {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentPadding =
                    PaddingValues(
                        start = 12.dp,
                        top = 10.dp,
                        end = 12.dp,
                        bottom = 20.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(visibleCandidates, key = WebSessionBrowserMediaCandidate::id) { candidate ->
                    BrowserMediaCandidateCard(
                        candidate = candidate,
                        onOpenActions = { actionCandidate = candidate },
                        onPlay = { onPlay(candidate.id) },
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
                .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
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
    WebSessionFilterChip("$label $count", selected, WebSessionBrowserMenuTone.FLOATING_SNIFFER, onClick)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowserMediaCandidateCard(
    candidate: WebSessionBrowserMediaCandidate,
    onOpenActions: () -> Unit,
    onPlay: () -> Unit,
    onPlayWhileDownloading: () -> Unit,
    onDownload: () -> Unit,
) {
    val identityColors = WebSessionBrowserMenuTone.FLOATING_SNIFFER.resolveColors()
    val greenColors = KiyoriSemanticTone.GREEN.resolveColors()
    val mistColors = kiyoriMistBackdropColors()
    val cardInteraction = remember { MutableInteractionSource() }
    val isAudio = candidate.mediaKind == BrowserMediaKind.AUDIO
    val displayTitle = remember(candidate.url) { browserMediaCandidateDisplayTitle(candidate.url) }
    val displayHost = remember(candidate.url) { browserMediaCandidateDisplayHost(candidate.url) }
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .kiyoriPressScale(cardInteraction)
                .clip(KiyoriUiShapes.card)
                .combinedClickable(
                    interactionSource = cardInteraction,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = onOpenActions,
                    onLongClick = onOpenActions,
                ),
        shape = KiyoriUiShapes.card,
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
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrowserMediaLabel(
                    text = if (isAudio) "音频" else candidate.videoFormat.displayName,
                    foreground = identityColors.content,
                    background = identityColors.container,
                )
                if (candidate.isRecommended) {
                    Spacer(modifier = Modifier.width(6.dp))
                    BrowserMediaLabel(
                        text = "推荐",
                        foreground = greenColors.content,
                        background = greenColors.container,
                    )
                }
                if (displayHost.isNotBlank()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = displayHost,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                val durationText = browserMediaDurationLabel(candidate)
                if (durationText.isNotBlank()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = durationText,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (displayTitle.isNotBlank()) {
                Text(
                    text = displayTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 7.dp),
                )
            }
            Text(
                text = candidate.url,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = if (displayTitle.isNotBlank()) 3.dp else 7.dp),
            )
            // 仅展示真实的嗅探来源与格式事实，不展示可能失真的 URL 猜测分辨率。
            val factualSummary = candidate.rankingSummary.trim()
            if (factualSummary.isNotBlank()) {
                Text(
                    text = factualSummary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDownload,
                    enabled = candidate.downloadReady,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "下载", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onPlayWhileDownloading,
                    enabled = candidate.downloadReady && candidate.directPlaybackReady,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Downloading,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "边下边播", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                Button(
                    onClick = onPlay,
                    enabled = candidate.directPlaybackReady,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(
                        imageVector = if (isAudio) Icons.Filled.MusicNote else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "播放", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun BrowserMediaLabel(
    text: String,
    foreground: Color,
    background: Color,
) {
    Text(
        text = text,
        color = foreground,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        fontFamily = FontFamily.Monospace,
        modifier =
            Modifier
                .background(background, KiyoriUiShapes.extraSmall)
                .padding(horizontal = 6.dp, vertical = 3.dp),
    )
}

@Composable
private fun BrowserMediaCandidateEmptyState() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(top = 10.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentAlignment = Alignment.Center,
    ) {
        KiyoriEmptyState(
            title = "当前网页暂未发现可识别的音视频资源",
            icon = KiyoriActionIcons.mediaDiscovery,
            tone = KiyoriSemanticTone.ORANGE,
        )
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
    val isAudio = candidate.mediaKind == BrowserMediaKind.AUDIO
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = KiyoriActionIcons.mediaDiscovery,
            tone = WebSessionBrowserMenuTone.FLOATING_SNIFFER,
            title = "资源操作",
            modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp),
        ) {
            BrowserMediaActionRow(
                icon = if (isAudio) Icons.Filled.MusicNote else Icons.Filled.PlayArrow,
                title = if (isAudio) "播放音频" else "播放视频",
                tone = KiyoriSemanticTone.BLUE,
                onClick = onPlay,
            )
            BrowserMediaActionRow(
                icon = Icons.Outlined.Downloading,
                title = "边下边播",
                tone = KiyoriSemanticTone.CYAN,
                onClick = onPlayWhileDownloading,
            )
            if (canPlayFloating) {
                BrowserMediaActionRow(
                    icon = Icons.Outlined.PictureInPictureAlt,
                    title = "悬浮小窗播放",
                    tone = KiyoriSemanticTone.ORANGE,
                    onClick = onPlayFloating,
                )
            }
            BrowserMediaActionRow(Icons.Outlined.Download, "下载资源", KiyoriSemanticTone.GREEN, onDownload)
            BrowserMediaActionRow(Icons.Outlined.ContentCopy, "复制链接", KiyoriSemanticTone.PURPLE, onCopy)
            BrowserMediaActionRow(
                icon = Icons.Filled.Info,
                title = "查看链接",
                tone = KiyoriSemanticTone.CYAN,
                onClick = onViewLink,
                drawDivider = false,
            )
        }
    }
}

@Composable
private fun BrowserMediaActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    tone: KiyoriSemanticTone,
    onClick: () -> Unit,
    drawDivider: Boolean = true,
) {
    Column(modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 30.dp,
                iconSize = 16.dp,
                shape = KiyoriUiShapes.small,
            )
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        if (drawDivider) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.58f))
        }
    }
}

@Composable
private fun BrowserMediaCandidateLinkDialog(
    candidate: WebSessionBrowserMediaCandidate,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
) {
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon = KiyoriActionIcons.mediaDiscovery,
            tone = WebSessionBrowserMenuTone.FLOATING_SNIFFER,
            title = "资源链接",
            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).heightIn(max = 520.dp),
        ) {
            SelectionContainer(
                modifier =
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = candidate.url,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(16.dp),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.58f))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Text(text = "关闭", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = onCopy,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(text = "复制", style = MaterialTheme.typography.bodySmall)
                }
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
