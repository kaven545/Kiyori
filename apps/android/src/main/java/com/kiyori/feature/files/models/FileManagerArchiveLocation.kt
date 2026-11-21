package com.kiyori.feature.files.models

/** 归档位置只在本次文件会话内流转，嵌套包的真实副本路径不作为显示路径或输出目标。 */
@kotlinx.serialization.Serializable
data class FileManagerArchiveLocation(
    val path: String,
    val name: String,
    val environment: String?,
    val directory: String = "",
    val parent: FileManagerArchiveLocation? = null,
) {
    val displayPath: String get() = (parent?.let { "${it.displayPath.trimEnd('/')}/$name" } ?: path) + "!/" + directory
    val depth: Int get() = 1 + (parent?.depth ?: 0)
    val outputLocation: FileManagerLocation get() = parent?.outputLocation
        ?: FileManagerLocation(path.substringBeforeLast('/').ifEmpty { "/" }, environment)
    fun asLocation() = FileManagerLocation(displayPath, "archive", this)
}
