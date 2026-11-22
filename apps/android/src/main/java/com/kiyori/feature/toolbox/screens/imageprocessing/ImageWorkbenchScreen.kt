package com.kiyori.feature.toolbox.screens.imageprocessing

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.kiyori.data.imageprocessing.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.*
import com.kiyori.ui.components.KiyoriAlertDialog
import java.io.File
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImageWorkbenchScreen(tool: ImageTool) {
    val context = LocalContext.current
    val vm: ImageWorkbenchViewModel = viewModel(key = "image-workbench-${tool.name}") {
        ImageWorkbenchViewModel(context.applicationContext as android.app.Application, tool)
    }
    val state by vm.state.collectAsState()
    val visible = LocalIsCurrentScreen.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var cancelDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var previewFile by remember { mutableStateOf<File?>(null) }
    var pendingExportName by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val busy = state.busy || pickerOpen
    val select = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> pickerOpen = false; vm.importImages(uris) }
    val onExport: (android.net.Uri?) -> Unit = { uri ->
        pickerOpen = false
        val product = state.products.firstOrNull { it.file.name == pendingExportName }; pendingExportName = null
        if (uri != null && product != null) vm.exportTo(product, uri)
    }
    val exportPng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png"), onExport)
    val exportJpeg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg"), onExport)
    val exportWebp = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/webp"), onExport)
    RegisterRouteBackGuard { if (previewFile != null) { previewFile = null; false } else if (state.busy) { cancelDialog = true; false } else true }
    BackHandler(visible && state.busy) { cancelDialog = true }
    LaunchedEffect(visible) { if (!visible) vm.cancel() }
    DisposableEffect(vm, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) vm.cancel() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); vm.cancel() }
    }
    val product = state.products.getOrNull(vm.selectedProduct)

    val validation = vm.validation()
    val quickValidation = if (tool == ImageTool.COMPRESS) vm.validation(quick = true) else null
    val modelReady = tool != ImageTool.UPSCALE || vm.enlargeMethod == EnlargeMethod.PIXELS || vm.modelId in state.installed
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        LazyColumn(Modifier.widthIn(max = 920.dp).weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.primaryContainer) {
                        Icon(when (tool) { ImageTool.STITCH -> Icons.Outlined.ViewAgenda; ImageTool.COMPRESS -> Icons.Outlined.PhotoSizeSelectSmall; ImageTool.UPSCALE -> Icons.Outlined.AutoAwesome },
                            null, Modifier.padding(14.dp).size(28.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tool.title, style = MaterialTheme.typography.titleLarge)
                        Text(tool.intro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (tool == ImageTool.UPSCALE) item {
                ToolboxSection("放大方式") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { EnlargeMethod.entries.forEach { method ->
                        FilterChip(vm.enlargeMethod == method, enabled = !busy, onClick = { vm.enlargeMethod = method }, label = { Text(method.title) })
                    } }
                    Text(if (vm.enlargeMethod == EnlargeMethod.AI) "AI 模型重建细节，按模型的固定倍率放大。" else "直接按指定像素插值放大，无需下载模型。", style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                ToolboxSection("原始图片 · ${state.inputs.size} / 24", Icons.Outlined.Collections) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton(enabled = !busy && state.inputs.size < 24, onClick = { pickerOpen = true; select.launch(arrayOf("image/*")) }) {
                            Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (state.inputs.isEmpty()) "选择图片" else "添加图片")
                        }
                        if (state.inputs.isNotEmpty()) TextButton(enabled = !busy, onClick = vm::clearInputs) { Text("清空选择") }
                    }
                    if (state.inputs.isEmpty()) Text("支持系统相册与文件。原文件始终保留；动画图片仅处理静态首帧。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else Text("${imageBytes(state.inputs.sumOf { it.bytes })} · 按下方顺序处理${if (tool == ImageTool.STITCH) "，可用箭头调整位置" else "，支持批量"}。", style = MaterialTheme.typography.bodySmall)
                }
            }
            itemsIndexed(state.inputs, key = { _, input -> input.id }) { index, input ->
                Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AsyncImage(input.file, "查看第 ${index + 1} 张原图", Modifier.size(56.dp).clip(KiyoriUiShapes.control).clickable { previewFile = input.file }, contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f)) {
                            Text("${index + 1}. ${input.name}", style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                            Text("${input.size.width} × ${input.size.height} · ${imageBytes(input.bytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (tool == ImageTool.STITCH) Column {
                            IconButton(enabled = !busy && index > 0, onClick = { vm.move(input.id, -1) }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.KeyboardArrowUp, "上移第 ${index + 1} 张图片") }
                            IconButton(enabled = !busy && index < state.inputs.lastIndex, onClick = { vm.move(input.id, 1) }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.KeyboardArrowDown, "下移第 ${index + 1} 张图片") }
                        }
                        IconButton(enabled = !busy, onClick = { vm.remove(input.id) }) { Icon(Icons.Outlined.Close, "移除第 ${index + 1} 张图片") }
                    }
                }
            }
            if (tool == ImageTool.UPSCALE && vm.enlargeMethod == EnlargeMethod.AI) item { ModelSection(vm, state, busy, onDelete = { deleteDialog = true }) }
            if (tool == ImageTool.STITCH) item { StitchSection(vm, state, busy) }
            if (tool == ImageTool.COMPRESS || tool == ImageTool.UPSCALE && vm.enlargeMethod == EnlargeMethod.PIXELS) item { ResizeSection(vm, state, busy) }
            if (tool != ImageTool.UPSCALE || vm.enlargeMethod == EnlargeMethod.PIXELS) item { OutputSection(vm, busy) }
            item {
                ToolboxSection {
                    if (!state.busy) {
                        Text(when (tool) {
                            ImageTool.COMPRESS -> "一键压缩使用 JPEG / 80% 品质，保持每张图片的原始像素；透明区域按所选底色合成。文件大小以实际结果为准。"
                            ImageTool.STITCH -> "生成后先预览，再保存。总输出最多 3200 万像素、单边 32768 像素，设备内存不足时会明确提示。"
                            ImageTool.UPSCALE -> "图片不上传。首次运行可能较慢；AI 放大会生成新细节，质量与耗时取决于模型及设备。离开页面或进入后台会停止当前任务，下载断点保留，可返回后继续。"
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            state.error?.let { error -> item {
                Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.errorContainer) {
                    Column(Modifier.padding(12.dp)) {
                        Text(error, color = MaterialTheme.colorScheme.onErrorContainer)
                        TextButton(onClick = vm::dismissError) { Text("知道了") }
                    }
                }
            } }
            state.message?.let { message -> item { Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) } }
            if (product != null) item(key = "result") {
                ToolboxSection("处理结果 · ${vm.selectedProduct + 1} / ${state.products.size}", Icons.Outlined.CheckCircle) {
                    Text(state.completedRecipe, style = MaterialTheme.typography.labelLarge)
                    if (state.completedSignature != vm.signature()) Text("参数或原图已改变。下方保留上次完成的结果，点击处理可更新。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                    val before = if (tool == ImageTool.STITCH) null else state.completedInputs.getOrNull(vm.selectedProduct)?.file
                    ComparisonPreview(product.file, before, Modifier.fillMaxWidth().height(280.dp))
                    Text("${product.size.width} × ${product.size.height} · ${product.format.title} · ${imageBytes(product.file.length())}", style = MaterialTheme.typography.bodyMedium)
                    val change = if (product.sourceBytes > 0) 100.0 * (product.sourceBytes - product.file.length()) / product.sourceBytes else 0.0
                    Text(if (change >= 0) "比原始文件减小 %.1f%%".format(change) else "比原始文件增大 %.1f%%".format(-change), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.products.size > 1) {
                            OutlinedButton(enabled = !busy && vm.selectedProduct > 0, onClick = { vm.selectedProduct-- }) { Text("上一张") }
                            OutlinedButton(enabled = !busy && vm.selectedProduct < state.products.lastIndex, onClick = { vm.selectedProduct++ }) { Text("下一张") }
                        }
                        TextButton(onClick = { previewFile = product.file }) { Icon(Icons.Outlined.ZoomIn, null); Text("放大查看") }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (Build.VERSION.SDK_INT >= 29) Button(enabled = !busy && state.exported.size < state.products.size, onClick = vm::exportAll) {
                            Icon(Icons.Outlined.SaveAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(if (state.products.size > 1) "全部保存到相册" else "保存到相册")
                        }
                        OutlinedButton(enabled = !busy, onClick = {
                            pendingExportName = product.file.name; pickerOpen = true
                            val name = "Kiyori_${System.currentTimeMillis()}.${product.format.extension}"
                            when (product.format) { ImageOutputFormat.PNG -> exportPng.launch(name); ImageOutputFormat.JPEG -> exportJpeg.launch(name); ImageOutputFormat.WEBP -> exportWebp.launch(name) }
                        }) { Text("当前图片另存为") }
                        OutlinedButton(enabled = !busy, onClick = { vm.share(product) }) { Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Text("分享") }
                    }
                    Text("${if (product.file.name in state.saved) "当前图片已保存。" else "当前图片尚未保存。"}已保存 ${state.saved.size} / ${state.products.size} 张。处理结果保留在本次会话中；退出前请保存。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
        Surface(Modifier.fillMaxWidth(), tonalElevation = 3.dp) {
            Column(Modifier.widthIn(max = 920.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.busy) {
                    Text(state.stage, style = MaterialTheme.typography.bodySmall)
                    state.progress?.let { LinearProgressIndicator(progress = { it }, Modifier.fillMaxWidth()) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                    OutlinedButton(enabled = !state.cancelling, onClick = { cancelDialog = true }) { Text(if (state.cancelling) "正在取消…" else "取消操作") }
                } else {
                    state.error?.let { error ->
                        Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { scope.launch { listState.animateScrollToItem((listState.layoutInfo.totalItemsCount - if (product != null) 3 else 2).coerceAtLeast(0)) } }) { Text("查看错误详情") }
                    }
                    state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    if (validation != null) Text(validation, style = MaterialTheme.typography.bodySmall, color = if (state.inputs.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                    else if (!modelReady) Text("请先下载所选模型，再开始 AI 放大。", style = MaterialTheme.typography.bodySmall)
                    else Text("${if (tool == ImageTool.STITCH) 1 else state.inputs.size} 张输出 · ${vm.outputSizes().first().let { "${it.width} × ${it.height}" }}${if (state.inputs.size > 1 && tool != ImageTool.STITCH) "（首张）" else ""}", style = MaterialTheme.typography.labelSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (tool == ImageTool.COMPRESS) FilledTonalButton(enabled = !busy && quickValidation == null, onClick = { vm.process(quick = true) }) { Icon(Icons.Outlined.Bolt, null, Modifier.size(18.dp)); Text("一键压缩") }
                        Button(enabled = !busy && validation == null && modelReady, onClick = { vm.process() }) {
                            Text(when (tool) { ImageTool.STITCH -> "生成拼接图片"; ImageTool.COMPRESS -> "按设置处理"; ImageTool.UPSCALE -> if (vm.enlargeMethod == EnlargeMethod.AI) "开始 AI 放大" else "按像素放大" })
                        }
                        if (product != null) TextButton(onClick = { scope.launch { listState.animateScrollToItem((listState.layoutInfo.totalItemsCount - 2).coerceAtLeast(0)) } }) { Text("查看结果") }
                    }
                    if (tool == ImageTool.COMPRESS && quickValidation != null && state.inputs.isNotEmpty()) Text("一键压缩：$quickValidation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (cancelDialog) KiyoriAlertDialog(onDismissRequest = { cancelDialog = false }, icon = { Icon(Icons.Outlined.StopCircle, null) },
        title = { Text("取消当前操作？") }, text = { Text("等待当前处理停止后即可离开。原图和上一次完整结果会保留，模型下载可继续。") },
        confirmButton = { TextButton(onClick = { cancelDialog = false; vm.cancel() }) { Text("取消操作") } },
        dismissButton = { TextButton(onClick = { cancelDialog = false }) { Text("继续处理") } })
    if (deleteDialog) KiyoriAlertDialog(onDismissRequest = { deleteDialog = false }, title = { Text("删除所选模型？") },
        text = { Text("删除“${vm.selectedModel?.name.orEmpty()}”及其下载断点，其他模型和图片会保留。") },
        confirmButton = { TextButton(onClick = { deleteDialog = false; vm.deleteModel() }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text("保留") } })
    previewFile?.let { file -> ImageZoomDialog(file) { previewFile = null } }
}

@Composable
private fun StitchSection(vm: ImageWorkbenchViewModel, state: ImageWorkbenchState, busy: Boolean) {
    ToolboxSection("拼接布局", Icons.Outlined.Dashboard) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { StitchDirection.entries.forEach { value ->
            FilterChip(vm.direction == value, onClick = { vm.direction = value }, enabled = !busy, label = { Text(value.title) })
        } }
        ToggleRow("对齐图片边缘", "保持比例，统一到最小的${if (vm.direction == StitchDirection.VERTICAL) "宽度" else "高度"}；关闭后原尺寸居中排列。", vm.uniform, !busy) { vm.uniform = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelField(vm.gap, { vm.gap = it }, "间距 / px", Modifier.weight(1f), !busy)
            PixelField(vm.margin, { vm.margin = it }, "边距 / px", Modifier.weight(1f), !busy)
        }
        if (state.inputs.size >= 2) {
            val result = runCatching { vm.outputSizes().first() }
            Text(result.fold({ "预计输出 ${it.width} × ${it.height} 像素" }, { it.message ?: "请检查布局参数。" }),
                style = MaterialTheme.typography.bodySmall, color = if (result.isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ResizeSection(vm: ImageWorkbenchViewModel, state: ImageWorkbenchState, busy: Boolean) {
    ToolboxSection("重设大小", Icons.Outlined.AspectRatio) {
        state.inputs.firstOrNull()?.let { Text("原始像素 ${it.size.width} × ${it.size.height}", style = MaterialTheme.typography.bodyMedium) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ImageResizeMode.entries.forEach { mode ->
            FilterChip(vm.resizeMode == mode, onClick = { vm.resizeMode = mode }, enabled = !busy, label = { Text(mode.title) })
        } }
        if (vm.resizeMode == ImageResizeMode.PERCENT) {
            PixelField(vm.percent, { vm.percent = it }, "每张原图的百分比 / %", Modifier.fillMaxWidth(), !busy)
            Text("按每张原图分别等比缩放，适合尺寸不同的批量图片。", style = MaterialTheme.typography.bodySmall)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelField(vm.width, vm::editWidth, "宽度 / px", Modifier.weight(1f), !busy)
                PixelField(vm.height, vm::editHeight, "高度 / px", Modifier.weight(1f), !busy)
            }
            ToggleRow("锁定宽高比", "锁定时同步另一边；批量使用最后编辑的${if (vm.widthChanged) "宽度" else "高度"}，保持每张原图比例。解锁时统一为指定宽高。", vm.ratioLocked, !busy, vm::toggleRatio)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (if (vm.tool == ImageTool.UPSCALE) listOf(125, 150, 200, 400) else listOf(25, 50, 75, 100)).forEach { percent -> SuggestionChip(enabled = !busy && state.inputs.isNotEmpty(), onClick = { vm.scale(percent) }, label = { Text("$percent%") }) }
            TextButton(enabled = !busy && state.inputs.isNotEmpty(), onClick = vm::resetDimensions) { Text("恢复原始像素") }
        }
        Text("比例按钮作用于每张原图。解锁比例可能拉伸图片；输出最多 3200 万像素。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OutputSection(vm: ImageWorkbenchViewModel, busy: Boolean) {
    ToolboxSection("导出格式与底色", Icons.Outlined.Palette) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ImageOutputFormat.entries.forEach { value ->
            FilterChip(vm.format == value, onClick = { vm.format = value }, enabled = !busy, label = { Text(value.title) })
        } }
        if (vm.format != ImageOutputFormat.PNG) {
            Text("图像品质 · ${vm.quality.toInt()}%", style = MaterialTheme.typography.labelLarge)
            Slider(vm.quality, { vm.quality = it }, enabled = !busy, valueRange = 10f..100f, steps = 89)
            Text("较低品质通常更省空间；像素不变也能压缩。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Text("PNG 无损编码，保留透明度；文件大小可能增加。", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("白色" to android.graphics.Color.WHITE, "黑色" to android.graphics.Color.BLACK, "透明" to android.graphics.Color.TRANSPARENT).forEach { (title, color) ->
                FilterChip(vm.background == color, enabled = !busy && (vm.format != ImageOutputFormat.JPEG || color != 0), onClick = { vm.background = color }, label = { Text(title) })
            }
        }
        if (vm.format == ImageOutputFormat.JPEG) Text("JPEG 不支持透明，选择透明底色时将按白色合成。", style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSection(vm: ImageWorkbenchViewModel, state: ImageWorkbenchState, busy: Boolean, onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var installedOnly by rememberSaveable { mutableStateOf(false) }
    ToolboxSection("超分模型", Icons.Outlined.AutoAwesome) {
        val model = vm.selectedModel
        if (state.catalog == null) { Text(if (state.busy) "正在读取模型目录…" else "模型目录读取失败"); TextButton(enabled = !busy, onClick = vm::reloadModels) { Text("重新读取") } }
        else {
            OutlinedCard(onClick = { expanded = true }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.card) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(model?.name ?: "选择模型", style = MaterialTheme.typography.titleSmall)
                        model?.let { Text("${it.description} · ${it.engine.uppercase()} · ${if (it.id in state.installed) "已安装" else "未下载"}", style = MaterialTheme.typography.bodySmall) }
                    }
                    Icon(Icons.Outlined.UnfoldMore, "选择模型")
                }
            }
            if (model != null) {
                Text("${model.scale}× 放大 · 下载 ${imageBytes(model.downloadBytes)} · 安装 ${imageBytes(model.installedBytes)}", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (model.id !in state.installed) Button(enabled = !busy, onClick = vm::installModel) {
                        Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Text(if (model.id in state.partial) "继续下载" else "一键下载模型")
                    }
                    if (model.id in state.installed || model.id in state.partial) TextButton(enabled = !busy, onClick = onDelete) { Text("删除模型") }
                }
                Text("模型来自 RealSR-NCNN-Android 1.13.2 官方发布包，下载后校验 SHA-256。仅下载所选模型；进入页面不会联网。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.inputs.firstOrNull()?.let {
                    val width = it.size.width.toLong() * model.scale; val height = it.size.height.toLong() * model.scale
                    Text("首张输出 $width × $height 像素", style = MaterialTheme.typography.bodySmall,
                        color = if (width * height <= 32_000_000 && width <= 32768 && height <= 32768) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "收起运行选项" else "运行选项") }
                if (advanced) {
                    Text("推理后端", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (if (model.engine == "mnn") listOf("vulkan", "opencl", "cpu") else listOf("vulkan", "cpu")).forEach { value ->
                            FilterChip(vm.backend == value, enabled = !busy, onClick = { vm.backend = value }, label = { Text(when (value) { "vulkan" -> "Vulkan GPU"; "opencl" -> "OpenCL GPU"; else -> "CPU" }) })
                        }
                    }
                    Text("分块大小 · 较小分块更省显存", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(32, 64, 128, 200).forEach { value -> FilterChip(vm.tile == value, onClick = { vm.tile = value }, enabled = !busy, label = { Text("$value") }) } }
                    if (model.engine != "mnn") {
                        Text("CPU 线程 · ${vm.threads}", style = MaterialTheme.typography.labelLarge)
                        Slider(vm.threads.toFloat(), { vm.threads = it.toInt() }, enabled = !busy, valueRange = 1f..8f, steps = 6)
                        ToggleRow("TTA 增强", "多方向推理后合成，耗时与内存明显增加。", vm.tta, !busy) { vm.tta = it }
                    }
                    Text("后端按所选参数提交给参考引擎，不自动重试其他后端。MNN 内部实际调度由其运行时决定。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (expanded) com.kiyori.ui.components.KiyoriModalBottomDrawer(onDismissRequest = { expanded = false }) { dismissDrawer ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("选择超分模型", style = MaterialTheme.typography.titleLarge)
            KiyoriCompactTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("搜索模型、倍率或用途") }, singleLine = true)
            FilterChip(installedOnly, onClick = { installedOnly = !installedOnly }, label = { Text("已安装 · ${state.installed.size}") })
            val models = state.catalog?.models.orEmpty().filter { (!installedOnly || it.id in state.installed) && (it.name + " " + it.scale + "x " + it.scale + "× " + it.description + " " + it.engine).contains(query.trim(), true) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                if (models.isEmpty()) item { Text("没有匹配的模型。", Modifier.padding(16.dp)) }
                itemsIndexed(models, key = { _, value -> value.id }) { _, value ->
                    ListItem(headlineContent = { Text(value.name) }, supportingContent = { Text("${value.description} · ${value.scale}× · ${imageBytes(value.downloadBytes)}${if (value.id in state.installed) " · 已安装" else if (value.id in state.partial) " · 可继续下载" else ""}") },
                        trailingContent = { RadioButton(value.id == vm.modelId, onClick = null) },
                        modifier = Modifier.fillMaxWidth().clip(KiyoriUiShapes.control).selectable(value.id == vm.modelId, role = Role.RadioButton, onClick = { vm.selectModel(value); dismissDrawer() }))
                }
            }
        }
    }
}

@Composable
private fun PixelField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier, enabled: Boolean) {
    KiyoriCompactTextField(value, { if (it.length <= 7 && it.all(Char::isDigit)) onChange(it) }, modifier,
        label = { Text(label) }, singleLine = true, enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, style = MaterialTheme.typography.bodyMedium); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun ComparisonPreview(after: File, before: File?, modifier: Modifier) {
    var compare by remember(after) { mutableStateOf(false) }
    var fraction by remember(after) { mutableFloatStateOf(0.5f) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val checker = MaterialTheme.colorScheme.outlineVariant
        Box(modifier.clip(KiyoriUiShapes.card).background(MaterialTheme.colorScheme.surfaceContainerLowest).drawBehind {
            val cell = 12.dp.toPx()
            for (y in 0..(size.height / cell).toInt()) for (x in 0..(size.width / cell).toInt())
                if ((x + y) % 2 == 0) drawRect(checker, Offset(x * cell, y * cell), Size(cell, cell))
        }) {
            AsyncImage(after, "处理后的图片", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            if (compare && before != null) AsyncImage(before, "左侧为原图，右侧为处理结果", Modifier.fillMaxSize().drawWithContent {
                clipRect(right = size.width * fraction) { this@drawWithContent.drawContent() }
                drawLine(Color.White, Offset(size.width * fraction, 0f), Offset(size.width * fraction, size.height), 3.dp.toPx())
            }, contentScale = ContentScale.Fit)
        }
        if (before != null) {
            ToggleRow("原图与结果对比", "开启后滑动分界线；两图分别完整适配预览区。", compare, true) { compare = it }
            if (compare) { Slider(fraction, { fraction = it }); Text("左：原图 · 右：处理结果", style = MaterialTheme.typography.labelSmall) }
        }
    }
}

@Composable
private fun ImageZoomDialog(file: File, onDismiss: () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("双指缩放 · ${(zoom * 100).toInt()}%\n屏幕采样预览，导出保留完整像素", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { zoom = 1f; pan = Offset.Zero }) { Text("复位") }
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭预览") }
                }
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(0.dp)).pointerInput(file) {
                    detectTapGestures(onDoubleTap = { zoom = if (zoom == 1f) 2.5f else 1f; pan = Offset.Zero })
                }.pointerInput(file) {
                    detectTransformGestures { _, shift, scale, _ -> zoom = (zoom * scale).coerceIn(1f, 8f); pan = if (zoom == 1f) Offset.Zero else (pan + shift).let {
                        Offset(it.x.coerceIn(-size.width * (zoom - 1) / 2, size.width * (zoom - 1) / 2), it.y.coerceIn(-size.height * (zoom - 1) / 2, size.height * (zoom - 1) / 2))
                    } }
                }) { AsyncImage(file, "图片全屏预览", Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }, contentScale = ContentScale.Fit) }
            }
        }
    }
}
