package io.legado.app.ui.book.source.manage

import java.io.InputStream

/** A single budget covers the entire import, including decompressed nested manifests. */
internal class SourceImportBudget(
    private var remaining: Int = 24 * 1024 * 1024,
    private val maxDepth: Int = 5,
    private val maxDocuments: Int = 64,
) {
    private val visited = mutableSetOf<String>()

    fun visit(url: String, depth: Int) {
        require(depth <= maxDepth && visited.size < maxDocuments)
        require(visited.add(url.substringBefore('#')))
    }

    fun inline(value: String): String {
        require(value.length <= remaining)
        remaining -= value.toByteArray().size
        require(remaining >= 0)
        return value.removePrefix("\uFEFF")
    }

    fun read(stream: InputStream, checkActive: () -> Unit): String = stream.use {
        val bytes = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            checkActive()
            val size = it.read(buffer, 0, minOf(buffer.size, remaining + 1))
            if (size < 0) break
            require(size <= remaining)
            remaining -= size
            bytes.write(buffer, 0, size)
        }
        bytes.toString("UTF-8").removePrefix("\uFEFF")
    }
}
