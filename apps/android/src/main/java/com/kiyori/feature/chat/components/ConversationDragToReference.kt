package com.kiyori.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import kotlin.math.abs
import kotlin.math.roundToInt

@Stable
data class DraggedConversationPayload(
    val chatId: String,
    val title: String,
)

/**
 * Coordinates Antigravity-style long-press drag-right from the left conversation drawer into the
 * bottom chat input box without unmounting the drawer (which would cancel the active Compose
 * pointer stream).
 */
@Stable
class ConversationDragController(
    private val density: Float,
    private val onDropToInput: (DraggedConversationPayload) -> Unit,
) {
    var activePayload by mutableStateOf<DraggedConversationPayload?>(null)
        private set

    var pointerPositionInRoot by mutableStateOf(Offset.Zero)
        private set

    var dropZoneBoundsInRoot by mutableStateOf(Rect.Zero)
        private set

    var isOverDropZone by mutableStateOf(false)
        private set

    val isDragging: Boolean
        get() = activePayload != null

    fun updateDropZoneBounds(bounds: Rect) {
        dropZoneBoundsInRoot = bounds
        if (isDragging) {
            isOverDropZone = isPointInExpandedDropZone(pointerPositionInRoot, bounds)
        }
    }

    fun startDrag(payload: DraggedConversationPayload, rootPosition: Offset) {
        activePayload = payload
        pointerPositionInRoot = rootPosition
        isOverDropZone = isPointInExpandedDropZone(rootPosition, dropZoneBoundsInRoot)
    }

    /** Returns true if [isOverDropZone] just transitioned from false to true. */
    fun updatePosition(rootPosition: Offset): Boolean {
        if (!isDragging) return false
        pointerPositionInRoot = rootPosition
        val nowOver = isPointInExpandedDropZone(rootPosition, dropZoneBoundsInRoot)
        val entered = !isOverDropZone && nowOver
        isOverDropZone = nowOver
        return entered
    }

    /** Finishes drag and invokes [onDropToInput] when released over the input bar drop zone. */
    fun finishDrag(): Boolean {
        val payload = activePayload ?: return false
        val dropped = isOverDropZone
        activePayload = null
        isOverDropZone = false
        pointerPositionInRoot = Offset.Zero
        if (dropped) {
            onDropToInput(payload)
        }
        return dropped
    }

    fun cancelDrag() {
        activePayload = null
        isOverDropZone = false
        pointerPositionInRoot = Offset.Zero
    }

    private fun isPointInExpandedDropZone(point: Offset, bounds: Rect): Boolean {
        if (bounds.isEmpty) return false
        // Generous vertical lead-in above the input bar so thumb-release feels effortless.
        val expanded = Rect(
            left = (bounds.left - 36f * density).coerceAtLeast(0f),
            top = (bounds.top - 120f * density).coerceAtLeast(0f),
            right = bounds.right + 36f * density,
            bottom = bounds.bottom + 48f * density,
        )
        return expanded.contains(point)
    }
}

val LocalConversationDragController = compositionLocalOf<ConversationDragController?> { null }

@Composable
fun rememberConversationDragController(
    onDropToInput: (DraggedConversationPayload) -> Unit,
): ConversationDragController {
    val latestCallback = rememberUpdatedState(onDropToInput)
    val density = LocalDensity.current.density
    return remember(density) {
        ConversationDragController(density) { payload -> latestCallback.value(payload) }
    }
}

/**
 * Adds long-press + drag-right detection to a conversation row without interfering with:
 * - short tap (switch chat)
 * - short horizontal swipe (SwipeableActionsBox edit/delete)
 * - vertical scroll (LazyColumn)
 * - left handle vertical reorder (sh.calvin.reorderable)
 * - plain long-press release without dragging right (opens the conversation action bottom sheet)
 */
