package com.kiyori.feature.chat.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.ui.components.KiyoriContentTheme
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriFolderIcon
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

@Composable
internal fun HistoryQuickScrollButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(24.dp)
            .height(48.dp)
            .clip(CircleShape),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Surface(
            shape = CircleShape,
            color =
                if (enabled) {
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.68f)
                } else {
                    Color.Transparent
                },
            shadowElevation = if (enabled) 1.dp else 0.dp,
        ) {
            IconButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.width(20.dp).height(44.dp),
            ) {
                KiyoriFolderIcon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(14.dp),
                    tint =
                        if (enabled) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)
                        },
                )
            }
        }
    }
}

@Composable
internal fun HistoryQuickScroller(
    listState: LazyListState,
    itemCount: Int,
    onInteractionChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutInfo = listState.layoutInfo
    val visibleItems = layoutInfo.visibleItemsInfo
    val visibleItemCount = visibleItems.size
    val totalItemCount = layoutInfo.totalItemsCount.takeIf { it > 0 } ?: itemCount
    val viewportHeightPx =
        (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).toFloat().coerceAtLeast(1f)
    val averageVisibleItemHeightPx =
        visibleItems
            .map { it.size }
            .average()
            .toFloat()
            .takeIf { it > 0f }
            ?: viewportHeightPx
    val estimatedContentHeightPx =
        (averageVisibleItemHeightPx * totalItemCount).coerceAtLeast(viewportHeightPx)
    val estimatedScrollOffsetPx =
        (
            listState.firstVisibleItemIndex * averageVisibleItemHeightPx +
                listState.firstVisibleItemScrollOffset.toFloat()
        ).coerceAtLeast(0f)
    val maxScrollOffsetPx = (estimatedContentHeightPx - viewportHeightPx).coerceAtLeast(1f)
    val canScrollBackward = listState.canScrollBackward
    val canScrollForward = listState.canScrollForward
    val shouldShow = visibleItemCount > 0 && (canScrollBackward || canScrollForward)

    if (!shouldShow) {
        return
    }

    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val minThumbHeight = with(density) { 36.dp.toPx() }
    val touchStripWidth = 24.dp
    val trackWidth = 10.dp
    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var isHandlingTouch by remember { mutableStateOf(false) }
    val scrollProgress =
        if (!canScrollBackward) {
            0f
        } else if (!canScrollForward) {
            1f
        } else {
            (estimatedScrollOffsetPx / maxScrollOffsetPx)
                .coerceIn(0f, 1f)
        }
    val visibleFraction =
        (viewportHeightPx / estimatedContentHeightPx).coerceIn(0.12f, 1f)
    val thumbHeightPx =
        when {
            trackHeightPx <= 0f -> minThumbHeight
            trackHeightPx <= minThumbHeight -> trackHeightPx
            else -> (trackHeightPx * visibleFraction).coerceIn(minThumbHeight, trackHeightPx)
        }
    val maxThumbOffsetPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
    val thumbOffsetPx = maxThumbOffsetPx * scrollProgress
    val thumbHeightDp = with(density) { thumbHeightPx.toDp() }
    val thumbOffsetDp = with(density) { thumbOffsetPx.toDp() }
    val fastScrollDescription = stringResource(R.string.history_fast_scroll)
    val quickScrollerAlpha = if (listState.isScrollInProgress || isHandlingTouch) 0.9f else 0.5f
    val hostView = LocalView.current
    val currentTrackHeightPx by rememberUpdatedState(trackHeightPx)
    val currentThumbHeightPx by rememberUpdatedState(thumbHeightPx)
    val currentMaxScrollOffsetPx by rememberUpdatedState(maxScrollOffsetPx)
    val currentEstimatedScrollOffsetPx by rememberUpdatedState(estimatedScrollOffsetPx)
    val currentTotalItemCount by rememberUpdatedState(totalItemCount)
    val currentOnInteractionChange by rememberUpdatedState(onInteractionChange)
    DisposableEffect(Unit) {
        onDispose {
            onInteractionChange(false)
        }
    }

    fun jumpToPointer(pointerY: Float) {
        if (currentTrackHeightPx <= 0f || currentTotalItemCount <= 1) {
            return
        }
        val trackableHeight = (currentTrackHeightPx - currentThumbHeightPx).coerceAtLeast(1f)
        val normalizedOffset = (pointerY - currentThumbHeightPx / 2f).coerceIn(0f, trackableHeight)
        val progress = (normalizedOffset / trackableHeight).coerceIn(0f, 1f)
        val targetScrollOffsetPx = progress * currentMaxScrollOffsetPx
        val scrollDeltaPx = targetScrollOffsetPx - currentEstimatedScrollOffsetPx
        if (scrollDeltaPx != 0f) {
            listState.dispatchRawDelta(scrollDeltaPx)
        }
    }

    fun scrollByPointerDelta(pointerDeltaY: Float) {
        if (currentTrackHeightPx <= 0f || currentTotalItemCount <= 1) {
            return
        }
        val trackableHeight = (currentTrackHeightPx - currentThumbHeightPx).coerceAtLeast(1f)
        val contentDeltaPx = pointerDeltaY * (currentMaxScrollOffsetPx / trackableHeight)
        if (contentDeltaPx != 0f) {
            listState.dispatchRawDelta(contentDeltaPx)
        }
    }

    fun startHandlingTouch(pointerY: Float) {
        isHandlingTouch = true
        currentOnInteractionChange(true)
        hostView.parent?.requestDisallowInterceptTouchEvent(true)
        jumpToPointer(pointerY)
    }

    fun stopHandlingTouch() {
        isHandlingTouch = false
        currentOnInteractionChange(false)
        hostView.parent?.requestDisallowInterceptTouchEvent(false)
    }

    val viewConfiguration = LocalViewConfiguration.current
    val edgeViewConfiguration = remember(viewConfiguration) {
        object : ViewConfiguration by viewConfiguration {
            override val minimumTouchTargetSize = DpSize(touchStripWidth, 48.dp)
        }
    }
    CompositionLocalProvider(
        LocalViewConfiguration provides edgeViewConfiguration,
        LocalMinimumInteractiveComponentSize provides 0.dp,
    ) {
        Column(
            modifier = modifier
                .width(touchStripWidth)
                .alpha(quickScrollerAlpha)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            HistoryQuickScrollButton(
                icon = Icons.Default.KeyboardArrowUp,
                contentDescription = stringResource(R.string.history_scroll_to_top),
                enabled = canScrollBackward,
                onClick = {
                    coroutineScope.launch {
                        listState.animateScrollToItem(0)
                    }
                },
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .onGloballyPositioned { coordinates ->
                        trackHeightPx = coordinates.size.height.toFloat()
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            // 优先在 Initial 阶段抢占快速滚动条内的触摸，防止侧边抽屉的边缘滑动手势误触发关闭。
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial,
                            )
                            startHandlingTouch(down.position.y)
                            down.consume()
                            try {
                                var previousPointerY = down.position.y
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change =
                                        event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    val pointerDeltaY = change.position.y - previousPointerY
                                    previousPointerY = change.position.y
                                    if (pointerDeltaY != 0f) {
                                        scrollByPointerDelta(pointerDeltaY)
                                    }
                                    change.consume()
                                }
                            } finally {
                                stopHandlingTouch()
                            }
                        }
                    }
                    .semantics {
                        contentDescription = fastScrollDescription
                    },
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 3.dp)
                        .width(trackWidth)
                        .fillMaxHeight(),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .width(2.dp)
                            .fillMaxHeight()
                            .clip(KiyoriUiShapes.pill)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = thumbOffsetDp)
                            .width(if (isHandlingTouch) 6.dp else 4.dp)
                            .height(thumbHeightDp)
                            .clip(KiyoriUiShapes.pill)
                            .background(
                                MaterialTheme.colorScheme.primary.copy(
                                    alpha = if (isHandlingTouch) 0.82f else 0.58f,
                                ),
                            ),
                    )
                }
            }

            HistoryQuickScrollButton(
                icon = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.history_scroll_to_bottom),
                enabled = canScrollForward,
                onClick = {
                    coroutineScope.launch {
                        listState.animateScrollToItem((totalItemCount - 1).coerceAtLeast(0))
                    }
                },
            )
        }
    }
}

