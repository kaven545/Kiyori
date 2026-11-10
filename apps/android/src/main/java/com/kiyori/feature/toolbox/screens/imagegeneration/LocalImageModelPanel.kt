package com.kiyori.feature.toolbox.screens.imagegeneration

import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kiyori.data.imagegeneration.*
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.runtime.imagegeneration.LocalImageImportService
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalImageModelPanel(state: LocalImageLibraryState, selectedId: String, running: Boolean,
    onSelect: (String) -> Unit, onHarem: () -> Unit, onDelete: (String) -> Unit, onClearDownload: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val catalog = remember(context) { LocalImageLibrary.get(context).catalog }
    val preferences = remember(context) { LocalImageWorkspaceStore(context) }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("全部") }
    var sourceName by rememberSaveable { mutableStateOf(preferences.downloadSource().name) }
    val source = LocalImageDownloadSource.valueOf(sourceName)
    fun matches(name: String, format: LocalImageFormat): Boolean = (query.isBlank() || name.contains(query, true) || format.title.contains(query, true)) &&
        when (filter) { "MNN" -> !format.qnn && !format.dit; "QNN" -> format.qnn; "DiT" -> format.dit; else -> true }
    var importing by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var formatName by rememberSaveable { mutableStateOf(LocalImageFormat.SD15_MNN.name) }
    var soc by rememberSaveable { mutableStateOf(currentLocalImageSoc()) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<LocalImageModel?>(null) }
    var showFormats by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            ContextCompat.startForegroundService(context, Intent(context, LocalImageImportService::class.java).setData(uri)
                .putExtra("name", name.trim()).putExtra("format", formatName).putExtra("soc", soc.trim().uppercase()))
            importing = false
        } catch (failure: Exception) { error = localImageFailure(failure) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            LocalImageCatalogFilters(query, { query = it }, filter, { filter = it }, source, { value ->
                sourceName = value.name
                scope.launch { try { withContext(kotlinx.coroutines.Dispatchers.IO) { preferences.saveDownloadSource(value) } }
                    catch (failure: Exception) { error = localImageFailure(failure) } }
            }, !state.busy)
            if (!importing) error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        item {
            OutlinedButton(enabled = !state.busy && !running && Build.VERSION.SDK_INT >= 35, onClick = { importing = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.FolderZip, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("导入完整模型 ZIP")
            }
            if (Build.VERSION.SDK_INT < 35) Text("模型导入和生成需要 Android 15 及以上；当前仍可浏览历史作品。", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { uriHandler.openUri("https://github.com/xororz/local-dream#user-guide") }) { Text("模型格式与获取指南") }
        }
        item { Text("已安装（${state.models.count { matches(it.name, it.format) }}）", style = MaterialTheme.typography.titleSmall) }
        items(state.models.filter { matches(it.name, it.format) }.sortedByDescending { it.id == selectedId }, key = { it.id }) { model ->
            val active = selectedId == model.id
            val unsupported = model.unsupportedReason()
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor =
                if (active) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceContainerLow),
                shape = com.kiyori.design.theme.KiyoriUiShapes.card) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.ViewInAr, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(model.name, style = MaterialTheme.typography.titleSmall)
                            Text(model.format.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (active) Icon(Icons.Outlined.CheckCircle, "当前创作模型", tint = MaterialTheme.colorScheme.primary)
                    }
                    Text("${String.format(java.util.Locale.ROOT, "%.2f", model.bytes / 1e9)} GB · ${model.files.size} 个文件" +
                        if (model.targetSoc.isNotEmpty()) " · ${model.targetSoc}" else "", style = MaterialTheme.typography.labelMedium)
                    if (model.flexibleAnima) Text("全局原生 · 横竖方图 · 宽高各 ≤ 2048", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    else if (model.globalAnima) Text("全局原生 · ${model.nativeWidth} × ${model.nativeHeight}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(buildList { add("文生图"); if (model.aspectCanvas) add("比例区域"); if (model.img2img) add(if (model.format.referenceEdit) "参考图编辑" else "图生图"); if (model.upscaler) add("4× 超分") }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    unsupported?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(enabled = !running && !state.busy && unsupported == null, onClick = { onSelect(model.id) }, modifier = Modifier.weight(1f)) {
                            Text(if (active) "返回生图" else "使用此模型")
                        }
                        IconButton(enabled = !running && !state.busy, onClick = { deleting = model }) { Icon(Icons.Outlined.DeleteOutline, "删除 ${model.name}") }
                    }
                }
            }
        }
        if (filter != "已安装") {
            val available = catalog.filter { spec -> matches(spec.name, spec.format) && state.models.none { it.id == spec.modelId } }
            item { Text("在线模型 · ${available.size} 个", style = MaterialTheme.typography.titleSmall) }
            items(available, key = { "catalog-${it.modelId}" }) { spec -> LocalImageCatalogCard(spec, state, source, running, onSelect) }
            if (available.isEmpty()) item { Text("没有匹配的在线模型", style = MaterialTheme.typography.bodySmall) }
        }
        item {
            Text("其他执行方式", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Anima Harem", style = MaterialTheme.typography.titleMedium)
                Text("天玑 9400 / 9400+ · MT6991 · Neuron 8\n原生约 1MP，多比例画布，固定清单下载与断点恢复。", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !running, onClick = { onSelect(HAREM_ID) }) { Text(if (selectedId == HAREM_ID) "已选用" else "选用 Harem") }
                    OutlinedButton(onClick = onHarem) { Text("下载与管理") }
                }
            } }
        }
        item {
            TextButton(onClick = { showFormats = !showFormats }) { Text(if (showFormats) "收起格式与运行说明" else "格式与运行说明") }
            if (showFormats) {
            Text("SD1.5 / SDXL：MNN CPU、OpenCL GPU 或骁龙 QNN。\nAnima QNN：匹配 SoC 的骁龙模型包。\nZ-Image、FLUX.2 Klein、Qwen Image 2.1、Krea 2 Turbo：SM8750 / SM8850 等已列出的 Hexagon 执行档。",
                style = MaterialTheme.typography.bodySmall)
            Text("任务结束释放推理内存；加速设置控制任务内的加载复用。在线目录固定源版本，支持断点续传、SHA-256 校验和整套原子安装。导入及生成前仍逐文件校验。", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (importing) AlertDialog(onDismissRequest = { importing = false }, title = { Text("导入模型") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.heightIn(max = 520.dp).verticalScrollCompat()) {
            KiyoriCompactTextField(name, { name = it.take(80) }, label = { Text("模型名称") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text("选择模型包实际使用的格式", style = MaterialTheme.typography.titleSmall)
            LocalImageFormat.entries.forEach { format ->
                FilterChip(formatName == format.name, { formatName = format.name }, label = { Text(format.title) })
            }
            val format = LocalImageFormat.valueOf(formatName)
            if (format.qnn) KiyoriCompactTextField(soc, { soc = it.uppercase().take(24) }, label = { Text("编译目标 SoC，例如 SM8850") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text(if (format == LocalImageFormat.ANIMA_QNN)
                "支持固定尺寸包和原生多尺寸完整包。多尺寸包支持宽高各 8–2048、按 8 对齐；请保留模型发布者提供的完整文件。不会执行包内程序或脚本。"
                else "ZIP 可有一层外目录。必需文件：\n${format.requiredFiles.sorted().joinToString(", ")}\n可附带 VAE encoder、config.json、权重分片及 upscaler.bin。不会执行包内程序或脚本。", style = MaterialTheme.typography.bodySmall)
            Text("请确认模型的来源与许可，并预留完整解压空间。QNN 目标芯片必须来自模型发布说明，不能仅修改名称来转换。", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(enabled = name.isNotBlank() && (!LocalImageFormat.valueOf(formatName).qnn || soc.matches(Regex("SM[0-9]{4}[A-Z0-9-]*"))),
        onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }) { Text("选择 ZIP 并导入") } },
        dismissButton = { TextButton(onClick = { importing = false }) { Text("取消") } })
    deleting?.let { model -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除 ${model.name}？") },
        text = { Text("只删除这套已导入模型文件。作品、提示词和其他模型保留。原 ZIP 不受影响，可重新导入。") },
        confirmButton = { TextButton(onClick = { onDelete(model.id); deleting = null }) { Text("删除模型") } },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalImageAnimaDownloadCard(state: LocalImageLibraryState, running: Boolean, onSelect: (String) -> Unit, onClear: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) { LocalImageWorkspaceStore(context) }
    var source by rememberSaveable { mutableStateOf(preferences.downloadSource()) }
    var error by remember { mutableStateOf<String?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val entry = LocalImageDownloadCatalog.anima
    val installed = state.models.any { it.id == entry.modelId }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Anima · 骁龙 8 Elite Gen 5", style = MaterialTheme.typography.titleMedium)
        Text("Base v1 Turbo · 本机 NPU · 1024 × 1024\n6 步 · CFG 1 · Euler，安装后可直接修改提示词并生成。", style = MaterialTheme.typography.bodyMedium)
        if (!installed) {
            Text("下载 4.29 GB，模型约 5.73 GB；首次安装请预留至少 10.57 GB，续传会扣除已有下载。完成后清理下载包。", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { LocalImageDownloadSource.entries.forEach { value ->
                FilterChip(source == value, onClick = { source = value }, enabled = !state.busy, label = { Text(value.title) })
            } }
            Text("只访问所选下载源，使用应用的下载代理设置；不自动切换来源。完整 SHA-256 校验通过才安装。", style = MaterialTheme.typography.bodySmall)
        }
        Button(enabled = !state.busy && !running, modifier = Modifier.fillMaxWidth(), onClick = {
            if (installed) onSelect(entry.modelId) else scope.launch {
                try {
                    withContext(kotlinx.coroutines.Dispatchers.IO) { preferences.saveDownloadSource(source) }
                    ContextCompat.startForegroundService(context, Intent(context, LocalImageImportService::class.java)
                        .setAction(LocalImageImportService.DOWNLOAD_ANIMA).putExtra("source", source.name))
                } catch (failure: Exception) { error = localImageFailure(failure) }
            }
        }) { Text(if (installed) "使用 Anima 开始创作" else if (state.pendingDownloadBytes > 0) "继续下载并安装 Anima" else "一键下载并安装 Anima") }
        if (state.pendingDownloadBytes > 0 && !state.busy) {
            Text("已保留 ${state.pendingDownloadBytes / 1_000_000} MB，可继续下载或显式清理。", style = MaterialTheme.typography.bodySmall)
            TextButton(enabled = !running, onClick = { clearing = true }) { Text("清理未完成下载") }
        }
        Text("上游 Anima QNN 归档用于 8 Gen 3 及更新设备；本入口限定 SM8850 系列，使用随应用固定的 v81 运行库。引擎与模型各自许可继续适用。", style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    } }
    if (clearing) AlertDialog(onDismissRequest = { clearing = false }, title = { Text("清理 Anima 下载缓存？") },
        text = { Text("只删除此模型未完成或保留的下载包。已安装模型和作品保持不变。") },
        confirmButton = { TextButton(onClick = { clearing = false; onClear() }) { Text("清理") } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("取消") } })
}

internal val HAREM_ID = com.kiyori.data.anima.AnimaModelCatalog.harem1mp.id

internal fun localImageFailure(failure: Throwable): String {
    if (failure is kotlinx.coroutines.CancellationException) throw failure
    com.kiyori.platform.logging.KiyoriLogger.e("LocalImageWorkspace", "Operation failed (${failure.javaClass.simpleName})")
    return failure.message?.takeIf { it.matches(Regex("ANIMA_[A-Z0-9_]+")) }?.let(::localImageError) ?: "操作未完成，请检查文件或参数后重试。"
}

internal fun localImageError(code: String): String = when (code) {
    "ANIMA_LOCAL_SAMPLER_UNSUPPORTED" -> "此 DiT 执行档目前只使用 Euler，请选择 Euler 后生成。历史参数仍可查看。"
    "ANIMA_LOCAL_MODEL_CONFIG_INVALID" -> "模型包的 config.json 无法读取，请检查配置格式和大小后重新导入。"
    "ANIMA_LOCAL_LARGE_MEMORY_DEVICE_REQUIRED" -> "此加速模式需要 16GB 及以上物理内存。请在性能设置中关闭常驻模式。"
    "ANIMA_LOCAL_ACCELERATION_MEMORY_LOW", "ANIMA_FLEXIBLE_CACHE_MEMORY_LOW" -> "当前可用内存不足：通用 Anima 图复用需要至少2 GiB，固定模型或其他DiT整组常驻需要6 GiB。请关闭其他应用，或关闭对应加速选项后重试。"
    "ANIMA_FLEXIBLE_CACHE_BUDGET_EXCEEDED" -> "模型图超过所选缓存预算，请启用低内存模式。"
    "ANIMA_FLEXIBLE_HMX_RPC_BUSY" -> "DSP 注意力会话返回忙状态，本次生成已停止。请导出诊断，以核对独立会话与执行状态。"
    "ANIMA_FLEXIBLE_HMX_OPEN_FAILED" -> "无法建立 DSP 注意力会话，请导出诊断查看数值错误码。"
    "ANIMA_FLEXIBLE_HMX_EXECUTE_FAILED" -> "DSP 注意力执行失败，请导出诊断查看数值错误码与失败采样步。"
    "ANIMA_FLEXIBLE_HMX_CLOSE_FAILED" -> "DSP 注意力会话未能正常释放，本次未发布图像，请导出诊断。"
    "ANIMA_FLEXIBLE_MANIFEST_INVALID" -> "统一画布模型包的组件、图元数据或摘要不匹配，请重新导入完整模型包。"
    "ANIMA_FLEXIBLE_PROFILE_REQUIRED" -> "模型与执行档不匹配，请选择当前统一画布模型后重新生成。"
    "ANIMA_FLEXIBLE_PARAMETERS_INVALID" -> "此统一画布模型使用 Euler 文生图，宽高各不超过 2048 且按 8 对齐；请关闭过程预览、图生图和超分。"
    "ANIMA_NATIVE_GLOBAL_MODEL_REQUIRED" -> "需要匹配目标尺寸的全局原生模型。旧局部分块已停用，原有作品与参数仍保留。"
    "ANIMA_NATIVE_PARAMETERS_INVALID" -> "全局原生模型仅支持文生图，请关闭图生图、超分和过程预览，并选择该模型的已编译尺寸。"
    "ANIMA_CANVAS_INVALID" -> "画布不符合此模型的原生尺寸要求，请选择已编译尺寸或按要求输入宽高。"
    "ANIMA_LOCAL_IMG2IMG_UNSUPPORTED" -> "此模型包没有匹配的图像编码组件，无法使用底图。"
    "ANIMA_LOCAL_UPSCALER_REQUIRED" -> "此模型包没有可执行的超分组件，请关闭超分或主动选择完整模型。"
    "ANIMA_LOCAL_UPSCALE_SIZE" -> "超分输入最多 1MP；请关闭超分以生成当前高分辨率原图。"
    "ANIMA_LOCAL_ASPECT_ENCODER_REQUIRED" -> "此比例需要匹配的 VAE encoder；当前模型缺少该组件，请选择方形或导入完整模型。"
    "ANIMA_LOCAL_PARAMETERS_INVALID" -> "生成参数无效，请检查步数、CFG、种子与执行选项。"
    "ANIMA_PROMPT_INVALID" -> "请填写有效画面描述；正负描述各不超过 16 KiB。"
    "ANIMA_LOCAL_MODEL_FILES_MISSING" -> "模型文件不完整或格式选择不符，请核对模型包说明。"
    "ANIMA_LOCAL_ARCHIVE_INVALID" -> "模型包包含不允许的路径、重复文件或不支持的内容。"
    "ANIMA_LOCAL_INPUT_TOO_LARGE" -> "底图最长边需不超过 2048 像素。请先裁切或缩小图片。"
    "ANIMA_MODEL_IN_USE" -> "模型正在执行，请等待任务结束后再管理文件。"
    "ANIMA_DEVICE_UNSUPPORTED" -> "模型与当前设备不匹配，请在模型页查看执行要求。"
    "ANIMA_INSTALLED_FILE_CHANGED" -> "模型文件校验失败，请重新导入完整模型包。"
    "ANIMA_LOCAL_STREAM_INCOMPLETE" -> "推理流在返回完整作品前结束，本次没有发布新图片。"
    "ANIMA_LOCAL_INFERENCE_FAILED", "ANIMA_LOCAL_PROCESS_EXITED" -> "本地引擎执行失败，请核对格式、芯片及可用内存。"
    "ANIMA_QNN_MODEL_MAP_FAILED" -> "模型文件映射失败，请复制诊断日志查看文件大小与系统状态。"
    "ANIMA_QNN_BINARY_INFO_FAILED", "ANIMA_QNN_METADATA_INVALID" -> "模型 context 元数据读取失败，请复制诊断日志核对模型与运行时。"
    "ANIMA_QNN_CONTEXT_CREATE_FAILED", "ANIMA_QNN_INITIALIZATION_FAILED" -> "QNN 模型加载失败，请复制诊断日志查看失败阶段、状态码及内存。"
    "ANIMA_QNN_RUNTIME_API_MISSING" -> "QNN 运行时接口不完整，请核对当前应用构建。"
    "ANIMA_QNN_GRAPH_RETRIEVE_FAILED", "ANIMA_QNN_GRAPH_INDEX_INVALID", "ANIMA_QNN_TENSOR_SHAPE_INVALID" -> "模型图或张量与编译画布不匹配，请复制诊断日志核对。"
    "ANIMA_QNN_INPUT_BINDING_FAILED" -> "QNN 输入绑定校验失败，尚未执行模型图，请复制诊断日志核对张量及缓冲区。"
    "ANIMA_QNN_IO_ALLOCATION_FAILED", "ANIMA_LOCAL_ALLOCATION_FAILED", "ANIMA_QNN_CONTEXT_ALLOCATION_FAILED" -> "引擎内存分配失败，诊断日志中包含载入策略、阶段与内存采样。"
    "ANIMA_QNN_NONFINITE_INPUT", "ANIMA_QNN_NONFINITE_OUTPUT", "ANIMA_NATIVE_NONFINITE_INPUT",
    "ANIMA_NATIVE_NONFINITE_OUTPUT" -> "模型计算产生非有限数值，请使用修正精度计算的模型包；诊断包含失败阶段。"
    "ANIMA_QNN_GRAPH_SWITCH_UNSUPPORTED" -> "当前运行时不支持原生模型的按需载入，请提供完整诊断日志。"
    "ANIMA_QNN_CONTEXT_POLICY_INVALID", "ANIMA_QNN_PERSISTENT_BINARY_REQUIRED" -> "原生模型的持久映射或载入配置无效，请提供完整诊断日志。"
    "ANIMA_QNN_GRAPH_EXECUTE_FAILED" -> "QNN 图执行失败，请复制诊断日志查看对应图及状态码。"
    "ANIMA_LOCAL_DIAGNOSTIC_INVALID" -> "引擎诊断协议无效，请核对应用与原生引擎构建。"
    "ANIMA_LOCAL_UPSCALE_FAILED", "ANIMA_LOCAL_POSTPROCESS_FAILED" -> "派生处理未完成，生成的原始作品已保留。"
    "ANIMA_OPERATION_CANCELLED" -> "任务已取消。"
    "ANIMA_LOCAL_DOWNLOAD_DIGEST_MISMATCH" -> "下载包摘要与固定来源不一致，已移除这份无效下载。请检查所选来源后重试。"
    "ANIMA_LOCAL_DOWNLOAD_CLEANUP_FAILED" -> "模型文件保持可用，但下载缓存未能清理，可稍后在模型页重试清理。"
    "ANIMA_LOCAL_DOWNLOAD_IO_FAILED" -> "网络传输或存储写入中断，已保留已有下载。请检查网络、下载代理及可用空间，再继续下载。"
    "ANIMA_LOCAL_DOWNLOAD_PROTOCOL_INVALID", "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" -> "下载源返回的范围、长度或编码不符合固定模型要求。已有断点保留，请核对所选来源后重试。"
    "ANIMA_INSTALL_SPACE_REQUIRED" -> "可用存储空间不足。请为完整模型预留解压空间及余量；下载还需要同时存放模型压缩包。"
    else -> if (code.startsWith("ANIMA_LOCAL_DOWNLOAD_HTTP_")) "下载源返回 HTTP ${code.substringAfterLast('_')}，已有断点保留。请检查网络及所选来源后继续下载。"
        else "操作未完成（$code）。请检查模型、内存和设备信息。"
}
