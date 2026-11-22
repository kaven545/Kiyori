package com.kiyori.feature.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.canhub.cropper.CropImageOptions
import com.canhub.cropper.CropImageView
import com.kiyori.platform.logging.KiyoriLogger
import java.io.File

/** 裁剪输出上限：避免 12MP 原图直接进入内存与模型请求。 */
private const val PHOTO_CROP_MAX_SIDE = 2048
private const val PHOTO_CROP_QUALITY = 92

/** 取景相机的唯一状态 owner：控制器、补光灯、前后摄像头与拍摄占用。 */
@Stable
internal class PhotoCameraState(context: Context) {
    private val appContext = context.applicationContext
    val controller: LifecycleCameraController = LifecycleCameraController(context).apply {
        setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        // 预览与成片统一 4:3，取景框所见即所得；设备不支持时由 CameraX 选择最接近的比例。
        val selector = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
        previewResolutionSelector = selector
        imageCaptureResolutionSelector = selector
    }
    var torch by mutableStateOf(false); private set
    var front by mutableStateOf(false); private set
    var capturing by mutableStateOf(false); private set
    internal var bound = false

    fun toggleTorch(onError: (String) -> Unit) {
        if (!bound) return
        val target = !torch
        try {
            if (target && controller.cameraInfo?.hasFlashUnit() == false) { onError("当前摄像头没有补光灯"); return }
            torch = target
            controller.enableTorch(target)
        } catch (failure: Exception) {
            torch = false
            KiyoriLogger.w("PhotoCamera", "无法切换补光灯", failure); onError("无法开启补光灯")
        }
    }

    fun flip(onError: (String) -> Unit) {
        if (!bound || capturing) return
        val selector = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        try {
            check(controller.hasCamera(selector)) { "摄像头不可用" }
            if (torch) { controller.enableTorch(false); torch = false }
            controller.cameraSelector = selector; front = !front
        } catch (failure: Exception) {
            KiyoriLogger.w("PhotoCamera", "无法切换相机", failure); onError("此摄像头不可用")
        }
    }

    /** 拍摄期间忽略重复点击；页面离开后完成的成片直接删除，不再回调。 */
    fun capture(onImage: (Uri) -> Unit, onError: (String) -> Unit) {
        if (capturing || !bound) return
        capturing = true
        val file = try { File.createTempFile("photo_capture_", ".jpg", appContext.cacheDir) }
        catch (failure: Exception) {
            capturing = false; KiyoriLogger.e("PhotoCamera", "无法创建拍摄文件", failure); onError("无法拍摄，请检查可用空间"); return
        }
        try {
            controller.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(appContext),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                        capturing = false
                        if (bound) onImage(Uri.fromFile(file)) else file.delete()
                    }
                    override fun onError(exception: ImageCaptureException) {
                        file.delete(); capturing = false
                        KiyoriLogger.e("PhotoCamera", "拍摄失败", exception)
                        if (bound) onError("拍摄失败，请检查相机占用后重试")
                    }
                })
        } catch (failure: Exception) {
            file.delete(); capturing = false
            KiyoriLogger.e("PhotoCamera", "无法拍摄", failure); onError("无法拍摄，请检查相机权限")
        }
    }

    internal fun onUnbound() { bound = false; torch = false }
}

@Composable
internal fun rememberPhotoCameraState(): PhotoCameraState {
    val context = LocalContext.current
    return remember { PhotoCameraState(context) }
}

/** 无内置按钮的预览；生命周期跟随宿主，离开组合即解绑相机。 */
@Composable
internal fun PhotoCameraPreview(state: PhotoCameraState, modifier: Modifier, onError: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latestError by rememberUpdatedState(onError)
    DisposableEffect(state, owner) {
        try {
            state.controller.bindToLifecycle(owner)
            state.bound = true
            state.controller.initializationFuture.addListener({
                try { state.controller.initializationFuture.get() }
                catch (failure: Exception) {
                    KiyoriLogger.e("PhotoCamera", "相机异步初始化失败", failure)
                    if (state.bound) latestError("相机不可用，可以从相册导入，或检查相机占用后重试")
                }
            }, ContextCompat.getMainExecutor(context))
        } catch (failure: Exception) {
            KiyoriLogger.e("PhotoCamera", "相机初始化失败", failure)
            latestError("无法打开相机，请检查权限或其他应用是否正在使用相机")
        }
        onDispose { state.onUnbound(); state.controller.unbind() }
    }
    AndroidView(factory = { PreviewView(it).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FILL_CENTER
        setBackgroundColor(android.graphics.Color.BLACK)
        controller = state.controller
        contentDescription = "相机取景，轻点对焦，双指缩放"
    } }, modifier = modifier)
}

