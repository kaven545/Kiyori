package com.kiyori.feature.camera

import com.kiyori.data.model.PHOTO_AI_HISTORY_GROUP
import com.kiyori.ui.components.KiyoriAlertDialog

import com.kiyori.data.model.PHOTO_QUESTION_HISTORY_GROUP

import com.kiyori.data.model.FLOATING_QUESTION_HISTORY_GROUP

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.design.theme.KiyoriAccentTheme
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.browser.WebSessionDrawerHeader
import com.kiyori.feature.chat.components.part.CustomXmlRenderer
import com.kiyori.feature.chat.components.rememberRevisableTextStream
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.markdown.toCharStream
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.common.markdown.StreamMarkdownRenderer
import com.kiyori.ui.common.markdown.StreamMarkdownRendererState
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect

/**
 * 拍照工作台页面流程：取景 → 框选（拍题 / 浮球截图）→ 答案抽屉；拍照问 AI 为 取景 → 提问页（可选框选）→ 回答抽屉。
 * 页面由 [PhotoWorkbenchActivity] 承载；请求、历史与审计仍由原聊天 owner 执行。
 */
@Composable
internal fun PhotoWorkbenchScreen(vm: PhotoWorkbenchViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val feedback = rememberKiyoriSnackbarFeedback()
    val currentMessages by vm.core.chatHistory.collectAsState()
    val selectedChatId by vm.core.currentChatId.collectAsState()
    // 异步选择历史期间只显示明确绑定的会话，不能短暂露出另一张题图的回答。
    val messages = if (vm.chatId != null && selectedChatId == vm.chatId) currentMessages else emptyList()
    val loading by vm.core.isLoading.collectAsState()
    val serviceError by vm.core.getUiStateDelegate().errorMessage.collectAsState()
    val busy = loading || vm.preparing
    var results by rememberSaveable { mutableStateOf(vm.chatId != null) }
    var history by rememberSaveable { mutableStateOf(false) }
    var overlayExplain by rememberSaveable { mutableStateOf(false) }
    var permissionAsked by rememberSaveable { mutableStateOf(false) }
    var closeConfirm by remember { mutableStateOf(false) }
    var permission by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val camera = rememberPhotoCameraState()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) permission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(vm.source) { if (vm.source != null && vm.cropped == null) results = false }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permission = it }
    // 首次进入自动申请一次；被拒后在预览区给出「去开启」，不反复弹系统框。
    LaunchedEffect(Unit) { if (!permission && !permissionAsked) { permissionAsked = true; permissionLauncher.launch(Manifest.permission.CAMERA) } }
    val album = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { vm.acceptImage(it) } }
    fun launchFloating() {
        try {
            PhotoQuestionFloatingService.start(context)
            feedback.show("搜题球已开启，点击球选择画面")
            onClose()
        } catch (failure: Exception) {
            KiyoriLogger.e("PhotoWorkbench", "无法启动悬浮搜题", failure)
            vm.reportError("无法启动悬浮搜题：${failure.javaClass.simpleName}")
        }
    }
    val overlayPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(context)) launchFloating() else vm.reportError("未开启悬浮窗权限，搜题球尚未启动")
    }
    fun startFloating() { if (busy) return; if (Settings.canDrawOverlays(context)) launchFloating() else overlayExplain = true }
    fun openAppSettings() {
        try { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
        catch (failure: Exception) { KiyoriLogger.w("PhotoWorkbench", "无法打开应用设置", failure); vm.reportError("无法打开系统设置，请手动开启相机权限") }
    }
    fun close() { if (busy) closeConfirm = true else onClose() }
    /** 框选页返回：问 AI 的补充框选回到提问页；浮球回到原应用；其余回到取景。 */
    fun backFromCrop() {
        when {
            vm.cropRequested -> vm.cancelCrop()
            vm.floating -> onClose()
            else -> vm.newImage()
        }
    }
    /** 结果页返回：问 AI 回到取景重拍；拍题尚未发送时回到框选，已发送则回到取景（浮球来源直接返回原应用）。 */
    fun backFromResult() {
        when {
            busy -> closeConfirm = true
            vm.tool == PhotoTool.ASK_AI -> vm.newImage()
            vm.chatId == null && vm.source != null -> vm.recrop()
            vm.floating -> onClose()
            else -> vm.newImage()
        }
    }
    val source = vm.source
    val cropping = source != null && (vm.cropped == null || vm.cropRequested)
    val showingResult = !cropping && (vm.cropped != null || vm.chatId != null)
    BackHandler {
        when {
            cropping -> backFromCrop()
            showingResult -> backFromResult()
            else -> close()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            cropping -> PhotoCropScreen(
                source = Uri.parse(source), floating = vm.floating,
                backLabel = if (vm.cropRequested) "返回" else "重拍",
                onBack = ::backFromCrop,
                onCropped = { uri ->
                    vm.acceptCrop(uri)
                    // 拍题确认即用自动识别题型发送，并直接打开答案抽屉；问 AI 回到提问页。
                    if (vm.tool == PhotoTool.QUESTION) { vm.selectKind(QuestionKind.AUTO); vm.send(); results = true }
                },
                onError = vm::reportError,
                onCloseFloating = { PhotoQuestionFloatingService.stop(context); feedback.show("搜题球已关闭") },
            )
            showingResult && vm.tool == PhotoTool.ASK_AI -> PhotoAskPage(
                vm = vm,
                busy = busy,
                onBack = ::backFromResult,
                onShowAnswer = { results = true },
                onUnsupportedTool = { label -> feedback.show("「$label」功能暂未开放") },
            )
            showingResult -> PhotoQuestionResultPage(vm, busy, onBack = ::backFromResult, onClose = ::close, onShowAnswer = { results = true },
                onNext = { if (vm.floating) onClose() else vm.newImage() })
            vm.tool == PhotoTool.COUNT -> com.kiyori.feature.scanner.KiyoriCodeScannerPage(
                session = vm.scannerSession,
                permission = permission,
                permissionAsked = permissionAsked,
                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onOpenSettings = ::openAppSettings,
                onClose = ::close,
                title = { PhotoScannerTitle(::close) },
                modes = {
                    PhotoScannerModes(
                        onToolSelected = { if (!busy) vm.selectTool(it) },
                        onUnavailable = { feedback.show("「$it」功能暂未开放") },
                    )
                },
                onOpenBrowser = { url ->
                    val target = Intent(context, com.ai.assistance.operit.ui.main.MainActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .setData(Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    context.startActivity(target)
                    onClose()
                },
            )
            else -> PhotoCameraScreen(
                tool = vm.tool, onToolSelected = { if (!busy) vm.selectTool(it) }, onClose = ::close,
                onAction = { action ->
                    when (action) {
                        PhotoAction.HISTORY, PhotoAction.CHAT_HISTORY -> if (!busy) history = true
                        PhotoAction.FLOAT_SEARCH -> startFloating()
                        PhotoAction.ALBUM -> if (vm.tool.supported && !busy) album.launch("image/*")
                        PhotoAction.TORCH -> camera.toggleTorch(vm::reportError)
                        PhotoAction.FLIP -> camera.flip(vm::reportError)
                        else -> Unit // 未接入功能：仅还原界面，空点击。
                    }
                },
                onShutter = { if (vm.tool.supported && permission && !busy) camera.capture({ vm.acceptImage(it) }, vm::reportError) },
                capturing = camera.capturing || vm.preparing, torchOn = camera.torch,
            ) {
                if (permission) PhotoCameraPreview(camera, Modifier.fillMaxSize(), vm::reportError)
                else if (permissionAsked) PhotoPermissionPrompt(::openAppSettings)
            }
        }
        (vm.error ?: serviceError)?.takeIf { !results }?.let { message ->
            PhotoErrorBar(message, vm::clearError, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp))
        }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
        )
    }
    if (results) PhotoResultDrawer(vm, messages, busy, onDismiss = { results = false })
    if (history) PhotoHistoryDrawer(vm, onDismiss = { history = false }, onOpen = { id -> vm.openHistory(id); history = false; results = true })
    if (closeConfirm) KiyoriAlertDialog(
        onDismissRequest = { closeConfirm = false },
        title = { Text("停止回答并离开？") },
        text = { Text("已经保存的图片和对话会保留在 AI 历史。") },
        confirmButton = { TextButton(onClick = { vm.cancel(); onClose() }, shape = KiyoriUiShapes.control) { Text("停止并离开") } },
        dismissButton = { TextButton(onClick = { closeConfirm = false }, shape = KiyoriUiShapes.control) { Text("继续查看") } },
    )
    if (overlayExplain) KiyoriAlertDialog(
        onDismissRequest = { overlayExplain = false },
        title = { Text("开启悬浮窗搜题") },
        text = { Text("搜题球需要「显示在其他应用上层」权限。开启后在其他应用里点击搜题球，先选择要截取的应用或全屏，再次点击即可截图框题；截图只在你确认后发送给 AI。") },
        confirmButton = { TextButton(onClick = {
            overlayExplain = false
            try { overlayPermission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }
            catch (failure: Exception) { KiyoriLogger.w("PhotoWorkbench", "无法打开悬浮窗权限设置", failure); vm.reportError("无法打开悬浮窗权限设置") }
        }, shape = KiyoriUiShapes.control) { Text("去开启") } },
        dismissButton = { TextButton(onClick = { overlayExplain = false }, shape = KiyoriUiShapes.control) { Text("取消") } },
    )
}

