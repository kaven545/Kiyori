package com.kiyori.runtime.player

import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import java.io.StringReader
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

internal data class PlayerDanmakuEntry(val seconds: Double, val mode: Int, val color: Int, val text: String)
internal data class PlayerDanmakuEpisode(val id: Long, val title: String)
internal data class PositionedPlayerDanmaku(val entry: PlayerDanmakuEntry, val lane: Int, val width: Float, val lifetime: Double)

internal fun layoutPlayerDanmaku(entries: List<PlayerDanmakuEntry>, laneCount: Int, duration: Double,
    measure: (String) -> Float): List<PositionedPlayerDanmaku> {
    require(laneCount in 1..32 && duration.isFinite() && duration > 0)
    val available = DoubleArray(laneCount)
    return buildList {
        entries.forEach { entry ->
            val lane = if (entry.mode == 4) available.indices.reversed().firstOrNull { available[it] <= entry.seconds }
                else available.indices.firstOrNull { available[it] <= entry.seconds }
            if (lane != null) {
                available[lane] = entry.seconds + duration + 0.1
                add(PositionedPlayerDanmaku(entry, lane, measure(entry.text), duration))
            }
        }
    }
}

/** 文件只承载数据；高级/代码弹幕不执行，拒绝 DTD 与超限输入。 */
internal fun parsePlayerDanmaku(raw: String): List<PlayerDanmakuEntry> {
    require(raw.length <= 16 * 1024 * 1024) { "弹幕文件超过 16 MB 限制" }
    val entries = ArrayList<PlayerDanmakuEntry>()
    fun add(time: Double?, mode: Int?, color: Int?, text: String) {
        if (time == null || !time.isFinite() || time < 0 || mode !in listOf(1, 4, 5, 6)) return
        val clean = text.trim().replace(Regex("[\\p{Cc}&&[^\\n]]"), "").replace('\n', ' ')
        if (clean.isBlank() || clean.length > 1000) return
        require(entries.size < 200_000) { "弹幕超过 20 万条限制" }
        entries += PlayerDanmakuEntry(time, requireNotNull(mode), (color ?: 0xFFFFFF) and 0xFFFFFF, clean)
    }
    if (raw.trimStart().startsWith("{")) {
        val json = JSONObject(raw)
        require(json.optBoolean("success", true)) { "弹幕服务返回失败" }
        val comments = requireNotNull(json.optJSONArray("comments")) { "未找到弹幕数据" }
        for (index in 0 until comments.length()) {
            val item = comments.optJSONObject(index) ?: continue
            val p = item.optString("p").split(',')
            // 弹弹Play p 为 时间,模式,颜色,用户；XML p 的第 3 项是字号。
            add(p.getOrNull(0)?.toDoubleOrNull(), p.getOrNull(1)?.toIntOrNull(), p.getOrNull(2)?.toIntOrNull(), item.optString("m"))
        }
    } else {
        require(!raw.contains("<!DOCTYPE", true) && !raw.contains("<!ENTITY", true)) { "不支持包含实体声明的弹幕文件" }
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(StringReader(raw))
        var event = parser.eventType
        var rootSeen = false
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                if (parser.depth == 1) { require(parser.name == "i") { "请选择 B 站 XML 弹幕" }; rootSeen = true }
                if (parser.name == "d") {
                    val p = parser.getAttributeValue(null, "p").orEmpty().split(',')
                    add(p.getOrNull(0)?.toDoubleOrNull(), p.getOrNull(1)?.toIntOrNull(), p.getOrNull(3)?.toIntOrNull(), parser.nextText())
                }
            }
            event = parser.next()
        }
        require(rootSeen) { "弹幕文件为空" }
    }
    return entries.sortedBy { it.seconds }
}

/** 只查询可见时间窗，seek/暂停/倍速直接使用媒体时间，不积累定时回调。 */
internal fun playerDanmakuWindow(entries: List<PlayerDanmakuEntry>, time: Double, duration: Double): IntRange {
    fun lowerBound(value: Double): Int {
        var low = 0
        var high = entries.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (entries[mid].seconds < value) low = mid + 1 else high = mid
        }
        return low
    }
    return lowerBound(time - duration)..<lowerBound(time + 0.00001)
}

internal fun filterPlayerDanmaku(entries: List<PlayerDanmakuEntry>, settings: PlayerDanmakuSettings): List<PlayerDanmakuEntry> {
    val words = settings.blockedWords.lines().map(String::trim).filter(String::isNotEmpty)
    val last = HashMap<String, Double>()
    return entries.filter { item ->
        val visible = when (item.mode) { 4 -> settings.showBottom; 5 -> settings.showTop; else -> settings.showScroll }
        if (!visible || words.any { item.text.contains(it, ignoreCase = true) }) false
        else if (settings.deduplicate && item.seconds - (last[item.text] ?: Double.NEGATIVE_INFINITY) < 5.0) false
        else { last[item.text] = item.seconds; true }
    }
}
