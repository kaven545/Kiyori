package com.kiyori.runtime.browser.browser

import com.kiyori.platform.protocol.HlsAttributes
import com.kiyori.platform.protocol.HlsManifest
import java.util.Locale

internal const val MAX_BROWSER_DOWNLOAD_RANGES = 4096
internal const val MAX_BROWSER_M3U8_VARIANT_DEPTH = 4
internal const val MAX_BROWSER_M3U8_RESOURCE_COUNT = HlsManifest.MAX_RESOURCES

internal data class BrowserDownloadByteRange(
    val index: Int,
    val startInclusive: Long,
    val endInclusive: Long,
)

internal data class BrowserM3u8Variant(
    val bandwidth: Long,
    val url: String,
    val audioGroupId: String?,
    val videoGroupId: String?,
    val subtitlesGroupId: String?,
)

internal data class BrowserM3u8ResourcePlan(
    val sourceUrl: String,
    val localFileName: String,
    val localUri: String,
    val minimumBytes: Long = 1L,
)

internal data class BrowserM3u8RewriteResult(
    val playlistContent: String,
    val resources: List<BrowserM3u8ResourcePlan>,
)

internal fun resolveBrowserDownloadRangeChunkBytes(chunkSizeKb: Int): Long {
    require(isSupportedBrowserDownloadChunkSizeKb(chunkSizeKb)) {
        "Unsupported browser download chunk size: $chunkSizeKb"
    }
    return maxOf(chunkSizeKb.toLong() * 1024L, MIN_BROWSER_DOWNLOAD_SEGMENT_BYTES)
}

internal fun buildBrowserDownloadRangePlan(
    totalBytes: Long,
    chunkSizeKb: Int,
): List<BrowserDownloadByteRange> {
    require(totalBytes > 0L) { "Browser download total bytes must be positive: $totalBytes" }
    // 每段都要分配文件、快照和持久化记录。限制新计划规模，向上取整时避免 Long 溢出。
    val chunkBytes = maxOf(
        resolveBrowserDownloadRangeChunkBytes(chunkSizeKb),
        (totalBytes - 1L) / MAX_BROWSER_DOWNLOAD_RANGES + 1L,
    )
    val ranges = ArrayList<BrowserDownloadByteRange>()
    var startInclusive = 0L
    var index = 0
    while (startInclusive < totalBytes) {
        val length = minOf(chunkBytes, totalBytes - startInclusive)
        val endInclusive = startInclusive + length - 1L
        ranges +=
            BrowserDownloadByteRange(
                index = index,
                startInclusive = startInclusive,
                endInclusive = endInclusive,
            )
        startInclusive = endInclusive + 1L
        index += 1
    }
    return ranges
}

internal fun isCompleteBrowserDownloadRangePlan(
    ranges: List<BrowserDownloadByteRange>,
    totalBytes: Long,
): Boolean {
    if (totalBytes <= 0L || ranges.isEmpty()) {
        return false
    }
    val ordered = ranges.sortedBy { it.index }
    if (ordered.map { it.index } != ordered.indices.toList()) {
        return false
    }
    var nextStart = 0L
    ordered.forEach { range ->
        if (range.startInclusive != nextStart || range.endInclusive < range.startInclusive) {
            return false
        }
        if (range.endInclusive >= totalBytes) return false
        nextStart = range.endInclusive + 1L
    }
    return nextStart == totalBytes
}

internal fun isBrowserDownloadM3u8Resource(
    url: String,
    fileName: String,
    mimeType: String,
): Boolean {
    val normalizedMimeType = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
    if (normalizedMimeType.contains("mpegurl") ||
        normalizedMimeType.contains("vnd.apple.mpegurl")
    ) {
        return true
    }
    val extension = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return extension == "m3u8" ||
        url.substringBefore('?').substringBefore('#').endsWith(".m3u8", ignoreCase = true)
}

