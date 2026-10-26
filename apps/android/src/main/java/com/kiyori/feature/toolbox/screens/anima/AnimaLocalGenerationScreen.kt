package com.kiyori.feature.toolbox.screens.anima

import android.app.ActivityManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.Alignment
import com.kiyori.data.anima.AnimaDownloadSource
import com.kiyori.data.anima.AnimaCanvases
import com.kiyori.data.anima.AnimaHaremManifest
import com.kiyori.data.anima.AnimaReferenceCatalog
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.data.anima.AnimaGenerationRequest
import com.kiyori.data.anima.AnimaModelCatalog
import com.kiyori.data.anima.AnimaModelRepository
import com.kiyori.data.anima.AnimaResultStore
import com.kiyori.data.anima.AnimaSavedImage
import com.kiyori.data.anima.AnimaResultParameters
import com.kiyori.data.anima.AnimaWorkspacePreset
import com.kiyori.data.anima.AnimaWorkspacePresets
import com.kiyori.data.anima.AnimaDiagnostics
import com.kiyori.data.anima.AnimaExportSize
import com.kiyori.data.anima.AnimaImageExport
import com.kiyori.integration.anima.AnimaGenerationCoordinator
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriCompactTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnimaLocalGenerationScreen(initialSettings: Boolean = false) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val library = remember(context) { AnimaModelRepository.get(context) }
    val coordinator = remember(context) { AnimaGenerationCoordinator.get(context) }
    val models by library.state.collectAsState()
    val generation by coordinator.state.collectAsState()
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(if (initialSettings) 2 else 0) }
    val settings by library.settings.collectAsState()
    var sourceDraft by remember(settings.downloadSource) { mutableStateOf(settings.downloadSource) }
    var sourceError by remember { mutableStateOf(false) }
    var sourceSaved by remember { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var modelDetails by rememberSaveable { mutableStateOf(false) }
    var prompt by rememberSaveable { mutableStateOf("") }
    var seed by rememberSaveable { mutableStateOf("0") }
    var steps by rememberSaveable { mutableStateOf(8) }
    var cpuThreads by rememberSaveable { mutableStateOf(4) }
    var cacheEnabled by rememberSaveable { mutableStateOf(true) }
    var randomSeed by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    var presetBusy by remember { mutableStateOf(false) }
    var presetMessage by remember { mutableStateOf<String?>(null) }
    val presets = remember(context) { AnimaWorkspacePresets(context) }
    // 镜像可能携带临时查询凭据；仅保存在页面内存，不写入可恢复状态。
    var mirror by remember { mutableStateOf("") }
    val selectedModelId = settings.selectedModelId
    var canvasWidth by rememberSaveable { mutableStateOf(AnimaCanvases.defaultFor(selectedModelId).width) }
    var canvasHeight by rememberSaveable { mutableStateOf(AnimaCanvases.defaultFor(selectedModelId).height) }
    LaunchedEffect(selectedModelId) {
        if (AnimaCanvases.forModel(selectedModelId).none { it.width == canvasWidth && it.height == canvasHeight }) {
            val canvas = AnimaCanvases.defaultFor(selectedModelId)
            canvasWidth = canvas.width; canvasHeight = canvas.height
        }
        if (selectedModelId == AnimaModelCatalog.harem1mp.id) cacheEnabled = true
    }
    var pendingImportModelId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportResultId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportWidth by rememberSaveable { mutableStateOf("512") }
    var exportHeight by rememberSaveable { mutableStateOf("512") }
    var exportSize by remember { mutableStateOf(false) }
    var exportDialogResultId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportOriginalWidth by rememberSaveable { mutableStateOf(512) }
    var exportOriginalHeight by rememberSaveable { mutableStateOf(512) }
    var imageExportBusy by remember { mutableStateOf(false) }
    var imageExportMessage by remember { mutableStateOf<String?>(null) }
    var pendingExportWidth by rememberSaveable { mutableStateOf(512) }
    var pendingExportHeight by rememberSaveable { mutableStateOf(512) }
    var deleteModelId by remember { mutableStateOf<String?>(null) }
    var deletePendingModelId by remember { mutableStateOf<String?>(null) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    var showLogs by rememberSaveable { mutableStateOf(false) }
    var installedOnly by rememberSaveable { mutableStateOf(false) }
    var showCompatibleModels by rememberSaveable { mutableStateOf(false) }
    var haremInfo by rememberSaveable { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<AnimaSavedImage?>(null) }
    var savedParameters by remember { mutableStateOf<Pair<String, AnimaResultParameters>?>(null) }
    val model = models.models.single { it.catalog.id == selectedModelId }
    val busy = generation.running || models.operation != null || presetBusy
    val supported = AnimaGenerationCoordinator.isSupportedDevice()
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        // 文件选择可能跨重建；使用发起选择时的身份，不能借页面后来选中的模型安装。
        val id = pendingImportModelId
        pendingImportModelId = null
        if (uri != null && id != null) library.importArchive(uri, id)
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        // 生成可能在文件选择期间结束；导出发起时的作品，不能改用后来出现的最新作品。
        val id = pendingExportResultId
        val chosenSize = AnimaExportSize(pendingExportWidth, pendingExportHeight)
        pendingExportResultId = null
        if (uri != null && id != null) scope.launch {
            imageExportBusy = true
            try { withContext(Dispatchers.IO) {
                val image = AnimaResultStore(KiyoriPaths.animaResultsDir(context)).get(id)
                context.contentResolver.openOutputStream(uri, "w").use { output ->
                    require(output != null)
                    AnimaImageExport.write(image.image, output, chosenSize)
                }
            }; imageExportMessage = "已导出 ${chosenSize.width} × ${chosenSize.height} PNG" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                KiyoriLogger.e("AnimaScreen", "Image export failed (${failure.javaClass.simpleName})")
                AnimaDiagnostics.recordFailure("导出图片", "ANIMA_IMAGE_EXPORT_FAILED", failure)
                localError = "图片导出失败，请检查所选位置是否可写。"
            } catch (failure: OutOfMemoryError) {
                AnimaDiagnostics.recordFailure("导出图片", "ANIMA_IMAGE_EXPORT_FAILED", failure)
                localError = "导出时内存不足，请选择较小尺寸。原作品已保留。"
            } finally { imageExportBusy = false }
        }
    }
    LaunchedEffect(generation.resultId) {
            try { saved = withContext(Dispatchers.IO) {
                val results = AnimaResultStore(KiyoriPaths.animaResultsDir(context))
                generation.resultId?.let(results::get) ?: results.latest()
            } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                KiyoriLogger.e("AnimaScreen", "Result lookup failed (${failure.javaClass.simpleName})")
                AnimaDiagnostics.recordFailure("读取作品", "ANIMA_RESULT_READ_FAILED", failure)
                localError = "生成结果读取失败。"
            }
    }
    LaunchedEffect(saved?.id) {
        savedParameters = null
        val image = saved ?: return@LaunchedEffect
        try { savedParameters = image.id to withContext(Dispatchers.IO) { AnimaResultStore(KiyoriPaths.animaResultsDir(context)).parameters(image.id) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            AnimaDiagnostics.recordFailure("读取参数", "ANIMA_RESULT_PARAMETERS_FAILED", failure)
            localError = "作品参数读取失败，仍可查看或导出图片。"
        }
    }
    fun applyRequest(request: AnimaGenerationRequest, useRandomSeed: Boolean) {
        library.selectModel(request.modelId)
        prompt = request.prompt; seed = request.seed.toString(); steps = request.steps
        cpuThreads = request.cpuThreads; randomSeed = useRandomSeed
        // Harem只有四图驻留这一执行方式；兼容历史的可选缓存状态不控制此独立引擎。
        cacheEnabled = if (request.modelId == AnimaModelCatalog.harem1mp.id) true else request.cacheEnabled
        canvasWidth = request.width; canvasHeight = request.height
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        PrimaryTabRow(selectedTabIndex = page, modifier = Modifier.fillMaxWidth()) {
            listOf("生成", "模型库", "设置").forEachIndexed { index, title ->
                Tab(selected = page == index, onClick = { page = index }, text = { Text(title) })
            }
        }
        // 限制平板正文宽度；各页单独保留滚动位置，状态进度不随页面离开而中断。
        val generationScroll = rememberScrollState()
        val libraryScroll = rememberScrollState()
        val settingsScroll = rememberScrollState()
        Column(Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth()
            .verticalScroll(when (page) { 0 -> generationScroll; 1 -> libraryScroll; else -> settingsScroll })
            .padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (models.operation != null) {
            Text(models.operation!!, style = MaterialTheme.typography.titleSmall)
            if (models.totalBytes > 0) Text("${models.completedBytes / 1_000_000} / ${models.totalBytes / 1_000_000} MB",
                style = MaterialTheme.typography.bodySmall)
            if (models.totalBytes > 0) LinearProgressIndicator(progress = { (models.completedBytes.toDouble() / models.totalBytes).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            if (models.cancellable) TextButton(onClick = library::cancel) { Text("取消模型操作") }
        }
        if (generation.running) {
            Text(generation.phase)
            if (generation.total > 0) Text("当前阶段：${generation.completed} / ${generation.total}", style = MaterialTheme.typography.bodySmall)
            if (generation.total > 0) LinearProgressIndicator(progress = { (generation.completed.toDouble() / generation.total).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(enabled = !generation.cancelling, onClick = coordinator::cancel) { Text(if (generation.cancelling) "正在取消" else "取消生成") }
        }
        listOfNotNull(models.errorCode, generation.errorCode).distinct().forEach { code ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(errorMessage(code), style = MaterialTheme.typography.bodyMedium)
                    if (code == generation.errorCode) {
                        generation.failurePhase?.let { Text("失败阶段：$it", style = MaterialTheme.typography.labelLarge) }
                        generation.failureDetail?.takeUnless { it == "unknown" || it == code }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(code, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { page = 2; showLogs = true; scope.launch { settingsScroll.scrollTo(0) } }) { Text("查看诊断日志") }
                }
            }
        }
        localError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (page == 0) {
            Text("本地创作", style = MaterialTheme.typography.titleLarge)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(model.catalog.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(model.catalog.profile, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(model.catalog.graphRevisionLabel, style = MaterialTheme.typography.labelMedium)
                    Text(when { !model.catalog.generationSupported -> "此旧实验包需要更新，旧文件保留供管理";
                        model.damaged -> "文件损坏 · 请重新安装"; model.installed -> "模型已安装 · 实验适配"; else -> "尚未安装模型" },
                        color = if (model.damaged) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge)
                    TextButton(enabled = !busy, onClick = { page = 1 }) { Text(if (model.installed && !model.damaged) "更换模型" else "前往安装模型") }
                }
            }
            if (!supported) Text("当前设备不在适配范围。需要 Android 15 及以上、MT6991 天玑 9400/9400+。",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("作品预览", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { history = true }) { Text("历史") }
                    }
                    val image = saved
                    if (image == null) Box(Modifier.fillMaxWidth().heightIn(min = 140.dp), contentAlignment = Alignment.Center) {
                        Text(if (generation.running) "${generation.phase}…\n完成后将在这里显示作品" else "待生成\n描述画面，开始本地创作", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        // 异步参数必须与预览身份一致，切换历史作品时不能短暂复用上一张的参数。
                        val parameters = savedParameters?.takeIf { it.first == image.id }?.second
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            AsyncImage(model = image.image, contentDescription = "Anima 生成结果",
                                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(
                                    parameters?.request?.let { it.width.toFloat() / it.height } ?: 1f))
                        }
                        parameters?.let {
                            Text("${parameters.request.steps} 步 · 种子 ${parameters.request.seed} · ${parameters.elapsedMs / 1000} 秒",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (generation.errorCode != null) Text("当前显示此前成功的作品，本次失败没有发布新图片。", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = pendingExportResultId == null && !imageExportBusy,
                                onClick = { scope.launch {
                                    imageExportBusy = true
                                    try {
                                        // 导出读取实际PNG边界，参数损坏仍可导出，不借用当前生成画布。
                                        val original = withContext(Dispatchers.IO) { AnimaImageExport.originalSize(image.image) }
                                        exportOriginalWidth = original.width; exportOriginalHeight = original.height
                                        exportWidth = original.width.toString(); exportHeight = original.height.toString()
                                        exportDialogResultId = image.id; exportSize = true
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (failure: Exception) {
                                        AnimaDiagnostics.recordFailure("导出图片", "ANIMA_IMAGE_EXPORT_FAILED", failure)
                                        localError = "无法读取图片尺寸，请检查作品文件是否完整。"
                                    } finally { imageExportBusy = false }
                                } }) { Text(if (imageExportBusy) "正在导出…" else "导出 PNG") }
                            TextButton(enabled = !busy && parameters != null, onClick = {
                                parameters?.let { applyRequest(it.request, false); presetMessage = "已复用这张作品的参数" }
                            }) { Text("复用参数") }
                        }
                        imageExportMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("提示词", style = MaterialTheme.typography.titleMedium)
            KiyoriCompactTextField(value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("画面描述") }, placeholder = { Text("人物、场景、光线，以及你喜欢的画风…") },
                minLines = 3, maxLines = 8, enabled = !generation.running,
                supportingText = { Text(if (model.catalog.directorySource) "Qwen 最多 512 token，T5 最多 256 token；建议使用英文描述。" else "最多 512 token；当前建议使用英文描述。") })
            if (prompt.isBlank()) TextButton(enabled = !generation.running, onClick = {
                prompt = "masterpiece, best quality, score_7, safe, 1girl, blue eyes, white dress, flower garden, soft daylight, detailed anime illustration"
            }) { Text("试试花园少女示例") }
            }
            }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("生成参数", style = MaterialTheme.typography.titleMedium)
            Text("${canvasWidth} × ${canvasHeight} · CFG=1", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("画布比例", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimaCanvases.forModel(selectedModelId).forEach { canvas ->
                    FilterChip(selected = canvasWidth == canvas.width && canvasHeight == canvas.height, enabled = !busy,
                        onClick = { canvasWidth = canvas.width; canvasHeight = canvas.height },
                        label = { Text("${canvas.label}\n${canvas.width} × ${canvas.height}") })
                }
            }
            if (model.catalog.directorySource) Text("约 1MP 原生生成 · 五种已编译画布。默认竖幅适合人物创作；步数与画质、速度仍需设备验收。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("采样步数", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                model.supportedSteps.forEach { count -> FilterChip(selected = steps == count, enabled = !busy,
                    onClick = { steps = count }, label = { Text("$count 步") }) }
            }
            if (steps !in model.supportedSteps) Text("当前参数的 $steps 步配方尚未安装，请选择已有步数或前往模型库安装额外步数。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (model.catalog.directorySource && 6 in model.supportedSteps) Text("6 步减少计算次数；画质与加速效果仍待真机对照。10 步可用于性能比较，不代表已达到 60 秒。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("每次使用随机种子", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = randomSeed, enabled = !generation.running, onCheckedChange = { randomSeed = it })
            }
            TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "收起高级参数" else "高级参数 · 种子与 CPU") }
            if (advanced) {
                KiyoriCompactTextField(value = seed, onValueChange = { seed = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("随机种子") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    enabled = !generation.running && !randomSeed, isError = !randomSeed && seed.toLongOrNull() == null,
                    supportingText = { Text("有符号 64 位整数；与 ComfyUI 同号种子不等价。") })
                TextButton(enabled = !generation.running, onClick = { seed = kotlin.random.Random.nextLong().toString() }) { Text("随机一个种子") }
                Text("固定 CFG=1。当前画布 ${canvasWidth} × ${canvasHeight}。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (model.catalog.directorySource) "CPU 线程 · 用于文本编码与主机计算" else "CPU 线程 · 用于编码、去噪主机计算与解码", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 4, 8).forEach { count -> FilterChip(selected = cpuThreads == count, enabled = !generation.running,
                        onClick = { cpuThreads = count }, label = { Text("$count 线程") }) }
                }
                if (!model.catalog.directorySource) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("复用 NPU 图 · 优先速度", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = cacheEnabled, enabled = !generation.running, onCheckedChange = { cacheEnabled = it })
                }
                Text("开启后最多保留 512 MiB 模型源数据和 20 张已恢复图，驱动另占内存；开始时要求系统可用内存至少 3 GiB。解码前释放。关闭可对照耗时与内存。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else Text("Harem 复用四张去噪图，模型源文件只读映射，解码前释放去噪资源。VAE 由编译图执行；要求系统可用内存至少 3 GiB，实际占用以诊断日志为准。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy && prompt.isNotBlank() && (randomSeed || seed.toLongOrNull() != null), onClick = {
                    val snapshot = AnimaWorkspacePreset(AnimaGenerationRequest(prompt, seed.toLongOrNull() ?: 0L, steps, cpuThreads, model.catalog.id, cacheEnabled, canvasWidth, canvasHeight), randomSeed)
                    presetBusy = true
                    scope.launch {
                        try { withContext(Dispatchers.IO) { presets.save(snapshot) }; presetMessage = "预设已保存在本机" }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { AnimaDiagnostics.recordFailure("保存预设", "ANIMA_PRESET_SAVE_FAILED", failure); presetMessage = "预设保存失败，请检查描述与参数。" }
                        finally { presetBusy = false }
                    }
                }) { Text("保存预设") }
                OutlinedButton(enabled = !busy, onClick = {
                    presetBusy = true
                    scope.launch {
                        try {
                            val preset = withContext(Dispatchers.IO) { presets.load() }
                            if (preset == null) presetMessage = "还没有保存预设"
                            else { applyRequest(preset.request, preset.randomSeed); presetMessage = "已读取本机预设" }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { AnimaDiagnostics.recordFailure("读取预设", "ANIMA_PRESET_READ_FAILED", failure); presetMessage = "预设读取失败，请重新保存有效参数。" }
                        finally { presetBusy = false }
                    }
                }) { Text("读取预设") }
            }
            Text("单个本机预设，包含画面描述；再次保存会覆盖，不上传。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            }
            presetMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (!model.installed || model.damaged) Text("请先安装模型，再填写描述开始生成。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!randomSeed && seed.toLongOrNull() == null && !advanced) TextButton(onClick = { advanced = true }) {
                Text("种子无效，请在高级参数中修改", color = MaterialTheme.colorScheme.error)
            }
        } else if (page == 1) {
            Text("模型库", style = MaterialTheme.typography.headlineSmall)
            Text("选择模型与执行档位", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Harem · 约 1MP 多比例 · 8 / 12 步。原有模型在「兼容模型」中管理。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !installedOnly, onClick = { installedOnly = false }, label = { Text("全部模型") })
                FilterChip(selected = installedOnly, onClick = { installedOnly = true }, label = { Text("已安装 ${models.models.count { it.installed }}") })
                FilterChip(selected = showCompatibleModels, onClick = { showCompatibleModels = !showCompatibleModels }, label = { Text("兼容模型") })
            }
            if (installedOnly && models.models.none { it.installed }) Text("还没有安装模型。切换到全部模型，一键下载 Harem 并自动配置。", style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("生图设置", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { showLogs = !showLogs }) { Text(if (showLogs) "收起诊断日志" else "打开诊断日志") }
            if (showLogs) AnimaDiagnosticsPanel()
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("下载源", style = MaterialTheme.typography.titleMedium)
                    Text("保存公开 HTTPS 目录地址。地址不包含账号、查询参数或临时下载凭据。", style = MaterialTheme.typography.bodySmall)
                    KiyoriCompactTextField(value = sourceDraft, onValueChange = { sourceDraft = it; sourceError = false; sourceSaved = false },
                        modifier = Modifier.fillMaxWidth(), label = { Text("模型下载目录") }, minLines = 2, maxLines = 5,
                        isError = sourceError, enabled = !busy,
                        supportingText = { if (sourceError) Text("请输入无查询参数、无账号的 HTTPS 目录地址。") })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy && sourceDraft.isNotBlank(), onClick = {
                            try { library.saveDownloadSource(sourceDraft); sourceError = false; sourceSaved = true }
                            catch (_: IllegalArgumentException) { sourceError = true; sourceSaved = false }
                        }) { Text("保存下载源") }
                        TextButton(enabled = !busy, onClick = {
                            sourceDraft = AnimaDownloadSource.DEFAULT
                            library.saveDownloadSource(sourceDraft)
                            sourceError = false; sourceSaved = true
                        }) { Text("恢复默认") }
                    }
                    if (sourceSaved) Text("下载源已保存", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    Text("默认源为指定的 ModelScope 目录，Harem 将按固定清单下载 models 与 aot 文件并校验。可填仓库根目录或其 /models 目录；镜像需保留原目录结构。兼容 Turbo 使用独立 .anima.zip 安装包。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("模型管理", style = MaterialTheme.typography.titleLarge)
            Text("默认使用 Harem 的独立四图 NPU 格式。Turbo v1.1 为官方少步数模型，Base + Turbo LoRA 为预合并配方；三者不能互换文件。Harem 源未提供完整训练与加速配方，当前不额外叠加 Turbo LoRA，画质高低仍需对照验收。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("已安装 ${models.models.count { it.installed }} 个 · 删除模型不会删除作品", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { page = 1 }) { Text("管理模型与档位") }
            Text("作品与设备", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { history = true }) { Text("查看作品历史") }
            AnimaResourceCard()
        }
        if (page == 1) {
            models.models.filter { (!installedOnly || it.installed) &&
                (it.catalog.recommended || showCompatibleModels && it.catalog.generationSupported || it.installed || it.catalog.id == selectedModelId) }.forEach { row ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor =
                    if (row.catalog.id == selectedModelId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(row.catalog.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(row.catalog.profile, style = MaterialTheme.typography.bodyMedium)
                        Text(row.catalog.graphRevisionLabel, style = MaterialTheme.typography.labelMedium)
                        if (!row.catalog.generationSupported) Text("此旧实验包的输出边界存在兼容问题，请安装当前可用包。旧文件不会自动删除。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        Text(when { row.damaged -> "文件损坏 · 请删除后重装"; row.installed -> "已安装 · 生成前校验";
                            else -> "未安装 · 下载 ${decimalGb(row.catalog.downloadBytes)} GB" },
                            color = if (row.damaged) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!row.catalog.generationSupported) OutlinedButton(enabled = !busy, onClick = {
                                library.selectModel(row.catalog.id.removeSuffix("-r1") + "-r2"); mirror = ""
                            }) { Text("选择当前可用包") }
                            if (row.catalog.generationSupported && row.catalog.id != selectedModelId) OutlinedButton(enabled = !busy, onClick = {
                                library.selectModel(row.catalog.id); mirror = ""
                            }) { Text("选择此档位") }
                            else if (row.catalog.id == selectedModelId) Text("当前选择", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 12.dp))
                            if (row.installed) {
                                if (row.catalog.directorySource && !row.damaged && 6 !in row.supportedSteps)
                                    OutlinedButton(enabled = !busy, onClick = { library.installExtraSteps() }) { Text("安装 6 / 10 步 · 16.65 MB") }
                                if (!row.damaged && row.catalog.generationSupported) Button(enabled = !busy && supported, onClick = { library.selectModel(row.catalog.id); mirror = ""; page = 0 }) { Text("去生成") }
                                OutlinedButton(enabled = !busy, onClick = { deleteModelId = row.catalog.id }) { Text("删除") }
                            } else if (row.catalog.generationSupported) {
                                if (!row.catalog.directorySource) OutlinedButton(enabled = !busy, onClick = {
                                    pendingImportModelId = row.catalog.id
                                    import.launch(arrayOf("application/zip", "application/octet-stream"))
                                }) { Text("导入文件") }
                                Button(enabled = !busy && (row.catalog.directorySource || !AnimaDownloadSource.isReferenceDirectory(settings.downloadSource)),
                                    onClick = { library.downloadSelected(row.catalog.id) }) { Text(if (row.catalog.directorySource) "下载 / 继续下载" else "下载并安装") }
                                if (row.catalog.directorySource) TextButton(enabled = !busy, onClick = { deletePendingModelId = row.catalog.id }) { Text("清理未完成下载") }
                            }
                        }
                        if (!row.installed) {
                            Text(if (row.catalog.directorySource) "安装约 ${decimalGb(AnimaHaremManifest.TOTAL_BYTES)} GB，另预留 512 MiB。逐文件校验；中断后可继续下载。"
                                else "应用安装预留 ${decimalGb(row.catalog.requiredSpace)} GB；手机中原始 ZIP 另占空间。",
                                style = MaterialTheme.typography.bodySmall)
                            if (!row.catalog.directorySource && AnimaDownloadSource.isReferenceDirectory(settings.downloadSource)) {
                                TextButton(onClick = { page = 2 }) { Text("此源格式待适配 · 配置兼容下载源") }
                            }
                        }
                    }
                }
            }
            if (!installedOnly) {
                HorizontalDivider()
                TextButton(onClick = { haremInfo = !haremInfo }) { Text(if (haremInfo) "收起 Harem 适配进度" else "Harem 1MP 适配进度") }
                if (haremInfo) {
                Text("Anima Harem · W8A16", style = MaterialTheme.typography.titleMedium)
                Text("1MP 五种画布已接入实验引擎；其余参考档位待适配。不能将相同面积或近似比例当作可执行图。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                AnimaReferenceCatalog.tiers.dropLast(1).forEach { tier ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tier.resolution, style = MaterialTheme.typography.titleSmall)
                            Text(tier.description + " · 待适配", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                TextButton(onClick = { uriHandler.openUri(AnimaDownloadSource.DEFAULT) }) { Text("查看 ModelScope 文件") }
                }
            }
            TextButton(onClick = { modelDetails = !modelDetails }) { Text(if (modelDetails) "收起安装与许可说明" else "安装与许可说明") }
            if (modelDetails) {
                Text("模型逐文件校验固定 SHA-256 后原子安装。Harem 保留已校验文件和下载分片，中断后点击继续下载；服务器必须支持 Range。兼容 ZIP 安装包中断后需重新传输。通知可取消。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Built on NVIDIA Cosmos\n${model.catalog.licenseName}", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { uriHandler.openUri("https://huggingface.co/circlestone-labs/Anima/blob/f973fc41ec7545364ac9776c2440285f43ff2a30/LICENSE.md") }) { Text("查看模型许可") }
                if (model.catalog.turboLoraMerged) {
                    Text("Turbo LoRA v0.2 以强度 1.0 预合并，不支持运行时调整。", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { uriHandler.openUri("https://huggingface.co/circlestone-labs/Anima-Official-LoRAs/blob/218b5466a07e8a79328dd8b73ff810706d73cb86/LICENSE.md") }) { Text("查看 LoRA 许可") }
                }
                if (!model.catalog.directorySource) {
                KiyoriCompactTextField(value = mirror, onValueChange = { mirror = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("单次模型包 HTTPS 地址") }, enabled = !busy, minLines = 2, maxLines = 4,
                    supportingText = { Text("仅本页暂存，按当前所选模型校验。") })
                OutlinedButton(enabled = !busy && model.catalog.generationSupported && !model.installed && mirror.isNotBlank(),
                    onClick = { library.downloadArchive(mirror, model.catalog.id) }) { Text("从单次地址安装当前模型") }
                }
            }
        }
        Text(if (model.catalog.directorySource) "实验适配：文本编码在 CPU 执行，去噪和 VAE 使用 MT6991 编译图。真机画质、速度、内存与稳定性仍待验收。"
            else "实验适配：DiT 在天玑 NPU 执行，文本编码与解码在 CPU 执行。真机画质、速度与稳定性仍待验收。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (page == 2) TextButton(onClick = { diagnostics = !diagnostics }) { Text(if (diagnostics) "收起设备信息" else "设备信息") }
        if (page == 2 && diagnostics) {
            generation.runtimeVersion?.let { Text("实际加载 Neuron $it", style = MaterialTheme.typography.bodySmall) }
            val memory = remember { ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) } }
            val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else "未知"
            Text("${Build.MANUFACTURER} ${Build.MODEL}\nSoC：$soc / ${Build.HARDWARE}\nAndroid ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}\n可用内存：${memory.availMem / 1024 / 1024} MB\n目标：MT6991 / Neuron 8；运行时在生成进程中核验。",
                style = MaterialTheme.typography.bodySmall)
        }
    }
        if (page == 0) Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (generation.running) OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !generation.cancelling, onClick = coordinator::cancel) {
                    Text(if (generation.cancelling) "等待当前计算结束后取消" else "取消本次生成")
                } else if (!model.catalog.generationSupported) Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                    library.selectModel(model.catalog.id.removeSuffix("-r1") + "-r2"); page = 1
                }) {
                    Text("更新实验模型")
                } else Button(modifier = Modifier.fillMaxWidth(), enabled = !busy && supported && model.installed && !model.damaged && steps in model.supportedSteps && prompt.isNotBlank() && (randomSeed || seed.toLongOrNull() != null), onClick = {
                    val actualSeed = if (randomSeed) kotlin.random.Random.nextLong() else seed.toLong()
                    seed = actualSeed.toString(); localError = null
                    coordinator.start(AnimaGenerationRequest(prompt, actualSeed, steps, cpuThreads, model.catalog.id, cacheEnabled, canvasWidth, canvasHeight))
                }) { Text("开始生成") }
                Text(if (generation.running) generation.phase else "${steps} 步 · ${canvasWidth} × ${canvasHeight} · ${if (randomSeed) "随机种子" else "固定种子"}",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            }
        }
    }
    if (history) AnimaHistorySheet(onDismiss = { history = false }, onSelect = { image -> saved = image; history = false; page = 0 },
        onDeleted = { ids ->
            if (saved?.id in ids) { saved = null; savedParameters = null }
            coordinator.forgetDeletedResults(ids)
        })
    if (exportSize) {
        val size = exportWidth.toIntOrNull()?.let { width -> exportHeight.toIntOrNull()?.let { height -> AnimaExportSize(width, height) } }
        val valid = size != null && runCatching { size.validate() }.isSuccess
        AlertDialog(onDismissRequest = { exportSize = false }, title = { Text("导出图片 · 裁切缩放") },
            text = { Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("原图为 ${exportOriginalWidth} × ${exportOriginalHeight}。自定义尺寸会居中裁切并缩放，不增加生成细节；2K / 4K 在此为导出尺寸。原作品及参数保留。")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("原图" to AnimaExportSize(exportOriginalWidth, exportOriginalHeight), "2K 横屏" to AnimaExportSize(2560, 1440), "4K 横屏" to AnimaExportSize(3840, 2160), "4K 竖屏" to AnimaExportSize(2160, 3840)).forEach { (label, value) ->
                        FilterChip(selected = size == value, onClick = { exportWidth = value.width.toString(); exportHeight = value.height.toString() }, label = { Text(label) })
                    }
                }
                KiyoriCompactTextField(value = exportWidth, onValueChange = { exportWidth = it }, label = { Text("宽度 · 64–4096") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = !valid)
                KiyoriCompactTextField(value = exportHeight, onValueChange = { exportHeight = it }, label = { Text("高度 · 64–4096") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = !valid)
            } }, confirmButton = { TextButton(enabled = valid && exportDialogResultId != null, onClick = {
                val imageId = exportDialogResultId ?: return@TextButton
                pendingExportResultId = imageId; pendingExportWidth = size!!.width; pendingExportHeight = size.height
                exportSize = false
                try { export.launch("Anima-${imageId}-${size.width}x${size.height}.png") }
                catch (failure: Exception) { pendingExportResultId = null; AnimaDiagnostics.recordFailure("导出图片", "ANIMA_IMAGE_EXPORT_FAILED", failure); localError = "无法打开文件选择器，请重试。" }
            }) { Text("选择保存位置") } }, dismissButton = { TextButton(onClick = { exportSize = false }) { Text("取消") } })
    }
    deleteModelId?.let { id -> AlertDialog(onDismissRequest = { deleteModelId = null }, title = { Text("删除 Anima 模型？") },
        text = { Text("删除 ${models.models.single { it.catalog.id == id }.catalog.title} 的本机文件。已生成的图片保留，之后可重新导入模型。") },
        confirmButton = { TextButton(enabled = !busy, onClick = { deleteModelId = null; library.delete(id) }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleteModelId = null }) { Text("取消") } }) }
    deletePendingModelId?.let { id -> AlertDialog(onDismissRequest = { deletePendingModelId = null }, title = { Text("清理未完成下载？") },
        text = { Text("删除此模型尚未安装的下载分片和已校验文件。已安装模型、作品和参数保留；之后下载将重新开始。") },
        confirmButton = { TextButton(enabled = !busy, onClick = { deletePendingModelId = null; library.deletePending(id) }) { Text("清理") } },
        dismissButton = { TextButton(onClick = { deletePendingModelId = null }) { Text("取消") } }) }
}

