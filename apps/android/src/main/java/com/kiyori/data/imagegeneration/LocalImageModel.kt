package com.kiyori.data.imagegeneration

import android.os.Build
import org.json.JSONObject

/** 旧系统仍能浏览工作台；不要在执行门槛判断前读取 API 31 才存在的字段。 */
internal fun currentLocalImageSoc(): String = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.uppercase() else ""

/** 格式决定整套组件和执行后端；MT6991 Harem 仍走原来的 Neuron 合同。 */
internal enum class LocalImageFormat(val backend: String, val title: String, val qnn: Boolean = false, val dit: Boolean = false) {
    SD15_MNN("sd15cpu", "SD1.5 · MNN CPU / GPU"),
    SDXL_MNN("sdxlmnn", "SDXL · MNN CPU / GPU"),
    SD15_QNN("sd15npu", "SD1.5 · 骁龙 NPU", qnn = true),
    SDXL_QNN("sdxl", "SDXL · 骁龙 NPU", qnn = true),
    ANIMA_QNN("anima", "Anima · 骁龙 NPU", qnn = true),
    ZIMAGE("zimage", "Z-Image Turbo · Hexagon", dit = true),
    KLEIN("klein", "FLUX.2 Klein · Hexagon", dit = true),
    QWEN_IMAGE("qwen21", "Qwen Image 2.1 / Turbo · Hexagon", dit = true),
    KREA("krea2turbo", "Krea 2 Turbo · Hexagon", dit = true);

    val fixedCanvas get() = this in setOf(SDXL_MNN, SDXL_QNN, ANIMA_QNN)
    val referenceEdit get() = this == KLEIN || this == QWEN_IMAGE
    val defaultSteps get() = if (this == ANIMA_QNN) 6 else if (dit) 8 else 20
    val defaultCfg get() = if (dit || this == ANIMA_QNN) 1f else 7f
    val defaultScheduler get() = if (dit || this == ANIMA_QNN) "euler" else "dpm"
    val requiredFiles: Set<String> get() = when {
        dit -> setOf("tokenizer.json", if (this == KREA) "dit.gguf" else "dit.safetensors", "llm.gguf", "vae.safetensors") +
            if (this == QWEN_IMAGE || this == KREA) setOf("llm_vision.gguf") else emptySet()
        this == ANIMA_QNN -> setOf("tokenizer.json", "tokenizer_t5.json", "token_emb.bin", "clip.bin", "unet_part1.bin", "unet_part2.bin", "vae_decoder.bin")
        else -> setOf("tokenizer.json", "pos_emb.bin", "token_emb.bin", if (this == SD15_MNN || this == SD15_QNN) "clip_v2.mnn" else "clip.mnn",
            if (qnn) "unet.bin" else "unet.mnn", if (qnn) "vae_decoder.bin" else "vae_decoder.mnn") +
            if (fixedCanvas) setOf("clip_2.mnn", "pos_emb_2.bin", "token_emb_2.bin") else emptySet()
    }

    fun unsupportedReason(soc: String, api: Int, hardware: String = ""): String? {
        if (api < 35) return "本地生成服务需要 Android 15 及以上。"
        if (!qnn && !dit) return null
        val part = Regex("^SM(\\d{4})(?:-[A-Z0-9]+|[A-Z][A-Z0-9]*)?$").matchEntire(soc.uppercase())?.groupValues?.get(1)?.toIntOrNull()
        // 明确列出随固定制品提供的架构，不把未来或未知芯片按数字大小自动当作兼容。
        val supported = if (dit) setOf(8750, 8850, 8950, 8975) else if (this == SD15_QNN)
            setOf(8450, 8475, 8550, 8650, 8750, 8850, 8735, 8845, 8950, 8975)
        else setOf(8650, 8750, 8850, 8845, 8950, 8975)
        return if (part in supported) null else "此格式需要匹配的骁龙 NPU；当前设备 ${soc.ifBlank { hardware }.take(40)} 不在此执行档范围。可主动选择 MNN 模型。"
    }

    fun unsupportedReason(): String? = unsupportedReason(currentLocalImageSoc(), Build.VERSION.SDK_INT, Build.HARDWARE)
}