internal fun selectHighestBandwidthBrowserM3u8Variant(
    content: String,
    baseUrl: String,
): BrowserM3u8Variant? {
    require(baseUrl.isNotBlank()) { "Browser M3U8 base URL is blank" }
    var pending: HlsAttributes? = null
    var selected: BrowserM3u8Variant? = null
    var sawMedia = false
    for (raw in content.lineSequence()) {
        val line = raw.trim().removePrefix("\uFEFF")
        if (line.isEmpty()) continue
        if (line.startsWith("#")) {
            when (HlsManifest.tagName(line)) {
                "#EXT-X-STREAM-INF" -> {
                    require(!sawMedia && pending == null) { "HLS 主清单包含混合媒体或缺少变体地址" }
                    pending = HlsAttributes.parse(line)
                }
                "#EXTINF", "#EXT-X-PART", "#EXT-X-BYTERANGE" -> {
                    require(pending == null && selected == null) { "HLS 主清单不能混入媒体分片" }
                    sawMedia = true
                }
            }
            continue
        }
        val attributes = pending
        if (attributes == null) {
            require(selected == null) { "HLS 主清单包含未声明的变体地址" }
            sawMedia = true
            continue
        }
        pending = null
        val bandwidth = attributes.required("BANDWIDTH").toLongOrNull()
        require(bandwidth != null && bandwidth >= 0L) { "HLS 变体带宽无效" }
        if (selected == null || bandwidth > selected.bandwidth) {
            selected = BrowserM3u8Variant(
                bandwidth = bandwidth,
                url = resolveBrowserM3u8NetworkUrl(baseUrl, line),
                audioGroupId = attributes.value("AUDIO"),
                videoGroupId = attributes.value("VIDEO"),
                subtitlesGroupId = attributes.value("SUBTITLES"),
            )
        }
    }
    require(pending == null) { "HLS 主清单末尾缺少变体地址" }
    return selected
}

internal fun resolveBrowserM3u8NetworkUrl(baseUrl: String, value: String): String =
    BrowserHlsPlan.resolve(baseUrl, value)

internal fun isValidBrowserM3u8Playlist(content: String): Boolean = HlsManifest.hasHeader(content)

internal fun browserM3u8ExternalRenditionUrls(
    content: String,
    baseUrl: String,
    variant: BrowserM3u8Variant,
): List<String> {
    val selectedGroups =
        mapOf(
            "AUDIO" to variant.audioGroupId,
            "VIDEO" to variant.videoGroupId,
            "SUBTITLES" to variant.subtitlesGroupId,
        ).filterValues { groupId -> !groupId.isNullOrBlank() }
    if (selectedGroups.isEmpty()) {
        return emptyList()
    }
    return content
        .lineSequence()
        .map(String::trim)
        .filter { line -> line.startsWith("#EXT-X-MEDIA:", ignoreCase = true) }
        .mapNotNull { line ->
            val attributes = HlsAttributes.parse(line)
            val type = attributes.value("TYPE")?.uppercase(Locale.ROOT)
            val groupId = attributes.value("GROUP-ID")
            val uri = attributes.value("URI")
            if (
                type != null &&
                    groupId != null &&
                    uri != null &&
                    selectedGroups[type] == groupId
            ) {
                resolveBrowserM3u8NetworkUrl(baseUrl, uri)
            } else {
                null
            }
        }
        .distinct()
        .toList()
}

internal fun browserM3u8ResourceExtension(value: String): String = BrowserHlsPlan.extension(value)

internal fun browserM3u8PackageDirectoryName(playlistFileName: String): String {
    require(playlistFileName.isNotBlank()) { "Browser M3U8 playlist file name is blank" }
    return "$playlistFileName.files"
}

internal fun rewriteBrowserM3u8MediaPlaylist(
    content: String,
    baseUrl: String,
    packageDirectoryUri: String,
): BrowserM3u8RewriteResult {
    val plan = BrowserHlsPlan.compile(content, baseUrl, packageDirectoryUri, MAX_BROWSER_M3U8_RESOURCE_COUNT)
    return BrowserM3u8RewriteResult(
        playlistContent = plan.text,
        resources = plan.resources.map {
            BrowserM3u8ResourcePlan(it.url, it.name, it.localUri, it.minimumBytes())
        },
    )
}
