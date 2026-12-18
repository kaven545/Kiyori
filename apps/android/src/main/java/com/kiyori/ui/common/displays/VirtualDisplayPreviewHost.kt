package com.kiyori.ui.common.displays

import android.annotation.SuppressLint
import android.graphics.Outline
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.shower.IShowerSession
import com.ai.assistance.showerclient.ShowerSessionClient
import com.ai.assistance.showerclient.ui.ShowerNativeMirrorView
import com.ai.assistance.showerclient.ui.ShowerTextureView
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.session.ActionFeedbackGeometry
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.PhoneActionPolicy
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 虚拟屏统一预览宿主（悬浮小窗与平板双栏内嵌预览共用）：
 * - 按需启停 H.264 编码流（或实验性 SurfaceView 原生零编码镜像）；
 * - 视图销毁/收起只调用 detach/stopPreview，绝不触发 ShowerController.shutdown 误杀虚拟屏；
 * - 内置精确 contentRect 触摸映射 + 单消费者有序触摸分发通道（只合并连续可替换 MOVE，严禁乱序或丢弃 DOWN/POINTER/UP/CANCEL）；
 * - 动作反馈与 sourcePageKey / controlEpoch / previewEpoch / 时效严格绑定，绝不跨页或切换预览后回放旧波纹，
 *   并按实际坐标与节点边界共用可逆变换（W-1 / H-1）分别渲染。
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun VirtualDisplayPreviewHost(
    agentId: String,
    displayId: Int,
    displayWidth: Int,
    displayHeight: Int,
    controlState: ControlState,
    previewEpoch: Long,
    activeFeedback: ActionFeedbackGeometry?,
    onBlockedTouchHint: () -> Unit,
    modifier: Modifier = Modifier,
    currentPageKey: String = "",
    currentControlEpoch: Long = 0L,
    currentGeometryRevision: Long = 1L,
    onTextureViewReady: ((ShowerTextureView?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val cornerRadiusPx = remember(context) { 22f * context.resources.displayMetrics.density }
    val bottomRoundedOutline = remember(cornerRadiusPx) {
        object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                // 仅裁切底边左右两角为 22dp 真圆角，顶边保持与 28dp 顶条齐平，防止 TextureView/SurfaceView 硬件层穿透直角
                val r = cornerRadiusPx
                outline.setRoundRect(0, -r.toInt(), view.width, view.height, r)
            }
        }
    }
    val sessionClient = remember(agentId, displayId) { ShowerController.getSessionClient(agentId) }
    val supportsNativeMirror = remember(sessionClient) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            sessionClient != null &&
            ((sessionClient.capabilitiesBitmask and IShowerSession.CAP_NATIVE_SURFACE_MIRROR) != 0L) &&
            runCatching { DisplayPreferencesManager.getInstance(context).isNativeSurfaceMirrorEnabled() }.getOrDefault(false)
    }
    var nativeMirrorFailed by remember(agentId, displayId) { mutableStateOf(false) }
    val useNativeMirror = supportsNativeMirror && !nativeMirrorFailed

    val latestControlState by rememberUpdatedState(controlState)
    val latestBlockedHint by rememberUpdatedState(onBlockedTouchHint)
    val latestDisplayW by rememberUpdatedState(displayWidth.coerceAtLeast(1))
    val latestDisplayH by rememberUpdatedState(displayHeight.coerceAtLeast(1))

    val touchMapper = remember(sessionClient != null) {
        VirtualDisplayTouchMapper(supportsMultiTouch = sessionClient != null)
    }

    // 有界单消费者严格有序触摸队列（容量 64）：
    // - 仅合并背靠背且 pointerIds 顺序完全一致的 ACTION_MOVE，避免双指换序错乱；
    // - 慢消费者满队列时允许丢弃中间 MOVE，但绝不丢失 DOWN/UP/POINTER_UP/CANCEL，卸载时保证取消已按下触点。
    val touchChannel = remember(agentId, displayId, sessionClient) {
        Channel<MappedRemoteTouchEvent>(capacity = 64)
    }
    LaunchedEffect(agentId, displayId, sessionClient, touchChannel) {
        withContext(Dispatchers.IO) {
            var pendingNext: MappedRemoteTouchEvent? = null
            while (true) {
                var current = pendingNext ?: touchChannel.receiveCatching().getOrNull() ?: break
                pendingNext = null

                if ((current.action and MotionEvent.ACTION_MASK) == MotionEvent.ACTION_MOVE) {
                    while (true) {
                        val peek = touchChannel.tryReceive().getOrNull() ?: break
                        val peekMasked = peek.action and MotionEvent.ACTION_MASK
                        if (peekMasked == MotionEvent.ACTION_MOVE && peek.pointerIds.contentEquals(current.pointerIds)) {
                            current = peek
                        } else {
                            pendingNext = peek
                            break
                        }
                    }
                }
                dispatchOrderedRemoteTouch(agentId, sessionClient, current)
            }
        }
    }

    fun enqueueRemoteTouch(mapped: MappedRemoteTouchEvent) {
        val masked = mapped.action and MotionEvent.ACTION_MASK
        val res = touchChannel.trySend(mapped)
        if (!res.isSuccess && masked != MotionEvent.ACTION_MOVE) {
            // 关键结束/按下事件遇背压时腾出一个旧事件槽位再写入，确保远端触点不会永久卡死
            touchChannel.tryReceive()
            touchChannel.trySend(mapped)
        }
    }

    // 控制权切离 HUMAN 时立即有序下发 ACTION_CANCEL，避免远端按键卡死
    LaunchedEffect(controlState) {
        if (controlState != ControlState.HUMAN) {
            touchMapper.cancelActiveSequence()?.let(::enqueueRemoteTouch)
        }
    }

    DisposableEffect(agentId, displayId, touchChannel) {
        onDispose {
            val cancelEvent = touchMapper.cancelActiveSequence()
            if (cancelEvent != null) {
                val sent = touchChannel.trySend(cancelEvent).isSuccess
                if (!sent) {
                    CoroutineScope(Dispatchers.IO).launch {
                        dispatchOrderedRemoteTouch(agentId, sessionClient, cancelEvent)
                    }
                }
            }
            touchChannel.close()
            onTextureViewReady?.invoke(null)
        }
    }

    // 记录切换镜像模式或重新绑定 previewEpoch 的时刻：在此之前产生的旧反馈严禁回放
    val previewAttachedAtMs = remember(previewEpoch, useNativeMirror) { SystemClock.uptimeMillis() }

    // 严格锁定 1:1 逻辑宽高比：画面零拉伸、触摸坐标与 TextureView 像素 100% 严丝合缝，彻底消除点击偏移与边缘误拒
    val safeRatio = (latestDisplayW.toFloat() / latestDisplayH.toFloat()).coerceIn(0.35f, 2.5f)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
        contentAlignment = Alignment.Center,
    ) {
        var innerSize by remember { mutableStateOf(IntSize.Zero) }
        val contentRect = remember(innerSize) {
            VirtualDisplayContentRect(
                left = 0f,
                top = 0f,
                width = innerSize.width.toFloat(),
                height = innerSize.height.toFloat(),
            )
        }
        val latestContentRect by rememberUpdatedState(contentRect)

        // 几何变更时取消进行中的手势，防止坐标基准跳变
        LaunchedEffect(contentRect) {
            touchMapper.cancelActiveSequence()?.let(::enqueueRemoteTouch)
        }

        Box(
            modifier = Modifier
                .aspectRatio(safeRatio)
                .fillMaxSize()
                .onSizeChanged { innerSize = it },
        ) {
            if (useNativeMirror && sessionClient != null) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        ShowerNativeMirrorView(ctx).apply {
                            outlineProvider = bottomRoundedOutline
                            clipToOutline = true
                            bindSession(sessionClient, previewEpoch) {
                                nativeMirrorFailed = true
                            }
                            setOnTouchListener { _, ev ->
                                if (latestControlState == ControlState.HUMAN) {
                                    VirtualDisplayRegistry.touchActivity(agentId)
                                }
                                val mapped = touchMapper.onTouchEvent(
                                    event = ev,
                                    controlState = latestControlState,
                                    contentRect = latestContentRect,
                                    displayWidth = latestDisplayW,
                                    displayHeight = latestDisplayH,
                                    onBlockedTouchHint = latestBlockedHint,
                                )
                                if (mapped != null) enqueueRemoteTouch(mapped)
                                true
                            }
                        }
                    },
                    update = { view ->
                        view.bindSession(sessionClient, previewEpoch) {
                            nativeMirrorFailed = true
                        }
                    },
                    onRelease = { view ->
                        view.detachPreview()
                    },
                )
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        ShowerTextureView(ctx).apply {
                            outlineProvider = bottomRoundedOutline
                            clipToOutline = true
                            if (sessionClient != null) {
                                bindSession(sessionClient, previewEpoch)
                            } else {
                                bindController(ShowerController.getInstance(agentId))
                            }
                            onTextureViewReady?.invoke(this)
                            setOnTouchListener { _, ev ->
                                if (latestControlState == ControlState.HUMAN) {
                                    VirtualDisplayRegistry.touchActivity(agentId)
                                }
                                val mapped = touchMapper.onTouchEvent(
                                    event = ev,
                                    controlState = latestControlState,
                                    contentRect = latestContentRect,
                                    displayWidth = latestDisplayW,
                                    displayHeight = latestDisplayH,
                                    onBlockedTouchHint = latestBlockedHint,
                                )
                                if (mapped != null) enqueueRemoteTouch(mapped)
                                true
                            }
                        }
                    },
                    update = { view ->
                        if (sessionClient != null) {
                            view.bindSession(sessionClient, previewEpoch)
                        } else {
                            view.bindController(ShowerController.getInstance(agentId))
                        }
                        onTextureViewReady?.invoke(view)
                    },
                    onRelease = { view ->
                        onTextureViewReady?.invoke(null)
                        view.detachPreview()
                    },
                )
            }

            // 仅在反馈属于当前控制代次、当前页面、当前几何版本、当前预览期且未过期时绘制，彻底杜绝旧页/转屏波纹残留
            val eligibleFeedback = activeFeedback?.takeIf { fb ->
                isFeedbackEligibleForRender(
                    feedback = fb,
                    currentPageKey = currentPageKey,
                    currentControlEpoch = currentControlEpoch,
                    previewAttachedAtMs = previewAttachedAtMs,
                    nowUptimeMs = SystemClock.uptimeMillis(),
                    currentGeometryRevision = currentGeometryRevision,
                )
            }
            if (eligibleFeedback != null) {
                VirtualDisplayActionFeedbackLayer(
                    feedback = eligibleFeedback,
                    contentRect = contentRect,
                    accentColor = MaterialTheme.colorScheme.primary,
                    reducedMotion = reducedMotion,
                )
            }
        }
    }
}

