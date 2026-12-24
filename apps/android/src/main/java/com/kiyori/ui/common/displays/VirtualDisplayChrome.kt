package com.kiyori.ui.common.displays

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.tools.agent.session.AutomationSessionSnapshot
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.LaunchableAppEntry
import com.kiyori.runtime.tools.agent.session.TaskState
import com.kiyori.runtime.tools.agent.session.VirtualDisplayAppCatalog
import kotlinx.coroutines.delay

/**
 * 悬浮层独立 Window 专用清透色板（与 Kiyori 主视觉保持一致，避免回退至原生 Material3 默认紫灰基线）。
 */
internal fun kiyoriOverlayColorScheme(darkTheme: Boolean): ColorScheme =
    if (darkTheme) {
        darkColorScheme(
            primary = Color(0xFF90CAF9),
            onPrimary = Color(0xFF0A2638),
            primaryContainer = Color(0xFF0B5F94),
            onPrimaryContainer = Color(0xFFD8ECFF),
            secondary = Color(0xFFB9CBD4),
            onSecondary = Color(0xFF20343D),
            secondaryContainer = Color(0xFF374D57),
            onSecondaryContainer = Color(0xFFE4EDF1),
            background = Color(0xFF121212),
            onBackground = Color(0xFFE8EAED),
            surface = Color(0xFF121212),
            onSurface = Color(0xFFE8EAED),
            surfaceVariant = Color(0xFF303134),
            onSurfaceVariant = Color(0xFFBDC1C6),
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = Color(0xFF0D0D0D),
            surfaceContainerLow = Color(0xFF1A1A1A),
            surfaceContainer = Color(0xFF202124),
            surfaceContainerHigh = Color(0xFF282A2D),
            surfaceContainerHighest = Color(0xFF303134),
            outline = Color(0xFF9AA0A6),
            outlineVariant = Color(0xFF3C4043),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410),
            errorContainer = Color(0xFF8C1D18),
            onErrorContainer = Color(0xFFF9DEDC),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF256DB0),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFD8ECFF),
            onPrimaryContainer = Color(0xFF12324A),
            secondary = Color(0xFF536D79),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFE4EDF1),
            onSecondaryContainer = Color(0xFF20343D),
            background = Color(0xFFFFFFFF),
            onBackground = Color(0xFF202124),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF202124),
            surfaceVariant = Color(0xFFE8EAED),
            onSurfaceVariant = Color(0xFF5F6368),
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFFFFFFF),
            surfaceContainer = Color(0xFFF7F7F7),
            surfaceContainerHigh = Color(0xFFF1F3F4),
            surfaceContainerHighest = Color(0xFFE8EAED),
            outline = Color(0xFF858B93),
            outlineVariant = Color(0xFFDADCE0),
            error = Color(0xFFB3261E),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFF9DEDC),
            onErrorContainer = Color(0xFF410E0B),
        )
    }

/**
 * AI 控屏悬浮小窗外壳（融合系统自由小窗极简壳 + 画面内缘柔和流光 + 悬浮接管圆球）：
 * - 极薄 28dp 一体化顶条（左：展开/收起极简图标，中：居中细胶囊拖拽条，右：× 关闭销毁），无分割线与笨重色块；
 * - 彻底取消厚重底栏，将 92%+ 空间留给真实应用画面；
 * - AI 执行中在画面内缘呈现柔和通透的呼吸流光与右上悬浮接管圆球，轻点圆球展开单行毛玻璃悬浮控制卡；
 * - 待命态仅在底部贴一条极细手势短横条，轻点呼出单行悬浮快捷条（返回 / 换应用 / 移回主屏 / 收起），绝不折行拥挤；
 * - 无运行应用时在窗口内直接展示清透的迷你应用启动器，彻底告别纯黑空框。
 */