@Composable
fun Modifier.conversationDragToReference(
    chatId: String,
    title: String,
    enabled: Boolean,
    onLongClickFallback: () -> Unit,
): Modifier {
    val controller = LocalConversationDragController.current ?: return this
    if (!enabled || chatId.isBlank()) return this

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val dragOutThresholdPx = remember(density) { with(density) { 42.dp.toPx() } }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val openMenu by rememberUpdatedState(onLongClickFallback)
    return this
        .semantics { onLongClick { openMenu(); true } }
        .onGloballyPositioned { coordinates = it }
        .pointerInput(chatId, title, controller) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = down.position
                // 长按前不消费事件，让列表、短滑和点击按原有规则竞争。
                val aborted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.singleOrNull { it.id == down.id } ?: break
                        if (event.changes.size != 1 || !change.pressed || change.isConsumed ||
                            (change.position - start).getDistance() > viewConfiguration.touchSlop
                        ) break
                    }
                    true
                }
                if (aborted == true) return@awaitEachGesture
                val startRoot = coordinates?.takeIf { it.isAttached }?.localToRoot(start)
                    ?: return@awaitEachGesture
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                var dragging = false
                try {
                    while (true) {
                        // 长按后立即接管移动，防止横滑在 42dp 引用阈值之前先触发编辑或删除。
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.singleOrNull()?.takeIf { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        val root = coordinates?.takeIf { it.isAttached }?.localToRoot(change.position) ?: break
                        change.consume()
                        if (change.changedToUpIgnoreConsumed()) {
                            if (dragging) {
                                controller.updatePosition(root)
                                if (controller.finishDrag()) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            } else {
                                openMenu()
                            }
                            break
                        }
                        if (!change.pressed) break
                        if (dragging) {
                            if (controller.updatePosition(root)) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        } else {
                            val delta = root - startRoot
                            if (delta.x >= dragOutThresholdPx && delta.x > abs(delta.y)) {
                                controller.startDrag(DraggedConversationPayload(chatId, title), root)
                                dragging = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else if (abs(delta.y) > dragOutThresholdPx || delta.x <= -dragOutThresholdPx) {
                                break
                            }
                        }
                    }
                } finally {
                    // 列表条目离开组合或系统取消手势时也必须还原抽屉。
                    if (dragging && controller.isDragging) controller.cancelDrag()
                }
            }
        }
}

/**
 * Glowing drop target rendered over the chat input bar while a conversation is being dragged
 * out of the left drawer.
 */
@Composable
fun ConversationDropZoneOverlay(
    controller: ConversationDragController,
    modifier: Modifier = Modifier,
) {
    val isOver = controller.isOverDropZone
    val scale by animateFloatAsState(
        targetValue = if (isOver) 1.02f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "conversationDropZoneScale",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isOver) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)
        },
        animationSpec = tween(180),
        label = "conversationDropZoneColor",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isOver) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.52f)
        },
        animationSpec = tween(180),
        label = "conversationDropZoneBorder",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isOver) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(180),
        label = "conversationDropZoneContent",
    )

    AnimatedVisibility(
        visible = controller.isDragging,
        enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.96f, animationSpec = tween(180)),
        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.96f, animationSpec = tween(120)),
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            shape = KiyoriUiShapes.card,
            color = containerColor,
            border = BorderStroke(width = if (isOver) 2.dp else 1.25.dp, color = borderColor),
            shadowElevation = if (isOver) 8.dp else 4.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            ) {
                Icon(
                    imageVector = if (isOver) Icons.Outlined.AddCircleOutline else Icons.Outlined.Forum,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(
                        if (isOver) R.string.chat_reference_drop_release else R.string.chat_reference_drop_hint
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Floating glassmorphic conversation pill that follows the user's finger during a cross-layer drag.
 */
@Composable
fun ConversationDragGhostOverlay(
    controller: ConversationDragController,
    modifier: Modifier = Modifier,
) {
    val payload = controller.activePayload ?: return
    val density = LocalDensity.current
    val isOver = controller.isOverDropZone
    val pillScale by animateFloatAsState(
        targetValue = if (isOver) 0.92f else 1.03f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "conversationGhostScale",
    )
    val liftYPx = remember(density) { with(density) { 54.dp.toPx() } }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var availableWidth by remember { mutableStateOf(0) }
    Box(modifier = modifier.onGloballyPositioned {
        origin = it.positionInRoot()
        availableWidth = it.size.width
    }) {
        Surface(
            modifier = Modifier
                .offset {
                    val local = controller.pointerPositionInRoot - origin
                    val width = 232.dp.toPx().coerceAtMost(availableWidth.toFloat())
                    val left = (local.x - width / 2).coerceIn(0f, (availableWidth - width).coerceAtLeast(0f))
                    IntOffset(left.roundToInt(), (local.y - liftYPx).roundToInt().coerceAtLeast(0))
                }
                .width(232.dp)
                .graphicsLayer {
                    scaleX = pillScale
                    scaleY = pillScale
                },
            shape = KiyoriUiShapes.card,
            color = if (isOver) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f)
            },
            border = BorderStroke(
                width = if (isOver) 1.5.dp else 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = if (isOver) 0.9f else 0.45f),
            ),
            shadowElevation = 10.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Forum,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = payload.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(
                            if (isOver) R.string.chat_reference_drop_release else R.string.chat_reference_drag_hint
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isOver) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