/** 拍题结果页顶部栏：返回 + 关闭。 */
@Composable
private fun PhotoPageTopBar(onBack: () -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp)) {
        Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp).size(48.dp).plainClick("返回", onClick = onBack), contentAlignment = Alignment.Center) {
            PhotoGlyphIcon(PhotoGlyph.BACK, Modifier.size(18.dp), strokeWidth = 2.dp)
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).size(48.dp).plainClick("关闭", onClick = onClose), contentAlignment = Alignment.Center) {
            PhotoGlyphIcon(PhotoGlyph.CLOSE, Modifier.size(12.dp), strokeWidth = 2.dp)
        }
    }
}

/** 拍题结果页：裁剪图居中，底部「重新框选」「拍下一题」与「查看答案 / 开始解题」。 */
@Composable
private fun PhotoQuestionResultPage(vm: PhotoWorkbenchViewModel, busy: Boolean, onBack: () -> Unit, onClose: () -> Unit, onShowAnswer: () -> Unit, onNext: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        PhotoPageTopBar(onBack, onClose)
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            val image = vm.cropped
            if (image != null) AsyncImage(image, "本次发送给 AI 的裁剪图片", Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
            else Text("已打开拍题记录，点击「查看答案」查看对话", color = Color.White.copy(alpha = .7f), fontSize = 14.sp)
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PhotoPillButton("重新框选", primary = false, modifier = Modifier.weight(1f), enabled = !busy && vm.source != null, onClick = vm::recrop)
            PhotoPillButton(if (vm.floating) "继续搜题" else "拍下一题", primary = false, modifier = Modifier.weight(1f), enabled = !busy, onClick = onNext)
            if (vm.chatId == null && !busy) PhotoPillButton("开始解题", primary = true, modifier = Modifier.weight(1.2f)) { vm.send(); onShowAnswer() }
            else PhotoPillButton("查看答案", primary = true, modifier = Modifier.weight(1.2f), onClick = onShowAnswer)
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

/* ---------------- 拍照问 AI 提问页 ---------------- */

private data class PhotoAskTool(val label: String, val icon: ImageVector, val tint: Color)

/** 参考图中的图片工具行；点击给出暂未开放反馈。 */
private val PHOTO_ASK_TOOLS = listOf(
    PhotoAskTool("找同款", Icons.Outlined.ViewInAr, Color(0xFF4C8DFF)),
    PhotoAskTool("一句话改图", Icons.Outlined.AutoFixHigh, Color(0xFF6E8BFF)),
    PhotoAskTool("去水印", Icons.Outlined.WaterDrop, Color(0xFF4C8DFF)),
    PhotoAskTool("变高清", Icons.Outlined.Hd, Color(0xFF4C8DFF)),
)

private val PhotoAskCapsuleShape = RoundedCornerShape(14.dp)
private val PhotoAskCapsuleColor = Color.Black.copy(alpha = .72f)
private val PhotoAskCapsuleBorder = Color.White.copy(alpha = .16f)

/**
 * 拍照问 AI 提问页（参考图 1440×3104，1dp = 3.75px）：图片顶 123dp 满宽；裁剪入口中心 (352, 94)dp；
 * 图片下部叠加建议问题与工具胶囊（高 36dp，左 16.5dp）；输入框顶 651dp、高 53.6dp、2dp 白描边；
 * 底部「返回」中心 x 74.5dp、确认实心蓝圆直径 63dp，二者中心距输入框底 42–53dp。
 */
@Composable
private fun PhotoAskPage(
    vm: PhotoWorkbenchViewModel,
    busy: Boolean,
    onBack: () -> Unit,
    onShowAnswer: () -> Unit,
    onUnsupportedTool: (String) -> Unit,
) {
    val image = vm.cropped
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    fun sendNow(text: String? = null) {
        if (busy || (image == null && vm.chatId == null)) return
        text?.let { vm.prompt = it }
        vm.send(); onShowAnswer()
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val screenWidth = maxWidth
        val scale = screenWidth / PhotoTokens.REFERENCE_WIDTH
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(Modifier.fillMaxSize().imePadding()) {
            Box(Modifier.fillMaxWidth().height(123.dp)) {
                if (vm.source != null) Box(Modifier.centerAt(scale * 352f, 94.dp).size(44.dp).plainClick("裁剪图片") { if (!busy) vm.requestCrop() },
                    contentAlignment = Alignment.Center) {
                    PhotoGlyphIcon(PhotoGlyph.CROP, Modifier.size(20.dp), strokeWidth = 2.2.dp)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (image != null) AsyncImage(image, "要提问的图片", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alignment = Alignment.TopCenter)
                else Text("已打开图片对话，可继续提问或查看回答", Modifier.align(Alignment.Center), color = Color.White.copy(alpha = .7f), fontSize = 14.sp)
                Column(Modifier.align(Alignment.BottomStart).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.boundChatId != null) Text("图片会发送到原来的 AI 对话，保留上下文", Modifier.padding(start = 16.5.dp),
                        color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
                    if (vm.chatId != null) PhotoAskCapsule(if (busy) "查看回答进度" else "查看回答", Modifier.padding(start = 16.5.dp), onClick = onShowAnswer)
                    if (image != null && !keyboardVisible) {
                        PHOTO_ASK_SUGGESTIONS.forEach { suggestion -> PhotoAskCapsule(suggestion, Modifier.padding(start = 16.5.dp)) { sendNow(suggestion) } }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.5.dp), horizontalArrangement = Arrangement.spacedBy(8.5.dp)) {
                            PHOTO_ASK_TOOLS.forEach { tool ->
                                Row(Modifier.height(36.dp).background(PhotoAskCapsuleColor, PhotoAskCapsuleShape).border(1.dp, PhotoAskCapsuleBorder, PhotoAskCapsuleShape)
                                    .plainClick(tool.label) { onUnsupportedTool(tool.label) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(tool.icon, null, Modifier.size(18.dp), tint = tool.tint)
                                    Spacer(Modifier.width(8.dp))
                                    Text(tool.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.padding(horizontal = 16.5.dp).fillMaxWidth().height(53.6.dp).background(Color(0xFF282828), RoundedCornerShape(26.8.dp))
                .border(2.dp, Color.White, RoundedCornerShape(26.8.dp)).padding(start = 15.5.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                PhotoGlyphIcon(PhotoGlyph.PEN_SPARK, Modifier.size(22.dp), strokeWidth = 1.8.dp)
                Spacer(Modifier.width(11.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (vm.prompt.isEmpty()) Text("点击输入问题，长按说话", color = Color(0xFF9A9A9A), fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    BasicTextField(vm.prompt, { vm.prompt = it }, Modifier.fillMaxWidth().semantics { contentDescription = "输入要问 AI 的问题" },
                        enabled = !busy, maxLines = 2, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(PhotoTokens.Blue))
                }
            }
            // 参考图输入框底到屏幕底 123dp（含手势条）；三键导航更高时整体上移，按钮不压在导航栏上。
            Box(Modifier.fillMaxWidth().height(123.dp + (navBottom - 24.dp).coerceAtLeast(0.dp))) {
                Box(Modifier.centerAt(scale * 74.5f, 54.dp).size(56.dp).plainClick("返回重拍", onClick = onBack)) {
                    PhotoGlyphIcon(PhotoGlyph.UNDO, Modifier.align(Alignment.TopCenter).padding(top = 6.dp).size(22.dp), strokeWidth = 2.dp)
                    Text("返回", Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                val canSend = !busy && (image != null || vm.chatId != null)
                Canvas(Modifier.centerAt(screenWidth / 2, 52.4.dp).size(63.dp).plainClick(if (busy) "正在回答" else "发送问题") { if (canSend) sendNow() }) {
                    drawCircle(if (canSend) PhotoTokens.AskConfirm else PhotoTokens.AskConfirm.copy(alpha = .5f))
                    val w = 22.dp.toPx(); val h = 15.dp.toPx()
                    val origin = Offset(center.x - w / 2, center.y - h / 2)
                    val path = Path().apply { moveTo(origin.x, origin.y + h * .52f); lineTo(origin.x + w * .36f, origin.y + h); lineTo(origin.x + w, origin.y) }
                    drawPath(path, Color.White, style = Stroke(3.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

@Composable
private fun PhotoAskCapsule(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.height(36.dp).background(PhotoAskCapsuleColor, PhotoAskCapsuleShape).border(1.dp, PhotoAskCapsuleBorder, PhotoAskCapsuleShape)
        .plainClick(text, onClick = onClick).padding(start = 14.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.width(10.dp))
        PhotoGlyphIcon(PhotoGlyph.ARROW_RIGHT, Modifier.size(16.dp), strokeWidth = 2.dp)
    }
}

/* ---------------- 抽屉：与浏览器「历史」「下载」同一宿主、标题栏与初始高度 ---------------- */

/**
 * 浏览器历史/下载抽屉的外观：共享三态抽屉（手机竖屏初始 64%，由 resolveKiyoriBottomDrawerPartialFraction 决定）、
 * KiyoriAccentTheme、surface 底色与带图标徽章的 [WebSessionDrawerHeader]。不传自定义高度。
 */
@Composable
private fun PhotoDrawer(
    title: String,
    icon: ImageVector,
    tone: WebSessionBrowserMenuTone,
    onDismiss: () -> Unit,
    countText: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { _ ->
        KiyoriAccentTheme {
            Column(Modifier.fillMaxSize()) {
                WebSessionDrawerHeader(title = title, leadingIcon = icon, tone = tone, countText = countText, keepActionsWithTitle = true, actions = actions)
                content()
            }
        }
    }
}

@Composable
private fun PhotoHistoryDrawer(vm: PhotoWorkbenchViewModel, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val chats by vm.core.chatHistories.collectAsState()
    val records = chats.filter { it.id == vm.boundChatId || it.group in setOf(FLOATING_QUESTION_HISTORY_GROUP, PHOTO_QUESTION_HISTORY_GROUP, PHOTO_AI_HISTORY_GROUP) }.sortedByDescending { it.updatedAt }
    PhotoDrawer("拍照与搜题历史", KiyoriActionIcons.history, WebSessionBrowserMenuTone.HISTORY, onDismiss, countText = if (records.isEmpty()) null else "${records.size} 条") {
        if (records.isEmpty()) KiyoriStateMessage(
            title = "还没有记录",
            description = "确认发送图片后，对话会保存在这里和 AI 对话历史中。",
            icon = KiyoriActionIcons.history,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        )
        else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(records, key = { it.id }) { record ->
                Surface(onClick = { onOpen(record.id) }, shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val tone = when (record.group) { FLOATING_QUESTION_HISTORY_GROUP -> KiyoriSemanticTone.CYAN; PHOTO_QUESTION_HISTORY_GROUP -> KiyoriSemanticTone.BLUE; else -> KiyoriSemanticTone.PURPLE }
                        val colors = tone.resolveColors()
                        Box(Modifier.size(36.dp).background(colors.container, KiyoriUiShapes.control), contentAlignment = Alignment.Center) {
                            Icon(if (record.group == PHOTO_AI_HISTORY_GROUP || record.id == vm.boundChatId) Icons.Outlined.AutoAwesome else Icons.AutoMirrored.Outlined.FactCheck, null, Modifier.size(18.dp), tint = colors.icon)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(record.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                            Text("${record.group ?: "AI 对话"} · ${record.updatedAt.toLocalDate()} ${record.updatedAt.toLocalTime().withNano(0)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private fun visiblePhotoText(text: String): String = ChatUtils.removeThinkingContent(text)
    .replace(ChatMarkupRegex.metaTag, "").replace(ChatMarkupRegex.statusTag, "")
    .replace(ChatMarkupRegex.statusSelfClosingTag, "").trim()

@Suppress("DEPRECATION")
@Composable
private fun PhotoResultDrawer(vm: PhotoWorkbenchViewModel, messages: List<ChatMessage>, busy: Boolean, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val processing by vm.core.inputProcessingStateByChatId.collectAsState()
    val serviceError by vm.core.getUiStateDelegate().errorMessage.collectAsState()
    val latestUserTimestamp = messages.lastOrNull { it.sender == "user" }?.timestamp ?: Long.MIN_VALUE
    val last = messages.lastOrNull { it.sender == "ai" && it.timestamp > latestUserTimestamp }
    // 与聊天气泡相同：回滚感知的流 + 增量渲染。不能把累积字符串反复交给静态渲染器，
    // 后者以 content 为 key 新建状态并异步重解析全文，每来一段就清空重画，表现为持续闪烁。
    val stream = rememberRevisableTextStream(last?.contentStream)
    val rendererState = remember(last?.timestamp) { StreamMarkdownRendererState() }
    val xmlRenderer = remember { CustomXmlRenderer(showThinkingProcess = false, showStatusTags = false, enableDialogs = false) }
    val raw = last?.content.orEmpty()
    val streaming = stream != null && (busy || raw.isBlank())
    val text = visiblePhotoText(raw)
    val terminal by produceState<ConversationAuditEventEntity?>(null, vm.chatId, last?.timestamp, last?.selectedVariantIndex) {
        value = null
        val id = vm.chatId
        if (id != null && last != null) try {
            vm.audit.observeMessageTerminal(id, last.timestamp, last.selectedVariantIndex).collect { value = it }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { KiyoriLogger.e("PhotoResult", "读取回合完成状态失败", failure); vm.reportError("无法读取这条回答的完成状态，可以按原文查看") }
    }
    val terminalNotice = if (!busy && last != null) photoTerminalNotice(terminal?.terminalState) else null
    val parsed = remember(text, busy, streaming, terminalNotice, vm.tool) {
        if (vm.tool == PhotoTool.QUESTION && !busy && !streaming && terminalNotice == null) parsePhotoAnswer(text) else null
    }
    var copied by remember(text) { mutableStateOf<String?>(null) }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val failure = vm.error ?: serviceError ?: (processing[vm.chatId] as? InputProcessingState.Error)?.message
    val scroll = rememberScrollState()
    // 生成中贴底跟随；用户上滑阅读时不再抢滚动位置。
    var lastMax by remember { mutableIntStateOf(0) }
    val followSlack = with(LocalDensity.current) { 48.dp.roundToPx() }
    LaunchedEffect(scroll.maxValue) {
        if (streaming && scroll.value >= lastMax - followSlack) scroll.scrollTo(scroll.maxValue)
        lastMax = scroll.maxValue
    }
    val question = vm.tool == PhotoTool.QUESTION
    PhotoDrawer(if (question) "答案与解析" else "图片对话", if (question) Icons.AutoMirrored.Outlined.FactCheck else Icons.Outlined.AutoAwesome,
        WebSessionBrowserMenuTone.AI_DIALOGUE, onDismiss) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (busy && raw.isBlank()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(if (vm.preparing) "正在准备图片与对话…" else when (val state = processing[vm.chatId]) {
                    is InputProcessingState.Connecting -> "正在连接 AI…"; is InputProcessingState.Receiving -> "正在生成回答…"; is InputProcessingState.Error -> state.message; else -> "正在识别图片、思考与解答…"
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }); if (!busy) TextButton(onClick = { vm.send() }, shape = KiyoriUiShapes.control) { Text("重试本次问题") } }
            if (failure == null) terminalNotice?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            if (text.isBlank() && !busy && !streaming && failure == null) Text("尚未收到 AI 回答。可以关闭抽屉检查图片与问题后发送。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Crossfade(
                targetState = parsed,
                animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
                label = "photo-answer-layout",
            ) { answer ->
                if (answer != null) PhotoStructuredAnswer(answer, onCopyAnswer = { clipboard.setText(AnnotatedString(answer.answer)); copied = "答案已复制" })
                else if (last != null && (streaming || raw.isNotBlank())) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!busy && question && raw.isNotBlank()) Text(if (terminalNotice != null) "AI 已保存原文" else "AI 原文 · 本次回答未按题型分区",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    key(last.timestamp) {
                        if (streaming) {
                            val charStream = remember(stream) { stream.toCharStream() }
                            StreamMarkdownRenderer(markdownStream = charStream, textColor = MaterialTheme.colorScheme.onSurface,
                                backgroundColor = MaterialTheme.colorScheme.surface, xmlRenderer = xmlRenderer, state = rendererState, enableDialogs = false)
                        } else {
                            // 与流共用同一渲染状态：内容一致时直接复用已解析节点，完成瞬间不重排。
                            StreamMarkdownRenderer(content = raw, textColor = MaterialTheme.colorScheme.onSurface,
                                backgroundColor = MaterialTheme.colorScheme.surface, xmlRenderer = xmlRenderer, state = rendererState, enableDialogs = false)
                        }
                    }
                }
            }
            if (messages.count { it.sender == "ai" } > 1) {
                HorizontalDivider(); Text("最近对话 · 完整记录见 AI 历史", style = MaterialTheme.typography.titleSmall)
                messages.filter { it.contentStream == null }.dropLastWhile { it.timestamp == last?.timestamp }.takeLast(6).forEach { message ->
                    if (message.sender == "ai") { Text("AI", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary); PhotoMarkdown(visiblePhotoText(message.content)) }
                    else if (message.sender == "user") {
                        Text("我的问题（节选）", style = MaterialTheme.typography.labelLarge)
                        val rawUser = message.content.substringBefore("<attachment").substringBefore("<link")
                        val summary = if (rawUser.startsWith("请仔细阅读这张图片，只解答框选的题目")) "图片拍题\n补充要求：${rawUser.substringAfterLast("用户补充：", "无").trim()}"
                            else if (rawUser.startsWith("请根据图片回答下面的问题")) rawUser.substringAfter("\n\n", rawUser) else rawUser
                        Text(summary.take(280), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (!busy && text.isNotBlank()) Text("AI 回答仅供参考，请核对题目识别、计算和结论。对话记录可在 AI 历史中查看。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (busy) OutlinedButton(onClick = vm::cancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = KiyoriUiShapes.control) { Text("停止回答") }
            else {
                if (!keyboardVisible) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (question) OutlinedButton(onClick = { parsed?.let { clipboard.setText(AnnotatedString(it.answer)); copied = "答案已复制" } }, enabled = parsed != null && failure == null, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = KiyoriUiShapes.control) { Text("复制答案") }
                    Button(onClick = { clipboard.setText(AnnotatedString(text)); copied = "回答内容已复制" }, enabled = text.isNotBlank(), modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = KiyoriUiShapes.control) { Text(if (failure != null || terminalNotice != null) "复制已收到内容" else "复制完整回答") }
                }
                copied?.let { Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(vm.followUpDraft, { vm.followUpDraft = it }, modifier = Modifier.weight(1f), placeholder = { Text("继续追问") }, maxLines = 3, shape = RoundedCornerShape(24.dp))
                    FilledIconButton(onClick = { vm.send(vm.followUpDraft) }, enabled = vm.followUpDraft.isNotBlank() && vm.chatId != null, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Send, "发送追问") }
                }
            }
        }
    }
}

/* ---------------- 拍题分区排版 ---------------- */

@Composable
private fun PhotoSectionTitle(text: String, icon: ImageVector? = null, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.semantics { heading() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = tint)
    }
}

/** 选项字母圆标：本题答案为实心绿色，其余为中性描边。 */
@Composable
private fun PhotoOptionLetter(label: String, highlighted: Boolean, tone: KiyoriSemanticTone = KiyoriSemanticTone.GREEN, size: Dp = 28.dp) {
    val colors = tone.resolveColors()
    val highlightedInk = if (colors.icon.luminance() > 0.5f) Color.Black else Color.White
    Box(Modifier.size(size).then(if (highlighted) Modifier.background(colors.icon, CircleShape) else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)),
        contentAlignment = Alignment.Center) {
        Text(label, color = if (highlighted) highlightedInk else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * 题型徽章 → 题干 → 选项卡片（答案项绿色加对勾）→ 答案块 → 逐项解析（字母、对错标签、理由）→ 解析 →
 * 知识点 / 易错点 / 记忆技巧分卡片；旧版「要点」以单卡片继续显示。
 */
@Composable
private fun PhotoStructuredAnswer(answer: PhotoAnswer, onCopyAnswer: () -> Unit) {
    val options = remember(answer.options) { parsePhotoOptions(answer.options) }
    val selected = remember(answer.answer) { photoSelectedOptions(answer.answer) }
    val verdicts = remember(answer.optionAnalysis) { parsePhotoOptionVerdicts(answer.optionAnalysis) }
    val green = KiyoriSemanticTone.GREEN.resolveColors()
    val red = KiyoriSemanticTone.RED.resolveColors()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (answer.kind.isNotBlank()) {
            val blue = KiyoriSemanticTone.BLUE.resolveColors()
            Text(answer.kind, Modifier.background(blue.container, KiyoriUiShapes.small).padding(horizontal = 10.dp, vertical = 4.dp),
                color = blue.content, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        if (answer.question.isNotBlank()) MarkdownTextComposable(answer.question, MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth(), fontSize = 16.sp)
        if (answer.options.isNotBlank()) {
            if (options.isEmpty()) PhotoMarkdown(answer.options)
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    val correct = option.label in selected
                    Surface(shape = KiyoriUiShapes.card, color = if (correct) green.container else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = if (correct) BorderStroke(1.dp, green.icon.copy(alpha = .6f)) else null,
                        modifier = Modifier.semantics(mergeDescendants = true) { if (correct) contentDescription = "选项${option.label}，本题答案" }) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                            PhotoOptionLetter(option.label, correct)
                            Box(Modifier.weight(1f).padding(top = 3.dp)) { PhotoMarkdown(option.text) }
                            if (correct) Icon(Icons.Outlined.CheckCircle, null, Modifier.padding(top = 2.dp).size(22.dp), tint = green.icon)
                        }
                    }
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = KiyoriUiShapes.card) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(when { answer.kind.contains("填空") -> "逐空答案"; answer.kind.contains("名词") -> "定义与条件"; options.isNotEmpty() || answer.kind.contains("选") -> "正确答案"; else -> "参考答案" },
                        Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    IconButton(onClick = onCopyAnswer) { Icon(Icons.Outlined.ContentCopy, "复制答案", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                }
                val blanks = remember(answer.answer, answer.kind) { if (answer.kind.contains("填空")) parsePhotoBlanks(answer.answer) else emptyList() }
                Box(Modifier.padding(end = 10.dp)) {
                    if (blanks.isEmpty()) MarkdownTextComposable(answer.answer, MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 17.sp)
                    else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        blanks.forEachIndexed { index, blank ->
                            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .15f))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("第${blank.number}空", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                MarkdownTextComposable(blank.text, MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        if (answer.optionAnalysis.isNotBlank()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PhotoSectionTitle("逐项解析", Icons.Outlined.Checklist)
            if (verdicts.isEmpty()) PhotoMarkdown(answer.optionAnalysis)
            else verdicts.forEach { verdict ->
                val isAnswer = verdict.label in selected
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, KiyoriUiShapes.card).padding(12.dp)
                    .semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                    PhotoOptionLetter(verdict.label, isAnswer, size = 26.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            verdict.correct?.let { correct ->
                                val colors = if (correct) green else red
                                Text(if (correct) "表述正确" else "表述错误", Modifier.background(colors.container, KiyoriUiShapes.small).padding(horizontal = 6.dp, vertical = 1.dp),
                                    color = colors.content, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                            if (isAnswer) Text("本题答案", color = green.content, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                        if (verdict.reason.isNotBlank()) PhotoMarkdown(verdict.reason)
                    }
                }
            }
        }
        if (answer.analysis.isNotBlank()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PhotoSectionTitle(if (answer.optionAnalysis.isNotBlank()) "解题思路" else "解析", Icons.Outlined.Route)
            PhotoMarkdown(answer.analysis)
        }
        PhotoNoteCard("知识点", answer.knowledge, Icons.Outlined.Lightbulb, KiyoriSemanticTone.BLUE)
        PhotoNoteCard("易错点", answer.pitfalls, Icons.Outlined.ReportProblem, KiyoriSemanticTone.ORANGE)
        PhotoNoteCard("记忆技巧", answer.memory, Icons.Outlined.Psychology, KiyoriSemanticTone.PURPLE)
        PhotoNoteCard("知识点与易错处", answer.takeaway, Icons.Outlined.Lightbulb, KiyoriSemanticTone.BLUE)
    }
}

@Composable
private fun PhotoNoteCard(title: String, body: String, icon: ImageVector, tone: KiyoriSemanticTone) {
    if (body.isBlank()) return
    val colors = tone.resolveColors()
    Surface(shape = KiyoriUiShapes.card, color = colors.container) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PhotoSectionTitle(title, icon, colors.content)
            PhotoMarkdown(body, color = colors.content)
        }
    }
}

@Composable
private fun PhotoMarkdown(text: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    MarkdownTextComposable(text, color, modifier = Modifier.fillMaxWidth())
}
