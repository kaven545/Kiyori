package com.kiyori.data.imagegeneration

/** 物理内存只用于准入；系统空闲内存另行核对，不把内存扩展算作物理RAM。 */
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
            LocalImageFormat.ANIMA_QNN -> animaLowRam && !largeMemory
            else -> request.lowRam
        }
        return request.copy(lowRam = low,
            previewEnabled = request.previewEnabled && !(request.format.fixedCanvas && low),
            animaSequential = request.animaSequential && low,
            animaGraphCache = if (!request.animaFlexible || low) "off" else if (largeMemory) "denoise" else "aux",
            ditResident = request.format.dit && ditResident,
            colorCorrection = if (request.format == LocalImageFormat.SDXL_QNN) colorCorrection else 0,
            residentModels = largeMemory && request.format.fixedCanvas)
    }

    companion object {
        const val GIB = 1024L * 1024 * 1024
        // 16GB标称容量的设备MemTotal可能低于16GiB，仍须另查可用内存。
        const val LARGE_DEVICE_MIN = 14 * GIB
        fun validateMemory(request: LocalImageRequest, physical: Long, available: Long) {
            if (request.residentModels || request.animaGraphCache == "denoise" || request.ditResident)
                require(physical >= LARGE_DEVICE_MIN) { "ANIMA_LOCAL_LARGE_MEMORY_DEVICE_REQUIRED" }
            val needed = when {
                request.animaGraphCache == "denoise" -> 7 * GIB
                request.ditResident -> 6 * GIB
                request.residentModels -> 6 * GIB
                request.animaGraphCache == "aux" -> 2 * GIB
                else -> 0
            }
            require(available >= needed) { "ANIMA_LOCAL_ACCELERATION_MEMORY_LOW" }
        }
    }
}
