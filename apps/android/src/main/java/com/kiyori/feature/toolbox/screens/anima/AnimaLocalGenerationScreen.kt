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
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.Alignment
import com.kiyori.data.anima.AnimaDownloadSource
import com.kiyori.data.anima.AnimaCanvases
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.kiyori.integration.ai.anima.AnimaGenerationCoordinator
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriCompactTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnimaLocalGenerationScreen(initialSettings: Boolean = false, pageState: androidx.compose.runtime.MutableState<Int>? = null,
    initialRequest: AnimaGenerationRequest? = null, onRequestApplied: () -> Unit = {}, onGallery: (() -> Unit)? = null) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val library = remember(context) { AnimaModelRepository.get(context) }
    val coordinator = remember(context) { AnimaGenerationCoordinator.get(context) }
    val models by library.state.collectAsState()
    val generation by coordinator.state.collectAsState()
    val scope = rememberCoroutineScope()
    val ownPage = rememberSaveable { mutableIntStateOf(if (initialSettings) 2 else 0) }
    var page by (pageState ?: ownPage)
    val settings by library.settings.collectAsState()
    var sourceDraft by remember(settings.downloadSource) { mutableStateOf(settings.downloadSource) }
    var sourceError by remember { mutableStateOf(false) }
    var sourceSaved by remember { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var modelDetails by rememberSaveable { mutableStateOf(false) }
    var prompt by rememberSaveable { mutableStateOf("") }
    var seed by rememberSaveable { mutableStateOf("0") }
    var steps by rememberSaveable { mutableIntStateOf(8) }
    var cpuThreads by rememberSaveable { mutableIntStateOf(4) }
    var cacheEnabled by rememberSaveable { mutableStateOf(true) }
    var randomSeed by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    var presetBusy by remember { mutableStateOf(false) }
    var presetMessage by remember { mutableStateOf<String?>(null) }
    var parameterNotice by remember { mutableStateOf<String?>(null) }
    val presets = remember(context) { AnimaWorkspacePresets(context) }
    // 产品仅提供Harem；保留的旧目录身份不再决定当前创作引擎。
    val selectedModelId = AnimaModelCatalog.harem1mp.id
    var awaitingInstall by rememberSaveable { mutableStateOf(false) }
    var canvasWidth by rememberSaveable { mutableIntStateOf(AnimaCanvases.defaultFor(selectedModelId).width) }
    var canvasHeight by rememberSaveable { mutableIntStateOf(AnimaCanvases.defaultFor(selectedModelId).height) }
    LaunchedEffect(selectedModelId) {
        if (AnimaCanvases.forModel(selectedModelId).none { it.width == canvasWidth && it.height == canvasHeight }) {
            val canvas = AnimaCanvases.defaultFor(selectedModelId)
            canvasWidth = canvas.width; canvasHeight = canvas.height
        }
        if (selectedModelId == AnimaModelCatalog.harem1mp.id) cacheEnabled = true
    }
    var pendingExportResultId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportWidth by rememberSaveable { mutableStateOf("512") }
    var exportHeight by rememberSaveable { mutableStateOf("512") }
    var exportSize by remember { mutableStateOf(false) }
    var exportDialogResultId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportOriginalWidth by rememberSaveable { mutableIntStateOf(512) }
    var exportOriginalHeight by rememberSaveable { mutableIntStateOf(512) }
    var imageExportBusy by remember { mutableStateOf(false) }
    var imageExportMessage by remember { mutableStateOf<String?>(null) }
    var pendingExportWidth by rememberSaveable { mutableIntStateOf(512) }
    var pendingExportHeight by rememberSaveable { mutableIntStateOf(512) }
    var deleteModelId by remember { mutableStateOf<String?>(null) }
    var deletePendingModelId by remember { mutableStateOf<String?>(null) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    var showLogs by rememberSaveable { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<AnimaSavedImage?>(null) }
    var savedParameters by remember { mutableStateOf<Pair<String, AnimaResultParameters>?>(null) }
    val model = models.models.single { it.catalog.id == selectedModelId }
    val busy = generation.running || models.operation != null || presetBusy
    val supported = AnimaGenerationCoordinator.isSupportedDevice()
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
                // 通用引擎作品由统一作品页呈现，不能让 Harem 误读 schema 3 参数。
                generation.resultId?.let(results::get)?.takeIf { results.localParameters(it.id) == null }
                    ?: results.list().firstOrNull { results.localParameters(it.id) == null }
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
    LaunchedEffect(model.installed, model.supportedSteps, models.operation, models.errorCode) {
        if (awaitingInstall && models.operation == null) {
            awaitingInstall = false
            if (model.installed && !model.damaged && models.errorCode == null) {
                presetMessage = "模型已准备就绪，选择比例即可开始创作。"
                if (page == 1) page = 0
            }
        }
    }
    fun applyRequest(request: AnimaGenerationRequest, useRandomSeed: Boolean) {
        val legacy = request.modelId != selectedModelId
        val canvas = AnimaCanvases.defaultHarem
        library.selectModel(selectedModelId)
        prompt = request.prompt; seed = request.seed.toString(); steps = request.steps
        cpuThreads = request.cpuThreads; randomSeed = useRandomSeed; cacheEnabled = true
        canvasWidth = if (legacy) canvas.width else request.width
        canvasHeight = if (legacy) canvas.height else request.height
        parameterNotice = if (legacy) "已载入旧作品的描述、种子与步数；当前使用 Anima Harem，画布切换为 ${canvas.width} × ${canvas.height}。原作品和预设保留。" else null
    }
    LaunchedEffect(initialRequest) { initialRequest?.let { applyRequest(it, false); onRequestApplied() } }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (pageState == null) PrimaryTabRow(selectedTabIndex = page, modifier = Modifier.fillMaxWidth()) {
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
            AnimaGenerationProgress(generation, coordinator::cancel)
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("本地创作", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { if (onGallery != null) onGallery() else history = true }) { Text("作品") }
            }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(model.catalog.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(enabled = !busy, onClick = { page = if (model.installed && !model.damaged) 2 else 1 }) {
                            Text(if (model.installed && !model.damaged) "管理" else "模型库")
                        }
                    }
                    Text(when { model.damaged -> "文件损坏 · 请重新安装"; model.installed -> "约 1MP · NPU · 模型已就绪"; else -> "约 1MP · NPU · 尚未安装" },
                        color = if (model.damaged) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            if (!supported) Text("当前设备不在适配范围。需要 Android 15 及以上、MT6991 天玑 9400/9400+。",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (saved != null || generation.running) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("作品预览", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { if (onGallery != null) onGallery() else history = true }) { Text("历史") }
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
                        AnimaOutputCopyActions(image, generation, busy || imageExportBusy) { page = 2 }
                    }
                }
            }
            com.kiyori.feature.toolbox.screens.imagegeneration.LocalPromptEditor(prompt, { prompt = it }, enabled = !busy)
            Text("Qwen 最多 512 token，T5 最多 256 token；建议使用英文描述。", style = MaterialTheme.typography.bodySmall)
            if (prompt.isBlank()) TextButton(enabled = !generation.running, onClick = {
                prompt = "masterpiece, best quality, score_7, safe, 1girl, blue eyes, white dress, flower garden, soft daylight, detailed anime illustration"
            }) { Text("试试花园少女示例") }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("生成参数", style = MaterialTheme.typography.titleMedium)
            Text("${canvasWidth} × ${canvasHeight} · CFG=1", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("画布比例", style = MaterialTheme.typography.titleSmall)
            AnimaCanvasSelector(canvasWidth, canvasHeight, !busy) { width, height ->
                canvasWidth = width; canvasHeight = height
            }
            Text("原生约 1MP · 上方为实际输出尺寸。选择不同画布共用同一个模型；2K / 4K 缩放在作品导出中设置。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("采样步数", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                model.supportedSteps.forEach { count -> FilterChip(selected = steps == count, enabled = !busy,
                    onClick = { steps = count }, label = { Text(when (count) {
                        6 -> "6 步 · 快速"; 8 -> "8 步 · 均衡"; 10 -> "10 步 · 细化"; else -> "$count 步 · 对照"
                    }) }) }
            }
            if (steps !in model.supportedSteps) Text("当前参数的 $steps 步配方尚未安装，请选择已有步数或前往模型库安装额外步数。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (6 in model.supportedSteps) Text("默认 8 步。6 步比 8 步少 25% 图计算次数，适合先试构图；更多步可尝试细化，效果依场景而定，实际用时还受温控影响。",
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
                Text("CPU 线程 · 用于文本编码与主机计算", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 4, 8).forEach { count -> FilterChip(selected = cpuThreads == count, enabled = !generation.running,
                        onClick = { cpuThreads = count }, label = { Text("$count 线程") }) }
                }
                Text("Harem 复用四张去噪图，模型源文件只读映射，解码前释放去噪资源。VAE 由编译图执行；要求系统可用内存至少 3 GiB，实际占用以诊断日志为准。",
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
            parameterNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (!model.installed || model.damaged) Text("请先安装模型，再填写描述开始生成。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!randomSeed && seed.toLongOrNull() == null && !advanced) TextButton(onClick = { advanced = true }) {
                Text("种子无效，请在高级参数中修改", color = MaterialTheme.colorScheme.error)
            }
        } else if (page == 1) {
            Text("模型库", style = MaterialTheme.typography.headlineSmall)
            Text("一个模型，多种画布。下载、校验与配置一次完成。", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            AnimaPrimaryModelCard(model, busy, supported,
                onInstall = { awaitingInstall = true; library.downloadSelected(selectedModelId) },
                onCreate = { page = 0 }, onManage = { page = 2 },
                onClear = { deletePendingModelId = selectedModelId })
            TextButton(onClick = { page = 2 }) { Text("下载源与模型管理") }
        } else {
            Text("生图设置", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { showLogs = !showLogs }) { Text(if (showLogs) "收起诊断日志" else "打开诊断日志") }
            if (showLogs) AnimaDiagnosticsPanel()
            AnimaOutputSettingsPanel(busy || imageExportBusy)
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
                    Text("默认使用 ModelScope。保存一次后，模型库可一键下载全部所需文件并自动校验；无需手动拼接链接。自定义镜像需保留 models 与 aot 目录结构。修改地址不会改变已安装模型。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("模型管理", style = MaterialTheme.typography.titleLarge)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Anima Harem", style = MaterialTheme.typography.titleMedium)
                    Text(if (model.installed) "已安装 · ${model.supportedSteps.joinToString(" / ")} 步 · 五种原生画布" else "尚未安装 · 一次下载，共用全部画布",
                        style = MaterialTheme.typography.bodySmall)
                    if (model.damaged) Text("文件损坏，请删除后重新安装。", color = MaterialTheme.colorScheme.error)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = { page = 1 }) { Text(if (model.installed) "查看模型" else "下载安装") }
                        if (model.installed) TextButton(enabled = !busy, onClick = { deleteModelId = selectedModelId }) { Text("删除模型") }
                        if (model.pendingBytes > 0 || model.pendingDamaged) TextButton(enabled = !busy,
                            onClick = { deletePendingModelId = selectedModelId }) { Text("清理下载缓存") }
                    }
                    Text("删除模型与清理下载缓存不会删除作品。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val oldModels = models.models.filter { !it.catalog.recommended && it.installed }
            if (oldModels.isNotEmpty()) {
                Text("旧模型文件", style = MaterialTheme.typography.titleMedium)
                Text("此前的512实验文件保留供清理，不再出现在模型库。删除前可保留自己需要的原始安装包；历史图片仍可查看和导出。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                oldModels.forEach { row ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(row.catalog.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(row.catalog.profile, style = MaterialTheme.typography.bodySmall)
                            TextButton(enabled = !busy, onClick = { deleteModelId = row.catalog.id }) { Text("删除旧文件") }
                        }
                    }
                }
            }
            Text("作品与设备", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { if (onGallery != null) onGallery() else history = true }) { Text("查看作品历史") }
            AnimaResourceCard()
        }
        if (page == 1) {
            TextButton(onClick = { modelDetails = !modelDetails }) { Text(if (modelDetails) "收起模型说明" else "模型说明与许可") }
            if (modelDetails) {
                Text("文本编码在 CPU 执行，去噪与 VAE 使用 MT6991 NPU 编译图。Harem 是当前主模型，未额外叠加 Turbo LoRA。实际速度与画质取决于设备，仍需实测。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("下载文件经过固定 SHA-256 校验后安装。中断后保留已校验文件与分片；补全 6 / 10 步失败不影响已安装的 8 / 12 步。",
                    style = MaterialTheme.typography.bodySmall)
                Text("Built on NVIDIA Cosmos\n${model.catalog.licenseName}", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { uriHandler.openUri("https://huggingface.co/circlestone-labs/Anima/blob/f973fc41ec7545364ac9776c2440285f43ff2a30/LICENSE.md") }) { Text("查看模型许可") }
            }
        }
        if (page == 2) Text("实验适配 · 文本编码使用 CPU，去噪和 VAE 使用 MT6991 NPU 编译图。可在诊断日志查看各阶段耗时和内存采样。",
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
                } else if (!model.installed || model.damaged) Button(modifier = Modifier.fillMaxWidth(), enabled = !busy && !model.pendingDamaged,
                    onClick = {
                        if (model.damaged) page = 2
                        else { awaitingInstall = true; page = 1; library.downloadSelected(selectedModelId) }
                    }) {
                    Text(if (model.damaged) "管理损坏的模型" else if (model.pendingBytes > 0) "继续下载并安装模型" else "一键安装模型，开始创作")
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
        text = { Text("删除 ${models.models.single { it.catalog.id == id }.catalog.title} 的本机文件。已生成的图片保留。" +
            if (id == AnimaModelCatalog.harem1mp.id) "之后可重新下载模型。" else "旧实验模型不再提供安装入口；如需保留，请先保存原始安装包。") },
        confirmButton = { TextButton(enabled = !busy, onClick = { deleteModelId = null; library.delete(id) }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleteModelId = null }) { Text("取消") } }) }
    deletePendingModelId?.let { id -> AlertDialog(onDismissRequest = { deletePendingModelId = null }, title = { Text("清理未完成下载？") },
        text = { Text("删除此模型尚未安装的下载分片和已校验文件。已安装模型、作品和参数保留；之后下载将重新开始。") },
        confirmButton = { TextButton(enabled = !busy, onClick = { deletePendingModelId = null; library.deletePending(id) }) { Text("清理") } },
        dismissButton = { TextButton(onClick = { deletePendingModelId = null }) { Text("取消") } }) }
}