internal data class LocalImageModel(
    val id: String, val name: String, val format: LocalImageFormat, val targetSoc: String,
    val bytes: Long, val files: Set<String>, val digest: String,
    val nativeWidth: Int = 0, val nativeHeight: Int = 0,
    val executionProfile: String = "",
    val defaults: LocalImageModelDefaults = LocalImageModelDefaults(),
) {
    val flexibleAnima get() = executionProfile == "kiyori.anima.flexible.v1"
    // Anima新请求统一6步；恢复历史/预设时仍使用其具体参数，不重写已保存请求。
    val defaultSteps get() = if (format == LocalImageFormat.ANIMA_QNN) 6 else defaults.steps ?: format.defaultSteps
    val defaultCfg get() = defaults.cfg ?: format.defaultCfg
    val defaultScheduler get() = if (flexibleAnima || format.dit) "euler" else defaults.scheduler ?: format.defaultScheduler
    val globalAnima get() = nativeWidth > 0 && nativeHeight > 0
    val img2img get() = !flexibleAnima && !globalAnima && (format.referenceEdit || format != LocalImageFormat.KREA &&
        (format.dit || files.contains(if (format.qnn) "vae_encoder.bin" else "vae_encoder.mnn")))
    val upscaler get() = (format.qnn || format.dit) && files.contains("upscaler.bin")
    val aspectCanvas get() = format in setOf(LocalImageFormat.ANIMA_QNN, LocalImageFormat.SDXL_QNN) && img2img
    fun validateRequest(request: LocalImageRequest) {
        request.validate()
        require(request.modelId == id && request.format == format) { "ANIMA_LOCAL_MODEL_INVALID" }
        require(!format.dit || request.scheduler == "euler") { "ANIMA_LOCAL_SAMPLER_UNSUPPORTED" }
        // 旧纯噪声局部分块已被真机证实会复制主体，只保留历史参数读取，不再启动昂贵推理。
        require(!request.animaNativeTiled) { "ANIMA_NATIVE_GLOBAL_MODEL_REQUIRED" }
        require(request.animaFlexible == flexibleAnima) { "ANIMA_FLEXIBLE_PROFILE_REQUIRED" }
        require(request.animaNativeGlobal == globalAnima && (!globalAnima ||
            request.width == nativeWidth && request.height == nativeHeight)) { "ANIMA_NATIVE_GLOBAL_MODEL_REQUIRED" }
        require(request.aspectRatio == "1:1" || aspectCanvas) { "ANIMA_LOCAL_ASPECT_ENCODER_REQUIRED" }
        require(format != LocalImageFormat.SD15_QNN || request.width to request.height in compiledCanvases) { "ANIMA_CANVAS_INVALID" }
        require(request.inputId == null || img2img) { "ANIMA_LOCAL_IMG2IMG_UNSUPPORTED" }
        require(!request.upscale || upscaler) { "ANIMA_LOCAL_UPSCALER_REQUIRED" }
    }
    val compiledCanvases: List<Pair<Int, Int>> get() = if (format != LocalImageFormat.SD15_QNN) emptyList() else
        (listOf(512 to 512) + files.mapNotNull { name ->
            Regex("([0-9]{3,4})(?:x([0-9]{3,4}))?\\.patch").matchEntire(name)?.let { match ->
                val width = match.groupValues[1].toInt(); val height = match.groupValues[2].toIntOrNull() ?: width
                if (width in 128..2048 && height in 128..2048 && width % 8 == 0 && height % 8 == 0) width to height else null
            }
        }).distinct().sortedBy { it.first * it.second }
    fun unsupportedReason(): String? = if (flexibleAnima && Build.VERSION.SDK_INT < 37)
        "此统一画布执行档需要 Android 17 及以上。" else format.unsupportedReason() ?: if (format.qnn && targetSoc != currentLocalImageSoc())
        "此模型标注为 $targetSoc，当前设备为 ${currentLocalImageSoc()}。请导入匹配芯片的 QNN 模型包。" else null

    fun json(): JSONObject = JSONObject().put("schema", 1).put("id", id).put("name", name).put("format", format.name)
        .put("soc", targetSoc).put("bytes", bytes).put("files", org.json.JSONArray(files.sorted())).put("digest", digest)
        .put("native_width", nativeWidth).put("native_height", nativeHeight)
        .put("execution_profile", executionProfile)
        .put("defaults", defaults.json())

    companion object {
        val idPattern = Regex("localdream-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
        fun fromJson(json: JSONObject): LocalImageModel {
            require(json.getInt("schema") == 1) { "ANIMA_LOCAL_MODEL_INVALID" }
            val array = json.getJSONArray("files")
            require(array.length() in 1..512)
            return LocalImageModel(json.getString("id"), json.getString("name"), LocalImageFormat.valueOf(json.getString("format")),
                json.getString("soc"), json.getLong("bytes"), (0 until array.length()).map { array.getString(it) }.toSet(),
                json.getString("digest"), json.optInt("native_width", 0), json.optInt("native_height", 0), json.optString("execution_profile", ""),
                LocalImageModelDefaults.parse(json.optJSONObject("defaults") ?: JSONObject())).also {
                require(idPattern.matches(it.id) && it.name.isNotBlank() && it.name.length <= 80 && it.bytes > 0 &&
                    it.digest.matches(Regex("[a-f0-9]{64}")) &&
                    (if (it.flexibleAnima) it.format == LocalImageFormat.ANIMA_QNN && it.targetSoc == "SM8850" &&
                        it.files.containsAll(LocalImageFlexibleManifest.requiredFiles) else it.files.containsAll(it.format.requiredFiles))) { "ANIMA_LOCAL_MODEL_INVALID" }
                require(it.executionProfile.isEmpty() || it.flexibleAnima) { "ANIMA_LOCAL_MODEL_INVALID" }
                require(("anima-flexible.json" in it.files) == it.flexibleAnima) { "ANIMA_LOCAL_MODEL_INVALID" }
                require(if ("anima-global.json" in it.files) it.format == LocalImageFormat.ANIMA_QNN &&
                    LocalImageCanvas.error(it.format, it.nativeWidth, it.nativeHeight, nativeGlobal = true) == null
                    else it.nativeWidth == 0 && it.nativeHeight == 0) { "ANIMA_LOCAL_MODEL_INVALID" }
            }
        }
    }
}

internal data class LocalImageRequest(
    val modelId: String, val format: LocalImageFormat, val prompt: String, val negativePrompt: String = "",
    val seed: Long = 0, val steps: Int = format.defaultSteps, val cfg: Float = format.defaultCfg,
    val width: Int = if (format == LocalImageFormat.SD15_MNN) 512 else if (format == LocalImageFormat.SD15_QNN) 512 else 1024,
    val height: Int = width, val scheduler: String = format.defaultScheduler,
    val useOpenCl: Boolean = false, val denoise: Float = 0.6f, val inputId: String? = null,
    val upscale: Boolean = false, val lowRam: Boolean = true,
    val maskId: String? = null,
    val animaSequential: Boolean = false,
    val aspectRatio: String = "1:1",
    val previewEnabled: Boolean = false,
    val animaNativeTiled: Boolean = false,
    val animaNativeGlobal: Boolean = false,
    val animaFlexible: Boolean = false,
    val animaGraphCache: String = "off",
    val ditResident: Boolean = false,
    val colorCorrection: Int = 0,
    val residentModels: Boolean = false,
) {
    val outputWidth get() = if (aspectRatio == "1:1") width else requireNotNull(LocalImageAspectRatio.find(aspectRatio)).width
    val outputHeight get() = if (aspectRatio == "1:1") height else requireNotNull(LocalImageAspectRatio.find(aspectRatio)).height
    fun validate() {
        require(animaGraphCache in setOf("off", "aux", "denoise", "bounded", "adaptive") && (animaGraphCache == "off" || animaFlexible && !lowRam) &&
            (!ditResident || format.dit) && (!residentModels || format.fixedCanvas && !lowRam) &&
            colorCorrection in 0..3 && (colorCorrection == 0 || format == LocalImageFormat.SDXL_QNN)) {
            "ANIMA_LOCAL_PARAMETERS_INVALID"
        }
        require(LocalImageModel.idPattern.matches(modelId)) { "ANIMA_LOCAL_MODEL_INVALID" }
        require(prompt.isNotBlank() && prompt.toByteArray().size <= 16 * 1024 && negativePrompt.toByteArray().size <= 16 * 1024 &&
            '\u0000' !in prompt && '\u0000' !in negativePrompt) { "ANIMA_PROMPT_INVALID" }
        require(seed in 0..0xffff_ffffL && steps in 1..50 && cfg.isFinite() && cfg in 1f..30f &&
            denoise.isFinite() && denoise in 0.01f..1f && scheduler in schedulers) { "ANIMA_LOCAL_PARAMETERS_INVALID" }
        require(LocalImageCanvas.error(format, width, height, animaNativeTiled, animaNativeGlobal, animaFlexible) == null) { "ANIMA_CANVAS_INVALID" }
        require(!animaFlexible || format == LocalImageFormat.ANIMA_QNN && !animaNativeGlobal && !animaNativeTiled &&
            aspectRatio == "1:1" && inputId == null && maskId == null && !upscale && !previewEnabled &&
            !useOpenCl && !animaSequential && scheduler == "euler") { "ANIMA_FLEXIBLE_PARAMETERS_INVALID" }
        require(!animaNativeGlobal || !animaNativeTiled && format == LocalImageFormat.ANIMA_QNN && aspectRatio == "1:1" &&
            inputId == null && maskId == null && !upscale && !previewEnabled) { "ANIMA_NATIVE_PARAMETERS_INVALID" }
        require(!animaNativeTiled || format == LocalImageFormat.ANIMA_QNN && aspectRatio == "1:1" &&
            inputId == null && maskId == null && !upscale && !previewEnabled) { "ANIMA_NATIVE_PARAMETERS_INVALID" }
        require(!useOpenCl || !format.qnn && !format.dit) { "ANIMA_LOCAL_PARAMETERS_INVALID" }
        require(!animaSequential || format == LocalImageFormat.ANIMA_QNN && lowRam) { "ANIMA_LOCAL_PARAMETERS_INVALID" }
        require(LocalImageAspectRatio.find(aspectRatio) != null && (aspectRatio == "1:1" ||
            format in setOf(LocalImageFormat.ANIMA_QNN, LocalImageFormat.SDXL_QNN))) { "ANIMA_CANVAS_INVALID" }
        require(inputId == null || inputId.matches(Regex("[a-f0-9-]{36}"))) { "ANIMA_LOCAL_INPUT_INVALID" }
        require(maskId == null || inputId != null && !format.referenceEdit && format != LocalImageFormat.KREA && maskId.matches(Regex("[a-f0-9-]{36}"))) { "ANIMA_LOCAL_MASK_INVALID" }
        require(!upscale || width * height <= 1024 * 1024) { "ANIMA_LOCAL_UPSCALE_SIZE" }
    }
    fun json() = JSONObject().put("model_id", modelId).put("format", format.name).put("prompt", prompt).put("negative_prompt", negativePrompt)
        .put("seed", seed).put("steps", steps).put("cfg", cfg.toDouble()).put("width", width).put("height", height)
        .put("scheduler", scheduler).put("use_opencl", useOpenCl).put("denoise", denoise.toDouble()).put("input_id", inputId)
        .put("upscale", upscale).put("low_ram", lowRam).put("mask_id", maskId).put("anima_sequential", animaSequential)
        .put("aspect_ratio", aspectRatio).put("preview_enabled", previewEnabled).put("anima_native_tiled", animaNativeTiled)
        .put("anima_native_global", animaNativeGlobal)
        .put("anima_flexible", animaFlexible)
        .put("anima_graph_cache", animaGraphCache).put("dit_resident", ditResident).put("color_correction", colorCorrection)
        .put("resident_models", residentModels)
    companion object {
        val schedulers = listOf("dpm", "dpm_karras", "dpm_sde", "dpm_sde_karras", "euler", "euler_karras", "euler_a", "euler_a_karras", "lcm")
        fun parse(text: String): LocalImageRequest {
            require(text.toByteArray().size <= 256 * 1024) { "ANIMA_LOCAL_PARAMETERS_INVALID" }
            val j = JSONObject(text)
            return LocalImageRequest(j.getString("model_id"), LocalImageFormat.valueOf(j.getString("format")), j.getString("prompt"),
                j.getString("negative_prompt"), j.getLong("seed"), j.getInt("steps"), j.getDouble("cfg").toFloat(),
                j.getInt("width"), j.getInt("height"), j.getString("scheduler"), j.getBoolean("use_opencl"), j.getDouble("denoise").toFloat(),
                j.optString("input_id").takeIf { !j.isNull("input_id") && it.isNotEmpty() }, j.getBoolean("upscale"), j.getBoolean("low_ram"),
                j.optString("mask_id").takeIf { j.has("mask_id") && !j.isNull("mask_id") && it.isNotEmpty() },
                j.optBoolean("anima_sequential", false), j.optString("aspect_ratio", "1:1"),
                j.optBoolean("preview_enabled", true), j.optBoolean("anima_native_tiled", false), j.optBoolean("anima_native_global", false),
                j.optBoolean("anima_flexible", false), j.optString("anima_graph_cache", "off"),
                j.optBoolean("dit_resident", false), j.optInt("color_correction", 0), j.optBoolean("resident_models", false)).also { it.validate() }
        }
    }
}
