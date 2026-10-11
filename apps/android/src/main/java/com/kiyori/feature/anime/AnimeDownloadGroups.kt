package com.kiyori.feature.anime

import com.kiyori.runtime.browser.browser.BrowserDownloadTaskRecord

internal data class AnimeDownloadGroup(val key: String,val title: String,val tasks: List<BrowserDownloadTaskRecord>)

internal fun animeDownloadStatusLabel(status: com.kiyori.runtime.browser.browser.BrowserDownloadStatus): String = when(status) {
    com.kiyori.runtime.browser.browser.BrowserDownloadStatus.QUEUED -> "等待下载"
    com.kiyori.runtime.browser.browser.BrowserDownloadStatus.CONNECTING -> "正在连接"
    com.kiyori.runtime.browser.browser.BrowserDownloadStatus.DOWNLOADING -> "下载中"
    com.kiyori.runtime.browser.browser.BrowserDownloadStatus.PAUSED -> "已暂停"
    com.kiyori.runtime.browser.browser.BrowserDownloadStatus.COMPLETED -> "已完成"
    com.kiyori.runtime.browser.browser.BrowserDownloadStatus.FAILED -> "下载失败"
    com.kiyori.runtime.browser.browser.BrowserDownloadStatus.CANCELED -> "已取消"
}

/** 集数身份归资料 owner，文件/任务事实归原下载 owner；旧任务不猜测来源或集数。 */
internal fun groupAnimeDownloads(tasks: List<BrowserDownloadTaskRecord>,state: AnimeLibraryState): List<AnimeDownloadGroup> =
    tasks.groupBy { task -> state.downloads[task.id]?.let { "${it.subject.id}\u0000${it.rule}\u0000${it.source}\u0000${it.road}" } ?: "legacy" }
        .map { (key,items) ->
            val identity = state.downloads[items.first().id]
            AnimeDownloadGroup(key,identity?.let { "${it.subject.name} · ${it.rule} · 线路 ${it.road+1}" } ?: "旧下载（无集数关联）",
                items.sortedWith(compareBy<BrowserDownloadTaskRecord> { state.downloads[it.id]?.episode ?: Int.MAX_VALUE }.thenBy { it.id }))
        }