private fun decimalGb(bytes: Long): String = String.format(java.util.Locale.ROOT, "%.2f", bytes / 1_000_000_000.0)

private fun errorMessage(code: String): String = when (code) {
    "ANIMA_OPERATION_CANCELLED" -> "操作已取消。"
    "ANIMA_INSTALL_SPACE_REQUIRED" -> "存储空间不足，请按模型卡列出的安装预留空间清理后重试。"
    "ANIMA_MODEL_IN_USE" -> "模型正在使用，请等待生成结束后再更新或删除。"
    "ANIMA_STEPS_ASSET_REQUIRED" -> "当前模型未安装此步数配方，请到模型库安装额外步数或选择已有步数。"
    "ANIMA_MODEL_BUSY" -> "模型库正在处理另一项操作，请等待结束后重试。"
    "ANIMA_ARCHIVE_DIGEST_MISMATCH", "ANIMA_ARCHIVE_SIZE_MISMATCH", "ANIMA_ARCHIVE_TOO_LARGE", "ANIMA_MANIFEST_IDENTITY_MISMATCH" -> "模型包与目录中的版本不一致，请选择正确的模型包。"
    "ANIMA_INSTALLED_FILE_CHANGED" -> "模型文件已损坏，请删除后重新安装。"
    "ANIMA_DEVICE_UNSUPPORTED" -> "当前设备不支持此模型执行档。"
    "ANIMA_CACHE_MEMORY_REQUIRED" -> "当前系统可用内存不足 3 GiB。请释放其他应用的内存后重试。兼容 Turbo 可在高级参数中关闭图复用作对照。"
    "ANIMA_HAREM_CACHE_REQUIRED" -> "Harem 需要启用四图复用，请重新选择该模型后生成。"
    "ANIMA_SOURCE_FORMAT_UNSUPPORTED" -> "当前选择的兼容 Turbo 需要独立 ZIP 安装包。此默认源提供 Harem 分图，请在模型库选择 Harem，或为 Turbo 配置兼容来源。"
    "ANIMA_MODEL_FILE_DIGEST_MISMATCH" -> "模型文件校验失败，错误分片已移除。请核对来源后点击继续下载；已校验文件保留。"
    "ANIMA_MODEL_FILE_SIZE_MISMATCH", "ANIMA_MODEL_FILE_TOO_LARGE" -> "模型文件大小与固定清单不符。请核对来源；若分片损坏，可清理未完成下载后重试。"
    "ANIMA_DIRECTORY_PART_INVALID" -> "未完成下载的分片大小异常，请在模型库清理未完成下载后重试。"
    "ANIMA_DIRECTORY_MODEL_REQUIRED" -> "此模型采用目录分图，请从模型卡一键下载并自动配置。"
    "ANIMA_BUNDLED_ASSET_INVALID" -> "应用内模型配套资源异常，请更新完整 APK 后重试。尚未开始下载模型。"
    "ANIMA_CANVAS_INVALID" -> "当前尺寸没有对应的编译图，请选择生成页提供的画布。2K / 4K 导出尺寸不能直接用于原生推理。"
    "ANIMA_DOWNLOAD_HTTPS_REQUIRED" -> "请输入有效的 HTTPS 模型包地址。"
    "ANIMA_TRANSFER_FOREGROUND_FAILED" -> "无法启动模型传输前台服务，本次操作已停止。请回到应用前台后重试。"
    "ANIMA_TRANSFER_TIMEOUT" -> "模型传输已达到系统允许的后台运行时间，本次操作已停止，请重新发起。"
    "ANIMA_TRANSFER_SERVICE_STOPPED" -> "模型传输服务已停止，本次操作未完成，请重新发起。"
    "ANIMA_TRANSFER_SERVICE_BUSY" -> "上一模型传输服务仍在结束，请稍后重试。"
    "ANIMA_PROMPT_INVALID" -> "提示词为空、过长或包含无效字符。"
    "ANIMA_PROMPT_TOKEN_LIMIT" -> "提示词超出模型限制，请缩短描述。Harem 要求 Qwen 不超过 512、T5 不超过 256 token。"
    "ANIMA_PROMPT_NESTING_LIMIT" -> "提示词的权重括号嵌套过深，请简化括号层级。"
    "ANIMA_PROMPT_WEIGHT_INVALID" -> "提示词权重无效，请检查括号内的权重数值。"
    "ANIMA_UNSUPPORTED_TOKEN_ID" -> "提示词包含当前执行档不支持的特殊标记，请移除后再生成。"
    "ANIMA_WORKER_DIED", "ANIMA_WORKER_CONNECTION_LOST" -> "生成进程已停止，本次任务未完成。可检查内存和系统限制后重新尝试。"
    "ANIMA_WORKER_BUSY" -> "上一任务仍在释放运行资源，请稍后重新生成。"
    "ANIMA_THERMAL_LIMIT" -> "系统温度状态过高，本次生成已停止。请等待设备降温后再尝试。"
    "ANIMA_DEVICE_LOW_MEMORY" -> "系统报告可用内存紧张，请释放内存后再生成。"
    "ANIMA_NEURON_RUNTIME_UNAVAILABLE" -> "无法加载目标 Neuron 8 运行时，请核对设备系统与 NPU 运行时版本。"
    "ANIMA_MODEL_GRAPH_REVISION_REQUIRED" -> "此旧实验包需要更新。请在模型库安装当前可用包，旧模型可手动删除。"
    "ANIMA_NEURON_BOUNDARY_MISMATCH" -> "NPU 返回的缓冲区大小与模型合同不一致，已停止计算。请保留日志中的层号、图号及期望/实际字节数。"
    "ANIMA_NEURON_OUTPUT_SHAPE_MISMATCH" -> "NPU 完成后的输出形状与模型合同不一致，已停止处理。请保留日志中的图号、轴号及期望/实际尺寸。"
    "ANIMA_NATIVE_FAILURE" -> "本地推理组件执行失败。请查看失败阶段，并复制诊断日志用于定位原因。"
    // 数值来自冻结 NeuronAdapter.h 的结果码；说明失败类别，不据此自动更换模型或后端。
    "ANIMA_NEURON_STATUS_1" -> "NPU 运行时内存不足（Neuron 错误码 1）。请释放内存后重新生成。"
    "ANIMA_NEURON_STATUS_4" -> "NPU 运行时拒绝了模型或输入数据（Neuron 错误码 4）。需核对模型编译产物与设备运行时的兼容性，请保留错误码和设备信息。"
    "ANIMA_NEURON_STATUS_8" -> "NPU 运行时报告版本不兼容（Neuron 错误码 8）。需核对设备固件、Neuron 运行时与模型编译版本。"
    "ANIMA_NEURON_STATUS_10" -> "NPU 设备不可用（Neuron 错误码 10）。需检查目标设备及系统运行时，本次任务未完成。"
    "ANIMA_NEURON_STATUS_11", "ANIMA_NEURON_STATUS_12" -> "NPU 计算超过运行时允许的时间（Neuron 错误码 ${code.removePrefix("ANIMA_NEURON_STATUS_")}）。本次任务未完成。"
    "ANIMA_WORKER_TIMEOUT" -> "系统允许的处理时间已到，本次任务已取消，正在释放资源。"
    else -> "本次操作未完成（$code）。未发布中间图片。"
}
