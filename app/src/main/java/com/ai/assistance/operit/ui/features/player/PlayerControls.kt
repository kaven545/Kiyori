package com.ai.assistance.operit.ui.features.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.ai.assistance.operit.core.player.PLAYER_SPEED_MENU_OPTIONS
import com.ai.assistance.operit.core.player.Anime4KMode
import com.ai.assistance.operit.core.player.PlayerChapter
import com.ai.assistance.operit.core.player.PlayerSession
import com.ai.assistance.operit.core.player.PlayerSessionState
import com.ai.assistance.operit.core.player.PlayerSettings
import com.ai.assistance.operit.core.player.formatPlayerSpeedLabel
import com.ai.assistance.operit.core.player.parsePlayerSpeedInput
import java.util.Locale

internal val PlayerAccent: Color
    @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.inversePrimary

private data class PlayerPopupItem(
    val label: String,
    val supportingText: String? = null,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val toggleState: Boolean? = null,
)

@Composable
internal fun PlayerControls(
    state: PlayerSessionState,
    settings: PlayerSettings,
    session: PlayerSession,
    controlsLocked: Boolean,
    networkSpeedBytesPerSecond: Long,
    batteryText: String,
    clockText: String,
    onBack: () -> Unit,
    onPanel: (PlayerPanel) -> Unit,
    onRotate: () -> Unit,
    onScreenshot: () -> Unit,
    onDownload: () -> Unit,
    onFloating: () -> Unit,
    onLockChanged: (Boolean) -> Unit,
    onInteraction: () -> Unit,
    onSeekInteractionChanged: (Boolean) -> Unit,
) {
    if (controlsLocked) {
        Box(Modifier.fillMaxSize()) {
            PlayerUnlockControl(settings, { onLockChanged(false) })
        }
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val isPortrait = maxHeight > maxWidth
        val density = LocalDensity.current
        var topBarHeight by remember { mutableStateOf(0.dp) }
        var bottomBarHeight by remember { mutableStateOf(0.dp) }
        PlayerTopControls(
            state = state,
            networkSpeedBytesPerSecond = networkSpeedBytesPerSecond,
            batteryText = batteryText,
            clockText = clockText,
            settings = settings,
            isPortrait = isPortrait,
            onBack = onBack,
            onPanel = onPanel,
            onInteraction = onInteraction,
            onListen = { openVideoListening(context, session) },
            onFloating = onFloating,
            modifier = Modifier.align(Alignment.TopCenter).onSizeChanged { topBarHeight = with(density) { it.height.toDp() } },
        )
        PlayerBottomControls(
            state = state,
            settings = settings,
            session = session,
            isPortrait = isPortrait,
            onRotate = onRotate,
            onPanel = onPanel,
            onInteraction = onInteraction,
            onSeekInteractionChanged = onSeekInteractionChanged,
            modifier = Modifier.onSizeChanged { bottomBarHeight = with(density) { it.height.toDp() } },
        )
        PlayerAuxiliaryControls(
            topBarHeight = topBarHeight,
            bottomBarHeight = bottomBarHeight,
            settings = settings,
            downloadEnabled = com.ai.assistance.operit.core.player.playerDownloadUnavailableReason(state.request) == null,
            onScreenshot = onScreenshot,
            onLock = { onLockChanged(true) },
            onDownload = onDownload,
            onInteraction = onInteraction,
        )
    }
}