@Composable
fun VirtualDisplayFloatingWindowChrome(
    snapshot: AutomationSessionSnapshot?,
    appDisplayName: String,
    currentPackageName: String?,
    displayId: Int,
    isExpanded: Boolean,
    showAuraGlow: Boolean,
    blockedTouchHintVisible: Boolean,
    autoDockRemainingSec: Int? = null,
    autoDestroyPending: Boolean = false,
    standbyOutcomeSuccess: Boolean? = null,
    standbyOutcomeSummary: String? = null,
    onKeyboardFocusChanged: (Boolean) -> Unit = {},
    onDragStart: (rawX: Float, rawY: Float) -> Unit,
    onDragMove: (rawX: Float, rawY: Float) -> Unit,
    onDragEnd: () -> Unit,
    onResizeStart: (rawX: Float, rawY: Float, fromLeft: Boolean) -> Unit,
    onResizeMove: (rawX: Float, rawY: Float) -> Unit,
    onResizeEnd: () -> Unit,
    onCollapseToDocked: () -> Unit,
    onToggleExpand: () -> Unit,
    onMoveToMainConfirmed: () -> Unit,
    onStopAndClose: () -> Unit,
    onStopTask: () -> Unit = onStopAndClose,
    onCancelAutoFinish: () -> Unit,
    onLaunchAppInThisWindow: (packageName: String, appLabel: String, onDone: () -> Unit) -> Unit,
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
    val isDark = isSystemInDarkTheme()

    var showMoveConfirm by remember { mutableStateOf(false) }
    var showCloseConfirm by remember { mutableStateOf(false) }
    var aiHudExpanded by remember { mutableStateOf(false) }
    var standbyDockOpen by remember { mutableStateOf(false) }
    var manualAppPickerOpen by remember { mutableStateOf(false) }

    val isAiActive = snapshot != null && snapshot.isActive
    val isAiAutonomous = isAiActive && snapshot?.controlState == ControlState.AI
    val isHumanTakeover = isAiActive && snapshot?.controlState == ControlState.HUMAN
    val isBlankDisplay = !isAiActive && currentPackageName.isNullOrBlank()
    val showAppPicker = isBlankDisplay || manualAppPickerOpen

    // 当 AI 暂停 / 人工接管 / 打开补充输入 / 等待确认时自动展开悬浮控制 HUD；恢复自主执行时收回到精致圆球
    LaunchedEffect(snapshot?.controlState, snapshot?.supplementDraftOpen, snapshot?.taskState, isAiActive) {
        if (!isAiActive) {
            aiHudExpanded = false
        } else if (
            snapshot?.supplementDraftOpen == true ||
            snapshot?.controlState == ControlState.PAUSED ||
            snapshot?.controlState == ControlState.HUMAN ||
            snapshot?.taskState == TaskState.WAITING_USER
        ) {
            aiHudExpanded = true
        }
    }

    // 待命快捷浮层 5 秒无操作自动淡出，保持画面纯净
    LaunchedEffect(standbyDockOpen) {
        if (standbyDockOpen) {
            delay(5_000L)
            standbyDockOpen = false
        }
    }

    val shellColor = if (isDark) Color(0xFF17191E) else Color(0xFFFFFFFF)
    val topBarColor = if (isDark) Color(0xFF1E2128) else Color(0xFFF9FAFC)
    val subtleIconTint = if (isDark) Color(0xFFB5BDCB) else Color(0xFF5F6672)
    val pillAccent = when {
        isHumanTakeover -> Color(0xFF10B981)
        isAiActive -> Color(0xFF3B82F6)
        else -> if (isDark) Color(0xFF565E6D) else Color(0xFFC5CBD6)
    }
    val shellBorder = when {
        isHumanTakeover -> Color(0xFF10B981).copy(alpha = 0.55f)
        isAiActive -> Color(0xFF3B82F6).copy(alpha = 0.40f)
        else -> if (isDark) Color(0xFF2D313B) else Color(0xFFE3E7EE)
    }

    val windowShape = RoundedCornerShape(20.dp)
    val contentBottomShape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
    val showStaticAura = showAuraGlow && isAiAutonomous && !showAppPicker

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .clip(windowShape)
            .drawStaticSmallWindowEdgeGlow(
                enabled = showStaticAura,
                cornerRadiusDp = 20f,
            ),
        shape = windowShape,
        color = shellColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = if (showStaticAura) null else BorderStroke(0.85.dp, shellBorder),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
            // 极薄 28dp 系统小窗风一体化顶条：底层全幅挂原生 rawX/rawY 锚点拖拽，上层放左右极简按钮、AI 接管胶囊与居中细胶囊
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(topBarColor),
            ) {
                OverlayRawGestureOverlay(
                    onStart = onDragStart,
                    onMove = onDragMove,
                    onEnd = onDragEnd,
                    modifier = Modifier.fillMaxSize(),
                )
                // 左侧极简系统图标：展开/还原 + 收起到顶栏
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TopChromeIconButton(
                        icon = if (isExpanded) Icons.Filled.CloseFullscreen else Icons.Filled.OpenInFull,
                        contentDescription = if (isExpanded) "还原小窗" else "放大预览",
                        tint = subtleIconTint,
                        onClick = onToggleExpand,
                    )
                    TopChromeIconButton(
                        icon = Icons.Filled.Remove,
                        contentDescription = "收起到顶栏",
                        tint = subtleIconTint,
                        onClick = onCollapseToDocked,
                    )
                }

                // 居中系统风细胶囊拖拽指示条
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (isAiActive) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(pillAccent),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(pillAccent),
                    )
                }

                // 右侧：AI 控屏状态/接管胶囊（移入顶栏彻底避免遮挡应用右上角菜单与单选圈）+ 极简关闭销毁图标
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isAiActive && snapshot != null && !showAppPicker) {
                        TopBarAiControlPill(
                            snapshot = snapshot,
                            hudExpanded = aiHudExpanded,
                            isDark = isDark,
                            onClick = { aiHudExpanded = !aiHudExpanded },
                        )
                    }
                    TopChromeIconButton(
                        icon = Icons.Filled.Close,
                        contentDescription = "关闭并销毁小窗",
                        tint = subtleIconTint,
                        onClick = {
                            if (isAiActive) showCloseConfirm = true else onStopAndClose()
                        },
                    )
                }
            }

            // 92%+ 完整画面主体区域：零斜线遮挡 + 底部内层悬浮 HUD + 待命微手势条 + 精致双角缩放手柄
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(contentBottomShape),
            ) {
                previewContent()

                // 1. 无应用空白态或切换应用态：在窗口内叠清透迷你应用启动器，绝不显示漆黑死框
                androidx.compose.animation.AnimatedVisibility(
                    visible = showAppPicker,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    InWindowMiniAppLauncher(
                        hasRunningAppBehind = !currentPackageName.isNullOrBlank(),
                        onDismiss = {
                            manualAppPickerOpen = false
                            onKeyboardFocusChanged(false)
                        },
                        onSearchFocusChanged = onKeyboardFocusChanged,
                        onAppSelected = { pkg, label, done ->
                            onLaunchAppInThisWindow(pkg, label) {
                                manualAppPickerOpen = false
                                onKeyboardFocusChanged(false)
                                done()
                            }
                        },
                    )
                }

                // 2. AI 悬浮半透明控制 HUD（展开在画面底部内层，绝不拉长窗口）
                androidx.compose.animation.AnimatedVisibility(
                    visible = isAiActive && snapshot != null && aiHudExpanded && !showAppPicker,
                    enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 2 },
                    exit = fadeOut(tween(130)) + slideOutVertically(tween(150)) { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 10.dp, end = 10.dp, bottom = 12.dp),
                ) {
                    if (snapshot != null) {
                        FloatingAiGlassHud(
                            snapshot = snapshot,
                            onPause = onPause,
                            onResumeOrHandBack = {
                                onResumeOrHandBack()
                                if (snapshot.controlState != ControlState.AI) {
                                    aiHudExpanded = false
                                }
                            },
                            onTakeOver = onTakeOver,
                            onOpenSupplement = onOpenSupplement,
                            onSubmitSupplement = onSubmitSupplement,
                            onCancelSupplement = onCancelSupplement,
                            onVirtualBack = onVirtualBack,
                            onStop = onStopTask,
                            onCollapseHud = { aiHudExpanded = false },
                        )
                    }
                }

                // 5. AI 执行误触提示微胶囊
                androidx.compose.animation.AnimatedVisibility(
                    visible = blockedTouchHintVisible && isAiAutonomous && !aiHudExpanded,
                    enter = fadeIn(tween(140)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                ) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = Color(0xDC181B22),
                    ) {
                        Text(
                            text = "AI 执行中 · 点击顶栏胶囊可随时接管",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                // 6. 任务完成后默认几秒自动收起 / 销毁倒计时轻量提示条（可一键「保持」取消收起）
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isAiActive && autoDockRemainingSec != null && !showAppPicker && !standbyDockOpen,
                    enter = fadeIn(tween(160)) + slideInVertically(tween(180)) { it / 2 },
                    exit = fadeOut(tween(140)) + slideOutVertically(tween(150)) { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                ) {
                    val rem = autoDockRemainingSec ?: 0
                    val actionWord = if (autoDestroyPending) "销毁" else "收起"
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = Color(0xE0181C24),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                        shadowElevation = 6.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = if (standbyOutcomeSuccess == false) Color(0xFFF59E0B) else Color(0xFF34D399),
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "${if (standbyOutcomeSuccess == false) "已结束" else "已完成"} · ${rem}s后$actionWord",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Surface(
                                onClick = onCancelAutoFinish,
                                shape = KiyoriUiShapes.pill,
                                color = Color.White.copy(alpha = 0.18f),
                            ) {
                                Text(
                                    text = "保持",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }

                // 7. 待命/人工态悬浮单行快捷浮层（轻点底部手势条呼出，单行 4 按钮绝不折行）
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isAiActive && standbyDockOpen && !showAppPicker,
                    enter = fadeIn(tween(140)) + scaleIn(tween(160), initialScale = 0.94f),
                    exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.94f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 10.dp, vertical = 18.dp),
                ) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = Color(0xE6181C24),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                        shadowElevation = 8.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            FloatingDockAction(
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                label = "返回",
                                onClick = {
                                    onCancelAutoFinish()
                                    onVirtualBack()
                                },
                            )
                            FloatingDockAction(
                                icon = Icons.Filled.Apps,
                                label = "换应用",
                                onClick = {
                                    onCancelAutoFinish()
                                    standbyDockOpen = false
                                    manualAppPickerOpen = true
                                },
                            )
                            FloatingDockAction(
                                icon = Icons.Filled.OpenInNew,
                                label = "主屏",
                                onClick = {
                                    onCancelAutoFinish()
                                    standbyDockOpen = false
                                    showMoveConfirm = true
                                },
                            )
                            FloatingDockAction(
                                icon = Icons.Filled.Remove,
                                label = "收起",
                                onClick = {
                                    standbyDockOpen = false
                                    onCollapseToDocked()
                                },
                            )
                        }
                    }
                }

                // 8. 底部极细系统手势横条（待命态轻点呼出快捷条，平时完全不占视线）
                if (!isAiActive && !showAppPicker && autoDockRemainingSec == null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .width(88.dp)
                            .height(22.dp)
                            .clickable {
                                onCancelAutoFinish()
                                standbyDockOpen = !standbyDockOpen
                            },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(bottom = 5.dp)
                                .width(42.dp)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (standbyDockOpen) colors.primary.copy(alpha = 0.85f)
                                    else Color.Black.copy(alpha = 0.28f),
                                ),
                        )
                    }
                }

                // 9. 双底角精致圆点缩放手柄（原生 rawX/rawY 绝对坐标对角线平滑缩放，零间隔跳帧）
                if (!showAppPicker) {
                    SleekCornerResizeOrb(
                        fromLeft = true,
                        onStart = { rx, ry -> onResizeStart(rx, ry, true) },
                        onMove = onResizeMove,
                        onEnd = onResizeEnd,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                    SleekCornerResizeOrb(
                        fromLeft = false,
                        onStart = { rx, ry -> onResizeStart(rx, ry, false) },
                        onMove = onResizeMove,
                        onEnd = onResizeEnd,
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                }
            }
            }

            // 悬浮小窗运行在 TYPE_APPLICATION_OVERLAY（无 Activity window token），
            // 严禁调用 Android Dialog/KiyoriAlertDialog（会触发 WindowManager$BadTokenException），
            // 统一使用窗内遮罩确认卡完成二次确认。
            if (showCloseConfirm) {
                OverlayConfirmScrim(
                    title = "关闭并销毁小窗 #$displayId？",
                    message = "当前小窗有 AI 任务正在运行。关闭会立即停止任务并销毁窗口；若只想停止 AI 保留应用，请点击控制栏中的「停止」。",
                    confirmLabel = "销毁小窗",
                    confirmColor = colors.error,
                    dismissLabel = "保留小窗",
                    onConfirm = {
                        showCloseConfirm = false
                        onStopAndClose()
                    },
                    onDismiss = { showCloseConfirm = false },
                )
            }

            if (showMoveConfirm) {
                OverlayConfirmScrim(
                    title = "将应用移回主屏？",
                    message = "移动后小窗将关闭，应用会切到你的手机主屏继续使用。已执行过的操作不会撤销。",
                    confirmLabel = "移回主屏",
                    confirmColor = colors.primary,
                    dismissLabel = "取消",
                    onConfirm = {
                        showMoveConfirm = false
                        onMoveToMainConfirmed()
                    },
                    onDismiss = { showMoveConfirm = false },
                )
            }
        }
    }
}