/**
 * 框选页。裁剪库负责 EXIF、缩放/平移与角点约束；输出写入本应用 FileProvider 的缓存 URI
 * （裁剪库只接受 content://，传 file:// 会抛 SecurityException）。
 * [floating] 为浮球截图版：隐藏状态栏，截图等比缩小在上方区域（参考图 y 56dp 起、距底 158dp 止），
 * 提示叠在图片下部，底部黑色操作区放返回 / 确认 / 旋转，右上角为「关闭悬浮窗」。
 */
@Composable
internal fun PhotoCropScreen(
    source: Uri,
    floating: Boolean,
    backLabel: String,
    onBack: () -> Unit,
    onCropped: (Uri) -> Unit,
    onError: (String) -> Unit,
    onCloseFloating: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val latestCropped by rememberUpdatedState(onCropped)
    val latestError by rememberUpdatedState(onError)
    val view = remember(source) { CropImageView(context).apply {
        setBackgroundColor(android.graphics.Color.BLACK)
        setImageCropOptions(CropImageOptions().apply {
            guidelines = CropImageView.Guidelines.OFF
            fixAspectRatio = false; multiTouchEnabled = true; autoZoomEnabled = true
            borderLineColor = android.graphics.Color.TRANSPARENT
            borderCornerColor = android.graphics.Color.WHITE
            borderCornerThickness = with(density) { 3.2.dp.toPx() }
            borderCornerLength = with(density) { 16.dp.toPx() }
            borderCornerOffset = with(density) { 1.6.dp.toPx() }
            // 浮球截图通常是浅色页面，参考图框外压暗到约 29% 亮度；相机照片沿用较浅遮罩。
            backgroundColor = if (floating) PhotoTokens.CROP_MASK_SCREEN else PhotoTokens.CROP_MASK
            showProgressBar = false
        })
    } }
    var loaded by remember(source) { mutableStateOf(false) }
    var saving by remember(source) { mutableStateOf(false) }
    var imageWidth by remember(source) { mutableIntStateOf(3) }
    var imageHeight by remember(source) { mutableIntStateOf(4) }
    // wholeImageRect 是未按 EXIF 旋转的原图尺寸，显示方向由 rotatedDegrees（EXIF + 用户旋转）决定；
    // 只按 wholeImageRect 算比例会把竖拍照片放进横向 4:3 盒子而缩成窄条。
    var degrees by remember(source) { mutableIntStateOf(0) }
    // 用户旋转次数单独保存，仅用于进程重建后重放；比例与初始框一律读取裁剪库的实际角度。
    var turns by rememberSaveable(source) { mutableIntStateOf(0) }
    var initialRectApplied by remember(source) { mutableStateOf(false) }
    var output by remember(source) { mutableStateOf<File?>(null) }
    DisposableEffect(view) {
        view.setOnSetImageUriCompleteListener { cropView, _, failure ->
            if (failure != null) { KiyoriLogger.e("PhotoCrop", "载入图片失败", failure); latestError("无法读取这张图片，请重新取图"); return@setOnSetImageUriCompleteListener }
            cropView.wholeImageRect?.let { rect -> if (rect.width() > 0 && rect.height() > 0) { imageWidth = rect.width(); imageHeight = rect.height() } }
            repeat(turns) { cropView.rotateImage(90) }
            degrees = cropView.rotatedDegrees
            loaded = true
        }
        view.setOnCropImageCompleteListener { _, result ->
            saving = false
            val uri = result.uriContent
            if (result.isSuccessful && uri != null) { output = null; latestCropped(uri) }
            else {
                output?.delete(); output = null
                result.error?.let { KiyoriLogger.e("PhotoCrop", "图片裁剪失败", it) }
                latestError("裁剪失败，请调整范围或重新取图")
            }
        }
        view.setImageUriAsync(source)
        onDispose {
            view.setOnSetImageUriCompleteListener(null); view.setOnCropImageCompleteListener(null)
            view.setImageBitmap(null)
            // 失去宿主后不再发布结果；未完成的输出文件立即删除。
            if (saving) output?.delete()
        }
    }
    // 视图按图片比例重新布局后再设置初始框，否则会被首帧布局覆盖。框按显示方向的比例给出，
    // 再换算到裁剪库使用的未旋转坐标；用户旋转过的图片保留裁剪库默认框。
    LaunchedEffect(loaded) {
        if (!loaded || initialRectApplied || turns != 0) return@LaunchedEffect
        withFrameNanos { }; withFrameNanos { }
        try {
            view.wholeImageRect?.let { whole ->
                val display = if (floating) PHOTO_SCREEN_INITIAL_CROP else PHOTO_CAMERA_INITIAL_CROP
                val rect = photoCropRectForDisplay(whole.width(), whole.height(), view.rotatedDegrees, display)
                view.cropRect = Rect(rect[0], rect[1], rect[2], rect[3])
            }
        } catch (failure: Exception) { KiyoriLogger.w("PhotoCrop", "无法设置初始框选区", failure) }
        initialRectApplied = true
    }
    val ratio = photoDisplayAspectRatio(imageWidth, imageHeight, degrees).coerceIn(.2f, 5f)
    fun rotate() { if (loaded && !saving) { view.rotateImage(90); turns = (turns + 1) % 4; degrees = view.rotatedDegrees } }
    fun confirm() {
        if (!loaded || saving) return
        var file: File? = null
        try {
            saving = true
            file = File.createTempFile("photo_crop_", ".jpg", context.cacheDir)
            output = file
            val target = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            view.croppedImageAsync(Bitmap.CompressFormat.JPEG, PHOTO_CROP_QUALITY, PHOTO_CROP_MAX_SIDE, PHOTO_CROP_MAX_SIDE,
                CropImageView.RequestSizeOptions.RESIZE_INSIDE, target)
        } catch (failure: Exception) {
            file?.delete(); output = null; saving = false
            KiyoriLogger.e("PhotoCrop", "无法保存裁剪", failure); latestError("无法保存图片，请检查可用空间")
        }
    }
    if (floating) PhotoImmersiveStatusBar()
    val hint = "每次只框一道题，效果更好哦"
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val width = maxWidth
        val scale = width / PhotoTokens.REFERENCE_WIDTH
        if (floating) {
            // 参考图：图片区 y 56dp 至距底 158dp；按比例等比缩放后水平居中（竖屏截图约占宽度 74%）。
            val regionTop = 56.dp
            val regionHeight = (maxHeight - regionTop - 158.dp).coerceAtLeast(120.dp)
            val fitWidth = minOf(width, regionHeight * ratio)
            val fitHeight = fitWidth / ratio
            Box(Modifier.align(Alignment.TopCenter).padding(top = regionTop + (regionHeight - fitHeight) / 2).size(fitWidth, fitHeight),
                contentAlignment = Alignment.Center) {
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                if (!loaded || saving) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                Text(hint, Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp), style = PhotoHintStyle, maxLines = 1)
            }
            val buttonY = maxHeight - 86.7.dp
            Text("返回", Modifier.centerAt(scale * 80f, buttonY).plainClick("返回原应用", onClick = onBack).padding(12.dp), color = Color.White, fontSize = 15.sp)
            PhotoConfirmButton(Modifier.centerAt(width / 2, buttonY), 70.dp, loaded, saving, ::confirm)
            Text("旋转", Modifier.centerAt(scale * 304f, buttonY).plainClick("顺时针旋转90度", onClick = ::rotate).padding(12.dp), color = Color.White, fontSize = 15.sp)
            Row(Modifier.align(Alignment.TopEnd).padding(top = 107.6.dp, end = 21.dp).size(94.5.dp, 30.dp)
                .background(Color.Black, RoundedCornerShape(10.dp)).border(1.dp, Color(0xFF666666), RoundedCornerShape(10.dp))
                .plainClick("关闭悬浮窗", onClick = onCloseFloating), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(9.dp))
                PhotoGlyphIcon(PhotoGlyph.POWER, Modifier.size(14.dp), strokeWidth = 1.6.dp)
                Spacer(Modifier.width(5.dp))
                Text("关闭悬浮窗", color = Color.White, fontSize = 13.sp, maxLines = 1)
            }
        } else Column(Modifier.fillMaxSize()) {
            // 参考图：图片顶 103dp（含状态栏），满宽 3:4；其下 172dp 操作区，提示 58.5dp、按钮 137dp。
            Spacer(Modifier.statusBarsPadding().height(63.2.dp))
            Box(Modifier.fillMaxWidth().weight(1f, fill = false).aspectRatio(ratio), contentAlignment = Alignment.Center) {
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                if (!loaded || saving) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
            }
            Box(Modifier.fillMaxWidth().height(172.dp)) {
                Text(hint, Modifier.centerAt(width / 2, 58.5.dp), style = PhotoHintStyle)
                PhotoCropSideButton(PhotoGlyph.UNDO, backLabel, Modifier.centerAt(scale * 71.5f, 137.dp), onBack)
                PhotoConfirmButton(Modifier.centerAt(width / 2, 137.dp), 64.dp, loaded, saving, ::confirm)
                PhotoCropSideButton(PhotoGlyph.ROTATE, "旋转", Modifier.centerAt(scale * 312.5f, 137.dp), ::rotate)
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

private val PhotoHintStyle = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)

@Composable
private fun PhotoCropSideButton(glyph: PhotoGlyph, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.size(64.dp).plainClick(label, onClick = onClick)) {
        PhotoGlyphIcon(glyph, Modifier.align(Alignment.Center).padding(bottom = 22.dp).size(24.dp), strokeWidth = 1.8.dp)
        Text(label, Modifier.align(Alignment.Center).padding(top = 30.dp), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

/** 浮球截图框选时隐藏状态栏，离开时恢复。 */
@Composable
private fun PhotoImmersiveStatusBar() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
        onDispose { controller.show(WindowInsetsCompat.Type.statusBars()) }
    }
}
