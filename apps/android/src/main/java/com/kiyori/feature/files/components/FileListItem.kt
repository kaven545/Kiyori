package com.kiyori.feature.files.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.utils.formatFileSize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 图标独占左侧，名称最多四行，时间与大小共享右侧单行；触摸区域至少 48 dp。 */
@OptIn(ExperimentalFoundationApi::class)
private val FILE_LIST_DATE_MINUTES_FORMATTER: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val FILE_LIST_DATE_SECONDS_FORMATTER: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

internal fun formatFileListTimestamp(epochMillis: Long, showSeconds: Boolean): String {
    if (epochMillis <= 0L) return ""
    val formatter = if (showSeconds) FILE_LIST_DATE_SECONDS_FORMATTER else FILE_LIST_DATE_MINUTES_FORMATTER
    return java.time.Instant.ofEpochMilli(epochMillis)
        .atZone(java.time.ZoneId.systemDefault())
        .format(formatter)
}

@Composable
fun FileListItem(
    file: FileItem,
    isSelected: Boolean,
    onItemClick: () -> Unit,
    onItemLongClick: () -> Unit,
    onSwipeRight: () -> Unit = {},
    onToggleSelection: () -> Unit = onSwipeRight,
    itemSize: Float = 1f,
    selectionMode: Boolean = false,
    thumbnailPath: String? = file.fullPath,
) {
    val displaySettings = LocalFileManagerDisplaySettings.current
    val baseHeight = 48.dp
    val scale = itemSize.coerceIn(0.8f, 1.3f)
    val iconSize = 30.dp * scale
    val leftPadding = 5.dp
    val iconGap = 5.dp
    val maxDrag = leftPadding + iconSize
    val dateLabel = remember(file.lastModified, file.lastModifiedLabel, displaySettings.showSeconds) {
        if (file.lastModified > 0) formatFileListTimestamp(file.lastModified, displaySettings.showSeconds)
        else file.lastModifiedLabel.trim()
    }
    val latestSwipe by rememberUpdatedState(onSwipeRight)
    val latestLongClick by rememberUpdatedState(onItemLongClick)
    val latestClick by rememberUpdatedState(onItemClick)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberKiyoriReducedMotion()
    var dragDistance by remember(file.name) { mutableFloatStateOf(0f) }
    var dragging by remember(file.name) { mutableStateOf(false) }
    val rowOffset by animateFloatAsState(
        dragDistance,
        animationSpec = if (dragging) snap() else KiyoriMotion.tactileSpringSpec(reducedMotion),
        label = "fileRowReturn",
    )
    val showPress = pressed && !dragging
    val mist = kiyoriMistBackdropColors()
    // 固定窗格裁切整行位移，图标、名称、元信息与背景同步移动，不侵入另一栏。
    Box(Modifier.fillMaxWidth().clipToBounds()) {
    Surface(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = (baseHeight * scale).coerceAtLeast(48.dp))
            .graphicsLayer { translationX = rowOffset }
            .drawWithContent {
                drawContent()
                if (showPress) {
                    val depth = 4.dp.toPx().coerceAtMost(size.height / 2)
                    val shadow = Color.Black.copy(alpha = 0.12f)
                    drawRect(Brush.verticalGradient(listOf(shadow, Color.Transparent), endY = depth),
                        size = Size(size.width, depth))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, shadow), startY = size.height - depth, endY = size.height),
                        topLeft = Offset(0f, size.height - depth), size = Size(size.width, depth))
                }
            }
            .semantics {
                selected = isSelected
                if (file.name != "..") customActions = listOf(
                    CustomAccessibilityAction(if (isSelected) "取消选择" else "选择此项目") { onToggleSelection(); true },
                )
            }
            .pointerInput(file.name, maxDrag) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true },
                    onHorizontalDrag = { change, amount ->
                        if (file.name != "..") {
                            dragDistance = (dragDistance + amount).coerceIn(-maxDrag.toPx(), maxDrag.toPx())
                            change.consume()
                        }
                    },
                    onDragEnd = {
                        // 阈值使用 dp，左右完全一致；短横移和取消不改变选择，也不触发打开。
                        if (abs(dragDistance) >= maxDrag.toPx() * 0.65f) {
                            latestSwipe()
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        dragDistance = 0f
                        dragging = false
                    },
                    onDragCancel = { dragDistance = 0f; dragging = false },
                )
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClickLabel = if (selectionMode && file.name != "..") "切换选择" else "打开",
                onClick = { latestClick() },
                onLongClickLabel = "文件操作",
                onLongClick = {
                    if (file.name != "..") {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestLongClick()
                    }
                },
            ),
        color = when {
            showPress && isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.82f)
            showPress -> mist.cardFill.copy(alpha = 0.72f)
            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
            dragDistance != 0f -> mist.cardFill.copy(alpha = 0.72f)
            else -> Color.Transparent
        },
        shape = RectangleShape,
    ) {
        Row(Modifier.padding(start = leftPadding, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            FileManagerFileBadge(file, iconSize, thumbnailPath = thumbnailPath)
            Spacer(Modifier.width(iconGap))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                val titleStyle = MaterialTheme.typography.bodySmall
                val metaStyle = MaterialTheme.typography.labelSmall
                Text(if (file.name == "..") "上一级" else file.displayName,
                    style = titleStyle.copy(fontSize = titleStyle.fontSize * scale, lineHeight = titleStyle.lineHeight * scale),
                    maxLines = displaySettings.filenameLines, overflow = TextOverflow.Ellipsis)
                file.recycledOriginalPath?.let { original ->
                    Text(original, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.StartEllipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (file.recycleProblem != null) Text("回收记录需检查", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                if (file.name != "..") FileManagerFittedText(
                    text = listOfNotNull(dateLabel.ifBlank { "修改时间未知" },
                        if (!file.isDirectory) formatFileSize(file.size)
                        else if (!displaySettings.showDirectorySizes) null
                        else file.directoryContentSize?.let(::formatFileSize)
                            ?: if (file.directorySizeUnavailable) "大小不可用" else "大小 —").joinToString(" "),
                    modifier = Modifier.fillMaxWidth(),
                    style = metaStyle.copy(fontSize = metaStyle.fontSize * scale, lineHeight = metaStyle.lineHeight * scale),
                )
            }
        }
    }
    }
}