@Composable
private fun OverlayConfirmScrim(
    title: String,
    message: String,
    confirmLabel: String,
    confirmColor: Color,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.52f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                ),
            shape = RoundedCornerShape(18.dp),
            color = colors.surfaceContainerHigh,
            border = BorderStroke(0.85.dp, colors.outlineVariant),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(dismissLabel)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    TextButton(onClick = onConfirm) {
                        Text(confirmLabel, color = confirmColor, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TopChromeIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * 静态固定边缘柔光修饰符（沿含顶栏的完整 22dp 小窗外壳绘制，默认无动画、零旋转、零内容区斜线）：
 * - 通过 drawWithCache 缓存静态多段渐变画笔与几何尺寸，缩放时自动按实际尺寸重算；
 * - 主边线 1.35dp + 轻柔内缘光晕 4.8dp，内缩半径严格扣减 inset，在减弱动态效果与正常模式下均保持正向静态。
 */
internal fun Modifier.drawStaticSmallWindowEdgeGlow(
    enabled: Boolean,
    cornerRadiusDp: Float = 22f,
): Modifier {
    if (!enabled) return this
    return this.drawWithCache {
        val cornerPx = cornerRadiusDp.dp.toPx()
        val staticBrush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF38BDF8), // 冰青
                Color(0xFF6366F1), // 靛蓝
                Color(0xFFC084FC), // 柔紫
                Color(0xFFF472B6), // 柔粉
                Color(0xFF34D399), // 薄荷青
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        val layers = listOf(
            4.8.dp.toPx() to 0.14f,
            2.6.dp.toPx() to 0.26f,
            1.35.dp.toPx() to 0.78f,
        )
        onDrawWithContent {
            drawContent()
            for ((strokeWidth, alpha) in layers) {
                val inset = strokeWidth / 2f
                val adjustedRadius = (cornerPx - inset).coerceAtLeast(0f)
                drawRoundRect(
                    brush = staticBrush,
                    topLeft = Offset(inset, inset),
                    size = Size(
                        (size.width - strokeWidth).coerceAtLeast(1f),
                        (size.height - strokeWidth).coerceAtLeast(1f),
                    ),
                    cornerRadius = CornerRadius(adjustedRadius, adjustedRadius),
                    style = Stroke(width = strokeWidth),
                    alpha = alpha,
                )
            }
        }
    }
}

/**
 * 顶栏内嵌 AI 控屏状态/接管微胶囊（不遮挡目标应用右上角菜单与选项控件，轻点即展开/收起底部悬浮 HUD）。
 */
@Composable
private fun TopBarAiControlPill(
    snapshot: AutomationSessionSnapshot,
    hudExpanded: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = when {
        snapshot.taskState == TaskState.WAITING_USER -> Color(0xFFEF4444)
        snapshot.controlState == ControlState.HUMAN -> Color(0xFF10B981)
        snapshot.controlState == ControlState.PAUSED || snapshot.controlState == ControlState.REVOKING -> Color(0xFFF59E0B)
        else -> Color(0xFF3B82F6)
    }
    val label = when {
        hudExpanded -> "收起"
        snapshot.taskState == TaskState.WAITING_USER -> "确认"
        snapshot.controlState == ControlState.HUMAN -> "接管中"
        snapshot.controlState == ControlState.REVOKING -> "暂停中"
        snapshot.controlState == ControlState.PAUSED -> "已暂停"
        snapshot.taskState == TaskState.VERIFYING -> "核验中"
        else -> "接管"
    }
    val bgColor = accent.copy(alpha = if (isDark) 0.22f else 0.14f)

    Row(
        modifier = modifier
            .height(20.dp)
            .clip(KiyoriUiShapes.pill)
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
        )
    }
}

