package com.kiyori.data.imagegeneration

/** 与固定版本 RequestParser 的 1024 边长、向下对齐 8 像素规则一致，不改变 QNN 图形状。 */
internal data class LocalImageAspectRatio(val key: String, val title: String, val width: Int, val height: Int) {
    companion object {
        val entries = listOf(
            LocalImageAspectRatio("1:1", "方形", 1024, 1024),
            LocalImageAspectRatio("3:4", "人像", 768, 1024),
            LocalImageAspectRatio("4:3", "风景", 1024, 768),
            LocalImageAspectRatio("2:3", "竖幅", 680, 1024),
            LocalImageAspectRatio("3:2", "横幅", 1024, 680),
            LocalImageAspectRatio("9:16", "手机壁纸", 576, 1024),
            LocalImageAspectRatio("16:9", "桌面壁纸", 1024, 576),
        )
        fun find(key: String) = entries.firstOrNull { it.key == key }
    }
}