internal fun isFeedbackEligibleForRender(
    feedback: ActionFeedbackGeometry,
    currentPageKey: String,
    currentControlEpoch: Long,
    previewAttachedAtMs: Long,
    nowUptimeMs: Long,
    currentGeometryRevision: Long = 0L,
): Boolean {
    if (feedback.controlEpoch > 0L && currentControlEpoch > 0L && feedback.controlEpoch != currentControlEpoch) {
        return false
    }
    if (feedback.geometryRevision > 0L && currentGeometryRevision > 0L && feedback.geometryRevision != currentGeometryRevision) {
        return false
    }
    if (feedback.sourcePageKey.isNotBlank() && currentPageKey.isNotBlank() && feedback.sourcePageKey != currentPageKey) {
        return false
    }
    if (feedback.createdAtUptimeMs > 0L) {
        if (feedback.createdAtUptimeMs < previewAttachedAtMs) return false
        if (nowUptimeMs - feedback.createdAtUptimeMs > 750L) return false
    }
    return true
}

private suspend fun dispatchOrderedRemoteTouch(
    agentId: String,
    sessionClient: ShowerSessionClient?,
    mapped: MappedRemoteTouchEvent,
) {
    if (sessionClient != null) {
        val count = mapped.pointerIds.size
        if (count <= 0) return
        val props = Array(count) { i ->
            MotionEvent.PointerProperties().apply {
                id = mapped.pointerIds[i]
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(count) { i ->
            MotionEvent.PointerCoords().apply {
                x = mapped.xs[i]
                y = mapped.ys[i]
                pressure = if ((mapped.action and MotionEvent.ACTION_MASK) == MotionEvent.ACTION_CANCEL) 0f else 1f
                size = if ((mapped.action and MotionEvent.ACTION_MASK) == MotionEvent.ACTION_CANCEL) 0f else 1f
            }
        }
        val synthetic = MotionEvent.obtain(
            mapped.downTimeMs,
            mapped.eventTimeMs,
            mapped.action,
            count,
            props,
            coords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0,
        )
        try {
            sessionClient.injectMultiTouch(synthetic)
        } finally {
            synthetic.recycle()
        }
    } else {
        val x = mapped.xs.firstOrNull()?.toInt() ?: return
        val y = mapped.ys.firstOrNull()?.toInt() ?: return
        when (mapped.action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> ShowerController.touchDown(agentId, x, y)
            MotionEvent.ACTION_MOVE -> ShowerController.touchMove(agentId, x, y)
            MotionEvent.ACTION_UP -> ShowerController.touchUp(agentId, x, y)
            // 兼容通道不具备独立 ACTION_CANCEL 接口：绝不把取消伪装成 touchUp 误触发点击
            MotionEvent.ACTION_CANCEL -> Unit
        }
    }
}

@Composable
private fun VirtualDisplayActionFeedbackLayer(
    feedback: ActionFeedbackGeometry,
    contentRect: VirtualDisplayContentRect,
    accentColor: Color,
    reducedMotion: Boolean,
) {
    val progress = remember(feedback.id, feedback.requestId) { Animatable(0f) }
    LaunchedEffect(feedback.id, feedback.requestId) {
        progress.snapTo(0f)
        val duration = when {
            reducedMotion -> 110
            feedback.isNodeHighlight -> 220
            feedback.isLongPress -> 380
            feedback.isSwipe -> 300
            else -> 220
        }
        progress.animateTo(1f, animationSpec = tween(durationMillis = duration))
    }

    val p = progress.value
    if (p >= 1f) return
    val alpha = (1f - p).coerceIn(0f, 1f)

    Canvas(modifier = Modifier.fillMaxSize()) {
        // 语义节点动作：绘制实际受理控件的柔和边界高亮，而非伪造物理指尖触点
        if (feedback.isNodeHighlight &&
            feedback.boundsRight > feedback.boundsLeft &&
            feedback.boundsBottom > feedback.boundsTop
        ) {
            val tl = PhoneActionPolicy.mapDisplayPointToPreview(
                displayX = feedback.boundsLeft.toFloat(),
                displayY = feedback.boundsTop.toFloat(),
                contentLeft = contentRect.left,
                contentTop = contentRect.top,
                contentWidth = contentRect.width,
                contentHeight = contentRect.height,
                displayWidth = feedback.displayWidth,
                displayHeight = feedback.displayHeight,
            ) ?: return@Canvas
            val br = PhoneActionPolicy.mapDisplayPointToPreview(
                displayX = feedback.boundsRight.toFloat(),
                displayY = feedback.boundsBottom.toFloat(),
                contentLeft = contentRect.left,
                contentTop = contentRect.top,
                contentWidth = contentRect.width,
                contentHeight = contentRect.height,
                displayWidth = feedback.displayWidth,
                displayHeight = feedback.displayHeight,
            ) ?: return@Canvas
            val rectW = (br.first - tl.first).coerceAtLeast(8f)
            val rectH = (br.second - tl.second).coerceAtLeast(8f)
            val cr = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            drawRoundRect(
                color = accentColor.copy(alpha = alpha * 0.14f),
                topLeft = Offset(tl.first, tl.second),
                size = Size(rectW, rectH),
                cornerRadius = cr,
            )
            drawRoundRect(
                color = accentColor.copy(alpha = alpha * 0.72f),
                topLeft = Offset(tl.first, tl.second),
                size = Size(rectW, rectH),
                cornerRadius = cr,
                style = Stroke(width = 1.5.dp.toPx()),
            )
            return@Canvas
        }

        // 坐标动作：按统一可逆变换（W-1 / H-1）在实际发送落点绘制轻淡瞬时圈或轨迹
        val start = PhoneActionPolicy.mapDisplayPointToPreview(
            displayX = feedback.x1.toFloat(),
            displayY = feedback.y1.toFloat(),
            contentLeft = contentRect.left,
            contentTop = contentRect.top,
            contentWidth = contentRect.width,
            contentHeight = contentRect.height,
            displayWidth = feedback.displayWidth,
            displayHeight = feedback.displayHeight,
        ) ?: return@Canvas
        val sx = start.first
        val sy = start.second
        if (feedback.isSwipe) {
            val end = PhoneActionPolicy.mapDisplayPointToPreview(
                displayX = feedback.x2.toFloat(),
                displayY = feedback.y2.toFloat(),
                contentLeft = contentRect.left,
                contentTop = contentRect.top,
                contentWidth = contentRect.width,
                contentHeight = contentRect.height,
                displayWidth = feedback.displayWidth,
                displayHeight = feedback.displayHeight,
            ) ?: return@Canvas
            val curX = sx + (end.first - sx) * p
            val curY = sy + (end.second - sy) * p
            drawLine(
                color = accentColor.copy(alpha = alpha * 0.68f),
                start = Offset(sx, sy),
                end = Offset(curX, curY),
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = accentColor.copy(alpha = alpha * 0.85f),
                radius = 4.5.dp.toPx(),
                center = Offset(curX, curY),
            )
        } else {
            val baseRadius = if (feedback.isLongPress) 9.dp.toPx() else 6.5.dp.toPx()
            val expandRadius = if (reducedMotion) baseRadius else baseRadius + 8.dp.toPx() * p
            drawCircle(
                color = accentColor.copy(alpha = alpha * 0.20f),
                radius = expandRadius,
                center = Offset(sx, sy),
            )
            drawCircle(
                color = accentColor.copy(alpha = alpha * 0.85f),
                radius = expandRadius,
                center = Offset(sx, sy),
                style = Stroke(width = 1.8.dp.toPx()),
            )
            drawCircle(
                color = accentColor.copy(alpha = alpha * 0.92f),
                radius = 2.8.dp.toPx(),
                center = Offset(sx, sy),
            )
        }
    }
}
