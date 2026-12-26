package com.kiyori.feature.scanner

import android.content.Context
import android.os.SystemClock
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.kiyori.platform.logging.KiyoriLogger
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** 只持有本页的两个 use case；关闭时禁止 unbindAll，以免释放其他页面的相机。 */
@Composable
internal fun CodeScannerCamera(
    context: Context, view: PreviewView, lifecycleOwner: LifecycleOwner,
    onCamera: (Camera?) -> Unit, onResult: (CodeScannerResult) -> Boolean, onError: (String) -> Unit,
    onZoom: (Camera, Float) -> Unit,
    paused: Boolean,
) {
    val pausedState = rememberUpdatedState(paused)
    val latestResult = rememberUpdatedState(onResult)
    val latestError = rememberUpdatedState(onError)
    val latestCamera = rememberUpdatedState(onCamera)
    val latestZoom = rememberUpdatedState(onZoom)
    DisposableEffect(view, lifecycleOwner) {
        val alive = AtomicBoolean(true)
        val published = AtomicBoolean(false)
        val executor = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
            .build()
        var provider: ProcessCameraProvider? = null
        var camera: Camera? = null
        val stateObserver = Observer<CameraState> { state ->
            if (alive.get() && state.error != null) latestError.value("相机暂不可用，请检查相机占用后重试")
        }
        var lastFrameAt = 0L
        val stability = ScannerResultStability()
        analysis.setAnalyzer(executor) { frame ->
            try {
                val now = SystemClock.elapsedRealtime()
                if (alive.get() && !pausedState.value && !published.get() && now - lastFrameAt >= 160) {
                    lastFrameAt = now
                    val plane = frame.planes[0]
                    val result = decodeScannerLuminance(copyScannerLuminance(plane.buffer, frame.width, frame.height, plane.rowStride, plane.pixelStride), frame.width, frame.height)
                    if (result != null && stability.accept(result, now) && published.compareAndSet(false, true)) main.execute {
                        // 识别与离开/切后台可能交错；只允许仍然可见的本页发布一次。
                        val accepted = alive.get() && !pausedState.value &&
                            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            latestResult.value(result)
                        if (!accepted) published.set(false)
                    }
                }
            } catch (failure: Exception) {
                if (alive.get()) main.execute {
                    if (alive.get()) latestError.value("无法处理相机画面，请重试")
                }
                KiyoriLogger.e("CodeScanner", "相机帧处理失败：${failure.javaClass.simpleName}")
            } finally { frame.close() }
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (alive.get()) try {
                val readyProvider = future.get()
                provider = readyProvider
                val boundCamera = readyProvider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                camera = boundCamera
                boundCamera.cameraInfo.cameraState.observe(lifecycleOwner, stateObserver)
                latestCamera.value(boundCamera)
            } catch (failure: Exception) {
                KiyoriLogger.e("CodeScanner", "相机初始化失败：${failure.javaClass.simpleName}")
                latestError.value("无法打开后置相机，请检查权限和相机占用后重试")
            }
        }, main)
        val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val current = camera ?: return false
                val zoom = current.cameraInfo.zoomState.value ?: return false
                latestZoom.value(current, (zoom.zoomRatio * detector.scaleFactor).coerceIn(zoom.minZoomRatio, zoom.maxZoomRatio))
                return true
            }
        })
        val tap = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val point = view.meteringPointFactory.createPoint(e.x, e.y)
                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
                view.performClick()
                return true
            }
        })
        view.setOnTouchListener { _, event -> scale.onTouchEvent(event); if (!scale.isInProgress) tap.onTouchEvent(event); true }
        onDispose {
            alive.set(false)
            analysis.clearAnalyzer()
            camera?.cameraInfo?.cameraState?.removeObserver(stateObserver)
            camera?.cameraControl?.enableTorch(false)
            provider?.unbind(preview, analysis)
            latestCamera.value(null)
            view.setOnTouchListener(null)
            executor.shutdown()
        }
    }
}
