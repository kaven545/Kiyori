package com.kiyori.feature.files.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.utils.formatFileSize
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** 图标独占左侧，名称最多四行，时间与大小共享右侧单行；触摸区域至少 48 dp，视觉层裁切至 12 dp 圆角内收轮廓。 */
@OptIn(ExperimentalFoundationApi::class)
private val FILE_LIST_DATE_MINUTES_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val FILE_LIST_DATE_SECONDS_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val FILE_LIST_TIME_MINUTES_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm")
private val FILE_LIST_TIME_SECONDS_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss")
private val FILE_LIST_MONTH_DAY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd")
private val FILE_LIST_YEAR_MONTH_DAY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd")

internal fun formatFileListTimestamp(epochMillis: Long, showSeconds: Boolean): String {
    if (epochMillis <= 0L) return ""
    val formatter = if (showSeconds) FILE_LIST_DATE_SECONDS_FORMATTER else FILE_LIST_DATE_MINUTES_FORMATTER
    return Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(formatter)
}

/**
 * 对齐 dsh-Go `fileTimeLabel` 的人性化相对时间格式：
 * 今天显示 `HH:mm`（开启秒数时 `HH:mm:ss`），昨天显示 `昨天 HH:mm`，同年显示 `MM-dd`，跨年显示 `yyyy-MM-dd`。
 */
