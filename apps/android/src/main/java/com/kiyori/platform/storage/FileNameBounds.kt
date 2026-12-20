package com.kiyori.platform.storage

/**
 * 文件系统按 UTF-8 字节限制单个路径分量，界面按 UTF-16 单元限制展示长度。
 * 冲突编号和后缀先占用预算，避免截断后反复生成同一个候选名。
 */
internal object FileNameBounds {
    const val COMPONENT_BYTES = 255

    fun fit(name: String, suffix: String, byteLimit: Int, unitLimit: Int): String {
        require(name.isNotEmpty() && byteLimit in 1..COMPONENT_BYTES && unitLimit > 0)
        val units = unitLimit - suffix.length
        val bytes = byteLimit - suffix.toByteArray().size
        require(units >= 2 && bytes >= 4)
        if (suffix.isEmpty() && name.length <= units && name.toByteArray().size <= bytes) return name
        val dot = extensionStart(name)
        val extension = name.substring(dot)
        val stem = name.substring(0, dot)
        // 极长的点分尾段本身也可能超过上限，至少为首个码点留出空间。
        val first = stem.codePointAt(0)
        val tail = prefix(extension, bytes - utf8Size(first), units - Character.charCount(first))
            .trimEnd(' ', '.')
        val base = prefix(stem, bytes - tail.toByteArray().size, units - tail.length)
            .trimEnd(' ', '.').ifEmpty { "_" }
        return base + suffix + tail
    }

    private fun extensionStart(name: String): Int {
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return name.length
        val before = name.lastIndexOf('.', dot - 1)
        if (before > 0 && name.regionMatches(before, ".tar.", 0, 5, ignoreCase = true) &&
            name.substring(dot + 1).lowercase() in setOf("gz", "xz", "bz2", "zst", "lz", "lzma")
        ) return before
        return dot
    }

    private fun utf8Size(point: Int) = when {
        point < 0x80 -> 1
        point < 0x800 -> 2
        point < 0x10000 -> 3
        else -> 4
    }

    private fun prefix(value: String, maxBytes: Int, maxUnits: Int): String {
        var bytes = 0
        var offset = 0
        while (offset < value.length && offset < maxUnits) {
            val point = value.codePointAt(offset)
            val next = offset + Character.charCount(point)
            bytes += utf8Size(point)
            if (bytes > maxBytes || next > maxUnits) break
            offset = next
        }
        return value.substring(0, offset)
    }
}
