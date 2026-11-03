package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kiyori.data.imageprocessing.*
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.runtime.imageprocessing.RealSrOptions
import com.kiyori.runtime.imageprocessing.RealSrRunner
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class ImageTool(val title: String, val intro: String) {
    STITCH("图片拼接", "把多张图片排成一张长图，自由调整顺序、方向与留白。"),
    COMPRESS("图片缩小", "缩小图片像素或压缩文件体积，分别控制尺寸与图像品质。"),
    UPSCALE("图片放大", "直接修改像素，或下载 AI 模型在设备本地放大与修复图片。")
}
internal enum class EnlargeMethod(val title: String) { PIXELS("修改像素"), AI("AI 放大") }
internal data class ImageWorkbenchState(
    val inputs: List<WorkbenchImage> = emptyList(), val products: List<ImageProduct> = emptyList(),
    val busy: Boolean = false, val cancelling: Boolean = false, val stage: String = "", val progress: Float? = null,
    val error: String? = null, val message: String? = null, val catalog: RealSrCatalog? = null,
    val installed: Set<String> = emptySet(), val partial: Set<String> = emptySet(), val exported: Set<String> = emptySet(),
    val completedSignature: String? = null,
    val completedInputs: List<WorkbenchImage> = emptyList(),
    val completedRecipe: String = "",
    val saved: Set<String> = emptySet(),
)

