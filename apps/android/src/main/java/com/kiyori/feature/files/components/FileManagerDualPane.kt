package com.kiyori.feature.files.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerPane
import com.kiyori.feature.files.models.FileManagerPaneState

@Composable
fun FileManagerDualPane(
    left: FileManagerPaneState,
    right: FileManagerPaneState,
    activePane: FileManagerPane,
    leftListState: LazyListState,
    rightListState: LazyListState,
    itemSize: Float,
    leftSelectedFiles: List<FileItem>,
    rightSelectedFiles: List<FileItem>,
    leftSelectionMode: Boolean,
    rightSelectionMode: Boolean,
    onPaneClick: (FileManagerPane) -> Unit,
    onRetry: (FileManagerPane) -> Unit,
    onRefresh: (FileManagerPane) -> Unit,
    onAdjustFilter: (FileManagerPane) -> Unit,
    onClearFilter: (FileManagerPane) -> Unit,
    onItemClick: (FileManagerPane, FileItem) -> Unit,
    onItemLongClick: (FileManagerPane, FileItem) -> Unit,
    onItemSwipeRight: (FileManagerPane, FileItem) -> Unit,
    onItemToggleSelection: (FileManagerPane, FileItem) -> Unit,
    leftIsDropTarget: Boolean = false,
    rightIsDropTarget: Boolean = false,
) {
    Layout(content = {
        FileManagerPaneColumn(
            pane = FileManagerPane.LEFT,
            state = left,
            activePane = activePane,
            listState = leftListState,
            itemSize = itemSize,
            selectedFiles = leftSelectedFiles,
            selectionMode = leftSelectionMode,
            isDropTarget = leftIsDropTarget,
            onPaneClick = onPaneClick,
            onRetry = onRetry,
            onRefresh = onRefresh,
            onAdjustFilter = onAdjustFilter,
            onClearFilter = onClearFilter,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            onItemSwipeRight = onItemSwipeRight,
            onItemToggleSelection = onItemToggleSelection,
        )
        VerticalDivider(
            thickness = KiyoriSurfaceTokens.outlineWidth,
            color = kiyoriMistBackdropColors().chromeHairline,
        )
        FileManagerPaneColumn(
            pane = FileManagerPane.RIGHT,
            state = right,
            activePane = activePane,
            listState = rightListState,
            itemSize = itemSize,
            selectedFiles = rightSelectedFiles,
            selectionMode = rightSelectionMode,
            isDropTarget = rightIsDropTarget,
            onPaneClick = onPaneClick,
            onRetry = onRetry,
            onRefresh = onRefresh,
            onAdjustFilter = onAdjustFilter,
            onClearFilter = onClearFilter,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            onItemSwipeRight = onItemSwipeRight,
            onItemToggleSelection = onItemToggleSelection,
        )
    }, modifier = Modifier
        .fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) { measurables, constraints ->
        // LEFT/RIGHT 与菜单来源、同步目标共用物理栏位。仅固定两栏的 x，栏内继续使用系统方向。
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val divider = measurables[1].measure(constraints.copy(minWidth = 0))
        val paneWidth = (width - divider.width) / 2
        val paneConstraints = Constraints.fixed(paneWidth, height)
        val leftPane = measurables[0].measure(paneConstraints)
        val rightPane = measurables[2].measure(paneConstraints)
        layout(width, height) {
            leftPane.place(0, 0)
            divider.place(paneWidth, 0)
            // 奇数剩余像素留在分隔处，避免任一栏缩窄或外沿出现间隙。
            rightPane.place(width - paneWidth, 0)
        }
    }
}

