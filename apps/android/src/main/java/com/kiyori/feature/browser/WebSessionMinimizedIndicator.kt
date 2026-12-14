package com.kiyori.feature.browser

import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import kotlin.math.roundToInt

@Composable
internal fun WebSessionMinimizedIndicator(
    contentDescription: String,
    activeDownloadCount: Int,
    hasFailedDownloads: Boolean,
    downloadPrompt: com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadPromptState?,
    onOpenBrowser: () -> Unit,
    onDragBy: (dx: Int, dy: Int) -> Unit,
    onLongPress: () -> Unit,
    onLongPressGestureFinished: () -> Unit,
    onConfirmBrowserDownload: (String) -> Unit,
    onCancelBrowserDownload: (String) -> Unit,
    idleIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Filled.Language,
    accentColor: Color? = null,
    agentBackgroundActive: Boolean = false,
    agentCapturingScreenshot: Boolean = false,
) {
    val dragModifier =
        Modifier.pointerInput(onDragBy) {
            detectDragGestures { _, dragAmount ->
                onDragBy(dragAmount.x.roundToInt(), dragAmount.y.roundToInt())
            }
        }
    // 单击和长按必须由同一个 detector 仲裁，避免长按松手后再穿透执行打开浏览器。
    val tapModifier =
        Modifier.pointerInput(
            onOpenBrowser,
            onLongPress,
            onLongPressGestureFinished,
        ) {
            var longPressRecognized = false
            detectTapGestures(
                onPress = {
                    longPressRecognized = false
                    tryAwaitRelease()
                    if (longPressRecognized) {
                        onLongPressGestureFinished()
                    }
                },
                onLongPress = {
                    longPressRecognized = true
                    onLongPress()
                },
                onTap = {
                    onOpenBrowser()
                },
            )
        }

    if (downloadPrompt != null) {
        Surface(
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
            modifier =
                Modifier
                    .fillMaxSize()
                    .semantics { this.contentDescription = contentDescription }
                    .then(dragModifier),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    ) {
                        Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.web_session_download_confirm_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = downloadPrompt.fileName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { onCancelBrowserDownload(downloadPrompt.requestId) }) {
                        Text(stringResource(R.string.web_session_download_confirm_cancel))
                    }
                    TextButton(onClick = { onConfirmBrowserDownload(downloadPrompt.requestId) }) {
                        Text(stringResource(R.string.web_session_download_confirm_action))
                    }
                }
            }
        }
        return
    }

    val reducedMotion = rememberKiyoriReducedMotion()
    val primaryColor = accentColor ?: MaterialTheme.colorScheme.primary

    val bobbingDp: Float
    val wiggleDeg: Float
    val pulse: Float
    if (reducedMotion) {
        bobbingDp = 0f
        wiggleDeg = 0f
        pulse = 1f
    } else {
        val transition = rememberInfiniteTransition(label = "web-session-indicator")
        val animatedBobbing by
            transition.animateFloat(
                initialValue = -2f,
                targetValue = 2f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 900, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "bobbing",
            )
        val animatedWiggle by
            transition.animateFloat(
                initialValue = -8f,
                targetValue = 8f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 1200, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "wiggle",
            )
        val animatedPulse by
            transition.animateFloat(
                initialValue = 0.96f,
                targetValue = 1.04f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 1100, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "pulse",
            )
        bobbingDp = animatedBobbing
        wiggleDeg = animatedWiggle
        pulse = animatedPulse
    }

    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier =
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .then(dragModifier)
                .then(tapModifier)
                .semantics {
                    this.contentDescription = contentDescription
                    this.onClick {
                        onOpenBrowser()
                        true
                    }
                    this.onLongClick {
                        onLongPress()
                        onLongPressGestureFinished()
                        true
                    }
                }
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .scale(pulse)
                    .drawBehind {
                        val radius = size.minDimension / 2f
                        drawCircle(
                            brush =
                                Brush.radialGradient(
                                    colors =
                                        listOf(
                                            Color.White.copy(alpha = 0.40f),
                                            primaryColor.copy(alpha = 0.16f),
                                            Color.Transparent
                                        ),
                                    center = Offset(size.width * 0.30f, size.height * 0.28f),
                                    radius = radius * 1.15f
                                ),
                            radius = radius
                        )

                        drawCircle(
                            color = primaryColor.copy(alpha = 0.12f),
                            radius = radius * 0.76f,
                            center = Offset(size.width * 0.5f, size.height * 0.54f)
                        )
                    }
                    .border(
                        width = if (agentBackgroundActive || agentCapturingScreenshot) 2.dp else 1.dp,
                        color = if (agentCapturingScreenshot) {
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.88f)
                        } else if (agentBackgroundActive) {
                            primaryColor.copy(alpha = 0.82f)
                        } else {
                            Color.White.copy(alpha = 0.35f)
                        },
                        shape = CircleShape
                    ),
            contentAlignment = Alignment.Center
        ) {
            com.kiyori.ui.components.KiyoriFolderIcon(
                imageVector = if (activeDownloadCount > 0) Icons.Outlined.Download else idleIcon,
                contentDescription = null,
                tint = primaryColor.copy(alpha = 0.76f),
                modifier =
                    Modifier
                        .offset { IntOffset(0, bobbingDp.dp.roundToPx()) }
                        .rotate(wiggleDeg)
            )
            if (agentBackgroundActive || agentCapturingScreenshot) {
                Surface(
                    shape = CircleShape,
                    color = if (agentCapturingScreenshot) MaterialTheme.colorScheme.tertiary else primaryColor,
                    modifier = Modifier.align(Alignment.BottomEnd),
                ) {
                    Box(
                        modifier = Modifier.size(18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (agentCapturingScreenshot) Icons.Outlined.CameraAlt else Icons.Outlined.AutoAwesome,
                            contentDescription = if (agentCapturingScreenshot) "AI 正在后台截屏" else "AI 正在后台操作浏览器",
                            tint = if (agentCapturingScreenshot) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }
            if (activeDownloadCount > 0 || hasFailedDownloads) {
                Surface(
                    shape = CircleShape,
                    color =
                        if (hasFailedDownloads) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(18.dp)
                                .background(Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text =
                                if (activeDownloadCount > 0) {
                                    activeDownloadCount.coerceAtMost(9).toString()
                                } else {
                                    "!"
                                },
                            style = MaterialTheme.typography.labelSmall,
                            color =
                                if (hasFailedDownloads) {
                                    MaterialTheme.colorScheme.onError
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun WebSessionMinimizedCloseAction(
    contentDescription: String,
    onCloseBrowser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .clip(CircleShape)
                .clickable(onClick = onCloseBrowser)
                .semantics {
                    this.contentDescription = contentDescription
                },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(16.dp),
        )
    }
}
