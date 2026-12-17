package com.kiyori.ui.common.displays

import android.annotation.SuppressLint
import android.graphics.Outline
import android.os.Build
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.shower.IShowerSessionV2
import com.ai.assistance.showerclient.ui.ShowerNativeMirrorView
import com.ai.assistance.showerclient.ui.ShowerTextureView
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.session.ActionFeedbackGeometry
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 虚拟屏统一预览宿主（悬浮小窗与平板双栏内嵌预览共用）：
 * - 按需启停 H.264 编码流（或实验性 SurfaceView 原生零编码镜像）；
 * - 视图销毁/收起只调用 detach/stopPreview，绝不触发 ShowerController.shutdown 误杀虚拟屏；
 * - 内置精确 contentRect 触摸映射（支持多点触控与控制权隔离）及轻克制动作落点反馈层。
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
    onTextureViewReady: ((ShowerTextureView?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
    val v2Client = remember(agentId, displayId) { ShowerController.getV2Client(agentId) }
    val supportsNativeMirror = remember(v2Client) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            v2Client != null &&
            ((v2Client.capabilitiesBitmask and IShowerSessionV2.CAP_NATIVE_SURFACE_MIRROR) != 0L) &&
            runCatching { DisplayPreferencesManager.getInstance(context).isNativeSurfaceMirrorEnabled() }.getOrDefault(false)
    }
    var nativeMirrorFailed by remember(agentId, displayId) { mutableStateOf(false) }
    val useNativeMirror = supportsNativeMirror && !nativeMirrorFailed

    val latestControlState by rememberUpdatedState(controlState)
    val latestBlockedHint by rememberUpdatedState(onBlockedTouchHint)
    val latestDisplayW by rememberUpdatedState(displayWidth.coerceAtLeast(1))
    val latestDisplayH by rememberUpdatedState(displayHeight.coerceAtLeast(1))

    val touchMapper = remember(v2Client != null) {
        VirtualDisplayTouchMapper(supportsMultiTouch = v2Client != null)
    }

    fun dispatchRemoteTouch(mapped: MappedRemoteTouchEvent) {
        scope.launch(Dispatchers.IO) {
            if (v2Client != null) {
                val count = mapped.pointerIds.size
                if (count <= 0) return@launch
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
                        pressure = 1f
                        size = 1f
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
                    v2Client.injectMultiTouch(synthetic)
                } finally {
                    synthetic.recycle()
                }
            } else {
                val x = mapped.xs.firstOrNull()?.toInt() ?: return@launch
                val y = mapped.ys.firstOrNull()?.toInt() ?: return@launch
                when (mapped.action and MotionEvent.ACTION_MASK) {
                    MotionEvent.ACTION_DOWN -> ShowerController.touchDown(agentId, x, y)
                    MotionEvent.ACTION_MOVE -> ShowerController.touchMove(agentId, x, y)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> ShowerController.touchUp(agentId, x, y)
                }
            }
        }
    }

    // 控制权切离 HUMAN 时立即下发 ACTION_CANCEL，避免远端按键卡死
    LaunchedEffect(controlState) {
        if (controlState != ControlState.HUMAN) {
            touchMapper.cancelActiveSequence()?.let(::dispatchRemoteTouch)
        }
    }

    DisposableEffect(agentId, displayId) {
        onDispose {
            touchMapper.cancelActiveSequence()?.let(::dispatchRemoteTouch)
            onTextureViewReady?.invoke(null)
        }
    }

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
            touchMapper.cancelActiveSequence()?.let(::dispatchRemoteTouch)
        }

        Box(
            modifier = Modifier
                .aspectRatio(safeRatio)
                .fillMaxSize()
                .onSizeChanged { innerSize = it },
        ) {
            if (useNativeMirror && v2Client != null) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        ShowerNativeMirrorView(ctx).apply {
                            outlineProvider = bottomRoundedOutline
                            clipToOutline = true
                            bindSession(v2Client, previewEpoch) {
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
                                if (mapped != null) dispatchRemoteTouch(mapped)
                                true
                            }
                        }
                    },
                    update = { view ->
                        view.bindSession(v2Client, previewEpoch) {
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
                            if (v2Client != null) {
                                bindSessionV2(v2Client, previewEpoch)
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
                                if (mapped != null) dispatchRemoteTouch(mapped)
                                true
                            }
                        }
                    },
                    update = { view ->
                        if (v2Client != null) {
                            view.bindSessionV2(v2Client, previewEpoch)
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

            // 克制的 MD3 动作落点反馈层（直接绘制在 1:1 预览坐标系上）
            if (activeFeedback != null) {
                VirtualDisplayActionFeedbackLayer(
                    feedback = activeFeedback,
                    contentRect = contentRect,
                    accentColor = MaterialTheme.colorScheme.primary,
                    reducedMotion = reducedMotion,
                )
            }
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
    val progress = remember(feedback.id) { Animatable(0f) }
    LaunchedEffect(feedback.id) {
        progress.snapTo(0f)
        val duration = when {
            reducedMotion -> 120
            feedback.isLongPress -> 420
            feedback.isSwipe -> 320
            else -> 260
        }
        progress.animateTo(1f, animationSpec = tween(durationMillis = duration))
    }

    val p = progress.value
    if (p >= 1f) return
    val alpha = (1f - p).coerceIn(0f, 1f)
    val dw = feedback.displayWidth.coerceAtLeast(1).toFloat()
    val dh = feedback.displayHeight.coerceAtLeast(1).toFloat()

    Canvas(modifier = Modifier.fillMaxSize()) {
        val sx = contentRect.left + (feedback.x1 / dw) * contentRect.width
        val sy = contentRect.top + (feedback.y1 / dh) * contentRect.height
        if (feedback.isSwipe) {
            val ex = contentRect.left + (feedback.x2 / dw) * contentRect.width
            val ey = contentRect.top + (feedback.y2 / dh) * contentRect.height
            val curX = sx + (ex - sx) * p
            val curY = sy + (ey - sy) * p
            drawLine(
                color = accentColor.copy(alpha = alpha * 0.72f),
                start = Offset(sx, sy),
                end = Offset(curX, curY),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = accentColor.copy(alpha = alpha * 0.9f),
                radius = 5.dp.toPx(),
                center = Offset(curX, curY),
            )
        } else {
            val baseRadius = if (feedback.isLongPress) 10.dp.toPx() else 7.dp.toPx()
            val expandRadius = if (reducedMotion) baseRadius else baseRadius + 10.dp.toPx() * p
            drawCircle(
                color = accentColor.copy(alpha = alpha * 0.24f),
                radius = expandRadius,
                center = Offset(sx, sy),
            )
            drawCircle(
                color = accentColor.copy(alpha = alpha * 0.92f),
                radius = expandRadius,
                center = Offset(sx, sy),
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = accentColor.copy(alpha = alpha),
                radius = 3.dp.toPx(),
                center = Offset(sx, sy),
            )
        }
    }
}