private fun errorMessage(code: String): String = when (code) {
    "ANIMA_OPERATION_CANCELLED" -> "操作已取消。"
    "ANIMA_INSTALL_SPACE_REQUIRED" -> "存储空间不足，请按模型卡列出的安装预留空间清理后重试。"
    "ANIMA_MODEL_IN_USE" -> "模型正在使用，请等待生成结束后再更新或删除。"
    "ANIMA_STEPS_ASSET_REQUIRED" -> "当前模型未安装此步数配方，请到模型库安装额外步数或选择已有步数。"
    "ANIMA_MODEL_BUSY" -> "模型库正在处理另一项操作，请等待结束后重试。"
    "ANIMA_ARCHIVE_DIGEST_MISMATCH", "ANIMA_ARCHIVE_SIZE_MISMATCH", "ANIMA_ARCHIVE_TOO_LARGE", "ANIMA_MANIFEST_IDENTITY_MISMATCH" -> "模型包与目录中的版本不一致，请选择正确的模型包。"
    "ANIMA_INSTALLED_FILE_CHANGED" -> "模型文件已损坏，请删除后重新安装。"
    "ANIMA_DEVICE_UNSUPPORTED" -> "当前设备不支持此模型执行档。"
    "ANIMA_CACHE_MEMORY_REQUIRED" -> "当前系统可用内存不足 3 GiB。Harem 需要保留四张编译图，请释放其他应用的内存后重试。"
    "ANIMA_HAREM_CACHE_REQUIRED" -> "图复用状态异常，请重新打开生图页后重试。Harem 使用四图复用，无需手动设置。"
    "ANIMA_SOURCE_FORMAT_UNSUPPORTED" -> "该地址未提供兼容的模型文件，请检查下载源设置。"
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
    "ANIMA_THERMAL_LIMIT" -> "历史任务曾因热状态被应用停止；当前版本仅记录热状态，不再据此主动取消。"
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