@Composable
internal fun Anime4KTextControl(mode: Anime4KMode, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("超分", color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)
        Text(formatAnime4KControlMode(mode), color = Color.White.copy(alpha = 0.78f), fontSize = 9.sp,
            lineHeight = 11.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun PlayerSpeedControl(speed: Double, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("倍速", color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)
        Text(formatPlayerSpeedLabel(speed), color = Color.White.copy(alpha = 0.78f), fontSize = 9.sp,
            lineHeight = 11.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun PlayerSpeedMenu(
    speed: Double,
    session: PlayerSession,
    onInteraction: () -> Unit,
    onPopupVisibilityChanged: (Boolean) -> Unit,
    size: androidx.compose.ui.unit.Dp = 38.dp,
) {
    var expanded by remember { mutableStateOf(false) }
    var customSpeedDialogVisible by remember { mutableStateOf(false) }
    fun setExpanded(value: Boolean) {
        if (expanded == value) return
        expanded = value
        onPopupVisibilityChanged(value)
        onInteraction()
    }
    fun setCustomSpeedDialogVisible(value: Boolean) {
        if (customSpeedDialogVisible == value) return
        customSpeedDialogVisible = value
        onPopupVisibilityChanged(value)
        onInteraction()
    }
    Box {
        PlayerSpeedControl(speed, Modifier.size(size)) { setExpanded(true) }
        PlayerPopupMenu(
            expanded = expanded,
            onDismissRequest = { setExpanded(false) },
            title = "播放速度",
            items =
                PLAYER_SPEED_MENU_OPTIONS.map { candidate ->
                    PlayerPopupItem(
                        label = formatPlayerSpeedLabel(candidate),
                        selected = candidate == speed,
                    )
                } +
                    PlayerPopupItem(
                        label = "自定义倍速",
                        supportingText = "输入 0.00x–3.00x，最多两位小数",
                    ),
            fixedHeight = true,
            showScrollHint = true,
            compactItems = true,
            maxListHeight = 340.dp,
        ) { position ->
            val selectedSpeed = PLAYER_SPEED_MENU_OPTIONS.getOrNull(position)
            if (selectedSpeed != null) {
                session.setSpeed(selectedSpeed)
                setExpanded(false)
            } else {
                setExpanded(false)
                setCustomSpeedDialogVisible(true)
            }
        }
    }
    if (customSpeedDialogVisible) {
        PlayerCustomSpeedDialog(
            currentSpeed = speed,
            onDismiss = { setCustomSpeedDialogVisible(false) },
            onConfirm = { customSpeed ->
                if (customSpeed == 0.0) {
                    session.setPaused(true)
                } else {
                    session.setSpeed(customSpeed)
                }
                setCustomSpeedDialogVisible(false)
            },
        )
    }
}

@Composable
private fun PlayerCustomSpeedDialog(
    currentSpeed: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
) {
    var input by
        remember(currentSpeed) {
            mutableStateOf(formatPlayerSpeedLabel(currentSpeed).removeSuffix("x"))
        }
    val parsedSpeed = parsePlayerSpeedInput(input)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PlayerPopupBackground,
        title = {
            Text(
                text = "自定义播放速度",
                color = PlayerPopupText,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { value ->
                    if (value.length <= 4) {
                        input = value
                    }
                },
                singleLine = true,
                isError = input.isNotBlank() && parsedSpeed == null,
                label = { Text("倍速") },
                suffix = { Text("x") },
                supportingText = {
                    Text(
                        text =
                            if (input.isNotBlank() && parsedSpeed == null) {
                                "请输入 0.00–3.00，最多两位小数"
                            } else {
                                "0.00x 会暂停播放；重新播放时沿用原倍速"
                            },
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { parsedSpeed?.let(onConfirm) },
                enabled = parsedSpeed != null,
            ) {
                Text("应用", color = PlayerAccent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = PlayerPopupMutedText)
            }
        },
        shape = RoundedCornerShape(20.dp),
    )
}

@Composable
private fun PlayerPopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    items: List<PlayerPopupItem>,
    fixedHeight: Boolean = false,
    showScrollHint: Boolean = false,
    compactItems: Boolean = false,
    maxListHeight: androidx.compose.ui.unit.Dp = 300.dp,
    onItemClick: (Int) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = Modifier.widthIn(min = 196.dp, max = 288.dp),
        shape = RoundedCornerShape(20.dp),
        containerColor = PlayerPopupBackground,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            Text(
                text = title,
                color = PlayerPopupText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.10f),
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            val listModifier =
                if (fixedHeight) {
                    Modifier.heightIn(max = maxListHeight).verticalScroll(rememberScrollState())
                } else {
                    Modifier
                }
            Column(modifier = listModifier.padding(top = 4.dp)) {
                items.forEachIndexed { index, item ->
                    TextButton(
                        onClick = { if (item.enabled) onItemClick(index) },
                        enabled = item.enabled,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = if (compactItems) 36.dp else 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (item.selected) {
                                        PlayerAccent.copy(alpha = 0.16f)
                                    } else {
                                        Color.Transparent
                                    },
                                ),
                        contentPadding =
                            androidx.compose.foundation.layout.PaddingValues(
                                horizontal = 12.dp,
                                vertical = if (compactItems) 3.dp else 8.dp,
                            ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.label,
                                    color =
                                        if (item.selected) {
                                            PlayerAccent
                                        } else {
                                            PlayerPopupText
                                        },
                                    fontSize = 14.sp,
                                    fontWeight =
                                        if (item.selected) {
                                            FontWeight.SemiBold
                                        } else {
                                            FontWeight.Medium
                                        },
                                )
                                item.supportingText
                                    ?.takeIf(String::isNotBlank)
                                    ?.let { supportingText ->
                                        Text(
                                            text = supportingText,
                                            color = PlayerPopupMutedText,
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                            }
                            item.toggleState?.let { checked ->
                                Switch(
                                    checked = checked,
                                    onCheckedChange = null,
                                    modifier = Modifier.size(width = 42.dp, height = 24.dp),
                                    colors =
                                        SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = PlayerAccent,
                                            uncheckedThumbColor = Color.White,
                                            uncheckedTrackColor = Color.White.copy(alpha = 0.18f),
                                            uncheckedBorderColor = Color.White.copy(alpha = 0.20f),
                                        ),
                                )
                            }
                            if (item.selected && item.toggleState == null) {
                                Text(
                                    text = "✓",
                                    color = PlayerAccent,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(start = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (showScrollHint && items.size > 5) {
                Text(
                    text = "上下滑动查看更多",
                    color = PlayerPopupMutedText,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 2.dp),
                )
            }
        }
    }
}

@Composable
internal fun LegacySeekBar(
    position: Double,
    duration: Double,
    chapters: List<PlayerChapter>,
    onValueChange: (Double) -> Unit,
    onValueChangeFinished: (Double) -> Unit,
    onValueChangeCanceled: () -> Unit,
    onInteractionStarted: () -> Unit,
    onInteractionFinished: () -> Unit,
    modifier: Modifier,
    bufferedRange: ClosedFloatingPointRange<Float>? = null,
) {
    val density = LocalDensity.current
    val horizontalPaddingPx = with(density) { 6.dp.toPx() }
    val progress = if (duration.isFinite() && duration > 0.0 && position.isFinite()) (position / duration).toFloat().coerceIn(0f, 1f) else 0f
    fun resolvePosition(x: Float, width: Float): Double {
        if (!duration.isFinite() || duration <= 0.0 || width <= horizontalPaddingPx * 2) return 0.0
        val start = horizontalPaddingPx
        val end = width - horizontalPaddingPx
        val fraction = ((x - start) / (end - start)).coerceIn(0f, 1f)
        return (duration * fraction).coerceIn(0.0, duration)
    }
    val accent = Color(0xFF68A9FF)
    Canvas(
        modifier = modifier
            .semantics {
                contentDescription = "播放进度"
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                if (duration.isFinite() && duration > 0.0) setProgress { fraction ->
                    if (!fraction.isFinite()) false else {
                        onInteractionStarted()
                        val target = duration * fraction.coerceIn(0f, 1f)
                        onValueChange(target); onValueChangeFinished(target); onInteractionFinished()
                        true
                    }
                }
            }
            .pointerInput(duration) {
                if (!duration.isFinite() || duration <= 0.0) return@pointerInput
                detectTapGestures { offset ->
                    onInteractionStarted()
                    val target = resolvePosition(offset.x, size.width.toFloat())
                    onValueChange(target)
                    onValueChangeFinished(target)
                    onInteractionFinished()
                }
            }
            .pointerInput(duration) {
                if (!duration.isFinite() || duration <= 0.0) return@pointerInput
                var pending = position
                detectDragGestures(
                    onDragStart = { offset ->
                        onInteractionStarted()
                        pending = resolvePosition(offset.x, size.width.toFloat())
                        onValueChange(pending)
                    },
                    onDragEnd = {
                        onValueChangeFinished(pending)
                        onInteractionFinished()
                    },
                    onDragCancel = {
                        onValueChangeCanceled()
                        onInteractionFinished()
                    },
                ) { change, _ ->
                    change.consume()
                    pending = resolvePosition(change.position.x, size.width.toFloat())
                    onValueChange(pending)
                }
            },
    ) {
        val horizontalPadding = horizontalPaddingPx
        val trackHeight = 3.dp.toPx()
        val trackY = size.height / 2f
        val trackWidth = (size.width - horizontalPadding * 2f).coerceAtLeast(0f)
        drawRoundRect(
            color = Color(0xFF3D4555),
            topLeft = Offset(horizontalPadding, trackY - trackHeight / 2f),
            size = Size(trackWidth, trackHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2f),
        )
        bufferedRange?.let { range ->
            val start = range.start.coerceIn(0f, 1f)
            val end = range.endInclusive.coerceIn(start, 1f)
            drawRoundRect(color = Color(0xFF91A4BF),
                topLeft = Offset(horizontalPadding + trackWidth * start, trackY - trackHeight / 2),
                size = Size(trackWidth * (end - start), trackHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2))
        }
        drawRoundRect(
            color = accent,
            topLeft = Offset(horizontalPadding, trackY - trackHeight / 2f),
            size = Size(trackWidth * progress, trackHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2f),
        )
        if (duration.isFinite() && duration > 0.0) {
            chapters.forEach { chapter ->
                if (!chapter.startSeconds.isFinite() || chapter.startSeconds <= 0.0 || chapter.startSeconds >= duration) return@forEach
                val chapterProgress = (chapter.startSeconds / duration).toFloat().coerceIn(0f, 1f)
                val x = horizontalPadding + trackWidth * chapterProgress
                drawLine(
                    color = Color(0xFF172033),
                    start = Offset(x, trackY - 2.dp.toPx()),
                    end = Offset(x, trackY + 2.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }
        }
        drawCircle(
            color = accent,
            radius = 5.dp.toPx(),
            center = Offset(horizontalPadding + trackWidth * progress, trackY),
        )
    }
}

@Composable
internal fun PlayerSeekPreviewCard(
    preview: com.ai.assistance.operit.core.player.PlayerSeekPreview?,
    position: Double,
    chapter: PlayerChapter?,
    modifier: Modifier,
) {
    Column(
        modifier =
            modifier
                .width(176.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xE8191A1D))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(94.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color(0xFF08090B)),
            contentAlignment = Alignment.Center,
        ) {
            preview?.bitmap?.let { bitmap ->
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "进度预览",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (preview?.loading == true) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
            } else if (preview?.bitmap == null) {
                Text(
                    text = "正在准备预览",
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 11.sp,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatPlayerTime(position),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            chapter?.let {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = it.title,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

internal fun chapterAtPosition(
    chapters: List<PlayerChapter>,
    positionSeconds: Double,
): PlayerChapter? =
    chapters.lastOrNull { chapter -> chapter.startSeconds <= positionSeconds }

private fun formatAnime4KControlMode(mode: Anime4KMode): String =
    when (mode) {
        Anime4KMode.OFF -> "关"
        Anime4KMode.A -> "A"
        Anime4KMode.B -> "B"
        Anime4KMode.C -> "C"
        Anime4KMode.A_PLUS -> "A+"
        Anime4KMode.B_PLUS -> "B+"
        Anime4KMode.C_PLUS -> "C+"
    }

internal fun formatAnime4KMode(mode: Anime4KMode): Pair<String, String> =
    when (mode) {
        Anime4KMode.OFF -> "关 - 原始画质" to "不加载 Anime4K 着色器"
        Anime4KMode.A -> "A - 强力重建" to "Restore 与双阶段 Upscale"
        Anime4KMode.B -> "B - 柔和重建" to "Soft Restore 与双阶段 Upscale"
        Anime4KMode.C -> "C - 降噪处理" to "Denoise Upscale 与二次放大"
        Anime4KMode.A_PLUS -> "A+ - 双重强化" to "强力重建后再次恢复细节"
        Anime4KMode.B_PLUS -> "B+ - 双重柔和" to "柔和重建后再次恢复细节"
        Anime4KMode.C_PLUS -> "C+ - 降噪强化" to "降噪放大后追加重建"
    }

internal fun formatPlayerNetworkSpeed(bytesPerSecond: Long): Pair<String, String> =
    if (bytesPerSecond >= 1024L * 1024L) {
        String.format(Locale.US, "%.1f", bytesPerSecond / (1024.0 * 1024.0)) to "MB/s"
    } else {
        String.format(Locale.US, "%.1f", bytesPerSecond / 1024.0) to "KB/s"
    }

internal fun formatPlayerTime(seconds: Double): String {
    val total = seconds.takeIf(Double::isFinite)?.toLong()?.coerceAtLeast(0L) ?: 0L
    val hours = total / 3600L
    val minutes = (total % 3600L) / 60L
    val remainingSeconds = total % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, remainingSeconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, remainingSeconds)
    }
}
