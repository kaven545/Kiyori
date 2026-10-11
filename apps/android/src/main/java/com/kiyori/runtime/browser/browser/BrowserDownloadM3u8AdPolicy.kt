package com.kiyori.runtime.browser.browser

import kotlin.math.ceil

private data class BrowserHlsAdSegment(val group: Int,val duration: Double,val lines: List<String>,val key: String?,val map: String?,val sequence: Long)

/** Kazumi 的 discontinuity 时长策略，仅在规则明确启用时用于 VOD 离线包装。 */
internal fun filterBrowserM3u8Ads(content: String): String {
    require(content.lineSequence().any { it.trim() == "#EXT-X-ENDLIST" }) { "广告过滤只支持完整 VOD 清单" }
    require(!content.contains("#EXT-X-PART:") && !content.contains("#EXT-X-SKIP:")) { "广告过滤不支持部分/增量 HLS 清单" }
    val headers = mutableListOf<String>()
    val segments = mutableListOf<BrowserHlsAdSegment>()
    var group = 0; var sequence = 0L; var key: String? = null; var map: String? = null
    var duration: Double? = null
    val pending = mutableListOf<String>()
    var previousRangeEnd = 0L; var previousRangeUri = ""
    content.lineSequence().forEach { raw ->
        val line = raw.trim()
        when {
            line.isEmpty() || line == "#EXT-X-ENDLIST" -> Unit
            line == "#EXT-X-DISCONTINUITY" -> { require(duration == null); group++ }
            line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                sequence = line.substringAfter(':').toLong(); require(sequence >= 0); headers += line
            }
            line.startsWith("#EXT-X-KEY:") -> key = line
            line.startsWith("#EXT-X-MAP:") -> {
                require(key == null || extractBrowserM3u8StringAttribute(requireNotNull(key),"METHOD") == "NONE" || extractBrowserM3u8StringAttribute(requireNotNull(key),"IV") != null) { "加密初始化段需要明确 IV" }
                map = line
            }
            line.startsWith("#EXTINF:") -> {
                require(duration == null) { "HLS 分片缺少 URI" }
                duration = line.substringAfter(':').substringBefore(',').toDouble().also { require(it.isFinite() && it > 0) }
                pending += line
            }
            !line.startsWith('#') -> {
                val time = requireNotNull(duration) { "HLS 分片缺少时长" }
                val rangeIndex = pending.indexOfFirst { it.startsWith("#EXT-X-BYTERANGE:") }
                if(rangeIndex >= 0) {
                    val value = pending[rangeIndex].substringAfter(':').split('@')
                    val count = value[0].toLong(); require(count > 0)
                    val start = if(value.size == 2) value[1].toLong() else { require(previousRangeUri == line) { "隐式 byte range 缺少前一个相同 URI" }; previousRangeEnd }
                    require(start >= 0)
                    previousRangeEnd = Math.addExact(start,count); previousRangeUri = line
                    pending[rangeIndex] = "#EXT-X-BYTERANGE:$count@$start"
                } else { previousRangeEnd = 0; previousRangeUri = "" }
                segments += BrowserHlsAdSegment(group,time,pending.toList()+line,key,map,sequence)
                sequence = Math.addExact(sequence,1); pending.clear(); duration = null
            }
            duration != null || line.startsWith("#EXT-X-PROGRAM-DATE-TIME:") || line == "#EXT-X-GAP" -> pending += line
            else -> headers += line
        }
    }
    require(duration == null && pending.isEmpty()) { "HLS 清单末尾分片不完整" }
    val durations = segments.groupBy { it.group }.mapValues { (_,items) -> items.sumOf { it.duration } }
    if(durations.size <= 1) return content
    val longest = durations.values.max(); val first = durations.keys.min(); val last = durations.keys.max()
    val removed = durations.filter { (id,time) -> time != longest && (time < longest*0.3 || time < 10 || (id == first || id == last) && time < 30) }.keys
    if(removed.isEmpty()) return content
    val kept = segments.filter { it.group !in removed }
    val result = headers.filterNot { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") || it.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:") || it.startsWith("#EXT-X-TARGETDURATION:") }.toMutableList()
    result += "#EXT-X-MEDIA-SEQUENCE:0"
    result += "#EXT-X-TARGETDURATION:${ceil(kept.maxOf { it.duration }).toInt()}"
    var previousGroup: Int? = null
    kept.forEach { segment ->
        if(previousGroup != null && previousGroup != segment.group) result += "#EXT-X-DISCONTINUITY"
        previousGroup = segment.group
        segment.key?.let { original ->
            val method = extractBrowserM3u8StringAttribute(original,"METHOD")
            require(method in listOf("NONE","AES-128")) { "广告过滤不支持此 HLS 加密方法" }
            // 删除分片改变序列号；隐式 AES IV 必须按原序列物化，不能用新的序列解密。
            result += if(method == "AES-128" && extractBrowserM3u8StringAttribute(original,"IV") == null) "$original,IV=0x${segment.sequence.toString(16).padStart(32,'0')}" else original
        }
        segment.map?.let { result += it }
        result += segment.lines
    }
    result += "#EXT-X-ENDLIST"
    return result.joinToString("\n",postfix = "\n")
}
