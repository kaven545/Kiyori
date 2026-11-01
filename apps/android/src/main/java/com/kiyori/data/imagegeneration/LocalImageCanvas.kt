package com.kiyori.data.imagegeneration

/** 原生画布只描述整张扩散图；固定图的区域输出由旧 aspectRatio 合同单独表示。 */
internal object LocalImageCanvas {
    fun alignment(format: LocalImageFormat) = if (format.dit) 128 else 8
    fun custom(format: LocalImageFormat) = !format.fixedCanvas && format != LocalImageFormat.SD15_QNN
    fun custom(model: LocalImageModel) = model.flexibleAnima || custom(model.format)

    fun tiled(format: LocalImageFormat, width: Int?, height: Int?, aspect: String = "1:1") =
        format == LocalImageFormat.ANIMA_QNN && aspect == "1:1" && (width != 1024 || height != 1024)

    fun error(format: LocalImageFormat, width: Int?, height: Int?, nativeTiled: Boolean = false, nativeGlobal: Boolean = false,
        flexible: Boolean = false): String? = when {
        width == null || height == null -> "请填写宽度和高度。"
        flexible && (format != LocalImageFormat.ANIMA_QNN || width !in 8..2048 || height !in 8..2048 ||
            width % 8 != 0 || height % 8 != 0) -> "宽高分别为 8–2048 px，必须是 8 的倍数；不会自动取整。"
        flexible -> null
        nativeGlobal && (format != LocalImageFormat.ANIMA_QNN || width !in 1024..4096 || height !in 1024..4096 ||
            width % 8 != 0 || height % 8 != 0 || width.toLong() * height > 4L * 1024 * 1024) -> "全局原生画布需匹配模型编译尺寸，宽高 1024–4096、8 对齐且不超过 4MP。"
        nativeGlobal -> null
        nativeTiled && (format != LocalImageFormat.ANIMA_QNN || width !in 1024..4096 || height !in 1024..4096 ||
            width % 8 != 0 || height % 8 != 0 || width.toLong() * height > 4L * 1024 * 1024) -> "Anima 分块画布宽高需为 1024–4096、8 的倍数，总像素不超过 4MP。"
        nativeTiled -> null
        width !in 128..2048 || height !in 128..2048 -> "宽高范围为 128–2048 px。"
        width % alignment(format) != 0 || height % alignment(format) != 0 -> "宽高必须是 ${alignment(format)} 的倍数；不会自动裁剪或取整。"
        format.fixedCanvas && (width != 1024 || height != 1024) -> "此模型只有 1024 × 1024 原生编译图。"
        else -> null
    }

    fun presets(model: LocalImageModel): List<Pair<Int, Int>> = when {
        model.flexibleAnima -> listOf(1024 to 1024, 1024 to 768, 768 to 1024, 1920 to 1080, 1080 to 1920,
            1536 to 2048, 2048 to 1536, 2048 to 2048)
        model.globalAnima -> listOf(model.nativeWidth to model.nativeHeight)
        model.format == LocalImageFormat.ANIMA_QNN -> listOf(1024 to 1024)
        model.format.fixedCanvas -> listOf(1024 to 1024)
        model.format == LocalImageFormat.SD15_QNN -> model.compiledCanvases
        model.format.dit -> listOf(1024 to 1024, 768 to 1024, 1024 to 768, 1152 to 768, 768 to 1152,
            1920 to 1152, 1152 to 1920, 2048 to 2048)
        else -> listOf(512 to 512, 512 to 768, 768 to 512, 1024 to 1024, 1920 to 1080, 1080 to 1920, 2048 to 2048)
    }
}
