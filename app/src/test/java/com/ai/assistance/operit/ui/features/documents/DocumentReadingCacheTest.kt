package com.ai.assistance.operit.ui.features.documents

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DocumentReadingCacheTest {
    @Test fun `adjacent reading cache reuses snapshots and evicts the least recently used section`() = runBlocking {
        val file = File.createTempFile("reading-cache-", ".bin")
        try {
            file.writeBytes("ABC".toByteArray(Charsets.UTF_16BE))
            val parts = (0..2).map { DocumentSection("$it", "", stored = DocumentStoredText(file, it * 2L, 1)) }
            val cache = DocumentReadingCache(2)
            assertEquals("A", cache.read(0, parts[0]))
            assertEquals("B", cache.read(1, parts[1]))
            assertEquals("A", cache.read(0, parts[0]))
            assertEquals("C", cache.read(2, parts[2]))
            // 删除派生文件用于判定缓存命中：A 留存，而 B 已被逐出且必须重新读盘。
            assertTrue(file.delete())
            assertEquals("A", cache.read(0, parts[0]))
            var failed = false
            try { cache.read(1, parts[1]) } catch (_: java.io.IOException) { failed = true }
            assertTrue(failed)
        } finally { file.delete() }
    }
}