/** 每个路由独立持有会话；任务冻结所有输入，不让迟到结果套用随后编辑的参数。 */
internal class ImageWorkbenchViewModel(application: Application, val tool: ImageTool,
    private val loadCatalog: () -> RealSrCatalog = { RealSrCatalog.read(application) }) : AndroidViewModel(application) {
    private val mutable = MutableStateFlow(ImageWorkbenchState())
    val state = mutable.asStateFlow()
    private val stop = AtomicBoolean(false)
    private val root = KiyoriPaths.imageProcessingSessionDir(application)
    private val files = ImageFiles(application, root, stop::get)
    private val runner = RealSrRunner(application, stop::get)
    private var job: Job? = null
    var direction by mutableStateOf(StitchDirection.VERTICAL)
    var uniform by mutableStateOf(true)
    var gap by mutableStateOf("0")
    var margin by mutableStateOf("0")
    var background by mutableIntStateOf(android.graphics.Color.WHITE)
    var format by mutableStateOf(if (tool == ImageTool.COMPRESS) ImageOutputFormat.JPEG else ImageOutputFormat.PNG)
    var quality by mutableFloatStateOf(80f)
    var width by mutableStateOf("")
    var height by mutableStateOf("")
    var ratioLocked by mutableStateOf(true)
    var resizeMode by mutableStateOf(ImageResizeMode.PIXELS)
    var percent by mutableStateOf(if (tool == ImageTool.UPSCALE) "200" else "50")
    var widthChanged by mutableStateOf(true)
        private set
    var modelId by mutableStateOf("")
    var backend by mutableStateOf("vulkan")
    var tile by mutableIntStateOf(64)
    var threads by mutableIntStateOf(2)
    var tta by mutableStateOf(false)
    var enlargeMethod by mutableStateOf(EnlargeMethod.AI)
    var selectedProduct by mutableIntStateOf(0)
    val selectedModel: RealSrModel? get() = state.value.catalog?.models?.firstOrNull { it.id == modelId }

    init { if (tool == ImageTool.UPSCALE) reloadModels() }
    fun signature(): String = listOf(state.value.inputs.map { it.id }, direction, uniform, gap, margin, background, format, quality.toInt(), width, height, ratioLocked, resizeMode, percent, widthChanged, modelId, backend, tile, threads, tta, enlargeMethod).joinToString("|")
    fun outputSizes(quick: Boolean = false): List<ImageSize> {
        val inputs = state.value.inputs.map { it.size }
        require(inputs.isNotEmpty()) { "请先选择图片。" }
        return when {
            tool == ImageTool.STITCH -> listOf(ImageGeometry.stitch(inputs, direction, uniform,
                gap.toIntOrNull() ?: error("间距必须是 0–200 的整数。"), margin.toIntOrNull() ?: error("边距必须是 0–200 的整数。")).size)
            quick -> inputs.map { it.checked() }
            tool == ImageTool.UPSCALE && enlargeMethod == EnlargeMethod.AI -> {
                val model = requireNotNull(selectedModel) { "请选择超分模型。" }
                inputs.mapIndexed { index, size ->
                    try { ImageSize(size.width * model.scale, size.height * model.scale).checked() }
                    catch (failure: IllegalArgumentException) { throw IllegalArgumentException("第 ${index + 1} 张：${failure.message}", failure) }
                }
            }
            else -> ImageGeometry.resizeBatch(inputs, resizeMode, width, height, percent, ratioLocked, widthChanged, tool == ImageTool.UPSCALE)
        }
    }
    fun validation(quick: Boolean = false): String? = try { outputSizes(quick); null }
        catch (failure: IllegalArgumentException) { failure.message }
        catch (failure: IllegalStateException) { failure.message }
    fun dismissError() { mutable.update { it.copy(error = null, message = null) } }
    fun selectModel(model: RealSrModel) {
        if (state.value.busy) return
        modelId = model.id
        if (model.engine != "mnn" && backend == "opencl") backend = "vulkan"
        if (model.engine == "mnn") tta = false
    }
    private fun store(): RealSrModels = RealSrModels(getApplication(), requireNotNull(state.value.catalog), stop::get)
    private fun updateInstalled(models: RealSrModels) {
        mutable.update { it.copy(installed = models.catalog.models.filter(models::ready).map { model -> model.id }.toSet(),
            partial = models.catalog.models.filter { model -> models.pendingBytes(model) > 0 }.map { model -> model.id }.toSet()) }
    }
    fun reloadModels() = operate("读取模型目录") {
        val catalog = try { loadCatalog() } catch (failure: Exception) {
            throw IllegalStateException("模型目录无法读取，请重试或重新安装完整的 Kiyori 安装包。", failure)
        }
        mutable.update { it.copy(catalog = catalog) }
        updateInstalled(store())
        withContext(Dispatchers.Main) { if (modelId.isBlank()) modelId = catalog.models.first { it.id == "models-Real-ESRGANv3-anime-x2" }.id }
    }

    fun importImages(uris: List<Uri>) {
        if (state.value.busy || uris.isEmpty()) return
        val existing = state.value.inputs
        if (existing.size + uris.size > 24) { mutable.update { it.copy(error = "每次最多选择 24 张图片，请减少选择后重试。") }; return }
        operate("读取图片") {
            val added = mutableListOf<WorkbenchImage>()
            var published = false
            try {
                uris.forEachIndexed { index, uri ->
                    files.checkCancelled(); progress("读取图片 ${index + 1} / ${uris.size}", index.toFloat() / uris.size)
                    val item = files.import(uri); added += item
                    require((existing + added).sumOf { it.bytes } <= 512L * 1024 * 1024) { "本次图片累计不能超过 512 MiB。" }
                }
                files.checkCancelled()
                withContext(Dispatchers.Main) {
                    files.checkCancelled()
                    if (existing.isEmpty()) {
                        val size = added.first().size
                        width = (size.width * if (tool == ImageTool.UPSCALE) 2 else 1).toString()
                        height = (size.height * if (tool == ImageTool.UPSCALE) 2 else 1).toString()
                    }
                    mutable.update { it.copy(inputs = existing + added, message = "已导入 ${added.size} 张图片。动画图片按静态首帧处理。") }
                    published = true
                }
            } catch (failure: Throwable) {
                // withContext 返回时仍可能响应取消；已经交给 UI 的文件不能当作未提交临时文件删除。
                if (!published) added.forEach { it.file.delete() }
                throw failure
            }
        }
    }
    fun move(id: String, delta: Int) {
        if (state.value.busy) return
        mutable.update { old -> val list = old.inputs.toMutableList(); val index = list.indexOfFirst { it.id == id }; val target = index + delta
            if (index >= 0 && target in list.indices) list.add(target, list.removeAt(index)); old.copy(inputs = list) }
    }
    fun remove(id: String) {
        if (state.value.busy) return
        val input = state.value.inputs.firstOrNull { it.id == id } ?: return
        val wasFirst = state.value.inputs.firstOrNull()?.id == id
        val next = state.value.inputs.filter { it.id != id }
        // 保留已完成结果对应的原图，直到替换结果或会话回收，保证对比不引用已删文件。
        mutable.update { it.copy(inputs = next) }
        if (next.isNotEmpty() && wasFirst) resetDimensions()
        cleanupUnusedInputs()
    }
    fun clearInputs() { if (!state.value.busy) { mutable.update { it.copy(inputs = emptyList()) }; width = ""; height = ""; cleanupUnusedInputs() } }
    private fun cleanupUnusedInputs() {
        val retained = (state.value.inputs + state.value.completedInputs).map { it.file.name }.toSet()
        root.listFiles()?.filter { it.extension == "input" && it.name !in retained }?.forEach { it.delete() }
    }
    fun resetDimensions() { state.value.inputs.firstOrNull()?.let { width = it.size.width.toString(); height = it.size.height.toString(); widthChanged = true; resizeMode = ImageResizeMode.PIXELS } }
    fun editWidth(value: String) {
        width = value; widthChanged = true
        if (ratioLocked) value.toIntOrNull()?.takeIf { it in 1..32768 }?.let { number -> state.value.inputs.firstOrNull()?.let { height = ImageGeometry.resized(it.size, number, true).height.toString() } }
    }
    fun editHeight(value: String) {
        height = value; widthChanged = false
        if (ratioLocked) value.toIntOrNull()?.takeIf { it in 1..32768 }?.let { number -> state.value.inputs.firstOrNull()?.let { width = ImageGeometry.resized(it.size, number, false).width.toString() } }
    }
    fun scale(value: Int) { percent = value.toString(); resizeMode = ImageResizeMode.PERCENT }
    fun toggleRatio(value: Boolean) { ratioLocked = value; if (value) editWidth(width) }

    fun installModel() {
        val model = selectedModel ?: return
        operate("下载 ${model.name}") {
            val models = store()
            try { models.install(model) { done, total -> progress("下载并校验模型 · ${imageBytes(done)} / ${imageBytes(total)}", done.toFloat() / total) } }
            finally { updateInstalled(models) }
            mutable.update { it.copy(message = "模型已下载并通过 SHA-256 校验，可导入图片开始超分。") }
        }
    }
    fun deleteModel() {
        val model = selectedModel ?: return
        operate("删除模型和下载断点") { val models = store(); models.delete(model); updateInstalled(models); mutable.update { it.copy(message = "已删除所选模型，可重新下载。") } }
    }

    fun process(quick: Boolean = false) {
        if (state.value.busy) return
        val inputs = state.value.inputs.toList()
        if (inputs.isEmpty()) return
        val sizes = try { outputSizes(quick) } catch (failure: IllegalArgumentException) {
            mutable.update { it.copy(error = failure.message) }; return
        } catch (failure: IllegalStateException) { mutable.update { it.copy(error = failure.message) }; return }
        val resultFormat = if (quick) ImageOutputFormat.JPEG else format
        val resultQuality = if (quick) 80 else quality.toInt(); val color = background
        val stitchDirection = direction; val equal = uniform; val spacing = gap; val padding = margin
        val model = selectedModel; val options = RealSrOptions(backend, tile, threads, tta)
        val frozenSignature = signature()
        val pixelEnlarge = tool == ImageTool.UPSCALE && enlargeMethod == EnlargeMethod.PIXELS
        operate("准备处理") {
            val products = mutableListOf<ImageProduct>()
            var published = false
            try {
                when {
                    tool == ImageTool.STITCH -> products += files.stitch(inputs, stitchDirection, equal,
                        spacing.toIntOrNull() ?: error("请输入整数间距。"), padding.toIntOrNull() ?: error("请输入整数边距。"), color, resultFormat, resultQuality) {
                        progress("拼接图片 $it / ${inputs.size}", it.toFloat() / inputs.size)
                    }
                    tool == ImageTool.COMPRESS || pixelEnlarge -> {
                        inputs.forEachIndexed { index, input ->
                            progress("${if (pixelEnlarge) "放大" else "压缩"}图片 ${index + 1} / ${inputs.size}", index.toFloat() / inputs.size)
                            val size = sizes[index]
                            products += files.compress(input, size, resultFormat, resultQuality, color)
                        }
                    }
                    else -> {
                        requireNotNull(model) { "请选择模型。" }
                        require(model.id in state.value.installed) { "请先下载所选模型。" }
                        val models = store()
                        inputs.forEachIndexed { index, input ->
                            progress("超分图片 ${index + 1} / ${inputs.size}", null)
                            products += runner.run(input, model, models, options, files) { phase, fraction ->
                                progress("${index + 1} / ${inputs.size} · $phase", fraction?.let { (index + it) / inputs.size })
                            }
                        }
                    }
                }
                files.checkCancelled()
                withContext(Dispatchers.Main) {
                    files.checkCancelled()
                    selectedProduct = 0
                    mutable.update { it.copy(products = products.toList(), completedInputs = inputs, exported = emptySet(), saved = emptySet(), completedSignature = frozenSignature,
                        completedRecipe = if (quick) "一键压缩 · 保持原始像素 · JPEG 80%" else if (tool == ImageTool.UPSCALE && !pixelEnlarge) "${model?.name} · ${options.backend.uppercase()}" else "${resultFormat.title}${if (resultFormat == ImageOutputFormat.PNG) " · 无损" else " · $resultQuality% 品质"}",
                        message = "处理完成，共 ${products.size} 张；确认效果后导出。") }
                    published = true
                }
                cleanupUnusedInputs()
                // 成功发布后才回收旧结果，失败和取消继续保留上一次完整结果。
                root.listFiles()?.filter { it.extension in listOf("jpg", "png", "webp") && it !in products.map { product -> product.file } }?.forEach { it.delete() }
            } catch (failure: Throwable) {
                if (!published) products.forEach { it.file.delete() }
                throw failure
            }
        }
    }

    fun exportAll() {
        val products = state.value.products.toList()
        operate("保存到相册") {
            var done = state.value.exported.size
            for (product in products) {
                if (product.file.name in state.value.exported) continue
                progress("保存 ${done + 1} / ${products.size}", done.toFloat() / products.size)
                files.save(product); done++
                mutable.update { it.copy(exported = it.exported + product.file.name, saved = it.saved + product.file.name, message = "已保存 $done 张到 Pictures/Kiyori/Images。") }
            }
            mutable.update { it.copy(message = "全部结果已保存到 Pictures/Kiyori/Images。") }
        }
    }
    fun exportTo(product: ImageProduct, uri: Uri) = operate("导出图片") {
        try { files.write(product, uri); mutable.update { it.copy(saved = it.saved + product.file.name, message = "图片已导出。") } }
        catch (failure: Throwable) {
            // CreateDocument 创建的是本次新文件；只清理该文档，绝不触及原图。
            val removed = android.provider.DocumentsContract.deleteDocument(getApplication<Application>().contentResolver, uri)
            if (!removed) throw IllegalStateException("导出失败，未完成的文档无法自动清理，请在所选目录检查。", failure)
            throw failure
        }
    }
    fun share(product: ImageProduct) = operate("准备分享") {
        val context = getApplication<Application>()
        val copy = File(KiyoriPaths.imageProcessingShareDir(context), "${java.util.UUID.randomUUID()}.${product.format.extension}")
        var handedOff = false
        try {
            product.file.copyTo(copy)
            files.checkCancelled()
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
            withContext(Dispatchers.Main) {
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = product.format.mime
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    clipData = android.content.ClipData.newRawUri("图片", uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(android.content.Intent.createChooser(intent, "分享图片").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                handedOff = true
            }
        } finally { if (!handedOff) copy.delete() }
    }
    fun cancel() { if (state.value.busy) { mutable.update { it.copy(cancelling = true, stage = "正在取消并清理…") }; stop.set(true); runner.cancel() } }
    private fun progress(stage: String, progress: Float?) { if (!stop.get()) mutable.update { it.copy(stage = stage, progress = progress?.coerceIn(0f, 1f)) } }
    private fun operate(stage: String, block: suspend () -> Unit) {
        if (state.value.busy) return
        stop.set(false); mutable.update { it.copy(busy = true, cancelling = false, stage = stage, progress = null, error = null, message = null) }
        job = viewModelScope.launch {
            try { withContext(Dispatchers.IO) { block() } }
            catch (_: CancellationException) { mutable.update { it.copy(message = "已取消，原图和已完成结果已保留。") } }
            catch (_: OutOfMemoryError) { mutable.update { it.copy(error = "设备内存不足，请减小尺寸、分块或图片数量。") } }
            catch (failure: Exception) {
                KiyoriLogger.e("ImageWorkbench", "${tool.name} failed (${failure.javaClass.simpleName})")
                mutable.update { it.copy(error = if (stop.get()) "操作已取消。" else failure.message?.takeUnless { text -> text.contains("/data/") || text.contains("content://") }?.take(500) ?: "处理失败（${failure.javaClass.simpleName}），请检查文件权限、格式和可用空间。") }
            } finally {
                mutable.update { it.copy(busy = false, cancelling = false, progress = null) }
            }
        }
    }
    override fun onCleared() {
        stop.set(true); runner.cancel()
        val active = job
        CoroutineScope(Dispatchers.IO).launch { active?.join(); root.deleteRecursively() }
    }
}

internal fun imageBytes(bytes: Long): String = if (bytes < 1024 * 1024) "%.1f KiB".format(java.util.Locale.ROOT, bytes / 1024.0) else "%.1f MiB".format(java.util.Locale.ROOT, bytes / (1024.0 * 1024))
