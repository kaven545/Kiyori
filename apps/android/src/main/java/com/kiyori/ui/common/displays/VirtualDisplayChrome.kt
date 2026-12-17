package com.kiyori.ui.common.displays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.tools.agent.session.AutomationSessionSnapshot
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.ui.components.KiyoriAlertDialog

/**
 * 虚拟屏悬浮小窗外壳（MD3 精致 20dp 圆角卡片、1dp 克制语义描边、独立拖拽顶栏、双底角等比缩放手柄）：
 * - 彻底摒弃刺眼的全局七彩霓虹边框，改为沉稳克制的 1dp MD3 语义边框；
 * - 移回主屏采用二次确认弹窗，明确告知将停止当前虚拟屏自动化并交给用户接手；
 * - AI 控制态误触画面时在画面底部浮现简短胶囊提示“点击「接管」后可操作画面”。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VirtualDisplayFloatingWindowChrome(
    snapshot: AutomationSessionSnapshot?,
    appDisplayName: String,
    displayId: Int,
    isExpanded: Boolean,
    showBorderAccent: Boolean,
    blockedTouchHintVisible: Boolean,
    standbyOutcomeSuccess: Boolean? = null,
    standbyOutcomeSummary: String? = null,
    onDragDelta: (dx: Float, dy: Float) -> Unit,
    onResizeDelta: (deltaWidthPx: Float, fromLeft: Boolean) -> Unit,
    onResizeEnd: () -> Unit,
    onCollapseToDocked: () -> Unit,
    onToggleExpand: () -> Unit,
    onMoveToMainConfirmed: () -> Unit,
    onStopAndClose: () -> Unit,
    onPause: () -> Unit,
    onResumeOrHandBack: () -> Unit,
    onTakeOver: () -> Unit,
    onOpenSupplement: () -> Unit,
    onSubmitSupplement: (String) -> Unit,
    onCancelSupplement: () -> Unit,
    onVirtualBack: () -> Unit,
    previewContent: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var menuExpanded by remember { mutableStateOf(false) }
    var showMoveConfirm by remember { mutableStateOf(false) }

    val borderColor = when {
        snapshot?.controlState == ControlState.HUMAN -> colors.tertiary.copy(alpha = 0.72f)
        showBorderAccent && snapshot?.controlState == ControlState.AI -> colors.primary.copy(alpha = 0.78f)
        else -> colors.outlineVariant
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerHigh,
        tonalElevation = 4.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(if (showBorderAccent) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部拖拽栏（类系统小窗的 36dp 极简顶栏 + 居中微胶囊拖拽条，释放更多纵向画面空间）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDragDelta(dragAmount.x, dragAmount.y)
                        }
                    },
            ) {
                // 顶部居中微胶囊拖拽指示条
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 4.dp)
                        .width(28.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.55f)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 10.dp, end = 2.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Smartphone,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = appDisplayName.ifBlank { "小窗 #$displayId" },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (snapshot?.capabilities?.inspectTree == true) {
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = colors.secondaryContainer,
                        ) {
                            Text(
                                text = "语义",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(2.dp))
                    }
                    IconButton(
                        onClick = onCollapseToDocked,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = "收起到顶栏管理",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "更多操作",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (isExpanded) "还原小窗尺寸" else "放大预览") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Filled.CloseFullscreen else Icons.Filled.OpenInFull,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onToggleExpand()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("移回主屏继续") },
                                leadingIcon = {
                                    Icon(Icons.Filled.OpenInNew, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    showMoveConfirm = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("关闭并销毁小窗", color = colors.error) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Close, contentDescription = null, tint = colors.error)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onStopAndClose()
                                },
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

            // 预览主体 + AI 控制态提示胶囊 + 双底角等比缩放手柄
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                previewContent()

                // AI 控制中用户触碰预览时的柔和提示胶囊
                androidx.compose.animation.AnimatedVisibility(
                    visible = blockedTouchHintVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp, start = 12.dp, end = 12.dp),
                ) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = colors.inverseSurface.copy(alpha = 0.9f),
                    ) {
                        Text(
                            text = "AI 执行中，先点下方「接管」即可直接操作画面",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inverseOnSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 左下角等比缩放手柄
                CornerResizeHandle(
                    fromLeft = true,
                    color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                    onDelta = { dx -> onResizeDelta(-dx, true) },
                    onEnd = onResizeEnd,
                    modifier = Modifier.align(Alignment.BottomStart),
                )

                // 右下角等比缩放手柄
                CornerResizeHandle(
                    fromLeft = false,
                    color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                    onDelta = { dx -> onResizeDelta(dx, false) },
                    onEnd = onResizeEnd,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }

            // 底部控制栏：AI 活跃时显示执行控制栏；任务结束/待命时平滑切换为「待命结果收尾栏」，绝不突然消失或裸留无底栏窗口
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
            if (snapshot != null && snapshot.isActive) {
                AutomationControlBar(
                    snapshot = snapshot,
                    onPause = onPause,
                    onResumeOrHandBack = onResumeOrHandBack,
                    onTakeOver = onTakeOver,
                    onOpenSupplement = onOpenSupplement,
                    onSubmitSupplement = onSubmitSupplement,
                    onCancelSupplement = onCancelSupplement,
                    onStop = onStopAndClose,
                    compact = !isExpanded,
                    showVirtualBack = true,
                    onVirtualBack = onVirtualBack,
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (standbyOutcomeSuccess == true) Icons.Filled.CheckCircle else Icons.Filled.TouchApp,
                            contentDescription = null,
                            tint = if (standbyOutcomeSuccess == true) colors.primary else colors.tertiary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = when {
                                standbyOutcomeSuccess == true -> "已完成 · 可直接触摸小窗"
                                !standbyOutcomeSummary.isNullOrBlank() -> standbyOutcomeSummary
                                else -> "待命中 · 可直接触摸操作"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        IconButton(
                            onClick = onVirtualBack,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "虚拟屏返回",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        FilledTonalButton(
                            onClick = { showMoveConfirm = true },
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                            modifier = Modifier.heightIn(min = 34.dp),
                        ) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("移回主屏", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = onStopAndClose,
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.errorContainer,
                                contentColor = colors.onErrorContainer,
                            ),
                            modifier = Modifier.heightIn(min = 34.dp),
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("关闭销毁", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }

    if (showMoveConfirm) {
        KiyoriAlertDialog(
            onDismissRequest = { showMoveConfirm = false },
            title = { Text("将应用移回主屏？") },
            text = {
                Text("移动后当前虚拟屏自动化将立即停止，应用会切到你的手机主屏由你继续操作。已经执行过的步骤不会撤销。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMoveConfirm = false
                        onMoveToMainConfirmed()
                    },
                ) {
                    Text("移回主屏")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMoveConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun CornerResizeHandle(
    fromLeft: Boolean,
    color: androidx.compose.ui.graphics.Color,
    onDelta: (Float) -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(28.dp)
            .pointerInput(fromLeft) {
                detectDragGestures(
                    onDragEnd = onEnd,
                    onDragCancel = onEnd,
                ) { change, dragAmount ->
                    change.consume()
                    onDelta(dragAmount.x)
                }
            },
        contentAlignment = if (fromLeft) Alignment.BottomStart else Alignment.BottomEnd,
    ) {
        Canvas(
            modifier = Modifier
                .size(16.dp)
                .padding(3.dp),
        ) {
            val stroke = 2.dp.toPx()
            if (fromLeft) {
                drawLine(color, Offset(0f, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
                drawLine(color, Offset(0f, size.height), Offset(size.width, size.height), stroke, StrokeCap.Round)
            } else {
                drawLine(color, Offset(size.width, 0f), Offset(size.width, size.height), stroke, StrokeCap.Round)
                drawLine(color, Offset(0f, size.height), Offset(size.width, size.height), stroke, StrokeCap.Round)
            }
        }
    }
}

/**
 * 边缘吸附收起胶囊（PreviewState.DOCKED）：
 * 处于收起态时不挂载任何预览 Surface，Shower V2 编码器自动停流（0% 编码耗电）。
 */
@Composable
fun VirtualDisplayDockedPill(
    appDisplayName: String,
    snapshot: AutomationSessionSnapshot?,
    onExpand: () -> Unit,
    onDragDelta: (dx: Float, dy: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dotColor = when {
        snapshot?.controlState == ControlState.HUMAN -> colors.tertiary
        snapshot?.controlState == ControlState.PAUSED -> colors.secondary
        else -> colors.primary
    }

    Surface(
        modifier = modifier
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount.x, dragAmount.y)
                }
            }
            .clickable(onClick = onExpand),
        shape = KiyoriUiShapes.pill,
        color = colors.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Column {
                Text(
                    text = appDisplayName.ifBlank { "虚拟屏" },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (snapshot != null && snapshot.isActive) {
                    Text(
                        text = "${snapshot.executedSteps}/${snapshot.maxSteps} · 点此展开",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