/** 角色卡模式下的层级导轨，统一分组头与对话条目的缩进。 */
@Composable
internal fun HistoryBranchRail(railHeight: Dp) {
    Box(
        modifier = Modifier
            .width(22.dp)
            .padding(start = 10.dp, end = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(railHeight)
                .clip(KiyoriUiShapes.pill)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        )
    }
}

/** 失败信息必须可见且能手动关闭。 */
@Composable
internal fun HistoryInlineBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        shape = KiyoriUiShapes.control,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** 空列表、无结果与搜索中共用一个占位版式，保证三种状态的视觉重量一致。 */
@Composable
internal fun HistoryStatusPlaceholder(
    title: String,
    description: String,
    icon: ImageVector? = null,
    showProgress: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showProgress) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        } else if (icon != null) {
            KiyoriFolderIcon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(40.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** 紧凑单行排序条（上移 / 下移 / 移至底部），避免在底部抽屉占用三行高度。 */
@Composable
internal fun CompactHistorySortStrip(
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canMoveBottom: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveBottom: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompactSortChip(
            icon = Icons.Outlined.ArrowUpward,
            label = stringResource(R.string.move_up),
            enabled = enabled && canMoveUp,
            onClick = onMoveUp,
            modifier = Modifier.weight(1f),
        )
        CompactSortChip(
            icon = Icons.Outlined.ArrowDownward,
            label = stringResource(R.string.move_down),
            enabled = enabled && canMoveDown,
            onClick = onMoveDown,
            modifier = Modifier.weight(1f),
        )
        CompactSortChip(
            icon = Icons.Outlined.VerticalAlignBottom,
            label = stringResource(R.string.chat_history_move_bottom),
            enabled = enabled && canMoveBottom,
            onClick = onMoveBottom,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CompactSortChip(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mistColors = kiyoriMistBackdropColors()
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.36f)
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = 40.dp),
        shape = KiyoriUiShapes.control,
        color = mistColors.cardFill,
        border = BorderStroke(
            width = KiyoriSurfaceTokens.outlineWidth,
            color = mistColors.cardHairline.copy(alpha = if (enabled) 1f else 0.5f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 底部抽屉里的操作行：单一命中区、固定高度、禁用时保留说明，不用 Toast 事后解释。 */
@Composable
internal fun HistoryActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
    supportingText: String? = null,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    val iconColor = if (destructive) MaterialTheme.colorScheme.error else tone.resolveColors().icon
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = enabled, onClick = onClick, role = Role.Button)
            .heightIn(min = 52.dp)
            .padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KiyoriFolderIcon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
            )
            if (supportingText != null) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                )
            }
        }
    }
}

