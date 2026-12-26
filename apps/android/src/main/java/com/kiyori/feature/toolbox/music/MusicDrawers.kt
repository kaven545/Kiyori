package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.lazy.rememberLazyListState
import com.kiyori.design.theme.KiyoriUiShapes
import android.content.ClipData
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.Close
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSheetIconButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 音乐通用底部抽屉：
 * 在 MusicPlayerPage 内优先挂载至同窗口 MusicOverlaySheetHost，彻底消除双层 Dialog 回退闪烁；
 * 支持 [closeThen] 在抽屉平滑收起完成后安全衔接下一个抽屉或弹窗。
 */
@Composable
internal fun MusicDrawer(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    partialVisibleFraction: Float? = null,
    onBackIntercept: (() -> Boolean)? = null,
    leadingAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    MusicDrawerEx(
        title = title,
        onDismiss = onDismiss,
        subtitle = subtitle,
        partialVisibleFraction = partialVisibleFraction,
        onBackIntercept = onBackIntercept,
        leadingAction = leadingAction,
    ) { close, _ -> content(close) }
}

@Composable
internal fun MusicDrawerEx(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    partialVisibleFraction: Float? = null,
    onBackIntercept: (() -> Boolean)? = null,
    leadingAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.(close: () -> Unit, closeThen: (() -> Unit) -> Unit) -> Unit,
) {
    val host = LocalMusicOverlaySheetHost.current
    if (host != null) {
        val token = remember { Any() }
        val drawerContent: @Composable ColumnScope.(close: () -> Unit, closeThen: (() -> Unit) -> Unit) -> Unit = { close, closeThen ->
            MusicDrawerHeader(title = title, subtitle = subtitle, leadingAction = leadingAction, onClose = close)
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = kiyoriMistBackdropColors().rowDivider)
            content(close, closeThen)
        }
        SideEffect {
            host.attachOrUpdate(
                token = token,
                partialVisibleFraction = partialVisibleFraction,
                gesturesEnabled = true,
                onDismiss = onDismiss,
                onBackIntercept = onBackIntercept,
                content = drawerContent,
            )
        }
        DisposableEffect(host, token) {
            onDispose { host.detach(token) }
        }
        return
    }
    var pendingAfterDismiss by remember { mutableStateOf<(() -> Unit)?>(null) }
    KiyoriModalBottomDrawer(
        onDismissRequest = {
            val followUp = pendingAfterDismiss
            pendingAfterDismiss = null
            onDismiss()
            followUp?.invoke()
        },
        partialVisibleFraction = partialVisibleFraction,
    ) { close ->
        val closeThen: (() -> Unit) -> Unit = { action ->
            pendingAfterDismiss = action
            close()
        }
        MusicDrawerHeader(title = title, subtitle = subtitle, leadingAction = leadingAction, onClose = close)
        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = kiyoriMistBackdropColors().rowDivider)
        content(close, closeThen)
    }
}