internal fun formatFileRelativeTimestamp(
    epochMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    showSeconds: Boolean = false,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    if (epochMillis <= 0L) return ""
    val target = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
    val now = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
    val daysDiff = ChronoUnit.DAYS.between(target.toLocalDate(), now.toLocalDate())
    val timeText = target.format(
        if (showSeconds) FILE_LIST_TIME_SECONDS_FORMATTER else FILE_LIST_TIME_MINUTES_FORMATTER,
    )
    return when {
        daysDiff == 0L -> timeText
        daysDiff == 1L -> "昨天 $timeText"
        target.year == now.year -> target.format(FILE_LIST_MONTH_DAY_FORMATTER)
        else -> target.format(FILE_LIST_YEAR_MONTH_DAY_FORMATTER)
    }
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
    enabled: Boolean = true,
    isReadOnly: Boolean = false,
    isDropTarget: Boolean = false,
) {
    val displaySettings = LocalFileManagerDisplaySettings.current
    val compactDensity = LocalKiyoriResolvedAppearance.current?.config?.compactDensity == true
    val baseHeight = 48.dp
    val scale = itemSize.coerceIn(0.8f, 1.3f)
    val iconSize = 30.dp * scale
    val leftPadding = 6.dp
    val iconGap = 6.dp
    val maxDrag = leftPadding + iconSize
    val maxDragPx = with(LocalDensity.current) { maxDrag.toPx() }.coerceAtLeast(1f)
    val swipeThresholdPx = maxDragPx * 0.65f
    val dateLabel = remember(file.lastModified, file.lastModifiedLabel, displaySettings.showSeconds) {
        if (file.lastModified > 0) formatFileRelativeTimestamp(file.lastModified, showSeconds = displaySettings.showSeconds)
        else file.lastModifiedLabel.trim()
    }
    val latestSwipe by rememberUpdatedState(onSwipeRight)
    val latestLongClick by rememberUpdatedState(onItemLongClick)
    val latestClick by rememberUpdatedState(onItemClick)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberKiyoriReducedMotion()
    var dragDistance by remember(file.name, file.fullPath) { mutableFloatStateOf(0f) }
    var dragging by remember(file.name, file.fullPath) { mutableStateOf(false) }
    val rowOffset by animateFloatAsState(
        dragDistance,
        animationSpec = if (dragging) snap() else KiyoriMotion.tactileSpringSpec(reducedMotion),
        label = "fileRowReturn",
    )
    val isDraggingRow = (dragging || abs(rowOffset) > 0.5f) && abs(dragDistance) > 0.5f
    val showPress = pressed && !dragging && enabled
    val mist = kiyoriMistBackdropColors()
    val visualState = resolveFileItemVisualState(
        enabled = enabled,
        isSelected = isSelected,
        isPressed = showPress,
        isFocused = focused,
        isDragging = isDraggingRow,
        isDropTarget = isDropTarget,
    )
    val tokens = resolveFileItemVisualTokens(
        state = visualState,
        scheme = MaterialTheme.colorScheme,
        mist = mist,
        isFocused = focused,
    )
    val itemShape = remember { RoundedCornerShape(12.dp) }
    val swipeProgress = (abs(rowOffset) / swipeThresholdPx).coerceIn(0f, 1f)
    val swipeTriggered = swipeProgress >= 1f
    // 横滑跨越 65% 触发阈值瞬间给出一次干脆的机械触觉反馈，撤回阈值下方则重置以便再次跨越。
    var swipeThresholdTicked by remember(file.name, file.fullPath) { mutableStateOf(false) }
    LaunchedEffect(dragging, swipeTriggered, file.name) {
        if (!dragging || file.name == "..") {
            swipeThresholdTicked = false
        } else if (swipeTriggered && !swipeThresholdTicked) {
            swipeThresholdTicked = true
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else if (!swipeTriggered && swipeThresholdTicked) {
            swipeThresholdTicked = false
        }
    }

    // 固定窗格裁切整行位移，图标、名称、元信息与背景同步移动，不侵入另一栏。
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        // 横滑选择背景轨道：随位移平滑揭示方向性强调条与勾选提示胶囊，不改变行高。
        if (abs(rowOffset) > 0.5f && file.name != ".." && enabled) {
            val align = if (rowOffset > 0f) Alignment.CenterStart else Alignment.CenterEnd
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .clip(itemShape)
                    .background(tokens.swipeTrackColor.copy(alpha = (0.35f + 0.65f * swipeProgress).coerceIn(0f, 1f))),
                contentAlignment = align,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (rowOffset > 0f) {
                        SwipeSelectionHintAccent(
                            progress = swipeProgress,
                            triggered = swipeTriggered,
                            tokens = tokens,
                        )
                    } else {
                        SwipeSelectionHintAccent(
                            progress = swipeProgress,
                            triggered = swipeTriggered,
                            tokens = tokens,
                            trailing = true,
                        )
                    }
                }
            }
        }

        // 外层容器保有完整 >= 48dp 触摸目标；内层圆角容器裁切按压水波纹、焦点描边与选中态底色。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = (baseHeight * scale).coerceAtLeast(48.dp))
                .graphicsLayer { translationX = rowOffset }
                .semantics {
                    selected = isSelected
                    if (isReadOnly && file.name != "..") {
                        stateDescription = if (isSelected) "已选择，只读" else "只读"
                    } else if (!enabled) {
                        stateDescription = "不可用"
                    }
                    if (file.name != ".." && enabled) {
                        customActions = listOf(
                            CustomAccessibilityAction(if (isSelected) "取消选择" else "选择此项目") {
                                onToggleSelection()
                                true
                            },
                        )
                    }
                }
                .pointerInput(file.name, file.fullPath, maxDrag, enabled) {
                    if (!enabled) return@pointerInput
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
                                if (!swipeThresholdTicked) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                            dragDistance = 0f
                            dragging = false
                        },
                        onDragCancel = { dragDistance = 0f; dragging = false },
                    )
                }
                .combinedClickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    onClickLabel = if (selectionMode && file.name != "..") "切换选择" else "打开",
                    onClick = {
                        if (selectionMode && file.name != "..") {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        latestClick()
                    },
                    onLongClickLabel = "文件操作",
                    onLongClick = {
                        if (file.name != "..") {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            latestLongClick()
                        }
                    },
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = if (compactDensity) 1.dp else 2.dp)
                    .clip(itemShape)
                    .background(tokens.containerColor)
                    .indication(
                        interactionSource = interactionSource,
                        indication = ripple(
                            bounded = true,
                            color = tokens.indicatorColor,
                        ),
                    )
                    .drawWithContent {
                        drawContent()
                        if (tokens.borderWidth > 0.dp && tokens.borderColor.alpha > 0f) {
                            val strokePx = tokens.borderWidth.toPx()
                            val half = strokePx / 2f
                            val radiusPx = (tokens.cornerRadius.toPx() - half).coerceAtLeast(0f)
                            val pathEffect = if (tokens.borderDashed) {
                                PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                            } else {
                                null
                            }
                            drawRoundRect(
                                color = tokens.borderColor,
                                topLeft = Offset(half, half),
                                size = Size(
                                    (size.width - strokePx).coerceAtLeast(0f),
                                    (size.height - strokePx).coerceAtLeast(0f),
                                ),
                                cornerRadius = CornerRadius(radiusPx, radiusPx),
                                style = Stroke(width = strokePx, pathEffect = pathEffect),
                            )
                        }
                    }
                    .alpha(tokens.contentAlpha),
            ) {
                val rowVerticalPadding = if (compactDensity) 3.dp else 5.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = leftPadding, end = 6.dp, top = rowVerticalPadding, bottom = rowVerticalPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 固定尺寸图标槽：勾选徽标与只读徽标仅叠于角部，绝不改变行高、文件名起始 X 或挤压缩略图。
                    Box(
                        modifier = Modifier.size(iconSize),
                        contentAlignment = Alignment.Center,
                    ) {
                        FileManagerFileBadge(
                            file = file,
                            size = iconSize,
                            selected = isSelected,
                            thumbnailPath = thumbnailPath,
                        )
                        if (file.name != ".." && (isSelected || selectionMode)) {
                            FileSelectionCornerBadge(
                                selected = isSelected,
                                tokens = tokens,
                                badgeSize = (iconSize * 0.58f).coerceIn(16.dp, 18.dp),
                                modifier = Modifier.align(Alignment.BottomEnd),
                            )
                        } else if (isReadOnly && file.name != "..") {
                            FileReadOnlyCornerBadge(
                                tint = tokens.metaColor,
                                containerColor = mist.pillFallbackFill,
                                borderColor = mist.pillHairline,
                                modifier = Modifier.align(Alignment.BottomEnd),
                            )
                        }
                    }
                    Spacer(Modifier.width(iconGap))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        val titleStyle = MaterialTheme.typography.bodySmall
                        val metaStyle = MaterialTheme.typography.labelSmall
                        Text(
                            text = if (file.name == "..") "上一级" else file.displayName,
                            color = tokens.titleColor,
                            style = titleStyle.copy(
                                fontSize = titleStyle.fontSize * scale,
                                lineHeight = titleStyle.lineHeight * scale,
                            ),
                            maxLines = displaySettings.filenameLines,
                            overflow = TextOverflow.Ellipsis,
                        )
                        file.recycledOriginalPath?.let { original ->
                            Text(
                                text = original,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.StartEllipsis,
                                color = tokens.metaColor,
                            )
                        }
                        if (file.recycleProblem != null) {
                            Text(
                                text = "回收记录需检查",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (file.name != "..") {
                            val metaText = listOfNotNull(
                                dateLabel.ifBlank { "修改时间未知" },
                                if (!file.isDirectory) formatFileSize(file.size)
                                else if (!displaySettings.showDirectorySizes) null
                                else file.directoryContentSize?.let(::formatFileSize)
                                    ?: if (file.directorySizeUnavailable) "大小不可用" else "大小 —",
                                if (isReadOnly) "只读" else null,
                            ).joinToString(" · ")
                            FileManagerFittedText(
                                text = metaText,
                                modifier = Modifier.fillMaxWidth(),
                                style = metaStyle.copy(
                                    color = tokens.metaColor,
                                    fontSize = metaStyle.fontSize * scale,
                                    lineHeight = metaStyle.lineHeight * scale,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 稳定的图标角标勾选徽标：18dp 高对比描边环，在照片缩略图、浅雾、深板岩与小比例行高上均清晰可辨。 */
@Composable
internal fun FileSelectionCornerBadge(
    selected: Boolean,
    tokens: FileItemVisualTokens,
    badgeSize: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    val backgroundColor = if (selected) tokens.indicatorColor else tokens.unselectedBadgeFill
    val borderColor = if (selected) tokens.indicatorRingColor else tokens.unselectedBadgeBorder
    Box(
        modifier = modifier
            .size(badgeSize)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(width = 1.5.dp, color = borderColor, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = tokens.onIndicatorColor,
                modifier = Modifier.size(badgeSize * 0.66f),
            )
        }
    }
}

@Composable
private fun FileReadOnlyCornerBadge(
    tint: Color,
    containerColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(13.dp)
            .clip(CircleShape)
            .background(containerColor)
            .border(width = 0.75.dp, color = borderColor, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(8.dp),
        )
    }
}

@Composable
private fun SwipeSelectionHintAccent(
    progress: Float,
    triggered: Boolean,
    tokens: FileItemVisualTokens,
    trailing: Boolean = false,
) {
    val pillColor = if (triggered) tokens.indicatorColor else tokens.swipeAccentColor.copy(alpha = 0.45f + 0.45f * progress)
    val bar: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height((14f + 10f * progress).dp)
                .clip(KiyoriUiShapes.pill)
                .background(pillColor),
        )
    }
    val badge: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size((16f + 4f * progress).dp)
                .clip(CircleShape)
                .background(pillColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = tokens.onIndicatorColor.copy(alpha = (0.6f + 0.4f * progress).coerceIn(0f, 1f)),
                modifier = Modifier.size(11.dp),
            )
        }
    }
    if (trailing) {
        badge()
        bar()
    } else {
        bar()
        badge()
    }
}