private val HISTORY_SAME_YEAR_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd")
private val HISTORY_FULL_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd")

@Composable
internal fun historyRelativeTimeLabel(updatedAt: LocalDateTime, nowMillis: Long): String {
    val timestamp = remember(updatedAt) {
        updatedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
    val diff = nowMillis - timestamp
    return when {
        diff < 60_000L -> stringResource(R.string.time_just_now)
        diff < 3_600_000L -> stringResource(R.string.time_minutes_ago, diff / 60_000L)
        diff < 86_400_000L -> stringResource(R.string.time_hours_ago, diff / 3_600_000L)
        diff < 604_800_000L -> stringResource(R.string.time_days_ago, diff / 86_400_000L)
        else -> {
            val sameYear = updatedAt.year == java.time.Instant.ofEpochMilli(nowMillis)
                .atZone(ZoneId.systemDefault()).year
            updatedAt.format(
                if (sameYear) HISTORY_SAME_YEAR_DATE_FORMATTER else HISTORY_FULL_DATE_FORMATTER,
            )
        }
    }
}

/** 抽屉内的常驻搜索框，采用 dsh-Go 下沉式胶囊材质与 48dp 清除热区。 */
@Composable
internal fun HistorySearchField(
    value: String,
    onValueChange: (String) -> Unit,
    searching: Boolean,
    failed: Boolean,
    onClear: () -> Unit,
    onSearchAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriContentTheme {
        val localizedResources = LocalResources.current
        val mistColors = kiyoriMistBackdropColors()
        val hintDescription = localizedResources.getString(R.string.search_chat_history_hint)
        Column(modifier = modifier.fillMaxWidth()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = KiyoriSearchGeometry.fieldHeight.dp),
                shape = KiyoriUiShapes.pill,
                color = mistColors.sunkenFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = KiyoriSearchGeometry.fieldHeight.dp)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (searching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                            .semantics { contentDescription = hintDescription },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (value.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.chat_history_search_placeholder),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                    if (value.isNotEmpty()) {
                        IconButton(
                            onClick = onClear,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.clear_search),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
            }
            if (failed) {
                Text(
                    text = stringResource(R.string.chat_history_search_failed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                )
            }
        }
    }
}

/** 设置抽屉里的开关行：整行可点，读屏读到一个 Switch。 */
@Composable
internal fun HistorySettingsToggle(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        color = mistColors.cardFill,
        shape = KiyoriUiShapes.control,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(text = title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            com.kiyori.ui.components.KiyoriSwitch(checked = checked, onCheckedChange = null)
        }
    }
}

