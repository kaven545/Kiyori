package com.kiyori.feature.toolbox.screens.anima

import android.app.ActivityManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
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
import com.kiyori.integration.anima.AnimaGenerationCoordinator
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriCompactTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AnimaLocalGenerationScreen() {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val library = remember(context) { AnimaModelRepository.get(context) }
    val coordinator = remember(context) { AnimaGenerationCoordinator.get(context) }
    val models by library.state.collectAsState()
    val generation by coordinator.state.collectAsState()
    val scope = rememberCoroutineScope()
    var modelPage by rememberSaveable { mutableStateOf(false) }
    var prompt by rememberSaveable { mutableStateOf("") }
    var seed by rememberSaveable { mutableStateOf("0") }
    var steps by rememberSaveable { mutableStateOf(8) }
    // 镜像可能携带临时查询凭据；仅保存在页面内存，不写入可恢复状态。
    var mirror by remember { mutableStateOf("") }
    var selectedModelId by rememberSaveable { mutableStateOf(AnimaModelCatalog.turbo512.id) }
    var pendingImportModelId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportResultId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteModelId by remember { mutableStateOf<String?>(null) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<AnimaSavedImage?>(null) }
    val model = models.models.single { it.catalog.id == selectedModelId }
    val busy = generation.running || models.operation != null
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
        pendingExportResultId = null
        if (uri != null && id != null) scope.launch {
            try { withContext(Dispatchers.IO) {
                val image = AnimaResultStore(KiyoriPaths.animaResultsDir(context)).get(id)
                context.contentResolver.openOutputStream(uri, "w").use { output ->
                    require(output != null)
                    image.image.inputStream().use { it.copyTo(output) }
                }
            } } catch (failure: Exception) {
                KiyoriLogger.e("AnimaScreen", "Image export failed (${failure.javaClass.simpleName})")
                localError = "图片导出失败，请检查所选位置是否可写。"
            }
        }
    }
    LaunchedEffect(generation.resultId) {
            try { saved = withContext(Dispatchers.IO) {
                val results = AnimaResultStore(KiyoriPaths.animaResultsDir(context))
                generation.resultId?.let(results::get) ?: results.latest()
            } }
            catch (failure: Exception) {
                KiyoriLogger.e("AnimaScreen", "Result lookup failed (${failure.javaClass.simpleName})")
                localError = "生成结果读取失败。"
            }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !modelPage, onClick = { modelPage = false }, label = { Text("生成") })
            FilterChip(selected = modelPage, onClick = { modelPage = true }, label = { Text("模型库") })
        }
        Text(model.catalog.title, style = MaterialTheme.typography.titleMedium)
        if (models.models.size > 1) models.models.forEach { row ->
            FilterChip(selected = row.catalog.id == selectedModelId, enabled = !busy,
                onClick = { selectedModelId = row.catalog.id; mirror = "" }, label = { Text(row.catalog.title) })
        }
        Text("实验版本：DiT 使用天玑 NPU，文本编码与解码在 CPU 执行。模型的画质、速度及温度仍待真机验收。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (modelPage) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(model.catalog.title, style = MaterialTheme.typography.titleSmall)
                    Text("Built on NVIDIA Cosmos", style = MaterialTheme.typography.bodySmall)
                    Text(when { model.damaged -> "模型损坏，请删除后重新导入"; model.installed -> "已安装 · 生成前完整校验"; else -> "未安装 · 下载包 ${decimalGb(model.catalog.archiveBytes)} GB" })
                    Text("首次安装至少需 ${decimalGb(model.catalog.archiveBytes * 2 + 512L * 1024 * 1024)} GB 可用存储空间。支持导入已校验的 .anima.zip 模型包，或从你提供的 HTTPS 镜像下载同一模型包。",
                        style = MaterialTheme.typography.bodySmall)
                    Text("传输与安装期间显示前台服务通知，可从通知取消。进程被系统结束后需要重新发起，不支持断点续传。后台与息屏运行仍待真机验收。",
                        style = MaterialTheme.typography.bodySmall)
                    if (model.installed) {
                        OutlinedButton(enabled = !busy, onClick = { deleteModelId = model.catalog.id }) { Text("删除模型") }
                    } else {
                        OutlinedButton(enabled = !busy, onClick = {
                            pendingImportModelId = model.catalog.id
                            import.launch(arrayOf("application/zip", "application/octet-stream"))
                        }) { Text("从文件导入") }
                        KiyoriCompactTextField(value = mirror, onValueChange = { mirror = it }, label = { Text("模型包 HTTPS 镜像地址") },
                            enabled = !busy, singleLine = true)
                        Button(enabled = !busy && mirror.isNotBlank(), onClick = { library.downloadArchive(mirror, model.catalog.id) }) { Text("下载并安装") }
                    }
                    Text("模型许可：${model.catalog.licenseName}。模型文件包含许可与修改说明。", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { uriHandler.openUri("https://huggingface.co/circlestone-labs/Anima/blob/f973fc41ec7545364ac9776c2440285f43ff2a30/LICENSE.md") }) { Text("查看上游许可") }
                    if (model.catalog.turboLoraMerged) {
                        Text("Turbo LoRA v0.2 已按强度 1.0 合并后量化；当前不支持运行时叠加或调整 LoRA。", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { uriHandler.openUri("https://huggingface.co/circlestone-labs/Anima-Official-LoRAs/blob/218b5466a07e8a79328dd8b73ff810706d73cb86/LICENSE.md") }) { Text("查看 Turbo LoRA 许可") }
                    }
                }
            }
        } else {
            if (!supported) Text("当前设备不在适配范围。首批支持 Android 15 及以上、MT6991 天玑 9400/9400+。", color = MaterialTheme.colorScheme.error)
            if (!model.installed || model.damaged) TextButton(onClick = { modelPage = true }) { Text("先到模型库安装模型") }
            KiyoriCompactTextField(value = prompt, onValueChange = { prompt = it }, label = { Text("描述想生成的画面") },
                minLines = 4, maxLines = 10, enabled = !generation.running,
                supportingText = { Text("最多 512 token。中文复杂场景已有提示词不符，建议先试英文。Turbo 使用 CFG=1。") })
            if (prompt.isBlank()) TextButton(enabled = !generation.running, onClick = {
                prompt = "1girl, blue eyes, white dress, flower garden, soft daylight, detailed anime illustration"
            }) { Text("填入英文示例") }
            KiyoriCompactTextField(value = seed, onValueChange = { seed = it }, label = { Text("种子") }, singleLine = true,
                enabled = !generation.running, isError = seed.toLongOrNull() == null,
                supportingText = { Text("种子控制初始噪声；与 ComfyUI 同号种子不等价。") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(8, 12).forEach { count -> FilterChip(selected = steps == count, enabled = !generation.running,
                    onClick = { steps = count }, label = { Text("$count 步") }) }
            }
            Button(modifier = Modifier.fillMaxWidth(), enabled = !busy && supported && model.installed && !model.damaged && prompt.isNotBlank() && seed.toLongOrNull() != null,
                onClick = { localError = null; coordinator.start(AnimaGenerationRequest(prompt, seed.toLong(), steps, modelId = model.catalog.id)) }) { Text("开始本地生成") }
        }
        if (models.operation != null) {
            Text(models.operation!!)
            if (models.totalBytes > 0) LinearProgressIndicator(progress = { (models.completedBytes.toDouble() / models.totalBytes).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            if (models.cancellable) TextButton(onClick = library::cancel) { Text("取消模型操作") }
        }
        if (generation.running) {
            Text(generation.phase)
            if (generation.total > 0) LinearProgressIndicator(progress = { (generation.completed.toDouble() / generation.total).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(enabled = !generation.cancelling, onClick = coordinator::cancel) { Text(if (generation.cancelling) "正在取消" else "取消生成") }
        }
        listOfNotNull(models.errorCode, generation.errorCode).distinct().forEach { code ->
            Text(errorMessage(code), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        localError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        saved?.let { image ->
            AsyncImage(model = image.image, contentDescription = "Anima 生成结果", modifier = Modifier.fillMaxWidth().aspectRatio(1f))
            OutlinedButton(onClick = {
                pendingExportResultId = image.id
                export.launch("Anima-${image.id}.png")
            }) { Text("导出 PNG") }
        }
        TextButton(onClick = { diagnostics = !diagnostics }) { Text(if (diagnostics) "收起设备信息" else "设备信息") }
        if (diagnostics) {
            generation.runtimeVersion?.let { Text("实际加载 Neuron $it", style = MaterialTheme.typography.bodySmall) }
            val memory = remember { ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) } }
            val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else "未知"
            Text("${Build.MANUFACTURER} ${Build.MODEL}\nSoC：$soc / ${Build.HARDWARE}\nAndroid ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}\n可用内存：${memory.availMem / 1024 / 1024} MB\n目标：MT6991 / Neuron 8；运行时在生成进程中核验。",
                style = MaterialTheme.typography.bodySmall)
        }
    }
    deleteModelId?.let { id -> AlertDialog(onDismissRequest = { deleteModelId = null }, title = { Text("删除 Anima 模型？") },
        text = { Text("删除 ${models.models.single { it.catalog.id == id }.catalog.title} 的本机文件。已生成的图片保留，之后可重新导入模型。") },
        confirmButton = { TextButton(enabled = !busy, onClick = { deleteModelId = null; library.delete(id) }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleteModelId = null }) { Text("取消") } }) }
}

private fun decimalGb(bytes: Long): String = String.format(java.util.Locale.ROOT, "%.2f", bytes / 1_000_000_000.0)

private fun errorMessage(code: String): String = when (code) {
    "ANIMA_OPERATION_CANCELLED" -> "操作已取消。"
    "ANIMA_INSTALL_SPACE_REQUIRED" -> "存储空间不足，需要同时容纳模型包和安装文件。"
    "ANIMA_MODEL_IN_USE" -> "模型正在使用，请等待生成结束后再删除。"
    "ANIMA_MODEL_BUSY" -> "模型库正在处理另一项操作，请等待结束后重试。"
    "ANIMA_ARCHIVE_DIGEST_MISMATCH", "ANIMA_ARCHIVE_SIZE_MISMATCH", "ANIMA_ARCHIVE_TOO_LARGE", "ANIMA_MANIFEST_IDENTITY_MISMATCH" -> "模型包与目录中的版本不一致，请选择正确的模型包。"
    "ANIMA_INSTALLED_FILE_CHANGED" -> "模型文件已损坏，请删除后重新安装。"
    "ANIMA_DEVICE_UNSUPPORTED" -> "当前设备不支持此模型执行档。"
    "ANIMA_DOWNLOAD_HTTPS_REQUIRED" -> "请输入有效的 HTTPS 模型包地址。"
    "ANIMA_TRANSFER_FOREGROUND_FAILED" -> "无法启动模型传输前台服务，本次操作已停止。请回到应用前台后重试。"
    "ANIMA_TRANSFER_TIMEOUT" -> "模型传输已达到系统允许的后台运行时间，本次操作已停止，请重新发起。"
    "ANIMA_TRANSFER_SERVICE_STOPPED" -> "模型传输服务已停止，本次操作未完成，请重新发起。"
    "ANIMA_TRANSFER_SERVICE_BUSY" -> "上一模型传输服务仍在结束，请稍后重试。"
    "ANIMA_PROMPT_INVALID" -> "提示词为空、过长或包含无效字符。"
    "ANIMA_PROMPT_TOKEN_LIMIT" -> "提示词分词后超过 512 token，请缩短描述后再生成。"
    "ANIMA_PROMPT_NESTING_LIMIT" -> "提示词的权重括号嵌套过深，请简化括号层级。"
    "ANIMA_PROMPT_WEIGHT_INVALID" -> "提示词权重无效，请检查括号内的权重数值。"
    "ANIMA_UNSUPPORTED_TOKEN_ID" -> "提示词包含当前执行档不支持的特殊标记，请移除后再生成。"
    "ANIMA_WORKER_DIED", "ANIMA_WORKER_CONNECTION_LOST" -> "生成进程已停止，本次任务未完成。可检查内存和系统限制后重新尝试。"
    "ANIMA_WORKER_BUSY" -> "上一任务仍在释放运行资源，请稍后重新生成。"
    "ANIMA_THERMAL_LIMIT" -> "系统温度状态过高，本次生成已停止。请等待设备降温后再尝试。"
    "ANIMA_DEVICE_LOW_MEMORY" -> "系统报告可用内存紧张，请释放内存后再生成。"
    "ANIMA_NEURON_RUNTIME_UNAVAILABLE" -> "无法加载目标 Neuron 8 运行时，请核对设备系统与 NPU 运行时版本。"
    // 数值来自冻结 NeuronAdapter.h 的结果码；说明失败类别，不据此自动更换模型或后端。
    "ANIMA_NEURON_STATUS_1" -> "NPU 运行时内存不足（Neuron 错误码 1）。请释放内存后重新生成。"
    "ANIMA_NEURON_STATUS_4" -> "NPU 运行时拒绝了模型或输入数据（Neuron 错误码 4）。需核对模型编译产物与设备运行时的兼容性，请保留错误码和设备信息。"
    "ANIMA_NEURON_STATUS_8" -> "NPU 运行时报告版本不兼容（Neuron 错误码 8）。需核对设备固件、Neuron 运行时与模型编译版本。"
    "ANIMA_NEURON_STATUS_10" -> "NPU 设备不可用（Neuron 错误码 10）。需检查目标设备及系统运行时，本次任务未完成。"
    "ANIMA_NEURON_STATUS_11", "ANIMA_NEURON_STATUS_12" -> "NPU 计算超过运行时允许的时间（Neuron 错误码 ${code.removePrefix("ANIMA_NEURON_STATUS_")}）。本次任务未完成。"
    "ANIMA_WORKER_TIMEOUT" -> "系统允许的处理时间已到，本次任务已取消，正在释放资源。"
    else -> "本次操作未完成（$code）。未发布中间图片。"
}
