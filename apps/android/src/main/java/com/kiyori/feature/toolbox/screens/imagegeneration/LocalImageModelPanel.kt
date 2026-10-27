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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kiyori.data.imagegeneration.*
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.runtime.imagegeneration.LocalImageImportService

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalImageModelPanel(state: LocalImageLibraryState, selectedId: String, running: Boolean,
    onSelect: (String) -> Unit, onHarem: () -> Unit, onDelete: (String) -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var importing by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var formatName by rememberSaveable { mutableStateOf(LocalImageFormat.SD15_MNN.name) }
    var soc by rememberSaveable { mutableStateOf(currentLocalImageSoc()) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<LocalImageModel?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            ContextCompat.startForegroundService(context, Intent(context, LocalImageImportService::class.java).setData(uri)
                .putExtra("name", name.trim()).putExtra("format", formatName).putExtra("soc", soc.trim().uppercase()))
            importing = false
        } catch (failure: Exception) { error = localImageFailure(failure) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("模型", style = MaterialTheme.typography.headlineSmall)
            Text("按模型格式与当前设备匹配执行方式。导入的是完整模型包，原始检查点需要先转换。", style = MaterialTheme.typography.bodyMedium)
        }
        item {
            Button(enabled = !state.busy && !running && Build.VERSION.SDK_INT >= 35, onClick = { importing = true }, modifier = Modifier.fillMaxWidth()) { Text("导入完整模型 ZIP") }
            if (Build.VERSION.SDK_INT < 35) Text("模型导入和生成需要 Android 15 及以上；当前仍可浏览历史作品。", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { uriHandler.openUri("https://github.com/xororz/local-dream#user-guide") }) { Text("模型格式与获取指南") }
        }
        item {
            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Anima Harem", style = MaterialTheme.typography.titleMedium)
                Text("天玑 9400 / 9400+ · MT6991 · Neuron 8\n原生约 1MP，多比例画布，固定清单下载与断点恢复。", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !running, onClick = { onSelect(HAREM_ID) }) { Text(if (selectedId == HAREM_ID) "已选用" else "选用 Harem") }
                    OutlinedButton(onClick = onHarem) { Text("下载与管理") }
                }
            } }
        }
        items(state.models, key = { it.id }) { model ->
            OutlinedCard(Modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(containerColor =
                if (selectedId == model.id) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(model.name, style = MaterialTheme.typography.titleMedium)
                    Text(model.format.title, style = MaterialTheme.typography.labelLarge)
                    Text("${String.format(java.util.Locale.ROOT, "%.2f", model.bytes / 1e9)} GB · ${model.files.size} 文件" +
                        if (model.targetSoc.isNotEmpty()) " · ${model.targetSoc}" else "", style = MaterialTheme.typography.bodySmall)
                    Text(buildList { add("文生图"); if (model.img2img) add(if (model.format.referenceEdit) "参考图编辑" else "图生图"); if (model.upscaler) add("4× 超分") }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    model.unsupportedReason()?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !running && !state.busy, onClick = { onSelect(model.id) }) { Text(if (selectedId == model.id) "已选用" else "选用模型") }
                        TextButton(enabled = !running && !state.busy, onClick = { deleting = model }) { Text("删除文件") }
                    }
                }
            }
        }
        item {
            Text("支持的格式", style = MaterialTheme.typography.titleMedium)
            Text("SD1.5 / SDXL：MNN CPU、OpenCL GPU 或骁龙 QNN。\nAnima QNN：匹配 SoC 的骁龙模型包。\nZ-Image、FLUX.2 Klein、Qwen Image 2.1、Krea 2 Turbo：SM8750 / SM8850 等已列出的 Hexagon 执行档。",
                style = MaterialTheme.typography.bodySmall)
            Text("本地引擎在任务开始时加载、结束后卸载，释放推理内存。不会常驻多个模型。导入时计算 SHA-256，生成前逐文件复核。", style = MaterialTheme.typography.bodySmall)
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
            Text("ZIP 可有一层外目录。必需文件：\n${format.requiredFiles.sorted().joinToString(", ")}\n可附带 VAE encoder、config.json、权重分片及 upscaler.bin。不会执行包内程序或脚本。", style = MaterialTheme.typography.bodySmall)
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

internal val HAREM_ID = com.kiyori.data.anima.AnimaModelCatalog.harem1mp.id

internal fun localImageFailure(failure: Throwable): String {
    if (failure is kotlinx.coroutines.CancellationException) throw failure
    com.kiyori.platform.logging.KiyoriLogger.e("LocalImageWorkspace", "Operation failed (${failure.javaClass.simpleName})")
    return failure.message?.takeIf { it.matches(Regex("ANIMA_[A-Z0-9_]+")) }?.let(::localImageError) ?: "操作未完成，请检查文件或参数后重试。"
}

internal fun localImageError(code: String): String = when (code) {
    "ANIMA_LOCAL_MODEL_FILES_MISSING" -> "模型文件不完整或格式选择不符，请核对模型包说明。"
    "ANIMA_LOCAL_ARCHIVE_INVALID" -> "模型包包含不允许的路径、重复文件或不支持的内容。"
    "ANIMA_LOCAL_INPUT_TOO_LARGE" -> "底图最长边需不超过 2048 像素。请先裁切或缩小图片。"
    "ANIMA_MODEL_IN_USE" -> "模型正在执行，请等待任务结束后再管理文件。"
    "ANIMA_DEVICE_UNSUPPORTED" -> "模型与当前设备不匹配，请在模型页查看执行要求。"
    "ANIMA_INSTALLED_FILE_CHANGED" -> "模型文件校验失败，请重新导入完整模型包。"
    "ANIMA_LOCAL_STREAM_INCOMPLETE" -> "推理流在返回完整作品前结束，本次没有发布新图片。"
    "ANIMA_LOCAL_INFERENCE_FAILED", "ANIMA_LOCAL_PROCESS_EXITED" -> "本地引擎执行失败，请核对格式、芯片及可用内存。"
    "ANIMA_LOCAL_UPSCALE_FAILED", "ANIMA_LOCAL_POSTPROCESS_FAILED" -> "派生处理未完成，生成的原始作品已保留。"
    "ANIMA_OPERATION_CANCELLED" -> "任务已取消。"
    else -> "操作未完成（$code）。请检查模型、内存和设备信息。"
}
