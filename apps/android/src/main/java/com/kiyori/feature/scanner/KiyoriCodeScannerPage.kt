package com.kiyori.feature.scanner

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.TorchState
import androidx.camera.core.ZoomState
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.browser.browser.WebSessionHistoryStore
import com.kiyori.runtime.browser.browser.WebSessionSearchEngine
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun KiyoriCodeScannerPage(onBack: () -> Unit, onOpenBrowser: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val feedback = rememberKiyoriSnackbarFeedback()
    val historyStore = remember(context) { WebSessionHistoryStore.getInstance(context) }
    val searchEngine by historyStore.searchEngineFlow.collectAsState(initial = WebSessionSearchEngine.DEFAULT)
    fun hasCameraPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var permission by remember { mutableStateOf(hasCameraPermission()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var result by rememberSaveable(stateSaver = listSaver<CodeScannerResult?, String>(
        save = { it?.let { value -> listOf(value.text, value.format) }.orEmpty() },
        restore = { if (it.size == 2) CodeScannerResult(it[0], it[1]) else null },
    )) { mutableStateOf(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var imageBusy by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    var linearZoom by remember { mutableFloatStateOf(0f) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var controlError by remember { mutableStateOf<String?>(null) }
    var zoomRequest by remember { mutableLongStateOf(0L) }
    var zoomDragging by remember { mutableStateOf(false) }
    var zoomPreview by remember { mutableFloatStateOf(0f) }
    val latestScanning by rememberUpdatedState(permission && resumed && result == null && !imageBusy && error == null)
    fun observeZoom(current: Camera, future: com.google.common.util.concurrent.ListenableFuture<Void>) {
        val request = ++zoomRequest
        future.addListener({
            if (camera === current && latestScanning && request == zoomRequest) {
                try { future.get(); controlError = null }
                catch (failure: Exception) {
                    if (!scannerControlWasCancelled(failure)) {
                        KiyoriLogger.e("CodeScanner", "缩放失败：${(failure.cause ?: failure).javaClass.simpleName}")
                        controlError = "无法调整缩放，请重试"
                    }
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }
    fun scanAgain() { result = null; error = null; controlError = null; attempt++ }
    BackHandler(enabled = result != null) { scanAgain() }
    val preview = remember(context) { PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FILL_CENTER
        contentDescription = "扫码相机预览，轻点对焦，双指缩放"
    } }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permission = granted; denied = !granted; error = null
    }
    fun accept(value: CodeScannerResult) {
        if (result == null) { result = value; error = null; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    }
    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) imageBusy = false else scope.launch {
            // 选择器期间 Activity 可能重建；收到结果时重新占用识别会话，避免相机抢先发布。
            imageBusy = true
            try {
                val decoded = withContext(Dispatchers.IO) { decodeScannerImage(context, uri) }
                if (decoded == null) error = "图片中未识别到二维码或条形码，请选择更清晰的图片"
                else accept(decoded)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                KiyoriLogger.e("CodeScanner", "相册识别失败：${failure.javaClass.simpleName}")
                error = "无法读取这张图片，请重新选择"
            } finally { imageBusy = false }
        }
    }
    fun pickImage() {
        error = null
        imageBusy = true
        try { imageLauncher.launch("image/*") }
        catch (failure: Exception) {
            imageBusy = false
            KiyoriLogger.e("CodeScanner", "无法启动图片选择器：${failure.javaClass.simpleName}")
            error = "无法打开图片选择器，请检查系统相册是否可用"
        }
    }
    DisposableEffect(owner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) { permission = hasCameraPermission(); resumed = true }
            if (event == Lifecycle.Event.ON_PAUSE) resumed = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(camera, owner) {
        controlError = null
        zoomRequest++
        zoomDragging = false
        val info = camera?.cameraInfo
        val torchObserver = Observer<Int> { torch = it == TorchState.ON }
        val zoomObserver = Observer<ZoomState> {
            linearZoom = it.linearZoom
            minZoom = it.minZoomRatio
            maxZoom = it.maxZoomRatio
            zoomRatio = it.zoomRatio
        }
        info?.torchState?.observe(owner, torchObserver)
        info?.zoomState?.observe(owner, zoomObserver)
        onDispose {
            info?.torchState?.removeObserver(torchObserver)
            info?.zoomState?.removeObserver(zoomObserver)
            torch = false; linearZoom = 0f; minZoom = 1f; maxZoom = 1f; zoomRatio = 1f
        }
    }
    LaunchedEffect(Unit) { if (!permission && result == null) permissionLauncher.launch(Manifest.permission.CAMERA) }
    val scanning = permission && resumed && result == null && !imageBusy && error == null
    if (scanning) key(attempt) {
        CodeScannerCamera(context, preview, owner, onCamera = { camera = it },
            onZoom = { current, ratio -> observeZoom(current, current.cameraControl.setZoomRatio(ratio)) },
            onResult = { if (!imageBusy && result == null) accept(it) }, onError = { error = it })
    }
    // 与全屏浏览器相同：页面背景延伸到物理边缘，顶栏和底部按钮留在系统安全区内。
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (result != null) scanAgain() else onBack() }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, if (result != null) "返回扫描" else "返回")
            }
            Text(
                if (result == null) "扫一扫" else "扫码结果",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (result != null) TextButton(
                onClick = ::scanAgain,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = KiyoriUiShapes.control,
            ) { Text("重新扫描") }
        }
        val recognized = result
        if (recognized != null) {
            val url = scannerWebUrl(recognized.text)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Icon(if (url != null) Icons.Outlined.Language else Icons.Outlined.QrCode2, null, Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
                Text(if (url != null) "网页链接" else "识别内容", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                Text(recognized.format, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer { Text(recognized.text, style = MaterialTheme.typography.bodyLarge) }
                Text(if (url != null) "打开前请核对网址。" else "可以复制内容，或使用当前搜索引擎搜索。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                // 结果与操作属于同一滚动面；横屏或大字体不能把正文挤出视口。
                Button(
                    onClick = { onOpenBrowser(url ?: searchEngine.buildSearchUrl(recognized.text)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Text(if (url != null) "在浏览器中打开" else "在浏览器中搜索")
                }
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("扫码结果", recognized.text))
                        feedback.show("已复制识别内容")
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                ) { Text("复制内容") }
            }
        } else {
            Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                if (permission && error == null && !imageBusy) AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
                if (scanning) {
                    ScannerViewfinder(Modifier.fillMaxSize())
                } else Column(Modifier.align(Alignment.Center).padding(24.dp).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (imageBusy) {
                        CircularProgressIndicator(color = Color.White)
                        Text("正在识别图片…", color = Color.White)
                    } else if (error != null) {
                        Text(error.orEmpty(), color = Color.White, textAlign = TextAlign.Center)
                        Button(
                            onClick = {
                                error = null
                                if (permission) attempt++ else pickImage()
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                        ) { Text(if (permission) "重试扫描" else "重新选择图片") }
                    } else if (!permission) {
                        Icon(Icons.Outlined.CameraAlt, null, Modifier.size(48.dp), tint = Color.White)
                        Text("需要相机权限才能实时扫码\n也可从相册选择图片识别", color = Color.White, textAlign = TextAlign.Center)
                        val activity = context.scannerActivity()
                        val permanentlyDenied = denied && activity != null &&
                            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
                        Button(
                            onClick = {
                                if (permanentlyDenied) {
                                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                                } else permissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = KiyoriUiShapes.control,
                        ) { Text(if (permanentlyDenied) "前往系统设置" else "允许相机权限") }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                controlError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (camera != null && maxZoom > 1f) {
                    val displayZoom = if (zoomDragging) minZoom + (maxZoom - minZoom) * zoomPreview else zoomRatio
                    val formattedZoom = String.format(Locale.US, "%.1fx", displayZoom.coerceAtLeast(minZoom))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.ZoomIn, null, Modifier.size(20.dp))
                        com.kiyori.ui.components.KiyoriSlider(
                            value = if (zoomDragging) zoomPreview else linearZoom,
                            onValueChange = { value ->
                                val current = camera ?: return@KiyoriSlider
                                zoomDragging = true
                                zoomPreview = value
                                observeZoom(current, current.cameraControl.setLinearZoom(value.coerceIn(0f, 1f)))
                            },
                            modifier = Modifier.weight(1f).semantics { contentDescription = "缩放倍率 $formattedZoom" },
                            enabled = scanning,
                            onValueChangeFinished = { zoomDragging = false },
                        )
                        Text(
                            formattedZoom,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.widthIn(min = 40.dp),
                            textAlign = TextAlign.End,
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = {
                            val current = camera ?: return@OutlinedButton
                            val future = current.cameraControl.enableTorch(!torch)
                            future.addListener({
                                if (camera === current && result == null) {
                                    try { future.get(); controlError = null }
                                    catch (_: Exception) { controlError = "无法切换手电筒，请重试" }
                                }
                            }, ContextCompat.getMainExecutor(context))
                        },
                        enabled = scanning && camera?.cameraInfo?.hasFlashUnit() == true,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(if (torch) Icons.Outlined.FlashlightOff else Icons.Outlined.FlashlightOn, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp)); Text(if (torch) "关闭灯光" else if (camera?.cameraInfo?.hasFlashUnit() == false) "无闪光灯" else "手电筒")
                    }
                    OutlinedButton(
                        onClick = ::pickImage,
                        enabled = !imageBusy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("相册")
                    }
                }
                Text(if (scanning) "将二维码或条形码置于框内 · 轻点对焦 · 双指缩放" else "本地识别二维码和条形码", Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    SnackbarHost(
        hostState = feedback.hostState,
        modifier = Modifier.align(Alignment.BottomCenter),
    )
    }
}

/** 相机画面明暗未知，取景遮罩和标记使用固定黑白对比；页面控件继续消费应用主题。 */
@Composable
private fun ScannerViewfinder(modifier: Modifier) {
    Canvas(modifier) {
        val side = minOf(size.width, size.height) * 0.72f
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f
        val right = left + side
        val bottom = top + side
        val path = Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(0f, 0f, size.width, size.height)); addRect(Rect(left, top, right, bottom)) }
        drawPath(path, Color.Black.copy(alpha = 0.58f))
        val arm = 24.dp.toPx()
        val stroke = 3.dp.toPx()
        listOf(Offset(left, top) to Offset(1f, 1f), Offset(right, top) to Offset(-1f, 1f),
            Offset(left, bottom) to Offset(1f, -1f), Offset(right, bottom) to Offset(-1f, -1f)).forEach { (corner, direction) ->
            drawLine(Color.White, corner, corner + Offset(arm * direction.x, 0f), stroke)
            drawLine(Color.White, corner, corner + Offset(0f, arm * direction.y), stroke)
        }
    }
}

private tailrec fun Context.scannerActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.scannerActivity()
    else -> null
}
