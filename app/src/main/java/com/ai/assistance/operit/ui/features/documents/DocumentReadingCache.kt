package com.ai.assistance.operit.ui.features.documents

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 仅缓存派生正文；源、索引与生命周期仍属于 Workspace，不修改章节号或持久阅读坐标。 */
internal class DocumentReadingCache(private val capacity: Int = 6) {
    private val mutex = Mutex()
    // 以稳定的物理片段索引做键，避免 DocumentSection 的 data class 为每次命中计算整段正文 hash。
    // 对普通 TXT 片段正文可能已有内存副本，这个边界也避免缓存命中拖慢滚动线程。
    private val entries = LinkedHashMap<Int, String>(capacity, .75f, true)

    init { require(capacity > 0) }

    fun peek(index: Int): String? = synchronized(entries) { entries[index] }

    suspend fun read(index: Int, section: DocumentSection): String = withContext(Dispatchers.IO) {
        require(index >= 0) { "阅读片段索引不能为负数" }
        mutex.withLock {
            peek(index) ?: section.readText().also { text ->
                synchronized(entries) {
                    entries[index] = text
                    while (entries.size > capacity) entries.remove(entries.keys.first())
                }
            }
        }
    }
}
