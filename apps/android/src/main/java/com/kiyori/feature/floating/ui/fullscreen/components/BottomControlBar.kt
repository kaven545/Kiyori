package com.kiyori.feature.floating.ui.fullscreen.components

import android.graphics.Color as AndroidColor
import android.graphics.Path as AndroidPath
import android.graphics.PathMeasure
import android.graphics.RectF
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.floating.FloatContext
import com.kiyori.feature.floating.FloatingMode
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 全屏文字/按住说话模式底部控制栏
 */
@Composable
@OptIn(ExperimentalComposeUiApi::class)
fun BottomControlBar(
    visible: Boolean,
    isRecording: Boolean,
    isProcessingSpeech: Boolean,
    showDragHints: Boolean,
    floatContext: FloatContext,
    onStartVoiceCapture: () -> Unit,
    onStopVoiceCapture: (Boolean) -> Unit,
    isWaveActive: Boolean,
    onToggleWaveMode: () -> Unit,
    onEnterEditMode: (String) -> Unit,
    onShowDragHintsChange: (Boolean) -> Unit,
    userMessage: String,
    onUserMessageChange: (String) -> Unit,
    attachScreenContent: Boolean,
    onAttachScreenContentChange: (Boolean) -> Unit,
    attachNotifications: Boolean,
    onAttachNotificationsChange: (Boolean) -> Unit,
    attachLocation: Boolean,
    onAttachLocationChange: (Boolean) -> Unit,
    hasOcrSelection: Boolean,
    onHasOcrSelectionChange: (Boolean) -> Unit,
    isTtsMuted: Boolean,
    onToggleTtsMute: () -> Unit,
    onSendClick: () -> Unit,
    volumeLevel: Float,
    modifier: Modifier = Modifier,
    isPreparingMessage: Boolean = false
) {
    // 底部输入模式：false = 文本输入框；true = 整条变成“按住说话”按钮
    var isHoldToSpeakMode by remember { mutableStateOf(false) }
    var isCancelRegion by remember { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }
    val volumeHistory = remember {
        mutableStateListOf<Float>().apply {
            repeat(24) { add(0f) }
        }
    }
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val navigationBarBottomPx = WindowInsets.navigationBars.getBottom(density)
    val imeOffsetPx = (imeBottomPx - navigationBarBottomPx).coerceAtLeast(0)
    val attachmentTabsScrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var allowBlankFocus by remember { mutableStateOf(false) }
    val pillHeight = 48.dp
    val holdToSpeakTriggerMs = 450L
    val iconRegionWidth = 72.dp
    val cancelThresholdPx = with(density) { pillHeight.toPx() }
    val colorScheme = MaterialTheme.colorScheme

    LaunchedEffect(volumeLevel, isPressed, isRecording) {
        if (isPressed && isRecording && volumeHistory.isNotEmpty()) {
            volumeHistory.removeAt(0)
            volumeHistory.add(volumeLevel.coerceIn(0f, 1f))
        }
    }

    val reducedMotion = rememberKiyoriReducedMotion()
    AnimatedVisibility(
        visible = visible,
        enter = KiyoriMotion.panelEnter(reducedMotion),
        exit = KiyoriMotion.panelExit(reducedMotion),
        modifier = modifier.graphicsLayer { translationY = -imeOffsetPx.toFloat() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp, start = 20.dp, end = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            val pillColor = when {
                isCancelRegion && isHoldToSpeakMode -> colorScheme.error
                isHoldToSpeakMode && isPressed -> colorScheme.surfaceContainerHighest
                else -> colorScheme.surfaceContainerHigh
            }

            val canSend = !isPreparingMessage && (userMessage.isNotBlank() || attachScreenContent || attachNotifications || attachLocation || hasOcrSelection)
            val glowPadding = 8.dp
            val glowBaseColors = listOf(
                colorScheme.primary,
                colorScheme.secondary,
                colorScheme.tertiary
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(attachmentTabsScrollState)
                        .padding(horizontal = 8.dp)
                        .offset(y = 4.dp),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isScreenOcrMode = floatContext.currentMode == FloatingMode.SCREEN_OCR
                    val isScreenOcrSelected = isScreenOcrMode || hasOcrSelection

                    // 朗读静音
                    GlassyChip(
                        selected = isTtsMuted,
                        text = "",
                        icon = if (isTtsMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                        showIcon = true,
                        showText = false,
                        iconContentDescription = if (isTtsMuted) {
                            stringResource(R.string.theme_unmute)
                        } else {
                            stringResource(R.string.theme_mute)
                        },
                        onClick = onToggleTtsMute
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    // 屏幕内容
                    GlassyChip(
                        selected = attachScreenContent,
                        text = stringResource(R.string.floating_screen_content),
                        icon = Icons.Outlined.Check,
                        showIcon = attachScreenContent,
                        onClick = { onAttachScreenContentChange(!attachScreenContent) }
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    // 通知
                    GlassyChip(
                        selected = attachNotifications,
                        text = stringResource(R.string.floating_notification),
                        icon = Icons.Outlined.Check,
                        showIcon = attachNotifications,
                        onClick = { onAttachNotificationsChange(!attachNotifications) }
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    // 位置
                    GlassyChip(
                        selected = attachLocation,
                        text = stringResource(R.string.floating_position),
                        icon = Icons.Outlined.Check,
                        showIcon = attachLocation,
                        onClick = { onAttachLocationChange(!attachLocation) }
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    // 圈选识别
                    GlassyChip(
                        selected = isScreenOcrSelected,
                        text = if (hasOcrSelection) stringResource(R.string.floating_ocr_selected) else stringResource(R.string.floating_ocr_select),
                        icon = if (isScreenOcrSelected) Icons.Outlined.Check else Icons.Outlined.Crop,
                        showIcon = true,
                        onClick = {
                            if (hasOcrSelection) {
                                onHasOcrSelectionChange(false)
                            } else if (isScreenOcrMode) {
                                floatContext.onModeChange(floatContext.previousMode)
                            } else {
                                floatContext.onModeChange(FloatingMode.SCREEN_OCR)
                            }
                        }
                    )
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    AnimatedGlowBorder(
                        modifier = Modifier.matchParentSize(),
                        glowPadding = glowPadding,
                        colors = glowBaseColors
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(glowPadding)
                            .shadow(
                                elevation = 10.dp,
                                shape = CircleShape,
                                clip = false,
                                ambientColor = Color.Black.copy(alpha = 0.08f),
                                spotColor = Color.Black.copy(alpha = 0.14f)
                            )
                            .clip(CircleShape)
                            .background(pillColor)
                    ) {
                        KiyoriOutlinedTextField(
                            value = userMessage,
                            onValueChange = { if (!isHoldToSpeakMode) onUserMessageChange(it) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(pillHeight)
                                .focusRequester(focusRequester)
                                .focusProperties {
                                    canFocus = userMessage.isNotBlank() || allowBlankFocus
                                },
                            textStyle = MaterialTheme.typography.bodyMedium,
                            singleLine = true,
                            readOnly = isHoldToSpeakMode,
                            placeholder = {
                                if (!isHoldToSpeakMode) {
                                    Text(
                                        text = stringResource(R.string.floating_input_or_hold_voice),
                                        color = colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = colorScheme.onSurface,
                                unfocusedTextColor = colorScheme.onSurface,
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                cursorColor = colorScheme.primary
                            ),
                            leadingIcon = {
                                IconButton(onClick = onToggleWaveMode) {
                                    Icon(
                                        imageVector = Icons.Outlined.Phone,
                                        contentDescription = stringResource(R.string.floating_voice_call),
                                        tint = if (isWaveActive) colorScheme.primary else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            },
                            trailingIcon = {
                                if (!isHoldToSpeakMode) {
                                    IconButton(
                                        onClick = {
                                            allowBlankFocus = false
                                            focusManager.clearFocus(force = true)
                                            keyboardController?.hide()
                                            onSendClick()
                                        },
                                        enabled = canSend
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.Send,
                                            contentDescription = stringResource(R.string.floating_send),
                                            tint = if (canSend) {
                                                colorScheme.primary
                                            } else {
                                                colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                            },
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        )

                        if (userMessage.isBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(pillHeight)
                            ) {
                                Spacer(modifier = Modifier.width(iconRegionWidth))
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(pillHeight)
                                        .pointerInput(cancelThresholdPx, userMessage) {
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)

                                                down.consume()
                                                allowBlankFocus = false
                                                focusManager.clearFocus(force = true)
                                                keyboardController?.hide()

                                                val releasedBeforeTimeout = withTimeoutOrNull(holdToSpeakTriggerMs) {
                                                    while (true) {
                                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                                        if (event.changes.isEmpty()) {
                                                            return@withTimeoutOrNull false
                                                        }
                                                        val change = event.changes.firstOrNull { it.id == down.id }
                                                        if (change == null) {
                                                            if (event.changes.none { it.pressed }) {
                                                                return@withTimeoutOrNull false
                                                            }
                                                            continue
                                                        }
                                                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                                            return@withTimeoutOrNull false
                                                        }
                                                        if (!change.pressed) {
                                                            return@withTimeoutOrNull true
                                                        }
                                                    }
                                                }

                                                if (releasedBeforeTimeout != null) {
                                                    if (releasedBeforeTimeout == true) {
                                                        allowBlankFocus = true
                                                        focusRequester.requestFocus()
                                                        keyboardController?.show()
                                                    }
                                                    return@awaitEachGesture
                                                }

                                                val startPosition = down.position
                                                var totalDragY = 0f
                                                isHoldToSpeakMode = true
                                                isPressed = true
                                                isCancelRegion = false
                                                allowBlankFocus = false
                                                focusManager.clearFocus(force = true)
                                                keyboardController?.hide()
                                                try {
                                                    onStartVoiceCapture()

                                                    while (true) {
                                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                                        if (event.changes.isEmpty()) {
                                                            allowBlankFocus = false
                                                            focusManager.clearFocus(force = true)
                                                            keyboardController?.hide()
                                                            onStopVoiceCapture(true)
                                                            isCancelRegion = false
                                                            isPressed = false
                                                            isHoldToSpeakMode = false
                                                            totalDragY = 0f
                                                            break
                                                        }

                                                        val change = event.changes.firstOrNull { it.id == down.id }
                                                        if (change == null || !change.pressed) {
                                                            allowBlankFocus = false
                                                            focusManager.clearFocus(force = true)
                                                            keyboardController?.hide()
                                                            onStopVoiceCapture(isCancelRegion || change == null)
                                                            isCancelRegion = false
                                                            isPressed = false
                                                            isHoldToSpeakMode = false
                                                            totalDragY = 0f
                                                            break
                                                        }

                                                        val position = change.position
                                                        val dy = position.y - startPosition.y
                                                        totalDragY = dy
                                                        isCancelRegion = abs(totalDragY) > cancelThresholdPx
                                                    }
                                                } finally {
                                                    // 指针协程因切换模式、旋转或取消而退出时，不提交半次手势。
                                                    if (isPressed) onStopVoiceCapture(true)
                                                    isPressed = false
                                                    isCancelRegion = false
                                                    isHoldToSpeakMode = false
                                                }
                                            }
                                        }
                                )
                                Spacer(modifier = Modifier.width(iconRegionWidth))
                            }
                        }
                    }

                    if (isHoldToSpeakMode) {
                        val barColor = colorScheme.primary
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .padding(glowPadding),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isPressed && !isCancelRegion) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(pillHeight)
                                ) {
                                    val barCount = volumeHistory.size
                                    if (barCount > 0) {
                                        val horizontalMargin = size.width * 0.24f
                                        val availableWidth = size.width - horizontalMargin * 2f
                                        val barWidth = (availableWidth / (barCount * 1.45f)).coerceAtLeast(2.dp.toPx())
                                        val gap = barWidth * 0.45f
                                        val maxHeight = size.height * 0.48f
                                        val minHeight = 3.dp.toPx()
                                        val centerY = size.height / 2f

                                        volumeHistory.forEachIndexed { index: Int, value: Float ->
                                            val xRight = size.width - horizontalMargin - (barWidth + gap) * (barCount - 1 - index).toFloat()
                                            val barHeight = (minHeight + value.coerceIn(0f, 1f) * (maxHeight - minHeight))
                                            val top = centerY - barHeight / 2f
                                            drawRoundRect(
                                                color = barColor,
                                                topLeft = Offset(xRight - barWidth, top),
                                                size = Size(barWidth, barHeight),
                                                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = if (isCancelRegion) stringResource(R.string.floating_release_to_cancel) else stringResource(R.string.floating_release_to_finish),
                                    color = if (isCancelRegion) colorScheme.onError else colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedGlowBorder(
    modifier: Modifier,
    glowPadding: androidx.compose.ui.unit.Dp,
    colors: List<Color>
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val flowPhase: Float
    val bulgePhase: Float
    if (reducedMotion) {
        flowPhase = 0f
        bulgePhase = 0.5f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "glow_border")
        val animatedFlow by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 9000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "glow_flow"
        )
        val animatedBulge by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "glow_bulge"
        )
        flowPhase = animatedFlow
        bulgePhase = animatedBulge
    }
    val anchors = listOf(0.08f, 0.22f, 0.35f, 0.50f, 0.64f, 0.78f, 0.92f)
    var activeAnchorIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        val random = Random(System.currentTimeMillis())
        while (true) {
            delay(1800)
            activeAnchorIndex = random.nextInt(anchors.size)
        }
    }

    fun boostColor(color: Color, saturationBoost: Float, valueBoost: Float): Color {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(color.toArgb(), hsv)
        hsv[1] = (hsv[1] * saturationBoost).coerceIn(0f, 1f)
        hsv[2] = (hsv[2] * valueBoost).coerceIn(0f, 1f)
        return Color(AndroidColor.HSVToColor(hsv)).copy(alpha = color.alpha)
    }

    Canvas(
        modifier = modifier.drawWithCache {
            val paddingPx = glowPadding.toPx()
            val innerRect = Rect(
                left = paddingPx,
                top = paddingPx,
                right = size.width - paddingPx,
                bottom = size.height - paddingPx
            )
            val baseRadius = innerRect.height / 2f
            val outerSpread = paddingPx * 1.15f
            val layers = 8
            val boostedColors = colors.map { boostColor(it, saturationBoost = 1.35f, valueBoost = 1.25f) }

            val roundRectPath = AndroidPath().apply {
                addRoundRect(
                    RectF(innerRect.left, innerRect.top, innerRect.right, innerRect.bottom),
                    baseRadius,
                    baseRadius,
                    AndroidPath.Direction.CW
                )
            }
            val pathMeasure = PathMeasure(roundRectPath, true)
            val pathLength = pathMeasure.length

            fun colorAt(t: Float): Color {
                if (colors.isEmpty()) return Color.White
                if (colors.size == 1) return colors.first()
                val value = ((t % 1f) + 1f) % 1f
                val scaled = value * (colors.size - 1)
                val index = floor(scaled).toInt().coerceIn(0, colors.size - 2)
                val localT = scaled - index
                return lerp(colors[index], colors[index + 1], localT)
            }

            onDrawBehind {
                val center = Offset(size.width / 2f, size.height / 2f)
                val angle = flowPhase * 2f * PI.toFloat()
                val gradientStart =
                    Offset(center.x + cos(angle) * size.width, center.y + sin(angle) * size.height)
                val gradientEnd =
                    Offset(center.x - cos(angle) * size.width, center.y - sin(angle) * size.height)

                for (i in 0 until layers) {
                    val progress = i / (layers - 1f)
                    val spread = outerSpread * (1f - progress)
                    val radius = baseRadius + spread
                    val alpha = 0.03f + 0.26f * (progress * progress)
                    val whiteFactor = progress * progress * 0.45f

                    val layerColors = boostedColors.map { color ->
                        lerp(color, Color.White, whiteFactor).copy(alpha = alpha)
                    }

                    val rect = Rect(
                        left = innerRect.left - spread,
                        top = innerRect.top - spread,
                        right = innerRect.right + spread,
                        bottom = innerRect.bottom + spread
                    )

                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = layerColors,
                            start = gradientStart,
                            end = gradientEnd
                        ),
                        topLeft = Offset(rect.left, rect.top),
                        size = Size(rect.width, rect.height),
                        cornerRadius = CornerRadius(radius, radius)
                    )
                }

                if (anchors.isNotEmpty()) {
                    val t = anchors[activeAnchorIndex.coerceIn(0, anchors.lastIndex)]
                    val pulse = sin(PI.toFloat() * bulgePhase)
                    val alpha = 0.10f + 0.26f * pulse
                    val baseBulge = 3.0.dp.toPx()
                    val bulgeAmp = 6.5.dp.toPx()
                    val baseOut = 2.0.dp.toPx()
                    val radius = baseBulge + bulgeAmp * pulse

                    val pos = FloatArray(2)
                    val tan = FloatArray(2)
                    pathMeasure.getPosTan(pathLength * t, pos, tan)
                    val tanX = tan[0]
                    val tanY = tan[1]
                    val len = kotlin.math.sqrt(tanX * tanX + tanY * tanY).coerceAtLeast(0.0001f)
                    val normal = Offset(-tanY / len, tanX / len)
                    val centerPos = Offset(pos[0], pos[1]) + normal * (baseOut + bulgeAmp * 0.35f * pulse)

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                boostColor(colorAt(t), saturationBoost = 1.45f, valueBoost = 1.35f)
                                    .copy(alpha = alpha),
                                Color.Transparent
                            ),
                            center = centerPos,
                            radius = radius
                        ),
                        radius = radius,
                        center = centerPos
                    )
                }
            }
        }
    ) {}
}