@Composable
private fun FileManagerPaneColumn(
    pane: FileManagerPane,
    state: FileManagerPaneState,
    activePane: FileManagerPane,
    listState: LazyListState,
    itemSize: Float,
    selectedFiles: List<FileItem>,
    selectionMode: Boolean,
    isDropTarget: Boolean,
    onPaneClick: (FileManagerPane) -> Unit,
    onRetry: (FileManagerPane) -> Unit,
    onRefresh: (FileManagerPane) -> Unit,
    onAdjustFilter: (FileManagerPane) -> Unit,
    onClearFilter: (FileManagerPane) -> Unit,
    onItemClick: (FileManagerPane, FileItem) -> Unit,
    onItemLongClick: (FileManagerPane, FileItem) -> Unit,
    onItemSwipeRight: (FileManagerPane, FileItem) -> Unit,
    onItemToggleSelection: (FileManagerPane, FileItem) -> Unit,
) {
    val isActive = pane == activePane
    val latestActive by rememberUpdatedState(isActive)
    val latestPaneClick by rememberUpdatedState(onPaneClick)
    val selectedNames = remember(selectedFiles) { selectedFiles.map { it.name }.toSet() }
    val isArchivePane = state.archive != null
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val dropTargetBorderColor = remember(scheme, mist) {
        ensureDualSurfaceContrast(
            foreground = scheme.primary,
            firstBackground = compositeColorOver(mist.backdropBottom, scheme.surface),
            secondBackground = scheme.surface,
            minRatio = FILE_ITEM_MIN_INDICATOR_CONTRAST,
        )
    }
    val dropTargetFill = remember(dropTargetBorderColor, isDark) {
        dropTargetBorderColor.copy(alpha = if (isDark) 0.08f else 0.06f)
    }

    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .clipToBounds()
            .semantics {
                val baseLabel = if (pane == FileManagerPane.LEFT) "左栏" else "右栏"
                val suffix = buildList {
                    if (isActive) add("当前操作栏")
                    if (isDropTarget) add("目标栏位")
                    if (isArchivePane) add("压缩包只读")
                }.joinToString("，")
                stateDescription = if (suffix.isEmpty()) baseLabel else "$baseLabel，$suffix"
            }
            .drawWithContent {
                if (isDropTarget) {
                    drawRect(color = dropTargetFill)
                }
                drawContent()
                if (isDropTarget) {
                    val strokePx = 1.5.dp.toPx()
                    val inset = 4.dp.toPx()
                    val radiusPx = 12.dp.toPx()
                    drawRoundRect(
                        color = dropTargetBorderColor,
                        topLeft = Offset(inset, inset),
                        size = Size(
                            (size.width - inset * 2f).coerceAtLeast(0f),
                            (size.height - inset * 2f).coerceAtLeast(0f),
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(
                            width = strokePx,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 4.dp.toPx()), 0f),
                        ),
                    )
                } else if (!isActive) {
                    // 仅非活动栏轻微下沉，使用中性渐隐内阴影，不绘制彩色边框或占用内容宽度。
                    val depth = 6.dp.toPx().coerceAtMost(size.minDimension / 2)
                    val shadow = Color.Black.copy(alpha = 0.065f)
                    drawRect(Brush.horizontalGradient(listOf(shadow, Color.Transparent), endX = depth),
                        size = Size(depth, size.height))
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, shadow), startX = size.width - depth, endX = size.width),
                        topLeft = Offset(size.width - depth, 0f), size = Size(depth, size.height))
                    drawRect(Brush.verticalGradient(listOf(shadow, Color.Transparent), endY = depth),
                        size = Size(size.width, depth))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, shadow), startY = size.height - depth, endY = size.height),
                        topLeft = Offset(0f, size.height - depth), size = Size(size.width, depth))
                }
            }
            // 在子项处理点击/滑动前记录按下，保证轻触或滑动栏位空白区也能切换焦点。
            .pointerInput(pane) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    if (!latestActive) latestPaneClick(pane)
                }
            },
        shape = RectangleShape,
        color = Color.Transparent,
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                // 仅按路径与环境隔离列表树，移除 state.presentationVersion 避免排序/筛选/刷新时销毁重建整棵 LazyColumn。
                androidx.compose.runtime.key(state.path, state.environment) {
                    FileManagerPullRefresh(listState, state.refreshing, !state.isLoading, { onRefresh(pane) }) {
                        when {
                            state.error != null -> {
                                FileManagerDirectoryError(state.path, state.error, onRetry = { onRetry(pane) })
                            }
                            else -> {
                                val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
                                LazyColumn(
                                    state = listState,
                                    overscrollEffect = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(top = 2.dp, bottom = 2.dp + bottomClearance),
                                    verticalArrangement = Arrangement.spacedBy(0.dp),
                                ) {
                                    items(state.files, key = { file -> "${state.environment}:${state.path}:${file.name}" }, contentType = { "file" }) { file ->
                                        FileListItem(
                                            file = file,
                                            thumbnailPath = when {
                                                com.kiyori.feature.files.models.fileManagerIsLocal(state.environment) ->
                                                    com.kiyori.feature.files.models.fileManagerJoinPath(state.path, file.name)
                                                state.environment == "recycle" -> file.fullPath
                                                else -> null
                                            },
                                            isSelected = file.name in selectedNames,
                                            selectionMode = selectionMode,
                                            isReadOnly = isArchivePane && file.name != "..",
                                            onItemClick = { onItemClick(pane, file) },
                                            onItemLongClick = { onItemLongClick(pane, file) },
                                            onSwipeRight = { onItemSwipeRight(pane, file) },
                                            onToggleSelection = { onItemToggleSelection(pane, file) },
                                            itemSize = itemSize,
                                        )
                                    }
                                }
                            }
                        }
                        // 未完成的目录读取不是空目录；导航中保持表面，避免闪过图标与加载提示。
                        if (!state.isLoading && state.error == null && state.files.none { it.name != ".." }) {
                            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                FileManagerIconBadge(Icons.Rounded.FolderOpen, KiyoriSemanticTone.ORANGE, 56.dp)
                                Text(if (state.hasFilter) "没有匹配的项目" else if (state.environment == "recycle") "回收站为空" else "此目录为空",
                                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                                if (state.hasFilter) {
                                    TextButton({ onAdjustFilter(pane) }) { Text("调整筛选") }
                                    TextButton({ onClearFilter(pane) }) { Text("清除筛选") }
                                } else if (state.environment == "recycle") {
                                    Text("移至回收站的项目会显示在这里，可恢复或永久删除。", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (!state.isLoading && state.error == null) {
                            androidx.compose.runtime.key(state.environment, state.path, state.scrollKey) {
                                FileManagerScrollIndicator(listState, Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
    }
}
