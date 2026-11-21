package com.kiyori.feature.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.AppLogger
import com.kiyori.feature.chat.components.rememberRevisableTextStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect

private val PHOTO_ASK_SUGGESTIONS = listOf("详细描述这张图", "解释图中的内容", "帮我分析这个问题", "图中有哪些文字")

/**
 * 拍照工作台页面流程：取景 → 框选 → 拍题结果页 / 问 AI 输入页。
 * 页面由 [PhotoWorkbenchActivity] 承载；请求、历史与审计仍由原聊天 owner 执行。
 */
@Composable
internal fun PhotoWorkbenchScreen(vm: PhotoWorkbenchViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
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
            Toast.makeText(context, "搜题球已开启，点击球选择画面", Toast.LENGTH_SHORT).show()
            onClose()
        } catch (failure: Exception) {
            AppLogger.e("PhotoWorkbench", "无法启动悬浮搜题", failure)
            vm.reportError("无法启动悬浮搜题：${failure.javaClass.simpleName}")
        }
    }
    val overlayPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(context)) launchFloating() else vm.reportError("未开启悬浮窗权限，搜题球尚未启动")
    }
    fun startFloating() { if (busy) return; if (Settings.canDrawOverlays(context)) launchFloating() else overlayExplain = true }
    fun openAppSettings() {
        try { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
        catch (failure: Exception) { AppLogger.w("PhotoWorkbench", "无法打开应用设置", failure); vm.reportError("无法打开系统设置，请手动开启相机权限") }
    }
    fun close() { if (busy) closeConfirm = true else onClose() }
    /** 结果页返回：尚未发送时回到框选，已发送则回到取景（浮球来源直接返回原应用）。 */
    fun backFromResult() {
        when {
            busy -> closeConfirm = true
            vm.chatId == null && vm.source != null -> vm.recrop()
            vm.floating -> onClose()
            else -> vm.newImage()
        }
    }
    val cropping = vm.source != null && vm.cropped == null
    val showingResult = !cropping && (vm.cropped != null || vm.chatId != null)
    BackHandler {
        when {
            cropping -> if (vm.floating) onClose() else vm.newImage()
            showingResult -> backFromResult()
            else -> close()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            cropping -> PhotoCropScreen(
                source = Uri.parse(vm.source), floating = vm.floating,
                onBack = { if (vm.floating) onClose() else vm.newImage() },
                onCropped = { uri ->
                    vm.acceptCrop(uri)
                    // 拍题确认即用自动识别题型发送，并直接打开答案抽屉。
                    if (vm.tool == PhotoTool.QUESTION) { vm.selectKind(QuestionKind.AUTO); vm.send(); results = true }
                },
                onError = vm::reportError,
                onCloseFloating = { PhotoQuestionFloatingService.stop(context); Toast.makeText(context, "搜题球已关闭", Toast.LENGTH_SHORT).show() },
            )
            showingResult && vm.tool == PhotoTool.ASK_AI -> PhotoAskPage(vm, busy, onBack = ::backFromResult, onClose = ::close, onShowAnswer = { results = true })
            showingResult -> PhotoQuestionResultPage(vm, busy, onBack = ::backFromResult, onClose = ::close, onShowAnswer = { results = true },
                onNext = { if (vm.floating) onClose() else vm.newImage() })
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
    }
    if (results) PhotoResultDrawer(vm, messages, busy, onDismiss = { results = false })
    if (history) PhotoHistoryDrawer(vm, onDismiss = { history = false }, onOpen = { id -> vm.openHistory(id); history = false; results = true })
    if (closeConfirm) AlertDialog(onDismissRequest = { closeConfirm = false }, title = { Text("停止回答并离开？") }, text = { Text("已经保存的图片和对话会保留在 AI 历史。") }, confirmButton = { TextButton(onClick = { vm.cancel(); onClose() }) { Text("停止并离开") } }, dismissButton = { TextButton(onClick = { closeConfirm = false }) { Text("继续查看") } })
    if (overlayExplain) AlertDialog(
        onDismissRequest = { overlayExplain = false },
        title = { Text("开启悬浮窗搜题") },
        text = { Text("搜题球需要「显示在其他应用上层」权限。开启后在其他应用里点击搜题球，先选择要截取的应用或全屏，再次点击即可截图框题；截图只在你确认后发送给 AI。") },
        confirmButton = { TextButton(onClick = {
            overlayExplain = false
            try { overlayPermission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }
            catch (failure: Exception) { AppLogger.w("PhotoWorkbench", "无法打开悬浮窗权限设置", failure); vm.reportError("无法打开悬浮窗权限设置") }
        }) { Text("去开启") } },
        dismissButton = { TextButton(onClick = { overlayExplain = false }) { Text("取消") } },
    )
}

/** 结果页、问 AI 页共用的顶部栏：返回 + 关闭。 */
@Composable
private fun PhotoPageTopBar(onBack: () -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp)) {
        Box(Modifier.align(Alignment.CenterStart).padding(start = 8.dp).size(44.dp).plainClick("返回", onClick = onBack), contentAlignment = Alignment.Center) {
            PhotoGlyphIcon(PhotoGlyph.BACK, Modifier.size(18.dp), strokeWidth = 2.dp)
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(44.dp).plainClick("关闭", onClick = onClose), contentAlignment = Alignment.Center) {
            PhotoGlyphIcon(PhotoGlyph.CLOSE, Modifier.size(12.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun ColumnScope.PhotoPreviewImage(vm: PhotoWorkbenchViewModel, emptyText: String) {
    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        val image = vm.cropped
        if (image != null) AsyncImage(image, "本次发送给 AI 的裁剪图片", Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
        else Text(emptyText, color = Color.White.copy(alpha = .7f), fontSize = 14.sp)
    }
}

/** 拍题结果页：裁剪图居中，底部「重新框选」「拍下一题」与「查看答案 / 开始解题」。 */
@Composable
private fun PhotoQuestionResultPage(vm: PhotoWorkbenchViewModel, busy: Boolean, onBack: () -> Unit, onClose: () -> Unit, onShowAnswer: () -> Unit, onNext: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        PhotoPageTopBar(onBack, onClose)
        PhotoPreviewImage(vm, "已打开拍题记录，点击「查看答案」查看对话")
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PhotoPillButton("重新框选", primary = false, modifier = Modifier.weight(1f), enabled = !busy && vm.source != null, onClick = vm::recrop)
            PhotoPillButton(if (vm.floating) "继续搜题" else "拍下一题", primary = false, modifier = Modifier.weight(1f), enabled = !busy, onClick = onNext)
            if (vm.chatId == null && !busy) PhotoPillButton("开始解题", primary = true, modifier = Modifier.weight(1.2f)) { vm.send(); onShowAnswer() }
            else PhotoPillButton("查看答案", primary = true, modifier = Modifier.weight(1.2f), onClick = onShowAnswer)
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

/** 问 AI 输入页：图片 + 建议 chip（点击直接发送）+ 「发送消息」输入框。 */
@Composable
private fun PhotoAskPage(vm: PhotoWorkbenchViewModel, busy: Boolean, onBack: () -> Unit, onClose: () -> Unit, onShowAnswer: () -> Unit) {
    fun sendNow() { if (!busy && vm.prompt.isNotBlank()) { vm.send(); onShowAnswer() } }
    Column(Modifier.fillMaxSize().background(Color.Black).imePadding()) {
        PhotoPageTopBar(onBack, onClose)
        PhotoPreviewImage(vm, "已打开图片对话，点击「查看回答」继续")
        if (vm.chatId != null) Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp)) {
            PhotoPillButton(if (busy) "查看回答进度" else "查看回答", primary = false, modifier = Modifier.width(140.dp), onClick = onShowAnswer)
        }
        if (vm.boundChatId != null) Text("图片会发送到原来的 AI 对话，保留上下文", Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
            color = Color.White.copy(alpha = .6f), fontSize = 12.sp)
        if (vm.cropped != null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PHOTO_ASK_SUGGESTIONS.forEach { suggestion ->
                Box(Modifier.background(PhotoTokens.DarkChip, RoundedCornerShape(10.dp)).plainClick(suggestion) { if (!busy) { vm.prompt = suggestion; sendNow() } }
                    .padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(suggestion, color = Color.White, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp).height(52.dp).background(PhotoTokens.DarkChip, RoundedCornerShape(26.dp)).padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (vm.prompt.isEmpty()) Text("发送消息", color = Color.White.copy(alpha = .45f), fontSize = 15.sp)
                BasicTextField(vm.prompt, { vm.prompt = it }, Modifier.fillMaxWidth(), enabled = !busy, maxLines = 3,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(PhotoTokens.Blue))
            }
            val canSend = !busy && vm.prompt.isNotBlank() && (vm.cropped != null || vm.chatId != null)
            Box(Modifier.size(36.dp).background(if (canSend) PhotoTokens.Blue else PhotoTokens.Blue.copy(alpha = .4f), CircleShape)
                .plainClick("发送") { if (canSend) sendNow() }, contentAlignment = Alignment.Center) {
                PhotoGlyphIcon(PhotoGlyph.ARROW_UP, Modifier.size(16.dp), strokeWidth = 2.dp)
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun PhotoHistoryDrawer(vm: PhotoWorkbenchViewModel, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val chats by vm.core.chatHistories.collectAsState()
    val records = chats.filter { it.id == vm.boundChatId || it.group in setOf(FLOATING_QUESTION_HISTORY_GROUP, PHOTO_QUESTION_HISTORY_GROUP, PHOTO_AI_HISTORY_GROUP) }.sortedByDescending { it.updatedAt }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold("拍照与搜题历史", dismiss) {
            if (records.isEmpty()) Text("还没有记录。确认发送图片后，对话会保存在这里和 AI 对话历史中。")
            records.forEach { record ->
                OutlinedCard(onClick = { onOpen(record.id) }) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(record.title, style = MaterialTheme.typography.titleSmall)
                    Text("${record.group ?: "AI 对话"} · ${record.updatedAt.toLocalDate()} ${record.updatedAt.toLocalTime().withNano(0)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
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
    val processing by vm.core.inputProcessingStateByChatId.collectAsState()
    val serviceError by vm.core.getUiStateDelegate().errorMessage.collectAsState()
    val latestUserTimestamp = messages.lastOrNull { it.sender == "user" }?.timestamp ?: Long.MIN_VALUE
    val last = messages.lastOrNull { it.sender == "ai" && it.timestamp > latestUserTimestamp }
    // 与聊天气泡共用回滚感知的流；模型重试撤回的内容不能继续混入可见回答。
    val stream = rememberRevisableTextStream(last?.contentStream)
    val streamed by produceState("", stream) {
        if (stream != null) try { val content = StringBuilder(); stream.collect { content.append(it); value = content.toString() } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { AppLogger.e("PhotoResult", "读取回答流失败", failure); vm.reportError("读取回答失败，已保存内容仍可从历史查看") }
    }
    val text = visiblePhotoText(if (stream != null) streamed else last?.content.orEmpty())
    val terminal by produceState<ConversationAuditEventEntity?>(null, vm.chatId, last?.timestamp, last?.selectedVariantIndex) {
        value = null
        val id = vm.chatId
        if (id != null && last != null) try {
            vm.audit.observeMessageTerminal(id, last.timestamp, last.selectedVariantIndex).collect { value = it }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { AppLogger.e("PhotoResult", "读取回合完成状态失败", failure); vm.reportError("无法读取这条回答的完成状态，可以按原文查看") }
    }
    val terminalNotice = if (!busy && last != null) photoTerminalNotice(terminal?.terminalState) else null
    val parsed = if (vm.tool == PhotoTool.QUESTION && !busy && terminalNotice == null) parsePhotoAnswer(text) else null
    var analysisExpanded by rememberSaveable { mutableStateOf(true) }
    var copied by remember(text) { mutableStateOf<String?>(null) }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val failure = vm.error ?: serviceError ?: (processing[vm.chatId] as? InputProcessingState.Error)?.message
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, partialVisibleFraction = .72f) { dismiss ->
        KiyoriDrawerScaffold(if (vm.tool == PhotoTool.QUESTION) "答案与解析" else "图片对话", dismiss, footer = {
            if (busy) OutlinedButton(onClick = vm::cancel, modifier = Modifier.fillMaxWidth()) { Text("停止回答") }
            else {
                if (!keyboardVisible) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.tool == PhotoTool.QUESTION) OutlinedButton(onClick = { clipboard.setText(AnnotatedString(parsed!!.answer)); copied = "答案已复制" }, enabled = parsed != null && failure == null, modifier = Modifier.weight(1f)) { Text("复制答案") }
                    Button(onClick = { clipboard.setText(AnnotatedString(text)); copied = "回答内容已复制" }, enabled = text.isNotBlank(), modifier = Modifier.weight(1f)) { Text(if (failure != null || terminalNotice != null) "复制已收到内容" else "复制完整回答") }
                }
                copied?.let { Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(vm.followUpDraft, { vm.followUpDraft = it }, modifier = Modifier.weight(1f), label = { Text("继续追问") }, maxLines = 2, shape = RoundedCornerShape(20.dp))
                    FilledIconButton(onClick = { vm.send(vm.followUpDraft) }, enabled = vm.followUpDraft.isNotBlank() && vm.chatId != null, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Send, "发送追问") }
                }
            }
        }) {
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    Text(if (vm.preparing) "正在准备图片与对话…" else when (val state = processing[vm.chatId]) {
                        is InputProcessingState.Connecting -> "正在连接 AI…"; is InputProcessingState.Receiving -> "正在生成回答…"; is InputProcessingState.Error -> state.message; else -> "正在识别图片、思考与解答…"
                    }, style = MaterialTheme.typography.bodyMedium)
                }
            }
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error); if (!busy) TextButton(onClick = { vm.send() }) { Text("重试本次问题") } }
            if (failure == null) terminalNotice?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            if (text.isBlank() && !busy && failure == null) Text("尚未收到 AI 回答。可以关闭抽屉检查图片与问题后发送。")
            if (parsed != null) {
                if (parsed.kind.isNotBlank()) SuggestionChip(onClick = {}, label = { Text(parsed.kind) })
                if (parsed.question.isNotBlank()) { Text("题目", style = MaterialTheme.typography.titleSmall); PhotoMarkdown(parsed.question) }
                if (parsed.options.isNotBlank()) {
                    Text("选项", style = MaterialTheme.typography.titleSmall)
                    val options = remember(parsed.options) { parsePhotoOptions(parsed.options) }
                    val selected = remember(parsed.answer) { photoSelectedOptions(parsed.answer) }
                    if (options.isEmpty()) PhotoMarkdown(parsed.options) else options.forEach { option ->
                        val correct = option.label in selected
                        Surface(shape = RoundedCornerShape(16.dp), color = if (correct) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(option.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                                Box(Modifier.weight(1f)) { PhotoMarkdown(option.text) }
                                if (correct) Icon(Icons.Outlined.CheckCircle, "AI 选择的正确选项", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(when { parsed.kind.contains("填空") -> "逐空答案"; parsed.kind.contains("名词") -> "定义与条件"; parsed.kind.contains("选择") -> "正确选项"; else -> "参考答案" }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        val blanks = remember(parsed.answer, parsed.kind) { if (parsed.kind.contains("填空")) parsePhotoBlanks(parsed.answer) else emptyList() }
                        if (blanks.isEmpty()) MarkdownTextComposable(parsed.answer, MaterialTheme.colorScheme.onPrimaryContainer)
                        else blanks.forEachIndexed { index, blank ->
                            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .15f))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("第${blank.number}空", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                MarkdownTextComposable(blank.text, MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
                TextButton(onClick = { analysisExpanded = !analysisExpanded }) { Icon(if (analysisExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null); Text(if (analysisExpanded) "收起详细解析" else "展开详细解析") }
                if (analysisExpanded && parsed.analysis.isNotBlank()) PhotoMarkdown(parsed.analysis)
                if (parsed.takeaway.isNotBlank()) Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("知识点与易错处", style = MaterialTheme.typography.titleSmall); PhotoMarkdown(parsed.takeaway) } }
            } else if (text.isNotBlank()) {
                if (!busy && vm.tool == PhotoTool.QUESTION) Text(if (terminalNotice != null) "AI 已保存原文" else "AI 原文 · 本次回答未按题型分区", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PhotoMarkdown(text)
            }
            if (messages.count { it.sender == "ai" } > 1) {
                HorizontalDivider(); Text("最近对话 · 完整记录见 AI 历史", style = MaterialTheme.typography.titleSmall)
                messages.filter { it.contentStream == null }.dropLastWhile { it.timestamp == last?.timestamp }.takeLast(6).forEach { message ->
                    if (message.sender == "ai") { Text("AI", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary); PhotoMarkdown(visiblePhotoText(message.content)) }
                    else if (message.sender == "user") {
                        Text("我的问题（节选）", style = MaterialTheme.typography.labelLarge)
                        val raw = message.content.substringBefore("<attachment").substringBefore("<link")
                        val summary = if (raw.startsWith("请仔细阅读这张图片，只解答框选的题目")) "图片拍题\n补充要求：${raw.substringAfterLast("用户补充：", "无").trim()}"
                            else if (raw.startsWith("请根据图片回答下面的问题")) raw.substringAfter("\n\n", raw) else raw
                        Text(summary.take(280), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (!busy && text.isNotBlank()) Text("AI 回答仅供参考，请核对题目识别、计算和结论。对话记录可在 AI 历史中查看。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PhotoMarkdown(text: String) { MarkdownTextComposable(text, MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth()) }