@Composable
private fun MusicDrawerHeader(
    title: String,
    subtitle: String?,
    leadingAction: (@Composable () -> Unit)?,
    onClose: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .padding(start = if (leadingAction != null) 8.dp else 20.dp, end = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leadingAction?.invoke()
        Column(Modifier.weight(1f).padding(end = 6.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        KiyoriSheetIconButton(
            icon = Icons.Rounded.Close,
            contentDescription = "关闭抽屉",
            onClick = onClose,
        )
    }
}

@Composable
internal fun MusicActionRow(
    title: String,
    icon: ImageVector,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    subtitle: String? = null,
    badge: String? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val colors = tone.resolveColors()
        Box(
            Modifier
                .size(34.dp)
                .clip(KiyoriUiShapes.small)
                .background(if (enabled) colors.container.copy(alpha = 0.72f) else MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(18.dp), tint = if (enabled) colors.icon else MaterialTheme.colorScheme.outline)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (enabled) {
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    } else MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                badge?.let {
                    Surface(
                        shape = KiyoriUiShapes.extraSmall,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            it,
                            Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) Icon(Icons.Outlined.Check, "已选择", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun MusicDownloadDrawer(track: MusicTrack, workspace: MusicWorkspace, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var qualities by remember(track.key) { mutableStateOf<List<MusicQuality>?>(null) }
    var selected by remember(track.key) { mutableStateOf(workspace.text("download.quality", workspace.text("player.quality", "320k"))) }
    var failure by remember(track.key) { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(track.key, workspace.activeSource, revision) {
        qualities = null; failure = null
        try { qualities = workspace.downloadQualities(track) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (e: Exception) { failure = e.message?.takeUnless { it.contains("http") } ?: "音质资料加载失败" }
    }
    MusicDrawer(
        title = "下载 · ${track.title}",
        subtitle = track.artist.takeIf { it.isNotBlank() },
        onDismiss = onDismiss,
    ) { close ->
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                "选择本次下载音质（由当前音源与平台共同支持，不自动降级）",
                Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (qualities == null && failure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            qualities.orEmpty().forEach { quality ->
                val formatBadge = when {
                    quality.id in setOf("master", "atmos_plus", "atmos", "hires", "flac24bit") -> "Hi-Res"
                    quality.id == "flac" -> "FLAC"
                    quality.id == "320k" -> "HQ"
                    else -> null
                }
                MusicActionRow(
                    title = quality.label,
                    icon = Icons.Outlined.GraphicEq,
                    tone = if (formatBadge == "Hi-Res" || formatBadge == "FLAC") KiyoriSemanticTone.PURPLE else KiyoriSemanticTone.GREEN,
                    subtitle = quality.bytes?.let { "平台大小 · " + android.text.format.Formatter.formatFileSize(context, it) } ?: "大小未知 · 平台未提供",
                    badge = formatBadge,
                    enabled = !working,
                    selected = quality.id == selected,
                ) { selected = quality.id }
            }
            failure?.let {
                Text(it, Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { revision++ }, enabled = !working, modifier = Modifier.padding(horizontal = 12.dp)) { Text("重试") }
            }
        }
        Button(
            onClick = {
                working = true; failure = null
                scope.launch {
                    try { workspace.download(track, requestedQuality = selected); close() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (e: Exception) { failure = e.message?.takeUnless { it.contains("http") } ?: "下载失败，请重试" }
                    finally { working = false }
                }
            },
            enabled = !working && qualities?.any { it.id == selected } == true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            Text(if (working) "正在创建下载任务…" else "下载所选音质")
        }
    }
}

@Composable
internal fun MusicCommentsDrawer(
    track: MusicTrack,
    onDismiss: () -> Unit,
    onFeedback: ((String) -> Unit)? = null,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var hot by remember(track.key) { mutableStateOf(true) }
    var cursor by remember(track.key, hot) { mutableStateOf("") }
    var exhausted by remember(track.key, hot) { mutableStateOf(false) }
    var rows by remember(track.key) { mutableStateOf(emptyList<MusicCatalogApi.Comment>()) }
    var total by remember(track.key) { mutableIntStateOf(0) }
    var page by remember(track.key) { mutableIntStateOf(1) }
    var failure by remember(track.key) { mutableStateOf<String?>(null) }
    var loading by remember(track.key) { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(track.key, page, retry, hot) {
        loading = true; failure = null
        try {
            val result = MusicComments.load(track, page, hot, cursor)
            total = result.total
            val previousSize = if (page == 1) 0 else rows.size
            rows = (if (page == 1) result.comments else rows + result.comments).distinctBy { it.id }
            exhausted = result.comments.isEmpty() || rows.size == previousSize || rows.size >= total
            cursor = result.cursor
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (e: Exception) { failure = e.message?.takeUnless { it.contains("http") } ?: "评论加载失败" }
        finally { loading = false }
    }
    MusicDrawer(
        title = "评论 · ${track.title}",
        subtitle = if (total > 0) "共 $total 条评论 · 点击评论可复制" else track.artist,
        onDismiss = onDismiss,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(true to "热门评论", false to "最新评论").forEach { (value, label) ->
                KiyoriCapsuleChip(
                    label = label,
                    selected = hot == value,
                    onClick = { if (hot != value) { hot = value; page = 1; rows = emptyList() } },
                    compact = true,
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = { page = 1; rows = emptyList(); retry++ },
                enabled = !loading,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.Outlined.Refresh, "刷新评论", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(rows.size, key = { rows[it].id }) { index ->
                val row = rows[index]
                val initial = row.user.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "乐"
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori Comment", "${row.user}：${row.text}")))
                            }
                            onFeedback?.invoke("已复制该条评论")
                        }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            initial,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                row.user,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (row.likes > 0) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Icon(Icons.Outlined.ThumbUp, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        formatMusicPlayCount(row.likes.toLong()),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(row.text, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (row.time.isNotBlank()) {
                            Text(row.time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (index < rows.lastIndex) {
                    HorizontalDivider(Modifier.padding(start = 64.dp, end = 18.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                }
            }
            item {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (failure != null) {
                    Column(Modifier.padding(18.dp)) {
                        Text(failure.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { retry++ }) { Text("重试") }
                    }
                } else if (rows.isEmpty()) {
                    Text("暂无评论", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (!exhausted) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        OutlinedButton(onClick = { page++ }) { Text("加载更多 · 共 $total 条") }
                    }
                }
            }
        }
    }
}

/** 歌词词句摘录与一键复制抽屉：支持勾选多行（自动携带翻译与歌曲落款）或复制全文。 */
@Composable
internal fun MusicLyricCopyDrawer(
    title: String,
    artist: String,
    lines: List<MusicLyricLine>,
    translated: Map<Double, MusicLyricLine>,
    showTranslation: Boolean,
    initialIndex: Int?,
    onDismiss: () -> Unit,
    onCopied: (String) -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val initial = initialIndex?.takeIf { it in lines.indices }
    var selectedIndices by remember(lines, initial) { mutableStateOf(setOfNotNull(initial)) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initial ?: 0)

    fun copyLines(indices: Collection<Int>, label: String) {
        val body = indices.sorted().mapNotNull { idx ->
            val line = lines.getOrNull(idx) ?: return@mapNotNull null
            val trans = if (showTranslation) findMatchedLyricLine(translated, line.seconds)?.text?.takeIf { it.isNotBlank() } else null
            if (trans != null) "${line.text}\n$trans" else line.text
        }.joinToString("\n")
        if (body.isBlank()) return
        val footer = listOfNotNull(
            title.takeIf { it.isNotBlank() }?.let { "《$it》" },
            artist.takeIf { it.isNotBlank() },
        ).joinToString(" - ")
        val full = if (footer.isNotBlank()) "$body\n—— $footer" else body
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori Lyrics", full)))
        }
        onCopied(label)
    }

    MusicDrawer(
        title = "摘录歌词",
        subtitle = if (selectedIndices.isEmpty()) "点选喜欢的词句，或直接复制全部歌词" else "已选择 ${selectedIndices.size} 行",
        onDismiss = onDismiss,
    ) { close ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = {
                selectedIndices = if (selectedIndices.size == lines.size) emptySet() else lines.indices.toSet()
            }) {
                Text(if (selectedIndices.size == lines.size) "取消全选" else "全选")
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = {
                copyLines(lines.indices.toList(), "已复制全部歌词")
                close()
            }) {
                Text("复制全文")
            }
            Button(
                enabled = selectedIndices.isNotEmpty(),
                onClick = {
                    copyLines(selectedIndices, "已复制 ${selectedIndices.size} 行歌词")
                    close()
                },
            ) {
                Text("复制所选")
            }
        }
        LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            items(lines.size, key = { it }) { idx ->
                val line = lines[idx]
                val checked = idx in selectedIndices
                val trans = if (showTranslation) findMatchedLyricLine(translated, line.seconds)?.text?.takeIf { it.isNotBlank() } else null
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            selectedIndices = if (checked) selectedIndices - idx else selectedIndices + idx
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        if (checked) 1.dp else 0.5.dp,
                        if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    ),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Column(Modifier.weight(1f)) {
                            Text(line.text, style = MaterialTheme.typography.bodyMedium)
                            if (trans != null) {
                                Text(trans, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 歌单/收藏重复曲目清理抽屉：保留每组首条，支持勾选并一键清理冗余副本。 */
@Composable
internal fun MusicDuplicateCleanerDrawer(
    listTitle: String,
    groups: List<MusicDuplicateGroup>,
    editable: Boolean,
    onRemoveKeys: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val defaultRemovable = remember(groups) { musicDuplicateRemovableKeys(groups) }
    var checkedKeys by remember(groups) { mutableStateOf(defaultRemovable) }
    MusicDrawer(
        title = "重复歌曲清理 · $listTitle",
        subtitle = "共发现 ${groups.size} 组重复，建议移除 ${defaultRemovable.size} 首副本（保留每组首首）",
        onDismiss = onDismiss,
    ) { close ->
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(groups, key = { it.normalizedKey }) { group ->
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                group.title,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${group.tracks.size} 首重复",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        group.tracks.forEachIndexed { idx, track ->
                            val isKeep = idx == 0
                            val checked = track.key in checkedKeys
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isKeep) {
                                        checkedKeys = if (checked) checkedKeys - track.key else checkedKeys + track.key
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (isKeep) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            "保留",
                                            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                } else {
                                    Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.size(22.dp))
                                }
                                MusicSourceBadge(track.source)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        listOfNotNull(
                                            track.artist.takeIf { it.isNotBlank() },
                                            track.album.takeIf { it.isNotBlank() },
                                        ).joinToString(" · ").ifBlank { track.title },
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (track.duration > 0) {
                                    Text(musicTime(track.duration), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = { checkedKeys = if (checkedKeys.size == defaultRemovable.size) emptySet() else defaultRemovable },
                modifier = Modifier.weight(1f),
            ) {
                Text(if (checkedKeys.size == defaultRemovable.size) "取消全选" else "全选副本")
            }
            Button(
                enabled = editable && checkedKeys.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                onClick = {
                    onRemoveKeys(checkedKeys)
                    close()
                },
                modifier = Modifier.weight(1.4f),
            ) {
                Text("移除所选 (${checkedKeys.size})")
            }
        }
    }
}
