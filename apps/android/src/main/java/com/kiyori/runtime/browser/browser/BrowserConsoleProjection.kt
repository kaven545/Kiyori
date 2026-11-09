package com.kiyori.runtime.browser.browser

/** 日志采集仍归 WebSession；UI 只观察当前文档的有界文本，不携带旧页或未知来源的消息。 */
internal fun projectBrowserConsoleEntries(entries: List<BrowserConsoleEntry>, documentToken: String?): List<BrowserConsoleEntry> {
    if (documentToken.isNullOrBlank()) return emptyList()
    return entries.filter { it.documentToken == documentToken }.map {
        it.copy(message = it.message.take(12_000) + if (it.message.length > 12_000) "\n… 日志已截断" else "", sourceId = it.sourceId?.take(2_000))
    }
}