/** 左侧对话抽屉的横向运行时筛选条。 */
@Composable
internal fun HistoryRuntimeFilterStrip(
    selectedEngineId: String,
    totalCount: Int,
    profiles: List<com.kiyori.capability.engines.RuntimeProfile>,
    countsByEngine: Map<String, Int>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HistoryRuntimeFilterChip(
            label = "全部",
            count = totalCount,
            selected = selectedEngineId == "all",
            accent = null,
            onClick = { onSelect("all") },
        )
        profiles.forEach { profile ->
            val key = profile.engineId.value
            HistoryRuntimeFilterChip(
                label = profile.shortBadgeLabel,
                count = countsByEngine[key] ?: 0,
                selected = selectedEngineId == key,
                accent = profile.badgeAccent,
                onClick = { onSelect(key) },
            )
        }
    }
}

@Composable
private fun HistoryRuntimeFilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    accent: com.kiyori.capability.engines.RuntimeBadgeAccent?,
    onClick: () -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    val semanticPalette = accent?.let { runtimeBadgeTone(it).resolveColors() }
    val containerColor = when {
        selected && semanticPalette != null -> semanticPalette.container
        selected -> MaterialTheme.colorScheme.secondaryContainer
        else -> mistColors.pillFill
    }
    val contentColor = when {
        selected && semanticPalette != null -> semanticPalette.icon
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = when {
        selected && semanticPalette != null -> semanticPalette.icon.copy(alpha = 0.35f)
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
        else -> mistColors.cardHairline
    }
    val dotColor = semanticPalette?.icon
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.pill,
        color = containerColor,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, borderColor),
        modifier = Modifier
            .defaultMinSize(minHeight = 34.dp)
            .semantics {
                this.selected = selected
                role = Role.Tab
                contentDescription = "$label $count"
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor.copy(alpha = if (selected || count > 0) 0.9f else 0.45f)),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
            )
            if (count > 0 || selected) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = if (selected) 0.9f else 0.68f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