/**
 * AI 执行中悬浮在画面内层的半透明紧凑控制卡片（零拉长窗口高度）。
 */
@Composable
private fun FloatingAiGlassHud(
    snapshot: AutomationSessionSnapshot,
    onPause: () -> Unit,
    onResumeOrHandBack: () -> Unit,
    onTakeOver: () -> Unit,
    onOpenSupplement: () -> Unit,
    onSubmitSupplement: (String) -> Unit,
    onCancelSupplement: () -> Unit,
    onVirtualBack: () -> Unit,
    onStop: () -> Unit,
    onCollapseHud: () -> Unit,
) {
    var supplementText by remember(snapshot.runId) { mutableStateOf("") }
    val statusColor = when {
        snapshot.taskState == TaskState.WAITING_USER -> Color(0xFFF87171)
        snapshot.controlState == ControlState.HUMAN -> Color(0xFF34D399)
        snapshot.controlState == ControlState.PAUSED || snapshot.controlState == ControlState.REVOKING -> Color(0xFFFBBF24)
        else -> Color(0xFF60A5FA)
    }
    val statusLabel = when {
        snapshot.taskState == TaskState.WAITING_USER -> "需确认"
        snapshot.controlState == ControlState.HUMAN -> "接管中"
        snapshot.controlState == ControlState.REVOKING -> "暂停中"
        snapshot.controlState == ControlState.PAUSED -> "已暂停"
        snapshot.taskState == TaskState.VERIFYING -> "核验中"
        else -> "AI"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = com.kiyori.design.theme.KiyoriUiShapes.groupCard,
        color = Color(0xE8161A22),
        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.14f)),
        shadowElevation = 10.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // 第一行：极简状态与进度
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    maxLines = 1,
                )
                Text(
                    text = snapshot.currentStatusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = buildString {
                        snapshot.confirmedKeys?.let { append("键 ").append(it).append(" · ") }
                        append("${snapshot.executedSteps}/${snapshot.maxSteps}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 1,
                )
            }

            // 补充指令轻量输入框
            AnimatedVisibility(visible = snapshot.supplementDraftOpen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (supplementText.isEmpty()) {
                            Text(
                                text = "输入补充要求…",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.45f),
                            )
                        }
                        BasicTextField(
                            value = supplementText,
                            onValueChange = { supplementText = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 12.sp,
                            ),
                            cursorBrush = SolidColor(Color(0xFF60A5FA)),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    val t = supplementText.trim()
                                    if (t.isNotEmpty()) {
                                        onSubmitSupplement(t)
                                        supplementText = ""
                                    }
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(if (supplementText.isNotBlank()) Color(0xFF3B82F6) else Color.White.copy(alpha = 0.12f))
                            .clickable(enabled = supplementText.isNotBlank()) {
                                val t = supplementText.trim()
                                if (t.isNotEmpty()) {
                                    onSubmitSupplement(t)
                                    supplementText = ""
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "发送补充",
                            tint = Color.White,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            // 单行等宽紧凑操作条（永不折行）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (snapshot.controlState == ControlState.AI) {
                    HudCompactButton(
                        icon = Icons.Filled.Pause,
                        label = "暂停",
                        onClick = onPause,
                        modifier = Modifier.weight(1f),
                    )
                } else if (snapshot.controlState == ControlState.PAUSED) {
                    HudCompactButton(
                        icon = Icons.Filled.PlayArrow,
                        label = "继续",
                        tint = Color(0xFF60A5FA),
                        onClick = onResumeOrHandBack,
                        modifier = Modifier.weight(1f),
                    )
                } else if (snapshot.controlState == ControlState.HUMAN) {
                    HudCompactButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = "返回",
                        onClick = onVirtualBack,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (snapshot.controlState == ControlState.HUMAN) {
                    HudCompactButton(
                        icon = Icons.Filled.SmartToy,
                        label = "交还",
                        tint = Color(0xFF34D399),
                        onClick = onResumeOrHandBack,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    HudCompactButton(
                        icon = Icons.Filled.PanTool,
                        label = "接管",
                        onClick = onTakeOver,
                        modifier = Modifier.weight(1f),
                    )
                }

                HudCompactButton(
                    icon = Icons.Filled.EditNote,
                    label = "补充",
                    tint = if (snapshot.supplementDraftOpen) Color(0xFF60A5FA) else Color.White,
                    onClick = {
                        if (snapshot.supplementDraftOpen) onCancelSupplement() else onOpenSupplement()
                    },
                    modifier = Modifier.weight(1f),
                )

                HudCompactButton(
                    icon = Icons.Filled.Stop,
                    label = "急停",
                    tint = Color(0xFFFCA5A5),
                    containerColor = Color(0x45EF4444),
                    onClick = {
                        onCollapseHud()
                        onStop()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun HudCompactButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    containerColor: Color = Color.White.copy(alpha = 0.11f),
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        modifier = modifier.height(32.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(13.dp),
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FloatingDockAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(KiyoriUiShapes.pill)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = Color.White,
            maxLines = 1,
        )
    }
}

/**
 * 窗口内嵌迷你应用启动器（彻底替代漆黑空框，也供「换应用」使用）。
 */
@Composable
private fun InWindowMiniAppLauncher(
    hasRunningAppBehind: Boolean,
    onDismiss: () -> Unit,
    onSearchFocusChanged: (Boolean) -> Unit,
    onAppSelected: (packageName: String, appLabel: String, onDone: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val isDark = isSystemInDarkTheme()
    var apps by remember { mutableStateOf<List<LaunchableAppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var launchingPkg by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        loading = true
        apps = VirtualDisplayAppCatalog.loadLaunchableApps(context)
        loading = false
    }

    DisposableEffect(Unit) {
        onDispose { onSearchFocusChanged(false) }
    }

    val filtered = remember(apps, query) {
        VirtualDisplayAppCatalog.filterApps(apps, query).take(36)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isDark) Color(0xFF14171D) else Color(0xFFFAFBFD))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (hasRunningAppBehind) "切换小窗应用" else "在小窗打开应用",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
            )
            if (hasRunningAppBehind) {
                Text(
                    text = "返回画面",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                    modifier = Modifier
                        .clip(KiyoriUiShapes.pill)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // 紧凑搜索框
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceContainerHigh)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = "搜索应用…",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.onSurface, fontSize = 12.sp),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onSearchFocusChanged(it.isFocused) },
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "清空搜索",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { query = "" },
                )
            }
        }

        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val iconBmp = remember(app.packageName) {
                        VirtualDisplayAppCatalog.loadAppIconBitmap(context, app.packageName, 84)
                    }
                    val isLaunching = launchingPkg == app.packageName
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = launchingPkg == null) {
                                launchingPkg = app.packageName
                                onAppSelected(app.packageName, app.label) {
                                    launchingPkg = null
                                }
                            }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(colors.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isLaunching) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else if (iconBmp != null) {
                                Image(
                                    bitmap = iconBmp,
                                    contentDescription = app.label,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Apps,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 原生屏幕绝对坐标触摸层（MotionEvent.rawX / rawY）：
 * 彻底消除 WindowManager 移动或缩放窗口时局部坐标系反馈震荡造成的间隔卡顿。
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun OverlayRawGestureOverlay(
    onStart: (rawX: Float, rawY: Float) -> Unit,
    onMove: (rawX: Float, rawY: Float) -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            RawOverlayTouchView(ctx).apply {
                this.onStart = onStart
                this.onMove = onMove
                this.onEnd = onEnd
            }
        },
        update = { view ->
            view.onStart = onStart
            view.onMove = onMove
            view.onEnd = onEnd
        },
    )
}

