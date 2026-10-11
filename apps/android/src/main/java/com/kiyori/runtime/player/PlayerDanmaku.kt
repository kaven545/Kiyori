package com.kiyori.runtime.player

import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import java.io.StringReader
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

internal data class PlayerDanmakuEntry(val seconds: Double, val mode: Int, val color: Int, val text: String,val source: String = "")
internal data class PlayerDanmakuEpisode(val id: Long, val title: String)
internal data class PositionedPlayerDanmaku(val entry: PlayerDanmakuEntry, val lane: Int, val width: Float, val lifetime: Double)

internal fun playerDanmakuSignature(appId: String,secret: String,path: String,timestamp: Long): String = java.util.Base64.getEncoder().encodeToString(
    java.security.MessageDigest.getInstance("SHA-256").digest("$appId$timestamp$path$secret".toByteArray(Charsets.UTF_8)))

internal fun resolvePlayerAnimeDanmakuEpisode(mapping: JSONObject,number: Int): Long {
    require(number in 1..9999 && mapping.optBoolean("success",true)) { "番剧弹幕匹配失败" }
    val bangumi = requireNotNull(mapping.optJSONObject("bangumi")) { "该番剧没有弹幕匹配" }
    val animeId = bangumi.optLong("animeId"); require(animeId > 0) { "该番剧没有弹幕匹配" }
    // 原版按 animeId + 四位集数匹配；有完整剧集列表时必须核对存在，不能误选另一集。
    val expected = Math.addExact(Math.multiplyExact(animeId,10000),number.toLong())
    val episodes = bangumi.optJSONArray("episodes")
    require(episodes == null || (0 until episodes.length()).any { episodes.getJSONObject(it).optLong("episodeId") == expected }) { "该集没有匹配弹幕，请手动搜索选择" }
    return expected
}

internal fun layoutPlayerDanmaku(entries: List<PlayerDanmakuEntry>, laneCount: Int, duration: Double,massive: Boolean = false,
    measure: (String) -> Float): List<PositionedPlayerDanmaku> {
    require(laneCount in 1..32 && duration.isFinite() && duration > 0)
    val available = DoubleArray(laneCount)
    return buildList {
        entries.forEach { entry ->
            val free = if (entry.mode == 4) available.indices.reversed().firstOrNull { available[it] <= entry.seconds }
                else available.indices.firstOrNull { available[it] <= entry.seconds }
            // 普通模式不重叠；海量模式仅在没有空闲行时复用最早释放的行，逐帧仍有上限。
            val lane = free ?: if(massive) available.indices.minByOrNull { available[it] } else null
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
    fun add(time: Double?, mode: Int?, color: Int?, text: String,source: String = "") {
        if (time == null || !time.isFinite() || time < 0 || mode !in listOf(1, 4, 5, 6)) return
        val clean = text.trim().replace(Regex("[\\p{Cc}&&[^\\n]]"), "").replace('\n', ' ')
        if (clean.isBlank() || clean.length > 1000) return
        require(entries.size < 200_000) { "弹幕超过 20 万条限制" }
        entries += PlayerDanmakuEntry(time, requireNotNull(mode), (color ?: 0xFFFFFF) and 0xFFFFFF, clean,source)
    }
    if (raw.trimStart().startsWith("{")) {
        val json = JSONObject(raw)
        require(json.optBoolean("success", true)) { "弹幕服务返回失败" }
        val comments = requireNotNull(json.optJSONArray("comments")) { "未找到弹幕数据" }
        for (index in 0 until comments.length()) {
            val item = comments.optJSONObject(index) ?: continue
            val p = item.optString("p").split(',')
            // 弹弹Play p 为 时间,模式,颜色,用户；XML p 的第 3 项是字号。
            add(p.getOrNull(0)?.toDoubleOrNull(), p.getOrNull(1)?.toIntOrNull(), p.getOrNull(2)?.toIntOrNull(), item.optString("m"),p.getOrNull(3).orEmpty())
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
                    add(p.getOrNull(0)?.toDoubleOrNull(), p.getOrNull(1)?.toIntOrNull(), p.getOrNull(3)?.toIntOrNull(), parser.nextText(),"BiliBili")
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
    val rules = playerDanmakuShieldRules(settings.blockedWords)
    val last = HashMap<String, Double>()
    return entries.filter { item ->
        val visible = when (item.mode) { 4 -> settings.showBottom; 5 -> settings.showTop; else -> settings.showScroll }
        val sourceEnabled = when { item.source.contains("BiliBili",true) -> settings.sourceBilibili
            item.source.contains("Gamer",true) -> settings.sourceGamer; else -> settings.sourceDandan }
        if (!visible || !sourceEnabled || rules.any { it.containsMatchIn(item.text) }) false
        else if (settings.deduplicate && item.seconds - (last[item.text] ?: Double.NEGATIVE_INFINITY) < 5.0) false
        else { last[item.text] = item.seconds; true }
    }
}

/** 按媒体时间定位；关闭倍速跟随后扩大媒体窗口，实际显示时长仍保持设定秒数。 */
internal fun playerDanmakuMediaDuration(settings: PlayerDanmakuSettings,speed: Double): Double =
    settings.durationSeconds * if(settings.followSpeed) 1.0 else speed.coerceIn(0.1,10.0)

internal fun playerDanmakuShieldRules(raw: String): List<Regex> = raw.lines().map(String::trim).filter(String::isNotEmpty).map {
    if(it.length > 1 && it.startsWith('/') && it.endsWith('/')) Regex(it.substring(1,it.length-1)) else Regex(Regex.escape(it),RegexOption.IGNORE_CASE)
}
