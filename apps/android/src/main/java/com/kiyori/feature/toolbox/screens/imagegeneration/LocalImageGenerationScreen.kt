package com.kiyori.feature.toolbox.screens.imagegeneration

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.kiyori.data.anima.AnimaGenerationRequest
import com.kiyori.data.anima.AnimaResultStore
import com.kiyori.data.imagegeneration.*
import com.kiyori.feature.toolbox.screens.anima.*
import com.kiyori.integration.ai.anima.AnimaGenerationCoordinator
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.ui.components.KiyoriCompactTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal enum class LocalImageTab(val label: String) {
    GENERATE("生图"), HISTORY("历史"), MODELS("模型"), LOGS("日志"), SETTINGS("设置")
}

@Composable
fun LocalImageGenerationScreen(initialSettings: Boolean = false, onBack: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library = remember(context) { LocalImageLibrary.get(context) }
    val models by library.state.collectAsState()
    val coordinator = remember(context) { AnimaGenerationCoordinator.get(context) }
    val generation by coordinator.state.collectAsState()
    val preferences = remember(context) { LocalImageWorkspaceStore(context) }
    var lanEnabled by remember { mutableStateOf(preferences.lanEnabled()) }
    val results = remember(context) { AnimaResultStore(KiyoriPaths.animaResultsDir(context)) }
    val lan by rememberLocalImageLan(lanEnabled, coordinator, results)
    var tab by rememberSaveable { mutableStateOf(if (initialSettings) LocalImageTab.SETTINGS else LocalImageTab.GENERATE) }
    // Harem的内部页号仅交给原有页面使用，不再兼任工作台导航。
    val haremPage = rememberSaveable { mutableIntStateOf(0) }
    val drafts = rememberSaveableStateHolder()
    var selectedId by rememberSaveable { mutableStateOf(preferences.selectedModelId() ?: if (AnimaGenerationCoordinator.isSupportedDevice()) HAREM_ID else "") }
    var management by rememberSaveable { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var localRequest by remember { mutableStateOf<LocalImageRequest?>(null) }
    var haremRequest by remember { mutableStateOf<AnimaGenerationRequest?>(null) }
    var imageInput by rememberSaveable { mutableStateOf<String?>(null) }
    var galleryImage by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(tab != LocalImageTab.GENERATE) { tab = LocalImageTab.GENERATE }
    LaunchedEffect(haremPage.intValue) {
        if (haremPage.intValue != 0) { management = haremPage.intValue; haremPage.intValue = 0 }
    }
    val selected = models.models.firstOrNull { it.id == selectedId }
    fun select(id: String) {
        selectedId = id; tab = LocalImageTab.GENERATE; localRequest = null; haremRequest = null; error = null
        scope.launch { try { withContext(Dispatchers.IO) { preferences.select(id) } }
            catch (failure: Exception) { error = localImageFailure(failure) } }
    }
    LaunchedEffect(models.installedModelId) {
        models.installedModelId?.let { id ->
            selectedId = id
            if (tab == LocalImageTab.MODELS) tab = LocalImageTab.GENERATE
            try { withContext(Dispatchers.IO) { preferences.select(id) } }
            catch (failure: Exception) { error = localImageFailure(failure) }
            library.consumeInstalled(id)
        }
    }
    LocalImageTheme { LocalImageBackdrop { Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (tab != LocalImageTab.HISTORY) LocalImageHeader(tab, onBack, { galleryImage = null; tab = LocalImageTab.HISTORY }, { tab = LocalImageTab.SETTINGS })
        if (tab == LocalImageTab.GENERATE) Card(onClick = { tab = LocalImageTab.MODELS }, enabled = !generation.running,
            modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            shape = com.kiyori.design.theme.KiyoriUiShapes.card) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.ViewInAr, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (selectedId == HAREM_ID) "Anima Harem" else selected?.name ?: "选择创作模型", style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(if (selectedId == HAREM_ID) "天玑 9400 · Neuron" else selected?.format?.title ?: "先导入与设备匹配的模型", style = MaterialTheme.typography.labelSmall)
            }
            Icon(Icons.Outlined.ExpandMore, "更换模型", Modifier.size(22.dp))
        } }
        if (models.busy) Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("${models.message.orEmpty()} · ${models.bytes / 1_000_000} MB" +
                if (models.totalBytes > 0) " / ${models.totalBytes / 1_000_000} MB" else "", style = MaterialTheme.typography.bodySmall)
            if (models.totalBytes > 0) LinearProgressIndicator(progress = { (models.bytes.toFloat() / models.totalBytes).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = library::cancel) { Text("取消传输") }
        }
        if (generation.running && tab != LocalImageTab.GENERATE) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(generation.phase, style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Row {
                    TextButton(onClick = { tab = LocalImageTab.GENERATE }) { Text("返回生成") }
                    TextButton(enabled = !generation.cancelling, onClick = coordinator::cancel) { Text("取消生成") }
                }
            }
        }
        (error ?: models.error?.let(::localImageError))?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
        Box(Modifier.weight(1f).widthIn(max = 1100.dp).fillMaxWidth()) {
            when {
                tab == LocalImageTab.HISTORY -> LocalImageGallery(generation.resultId, galleryImage,
                    onReuse = { local, harem ->
                        if (local != null) { selectedId = local.modelId; localRequest = local; imageInput = local.inputId }
                        else if (harem != null) { selectedId = HAREM_ID; haremRequest = harem }
                        tab = LocalImageTab.GENERATE
                    }, onUseImage = { image -> scope.launch {
                        try { imageInput = withContext(Dispatchers.IO) { LocalImageLibrary.importImage(context, android.net.Uri.fromFile(image.image)) }
                            tab = LocalImageTab.GENERATE
                            if (selectedId == HAREM_ID || selected?.img2img != true) { tab = LocalImageTab.MODELS; error = "底图已准备，请选择支持图生图或参考图编辑的模型。" }
                        } catch (failure: Exception) { error = localImageFailure(failure) }
                    } }, onSettings = { tab = LocalImageTab.SETTINGS }, onLogs = { tab = LocalImageTab.LOGS }, onBack = onBack)
                tab == LocalImageTab.MODELS -> LocalImageModelPanel(models, selectedId, generation.running,
                    onSelect = ::select, onHarem = { management = 1 }, onDelete = library::delete, onClearDownload = library::clearDownload)
                tab == LocalImageTab.LOGS -> LocalImageLogsPage(generation)
                tab == LocalImageTab.SETTINGS -> LocalImageSettingsPage(generation.running, onHarem = { management = 2 },
                    onLogs = { tab = LocalImageTab.LOGS }, lanEnabled = lanEnabled, lan = lan, onLanEnabled = { enabled ->
                        scope.launch { try { withContext(Dispatchers.IO) { preferences.saveLanEnabled(enabled) }; lanEnabled = enabled }
                            catch (failure: Exception) { error = localImageFailure(failure) } }
                    })
                selectedId == HAREM_ID -> drafts.SaveableStateProvider(HAREM_ID) {
                    AnimaLocalGenerationScreen(pageState = haremPage, initialRequest = haremRequest, onRequestApplied = { haremRequest = null }, onGallery = { galleryImage = null; tab = LocalImageTab.HISTORY })
                }
                selected != null -> drafts.SaveableStateProvider(selected.id) {
                    LocalImageStudio(selected, localRequest, imageInput, { imageInput = it }, generation.running || models.busy,
                        onResult = { galleryImage = it; tab = LocalImageTab.HISTORY }, onRestored = { localRequest = null })
                }
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("开始本地创作", style = MaterialTheme.typography.headlineSmall)
                    if (LocalImageDownloadCatalog.supported()) LocalImageAnimaDownloadCard(models, generation.running, ::select, library::clearDownload)
                    Text("在模型页选择适配本机的模型，或导入 SD1.5、SDXL、Anima QNN 与 DiT 模型。设备和模型格式需要匹配。")
                    Button(onClick = { tab = LocalImageTab.MODELS }) { Text("前往模型页") }
                }
            }
        }
        LocalImageBottomBar(tab) { destination ->
            if (destination == LocalImageTab.HISTORY && tab != destination) galleryImage = null
            tab = destination
        }
    }
    }
    management?.let { page ->
        Dialog(onDismissRequest = { management = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Anima Harem", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { management = null }) { Text("返回") }
                }
                val managedPage = remember { mutableIntStateOf(page) }
                AnimaLocalGenerationScreen(pageState = managedPage, onGallery = { management = null; galleryImage = null; tab = LocalImageTab.HISTORY })
            } }
        }
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalImageStudio(model: LocalImageModel, restore: LocalImageRequest?, inputId: String?, onInput: (String?) -> Unit,
    busy: Boolean, onResult: (String) -> Unit, onRestored: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val coordinator = remember(context) { AnimaGenerationCoordinator.get(context) }
    val generation by coordinator.state.collectAsState()
    var positive by rememberSaveable(model.id) { mutableStateOf(model.defaults.prompt ?: if (model.flexibleAnima || model.globalAnima || model.id == LocalImageDownloadCatalog.anima.modelId) LocalImageDownloadCatalog.initialPrompt else "") }
    var negative by rememberSaveable(model.id) { mutableStateOf(model.defaults.negative ?: "") }
    var steps by rememberSaveable(model.id) { mutableStateOf(model.defaultSteps.toString()) }
    var cfg by rememberSaveable(model.id) { mutableFloatStateOf(model.defaultCfg) }
    var width by rememberSaveable(model.id) { mutableStateOf(if (model.globalAnima) model.nativeWidth.toString() else if (model.format == LocalImageFormat.SD15_MNN || model.format == LocalImageFormat.SD15_QNN) "512" else "1024") }
    var height by rememberSaveable(model.id) { mutableStateOf(if (model.globalAnima) model.nativeHeight.toString() else width) }
    var seed by rememberSaveable(model.id) { mutableStateOf("0") }
    var random by rememberSaveable(model.id) { mutableStateOf(true) }
    var scheduler by rememberSaveable(model.id) { mutableStateOf(model.defaultScheduler) }
    var openCl by rememberSaveable(model.id) { mutableStateOf(false) }
    var denoise by rememberSaveable(model.id) { mutableFloatStateOf(0.6f) }
    var img2img by rememberSaveable(model.id) { mutableStateOf(inputId != null && model.img2img) }
    var maskId by rememberSaveable(model.id) { mutableStateOf<String?>(null) }
    var maskSource by rememberSaveable(model.id) { mutableStateOf(inputId) }
    var drawingMask by rememberSaveable { mutableStateOf(false) }
    var upscale by rememberSaveable(model.id) { mutableStateOf(false) }
    var lowRam by rememberSaveable(model.id) { mutableStateOf(true) }
    var animaSequential by rememberSaveable(model.id) { mutableStateOf(model.globalAnima) }
    var animaNativeTiled by rememberSaveable(model.id) { mutableStateOf(false) }
    var aspectRatio by rememberSaveable(model.id) { mutableStateOf("1:1") }
    var previewEnabled by rememberSaveable(model.id) { mutableStateOf(false) }
    var advanced by rememberSaveable(model.id) { mutableStateOf(false) }
    var canvasExpanded by rememberSaveable(model.id) { mutableStateOf(false) }
    var samplingExpanded by rememberSaveable(model.id) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var imageBusy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val preferences = remember(context) { LocalImageWorkspaceStore(context) }
    val performance = remember(model.id) { preferences.performance() }
    fun apply(request: LocalImageRequest) {
        positive = request.prompt; negative = request.negativePrompt; steps = request.steps.toString(); cfg = request.cfg
        width = request.width.toString(); height = request.height.toString(); seed = request.seed.toString(); random = false
        scheduler = request.scheduler; openCl = request.useOpenCl; denoise = request.denoise; upscale = request.upscale; lowRam = request.lowRam
        animaSequential = request.animaSequential
        animaNativeTiled = request.animaNativeTiled
        aspectRatio = request.aspectRatio; previewEnabled = request.previewEnabled
        img2img = request.inputId != null; maskId = request.maskId; maskSource = request.inputId; onInput(request.inputId)
    }
    LaunchedEffect(restore) { if (restore != null && restore.modelId == model.id) { apply(restore); onRestored() } }
    LaunchedEffect(inputId) {
        if (maskSource != inputId) { maskId = null; maskSource = inputId }
        if (inputId != null && model.img2img) img2img = true
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            imageBusy = true
            try { onInput(withContext(Dispatchers.IO) { LocalImageLibrary.importImage(context, uri) }); maskId = null; img2img = true; error = null }
            catch (failure: Exception) { error = localImageFailure(failure) }
            finally { imageBusy = false }
        }
    }
    fun request(seedValue: Long) = LocalImageRequest(model.id, model.format, positive, negative, seedValue, steps.toIntOrNull() ?: 0, cfg,
        width.toIntOrNull() ?: 0, height.toIntOrNull() ?: 0, scheduler, openCl, denoise, if (img2img) inputId else null, upscale, lowRam, if (img2img) maskId else null,
        animaSequential, aspectRatio, previewEnabled, animaNativeTiled, model.globalAnima, model.flexibleAnima).let(performance::apply)
    val validationError = runCatching { model.validateRequest(request(if (random) 0 else seed.toLongOrNull() ?: -1)) }.exceptionOrNull()
    val valid = validationError == null && (!img2img || inputId != null)
    val unsupported = model.unsupportedReason()
    Column(Modifier.fillMaxSize().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).widthIn(max = 900.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (generation.running) AnimaGenerationProgress(generation, coordinator::cancel, showCancel = false)
            generation.errorCode?.let { Text(localImageError(it), color = MaterialTheme.colorScheme.error) }
            generation.postprocessError?.let { Text("原图已生成，后处理未完成：${localImageError(it)}", color = MaterialTheme.colorScheme.error) }
            generation.outputError?.let { Text("原作品已保留，默认目录副本未完成。请在作品页补存。", color = MaterialTheme.colorScheme.error) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            notice?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
            unsupported?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (generation.running && generation.previewRevision > 0) key(generation.requestId, generation.previewRevision) {
                AsyncImage(coil.request.ImageRequest.Builder(context).data(File(context.cacheDir, "local-image-preview/${generation.requestId}.jpg"))
                    .memoryCacheKey("${generation.requestId}:${generation.previewRevision}").diskCachePolicy(coil.request.CachePolicy.DISABLED).build(),
                    "生成过程预览", Modifier.fillMaxWidth().heightIn(max = 360.dp))
            }
            generation.resultId?.let { id -> OutlinedButton(onClick = { onResult(id) }, modifier = Modifier.fillMaxWidth()) { Text("查看最新作品与生成参数") } }
            LocalPromptEditor(positive, { positive = it }, negative, { negative = it }, !busy)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LocalImageParameterTile("画布尺寸", "$width × $height", Icons.Outlined.Crop, canvasExpanded, Modifier.weight(1f).fillMaxHeight()) {
                    canvasExpanded = !canvasExpanded; samplingExpanded = false; advanced = false
                }
                LocalImageParameterTile("采样参数", "$steps · CFG ${String.format(java.util.Locale.ROOT, "%.1f", cfg)}", Icons.Outlined.Tune, samplingExpanded, Modifier.weight(1f).fillMaxHeight()) {
                    samplingExpanded = !samplingExpanded; canvasExpanded = false; advanced = false
                }
                LocalImageParameterTile("高级参数", "$scheduler · 加速", Icons.Outlined.SettingsInputComponent, advanced, Modifier.weight(1f).fillMaxHeight()) {
                    advanced = !advanced; canvasExpanded = false; samplingExpanded = false
                }
            }
            if (model.img2img && (img2img || advanced)) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (model.format.referenceEdit) "参考图编辑" else "图生图", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(img2img, enabled = !busy && !imageBusy && (!animaNativeTiled || img2img), onCheckedChange = { img2img = it })
                }
                if (img2img) {
                    inputId?.let { AsyncImage(LocalImageLibrary.input(context, it), "已选底图", Modifier.fillMaxWidth().height(160.dp)) }
                    OutlinedButton(enabled = !busy && !imageBusy, onClick = { imagePicker.launch(arrayOf("image/*")) }) { Text(if (imageBusy) "正在读取…" else "选择底图 · 最长边 2048") }
                    if (!model.format.referenceEdit) { Text("重绘强度 ${String.format(java.util.Locale.ROOT, "%.2f", denoise)}"); Slider(denoise, { denoise = it }, valueRange = 0.01f..1f, enabled = !busy) }
                    else Text("底图以无损 PNG 交给模型作为参考图。描述希望如何修改画面。", style = MaterialTheme.typography.bodySmall)
                    if (!model.format.referenceEdit) {
                        OutlinedButton(enabled = !busy && !imageBusy && inputId != null, onClick = { drawingMask = true }) { Text(if (maskId == null) "涂抹局部重绘区域" else "重新绘制蒙版") }
                        if (maskId != null) TextButton(enabled = !busy, onClick = { maskId = null }) { Text("移除蒙版，改为整图重绘") }
                    }
                    TextButton(enabled = !busy && !imageBusy, onClick = { onInput(null); maskId = null; img2img = false }) { Text("移除底图") }
                }
            } }
            LocalImageSection("画布与尺寸", "$width × $height · ${if (model.flexibleAnima || !model.format.fixedCanvas) "原生画布" else "固定执行画布"}",
                canvasExpanded, { canvasExpanded = !canvasExpanded }, showHeader = false) {
                LocalImageCanvasPanel(model, width, height, aspectRatio, busy,
                    onCanvas = { w, h -> width = w; height = h; animaNativeTiled = !model.flexibleAnima && !model.globalAnima && LocalImageCanvas.tiled(model.format, w.toIntOrNull(), h.toIntOrNull()) },
                    onAspect = { aspectRatio = it; if (it != "1:1") { width = "1024"; height = "1024"; animaNativeTiled = false } },
                    nativeTiled = animaNativeTiled)
            }
            LocalImageSection("采样参数", "$steps 步 · CFG ${String.format(java.util.Locale.ROOT, "%.1f", cfg)} · ${if (random) "随机" else "种子 $seed"}",
                samplingExpanded, { samplingExpanded = !samplingExpanded }, showHeader = false) {
                LocalImageSamplingPanel(steps, { steps = it }, model.format == LocalImageFormat.ANIMA_QNN, busy, model.defaultSteps)
                if (model.flexibleAnima) Text("默认 6 步 / CFG 1。增加步数会延长耗时；建议先用 1024 画布比较效果。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("CFG · ${String.format(java.util.Locale.ROOT, "%.1f", cfg)}"); Slider(cfg, { cfg = it }, valueRange = 1f..30f, enabled = !busy)
                if (model.format == LocalImageFormat.ANIMA_QNN) Text(if (cfg <= 1f) "CFG 1 不启用负面提示词引导，避免额外的双分支去噪。"
                    else "CFG 大于 1 会启用负面提示词引导，增加去噪计算；Turbo 通常从 CFG 1 开始。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("每次使用随机种子", Modifier.weight(1f)); Switch(random, enabled = !busy, onCheckedChange = { random = it })
                }
                if (!random) KiyoriCompactTextField(seed, { if (it.length <= 10 && it.all(Char::isDigit)) seed = it }, label = { Text("种子 · 0–4294967295") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            LocalImageSection("高级参数", "$scheduler · 预览、加速与参数预设", advanced, { advanced = !advanced }, showHeader = false) {
                    if (model.flexibleAnima) Text(when (request(0).animaGraphCache) {
                        "adaptive" -> "大内存加速：随运行余量扩大常驻图集合，解码前释放。"
                        "bounded" -> "DiT 加速：启动时确定图复用预算，解码前释放。"
                        "aux" -> "辅助图复用：扩散主图按需加载。"
                        else -> "低内存模式：扩散图逐次加载。可在性能设置开启加速。"
                    }, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("生成过程预览", Modifier.weight(1f)); Switch(request(0).previewEnabled,
                            enabled = !busy && !animaNativeTiled && !model.globalAnima && !model.flexibleAnima && !(model.format.fixedCanvas && request(0).lowRam),
                            onCheckedChange = { previewEnabled = it })
                    }
                    Text("默认关闭中间预览，减少额外 VAE 解码、图片传输和页面更新；完成原图仍完整保存。实际提速需同参数对照。", style = MaterialTheme.typography.bodySmall)
                    Text("采样器", style = MaterialTheme.typography.titleSmall)
                    val schedulerOptions = if (model.flexibleAnima || model.format.dit) listOf("euler") else if (model.format == LocalImageFormat.ANIMA_QNN) listOf("euler", "euler_a") else LocalImageRequest.schedulers
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { schedulerOptions.forEach { value ->
                        FilterChip(scheduler == value, { scheduler = value }, label = { Text(value) }, enabled = !busy)
                    } }
                    if (model.format == LocalImageFormat.ANIMA_QNN && scheduler !in schedulerOptions)
                        Text("历史参数 $scheduler 在 Anima 引擎中按 Euler ancestral 执行；可显式选择 Euler 或 euler_a。", style = MaterialTheme.typography.bodySmall)
                    if (!model.format.qnn && !model.format.dit) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("使用 OpenCL GPU", Modifier.weight(1f)); Switch(openCl, enabled = !busy, onCheckedChange = { openCl = it })
                    }
                    if (model.format.fixedCanvas) Text(if (request(0).lowRam) "已启用低内存模式：按阶段释放，关闭中间预览。可在设置 → 性能与内存更改。"
                        else "已启用模型复用。可在设置 → 性能与内存更改。", style = MaterialTheme.typography.bodySmall)
                    if (model.format == LocalImageFormat.ANIMA_QNN && !model.flexibleAnima) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("DiT 顺序加载", Modifier.weight(1f)); Switch(animaSequential && request(0).lowRam,
                                enabled = !busy && request(0).lowRam, onCheckedChange = { animaSequential = it })
                        }
                        Text("12GB 设备内存不足时可开启；每步都会重新加载分图，速度更慢。默认采用分阶段加载，同时保留两张 DiT 图，不自动降级。", style = MaterialTheme.typography.bodySmall)
                    }
                    if (model.upscaler) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("完成后 4× 模型超分", Modifier.weight(1f)); Switch(upscale, enabled = !busy && (!animaNativeTiled || upscale), onCheckedChange = { upscale = it })
                    }
                    if (model.upscaler) Text("超分输入最多 1MP，宽高各扩大 4 倍并另存作品；属于派生放大，不是原生高分辨率。失败保留原图。", style = MaterialTheme.typography.bodySmall)
                    else Text("此模型包未包含可执行的超分组件。原始 PNG 按实际生成尺寸保存。", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busy && valid, onClick = { val snapshot = request(if (random) 0 else seed.toLong()); scope.launch {
                        try { withContext(Dispatchers.IO) { preferences.savePreset(snapshot) }; error = null; notice = "已保存此模型的生成预设。" }
                        catch (failure: Exception) { error = localImageFailure(failure) }
                    } }) { Text("保存参数预设") }
                    OutlinedButton(enabled = !busy, onClick = { scope.launch {
                        try { val saved = withContext(Dispatchers.IO) { preferences.preset(model.id) }; if (saved != null) apply(saved) else error = "尚未保存此模型的参数。" }
                        catch (failure: Exception) { error = localImageFailure(failure) }
                    } }) { Text("读取参数预设") }
                }
            }
            // 生成与取消属于表单的滚动内容，不占用底栏上方的固定区域。
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (generation.running) OutlinedButton(onClick = coordinator::cancel, enabled = !generation.cancelling, modifier = Modifier.fillMaxWidth()) { Text(if (generation.cancelling) "正在取消并释放资源" else "取消生成") }
                else Button(enabled = !busy && !imageBusy && valid && unsupported == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                    val actualSeed = if (random) kotlin.random.Random.nextLong(0, 0x1_0000_0000L) else seed.toLong()
                    seed = actualSeed.toString(); error = null; coordinator.startLocalImage(request(actualSeed))
                }) { Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)); Text("开始生成") }
                val output = LocalImageAspectRatio.find(aspectRatio)?.takeIf { aspectRatio != "1:1" }
                Text("${output?.width ?: width} × ${output?.height ?: height} · $steps 步 · ${if (output != null) "区域裁出" else if (model.globalAnima) "全局原生" else if (animaNativeTiled) "旧分块已停用" else "原生画布"} · ${if (img2img) "图生图" else "文生图"}", style = MaterialTheme.typography.labelSmall)
                if (!generation.running) {
                    val reason = when {
                        imageBusy -> "正在读取底图，请稍候。"
                        unsupported != null -> unsupported
                        img2img && inputId == null -> "请先选择底图，或关闭图生图。"
                        positive.isBlank() -> "填写画面描述后即可开始创作。"
                        validationError != null -> localImageError(validationError.message.orEmpty())
                        else -> null
                    }
                    reason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
    if (drawingMask && inputId != null) LocalImageMaskEditor(inputId, onDismiss = { drawingMask = false }, onSave = { maskId = it; drawingMask = false })
}

@Composable
internal fun Modifier.verticalScrollCompat(): Modifier = verticalScroll(rememberScrollState())
