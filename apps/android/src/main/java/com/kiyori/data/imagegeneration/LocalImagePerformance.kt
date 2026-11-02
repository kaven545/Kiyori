package com.kiyori.data.imagegeneration

/** 用户选择策略，按本次实际可用内存准入；物理容量不能代替当前内存余量。 */
internal data class LocalImagePerformance(
    val sdxlLowRam: Boolean = true,
    val animaLowRam: Boolean = true,
    val largeMemory: Boolean = false,
    val ditResident: Boolean = false,
    val colorCorrection: Int = 0,
) {
    init { require(colorCorrection in 0..3) }

    fun apply(request: LocalImageRequest): LocalImageRequest {
        val low = when (request.format) {
            LocalImageFormat.SDXL_MNN, LocalImageFormat.SDXL_QNN -> sdxlLowRam && !largeMemory
            LocalImageFormat.ANIMA_QNN -> animaLowRam && !largeMemory && !(request.animaFlexible && ditResident)
            else -> request.lowRam
        }
        return request.copy(lowRam = low,
            previewEnabled = request.previewEnabled && !(request.format.fixedCanvas && low),
            animaSequential = request.animaSequential && low,
            animaGraphCache = if (!request.animaFlexible || low) "off" else if (largeMemory) "adaptive" else if (ditResident) "bounded" else "aux",
            ditResident = request.format.dit && ditResident,
            colorCorrection = if (request.format == LocalImageFormat.SDXL_QNN) colorCorrection else 0,
            residentModels = largeMemory && request.format.fixedCanvas && !request.animaFlexible)
    }

    companion object {
        const val GIB = 1024L * 1024 * 1024
        fun validateMemory(request: LocalImageRequest, available: Long) {
            val needed = when {
                request.animaGraphCache == "denoise" -> 7 * GIB
                request.ditResident -> 6 * GIB
                request.residentModels -> 6 * GIB
                request.animaGraphCache in setOf("aux", "bounded", "adaptive") -> 2 * GIB
                else -> 0
            }
            require(available >= needed) { "ANIMA_LOCAL_ACCELERATION_MEMORY_LOW" }
        }
    }
}