private class RawOverlayTouchView(context: Context) : View(context) {
    var onStart: (Float, Float) -> Unit = { _, _ -> }
    var onMove: (Float, Float) -> Unit = { _, _ -> }
    var onEnd: () -> Unit = {}
    private var active = false

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                active = true
                onStart(event.rawX, event.rawY)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (active) {
                    onMove(event.rawX, event.rawY)
                }
                return true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL,
            -> {
                if (active) {
                    active = false
                    onEnd()
                }
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

/**
 * 精致圆角缩放手柄（34dp 舒适触控热区 + 原生 rawX/rawY 锚点对角线 120fps 平滑缩放）。
 */
@Composable
private fun SleekCornerResizeOrb(
    fromLeft: Boolean,
    onStart: (rawX: Float, rawY: Float) -> Unit,
    onMove: (rawX: Float, rawY: Float) -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(34.dp),
        contentAlignment = if (fromLeft) Alignment.BottomStart else Alignment.BottomEnd,
    ) {
        Box(
            modifier = Modifier
                .padding(7.dp)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color(0x99161A22)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(8.dp)) {
                val stroke = 1.4.dp.toPx()
                val c = Color.White.copy(alpha = 0.88f)
                if (fromLeft) {
                    drawLine(c, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
                    drawLine(c, Offset(0f, size.height * 0.45f), Offset(0f, size.height), stroke, StrokeCap.Round)
                    drawLine(c, Offset(0f, size.height), Offset(size.width * 0.55f, size.height), stroke, StrokeCap.Round)
                } else {
                    drawLine(c, Offset(0f, 0f), Offset(size.width, size.height), stroke, StrokeCap.Round)
                    drawLine(c, Offset(size.width, size.height * 0.45f), Offset(size.width, size.height), stroke, StrokeCap.Round)
                    drawLine(c, Offset(size.width * 0.45f, size.height), Offset(size.width, size.height), stroke, StrokeCap.Round)
                }
            }
        }
        OverlayRawGestureOverlay(
            onStart = onStart,
            onMove = onMove,
            onEnd = onEnd,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * 边缘吸附收起胶囊（PreviewState.DOCKED）：
 * 处于收起态时不挂载任何预览 Surface，底层编码器自动停流（0% 编码耗电）。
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
        snapshot?.controlState == ControlState.HUMAN -> Color(0xFF10B981)
        snapshot?.controlState == ControlState.PAUSED -> Color(0xFFF59E0B)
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
        color = colors.surfaceContainerLowest,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(0.85.dp, colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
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
                    text = appDisplayName.ifBlank { "小窗" },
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
