package com.kiyori.runtime.browser.browser

import com.kiyori.platform.protocol.HlsManifest

/** 只在用户启用规则时按 discontinuity 分组。主清单由播放器继续选流，过滤发生在媒体清单。 */
internal fun filterBrowserM3u8Ads(content: String): String {
    require(HlsManifest.hasHeader(content)) { "HLS 清单头无效" }
    if (content.lineSequence().any { it.trim().startsWith("#EXT-X-STREAM-INF:") }) {
        require(content.lineSequence().none { it.trim().startsWith("#EXTINF:") }) {
            "HLS 主清单不能混入媒体分片"
        }
        return content
    }
    return BrowserHlsVod.filter(content, MAX_BROWSER_M3U8_RESOURCE_COUNT) { groups ->
        // 保持已有阈值和最长组并列规则。分组与协议状态恢复相互独立。
        val longest = groups.values.max()
        val first = groups.keys.first()
        val last = groups.keys.last()
        groups.filter { (id, time) ->
            val atEdge = id == first || id == last
            time != longest && (time < longest * 0.3 || time < 10 || atEdge && time < 30)
        }.keys
    }
}
