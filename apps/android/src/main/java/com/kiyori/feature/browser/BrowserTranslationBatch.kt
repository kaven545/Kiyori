package com.kiyori.feature.browser

import com.kiyori.runtime.browser.browser.BrowserTranslationException

internal data class BrowserTranslationFragment(val id: String, val text: String)

/** 仅限一个文档及冻结配置；不落盘。容量覆盖本次 60000 原文 / 240000 译文预算。 */
internal class BrowserTranslationTextCache(private val maxChars: Int = 300000) {
    private val values = LinkedHashMap<String, String>()
    private var chars = 0
    operator fun get(text: String): String? = values[text]
    fun put(text: String, translated: String) {
        if (text in values) return
        if (chars + text.length + translated.length > maxChars) throw BrowserTranslationException("当前文档译文缓存已满（CACHE_LIMIT）")
        values[text] = translated
        chars += text.length + translated.length
    }
}

internal fun browserTranslationFragments(nodes: List<Pair<String, String>>): List<BrowserTranslationFragment> = buildList {
    require(nodes.map { it.first }.distinct().size == nodes.size)
    nodes.forEach { (id, text) ->
        var start = 0
        while (start < text.length) {
            var end = minOf(start + 1200, text.length)
            if (end < text.length && text[end - 1].isHighSurrogate()) end--
            add(BrowserTranslationFragment(id, text.substring(start, end)))
            start = end
        }
    }
}

/** 成功批次逐节点提交；只有节点全部片段齐备才写入，失败不得丢掉此前可恢复的译文。 */
internal suspend fun runBrowserTranslationBatches(
    nodes: List<Pair<String, String>>,
    translate: suspend (List<String>) -> List<String>,
    apply: suspend (List<Pair<String, String>>) -> Unit,
    progress: (completed: Int, total: Int) -> Unit,
    betweenBatches: suspend () -> Unit = {},
    cache: BrowserTranslationTextCache = BrowserTranslationTextCache(),
) {
    val fragments = browserTranslationFragments(nodes)
    val remaining = fragments.groupingBy { it.id }.eachCount().toMutableMap()
    val pending = mutableMapOf<String, StringBuilder>()
    var index = 0
    var batchNumber = 0
    var outputChars = 0
    while (index < fragments.size) {
        val batch = mutableListOf<BrowserTranslationFragment>()
        var chars = 0
        while (index < fragments.size && batch.size < 20 && chars + fragments[index].text.length <= 1600) {
            val item = fragments[index++]; batch += item; chars += item.text.length
        }
        batchNumber++
        val missing = batch.map { it.text }.distinct().filter { cache[it] == null }
        val fetched = try { if (missing.isEmpty()) emptyList() else translate(missing) }
        catch (failure: BrowserTranslationException) {
            throw BrowserTranslationException("第 $batchNumber 批：${failure.message}")
        }
        if (fetched.size != missing.size) throw BrowserTranslationException("第 $batchNumber 批：段落数量不匹配（SEGMENT_COUNT）")
        missing.zip(fetched).forEach { (text, translated) -> cache.put(text, translated) }
        val values = batch.map { requireNotNull(cache[it.text]) }
        outputChars += values.sumOf { it.length }
        if (outputChars > 240000) throw BrowserTranslationException("译文超过本次大小限制（OUTPUT_SIZE）")
        val ready = mutableListOf<Pair<String, String>>()
        batch.zip(values).forEach { (fragment, value) ->
            val text = pending.getOrPut(fragment.id) { StringBuilder() }.append(value)
            val left = remaining.getValue(fragment.id) - 1
            remaining[fragment.id] = left
            if (left == 0) { ready += fragment.id to text.toString(); pending.remove(fragment.id) }
        }
        if (ready.isNotEmpty()) apply(ready)
        progress(index, fragments.size)
        if (index < fragments.size && missing.isNotEmpty()) betweenBatches()
    }
}
