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
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.player.PLAYER_SPEED_MENU_OPTIONS
import com.ai.assistance.operit.core.player.Anime4KMode
import com.ai.assistance.operit.core.player.PlayerChapter
import com.ai.assistance.operit.core.player.PlayerMediaSource
import com.ai.assistance.operit.core.player.PlayerSession
import com.ai.assistance.operit.core.player.PlayerSessionState
import com.ai.assistance.operit.core.player.PlayerSettings
import com.ai.assistance.operit.core.player.PlayerVideoFitMode
import com.ai.assistance.operit.core.player.formatPlayerSpeedLabel
import com.ai.assistance.operit.core.player.parsePlayerSpeedInput
import java.util.Locale
import kotlinx.coroutines.delay

internal val PlayerAccent: Color
    @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.inversePrimary
internal val PlayerAccentSecondary: Color
    @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.tertiary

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
    onAutoRotateChanged: (Boolean) -> Unit,
    onShowPlaybackLog: () -> Unit,
    onLockChanged: (Boolean) -> Unit,
    onInteraction: () -> Unit,
    onPopupVisibilityChanged: (Boolean) -> Unit,
    onSeekInteractionChanged: (Boolean) -> Unit,
) {
    if (controlsLocked) {
        Box(Modifier.fillMaxSize()) {
            LegacyImageButton(
                painter = painterResource(R.drawable.ic_kiyori_player_lock_outline),
                description = "解锁控制",
                onClick = { onLockChanged(false) },
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
                size = 44.dp,
                padding = 8.dp,
            )
            LegacyImageButton(
                painter = painterResource(R.drawable.ic_kiyori_player_lock_outline),
                description = "解锁控制",
                onClick = { onLockChanged(false) },
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
                size = 44.dp,
                padding = 8.dp,
            )
        }
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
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
            onPopupVisibilityChanged = onPopupVisibilityChanged,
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
internal fun Anime4KTextControl(
    mode: Anime4KMode,
    onModeSelected: (Anime4KMode) -> Unit,
    onInteraction: () -> Unit,
    onPopupVisibilityChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    fun setExpanded(value: Boolean) {
        if (expanded == value) return
        expanded = value
        onPopupVisibilityChanged(value)
        onInteraction()
    }
    // 本控件必须自带边界。内部填满的是点击热区，不能继承整块播放器的最大约束。
    Box(modifier = modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clickable { setExpanded(true) },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "超分",
                color = Color.White,
                fontSize = 10.sp,
                maxLines = 1,
                softWrap = false,
                lineHeight = 11.sp,
                textAlign = TextAlign.Center,
            )
            Text(
                text = formatAnime4KControlMode(mode),
                color = PlayerAccent,
                fontSize = 9.sp,
                lineHeight = 9.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.offset(y = (-1).dp),
            )
        }
        PlayerPopupMenu(
            expanded = expanded,
            onDismissRequest = { setExpanded(false) },
            title = "Anime4K 模式",
            items =
                Anime4KMode.entries.map { candidate ->
                    PlayerPopupItem(
                        label = formatAnime4KMode(candidate).first,
                        supportingText = formatAnime4KMode(candidate).second,
                        selected = candidate == mode,
                    )
                },
            fixedHeight = true,
            showScrollHint = true,
        ) { position ->
            Anime4KMode.entries.getOrNull(position)?.let(onModeSelected)
            setExpanded(false)
        }
    }
}

@Composable
internal fun PlayerSpeedMenu(
    speed: Double,
    session: PlayerSession,
    onInteraction: () -> Unit,
    onPopupVisibilityChanged: (Boolean) -> Unit,
    size: androidx.compose.ui.unit.Dp = 38.dp,
    padding: androidx.compose.ui.unit.Dp = 6.dp,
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
        PlayerChromeButton(
            Icons.Outlined.Speed,
            "播放速度 ${formatPlayerSpeedLabel(speed)}",
            onClick = { setExpanded(true) },
            background = false,
            modifier = Modifier.size(size),
        )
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
private fun LegacyImageButton(
    painter: Painter,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp,
    padding: androidx.compose.ui.unit.Dp,
    enabled: Boolean = true,
) {
    Box(
        modifier =
            modifier
                .size(size)
                .alpha(if (enabled) 1f else 0.42f)
                // 仅约束点击涟漪范围；按钮静态状态只显示图标，不绘制圆形底色或描边。
                .clip(CircleShape)
                .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painter,
            contentDescription = description,
            colorFilter = ColorFilter.tint(Color.White),
            // 九等分竖屏会收窄热区，图标大小不能再从被收窄的宽度减去固定内边距。
            modifier = Modifier.size((size - padding * 2).coerceAtLeast(18.dp)),
        )
    }
}

@Composable
private fun LegacyTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier =
            modifier
                .alpha(if (enabled) 1f else 0.42f)
                // 文本控制保持原点击热区，但不再绘制胶囊底色或描边。
                .clip(RoundedCornerShape(14.dp))
                .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = Color.White, fontSize = 11.sp, textAlign = TextAlign.Center)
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
) {
    val density = LocalDensity.current
    val horizontalPaddingPx = with(density) { 6.dp.toPx() }
    val progress = if (duration > 0.0) (position / duration).toFloat().coerceIn(0f, 1f) else 0f
    fun resolvePosition(x: Float, width: Float): Double {
        if (!duration.isFinite() || duration <= 0.0 || width <= horizontalPaddingPx * 2) return 0.0
        val start = horizontalPaddingPx
        val end = width - horizontalPaddingPx
        val fraction = ((x - start) / (end - start)).coerceIn(0f, 1f)
        return (duration * fraction).coerceIn(0.0, duration)
    }
    val accent = PlayerAccent
    val secondary = PlayerAccentSecondary
    Canvas(
        modifier = modifier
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
            color = Color.White.copy(alpha = 0.8f),
            topLeft = Offset(horizontalPadding, trackY - trackHeight / 2f),
            size = Size(trackWidth, trackHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2f),
        )
        drawRoundRect(
            brush =
                Brush.horizontalGradient(
                    listOf(accent, secondary),
                ),
            topLeft = Offset(horizontalPadding, trackY - trackHeight / 2f),
            size = Size(trackWidth * progress, trackHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2f),
        )
        if (duration > 0.0) {
            chapters.forEach { chapter ->
                if (chapter.startSeconds <= 0.0 || chapter.startSeconds >= duration) return@forEach
                val chapterProgress = (chapter.startSeconds / duration).toFloat().coerceIn(0f, 1f)
                val x = horizontalPadding + trackWidth * chapterProgress
                drawLine(
                    color = Color.White,
                    start = Offset(x, trackY - 5.dp.toPx()),
                    end = Offset(x, trackY + 5.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }
        }
        drawCircle(
            color = accent,
            radius = 6.dp.toPx(),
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

private fun formatAnime4KMode(mode: Anime4KMode): Pair<String, String> =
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
