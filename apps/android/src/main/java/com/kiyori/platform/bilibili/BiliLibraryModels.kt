package com.kiyori.platform.bilibili

import java.util.Locale
import org.json.JSONObject

// 依据 bilibilias@c8881c1 的 user、analysis 与 SubtitleDownloader 移植（Apache-2.0）。
internal enum class BiliShelf(val label: String) {
    LIKES("点赞"), COINS("投币"), FOLDERS("收藏"), HISTORY("历史"),
    BANGUMI("追番"), DRAMA("追剧"), WATCH_LATER("稍后再看"), UPLOADS("投稿")
}
internal data class BiliItem(val key: String, val title: String, val cover: String, val description: String,
    val target: String = "", val folderId: Long = 0,
    val playCount: Long? = null, val danmakuCount: Long? = null, val duration: String = "")
internal data class BiliCursor(val page: Int = 1, val max: Long = 0, val viewAt: Long = 0, val business: String = "")
internal data class BiliPage(val items: List<BiliItem>, val next: BiliCursor? = null)
internal data class BiliPart(val cid: Long, val title: String, val aid: Long = 0, val bvid: String = "", val epId: Long = 0,
    val duration: Long = 0, val section: String = "", val page: Int = 1) {
    val key get() = "$aid:$cid:$epId"
    val referer get() = if (epId > 0) "https://www.bilibili.com/bangumi/play/ep$epId" else "https://www.bilibili.com/video/$bvid?p=$page"
}
internal data class BiliDetail(val title: String, val cover: String, val description: String, val parts: List<BiliPart>,
    val author: String = "", val statistics: String = "", val selectedPart: Int = 0,
    val seasons: List<BangumiCard> = emptyList(), val seasonId: Long = 0,
    val subtitle: String = "", val metadata: String = "", val score: String = "")
internal data class BiliProfile(val avatar: String, val following: Long, val followers: Long)
internal data class BiliStream(val id: Int, val codec: String, val url: String, val bandwidth: Long, val label: String,
    val width: Int = 0, val height: Int = 0, val frameRate: String = "", val preview: Boolean = false) {
    val key get() = "$id:$codec"
    val codecFamily get() = codec.substringBefore('.')
    val codecLabel get() = when (codecFamily) {
        "avc1" -> "AVC / H.264"
        "hev1", "hvc1" -> "HEVC / H.265"
        "av01" -> "AV1"
        "mp4a" -> "AAC"
        "ec-3", "eac3" -> "Dolby Digital Plus"
        "fLaC", "flac" -> "FLAC"
        else -> codecFamily
    }
}
internal data class BiliStreams(val video: List<BiliStream>, val audio: List<BiliStream>, val quality: Int)
internal data class BiliSubtitle(val language: String, val title: String, val url: String)
internal enum class BiliDownloadMode(val label: String) { MERGED("音视频 MP4"), VIDEO("仅视频 MP4"), AUDIO("仅音频 M4A") }
internal enum class BiliSubtitleFormat { SRT, ASS, JSON }

internal fun biliVideoReference(text: String): Pair<String, String>? {
    val trimmed = text.trim()
    val bv =
        Regex("(?:^|[/=\\s【】\\[\\]()（）:：])(BV[0-9A-Za-z]{10})(?:[/?#&\\s.,;，。；、】\\])）]|$)")
            .find(trimmed)
            ?.groupValues
            ?.get(1)
    if (bv != null) return "bvid" to bv
    val av =
        Regex(
            "(?:^|[/=\\s【】\\[\\]()（）:：])av([1-9][0-9]*)(?:[/?#&\\s.,;，。；、】\\])）]|$)",
            RegexOption.IGNORE_CASE,
        ).find(trimmed)?.groupValues?.get(1)
    if (av != null) return av.toLongOrNull()?.let { "aid" to "$it" }
    val queryAid =
        Regex("[?&]aid=([1-9][0-9]*)(?:[&#\\s]|$)", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.groupValues
            ?.get(1)
    return queryAid?.toLongOrNull()?.let { "aid" to "$it" }
}
internal fun biliArchive(json: JSONObject): BiliItem {
    val bvid = json.text("bvid").ifBlank { json.text("bv_id") }
    val aid = json.optLong("aid", json.optLong("id"))
    val stat = json.optJSONObject("stat") ?: json.optJSONObject("cnt_info") ?: json
    return BiliItem(bvid.ifBlank { "av$aid" }, biliSearchText(json.text("title")),
        bangumiCover(json.text("pic").ifBlank { json.text("cover") }),
        json.optJSONObject("owner")?.text("name").orEmpty().ifBlank {
            json.optJSONObject("upper")?.text("name").orEmpty().ifBlank { json.text("author") }
        }, bvid.ifBlank { if (aid > 0) "av$aid" else "" },
        playCount = biliCount(stat, "view", "play"), danmakuCount = biliCount(stat, "danmaku", "video_review"),
        duration = biliDuration(json))
}

internal fun biliCount(json: JSONObject, vararg keys: String): Long? = keys.firstNotNullOfOrNull { key ->
    json.text(key).toLongOrNull()?.takeIf { it >= 0 }
}

internal fun biliDuration(json: JSONObject): String {
    val raw = json.text("duration").ifBlank { json.text("length") }
    // 搜索接口可返回 41:0、116:49；统一归一为时:分:秒，不能假定秒总是两位。
    val parts = raw.split(':')
    val seconds = if (parts.size in 2..3) {
        val values = parts.map { it.toLongOrNull() ?: return "" }
        if (values.any { it < 0 } || values.drop(1).any { it >= 60 } || values.first() > 100_000) return ""
        values.fold(0L) { total, value -> total * 60 + value }
    } else raw.toLongOrNull() ?: return ""
    if (seconds <= 0) return ""
    return if (seconds >= 3600) "%d:%02d:%02d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
}

/** 搜索高亮只作为文字消费，不渲染返回的 HTML。 */
internal fun biliSearchText(text: String): String = text.replace(Regex("<[^>]*>"), "")
    .replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

internal fun parseBiliVideoSearch(data: JSONObject, page: Int): BiliPage {
    val items = data.optJSONArray("result").objects().filter { it.text("type").let { type -> type.isBlank() || type == "video" } }
        .map(::biliArchive).filter { it.target.isNotBlank() }.distinctBy { it.key }
    val pages = data.optInt("numPages")
    val hasNext = if (pages > 0) page < pages else page * data.optInt("pagesize", 20).coerceAtLeast(1) < data.optInt("numResults")
    return BiliPage(items, if (hasNext && items.isNotEmpty()) BiliCursor(page + 1) else null)
}

internal fun biliCurrentUgcPages(data: JSONObject): List<BiliPart> {
    val aid = data.optLong("aid")
    val bvid = data.text("bvid")
    if (aid <= 0 || bvid.isBlank()) return emptyList()
    return data.optJSONArray("pages").objects().mapNotNull {
        // 旧单页数据可省略页号，显式空值、非整数或越界页号不能冒充 P1。
        val page = if (!it.has("page")) 1 else it.opt("page")?.toString()?.toIntOrNull() ?: return@mapNotNull null
        val cid = it.optLong("cid")
        if (page <= 0 || cid <= 0) return@mapNotNull null
        BiliPart(cid, "P$page · ${it.text("part")}", aid, bvid,
            duration = it.optLong("duration"), section = "当前视频", page = page)
    }.distinctBy { it.key }
}

internal fun biliUgcParts(data: JSONObject, current: List<BiliPart> = biliCurrentUgcPages(data)): List<BiliPart> {
    val collection = data.optJSONObject("ugc_season")?.optJSONArray("sections").objects().flatMap { section ->
        section.optJSONArray("episodes").objects().flatMap { episode ->
            val aid = episode.optLong("aid"); val bvid = episode.text("bvid")
            val pages = episode.optJSONArray("pages").objects()
            if (pages.isNotEmpty()) pages.map { BiliPart(it.optLong("cid"),
                "${episode.text("title")} · P${it.optInt("page")} ${it.text("part")}", aid, bvid,
                duration = it.optLong("duration"), section = section.text("title"), page = it.optInt("page", 1)) }
            else listOf(BiliPart(episode.optLong("cid"), episode.text("title"), aid, bvid, section = section.text("title")))
        }
    }
    return (current + collection).filter { it.cid > 0 && it.aid > 0 && it.bvid.isNotBlank() }.distinctBy { it.key }
}
internal fun parseBiliStreams(json: JSONObject): BiliStreams {
    requireBiliUnencryptedMedia(json)
    if (json.text("v_voucher").isNotBlank()) throw BangumiException("需要在浏览器完成验证后重试")
    val dash = json.optJSONObject("dash") ?: throw BangumiException("当前内容未提供可用 DASH 资源，请检查权限或地区限制")
    val labels = json.optJSONArray("support_formats").objects().associate { it.optInt("quality") to it.text("new_description").ifBlank { it.text("description") } }
    fun stream(j: JSONObject, audio: Boolean) = BiliStream(j.optInt("id"), j.text("codecs"),
        biliDashMediaUrl(j), j.optLong("bandwidth"),
        if (audio) when (j.optInt("id")) {
            30216 -> "标准音质"; 30232 -> "高音质"; 30280 -> "高品质"; 30250 -> "杜比全景声"; 30251 -> "Hi-Res 无损"
            else -> "音轨 ${j.optInt("id")}"
        } + " · ${j.optLong("bandwidth") / 1000} kbps"
        else labels[j.optInt("id")].orEmpty().ifBlank { "清晰度 ${j.optInt("id")}" },
        j.optInt("width"), j.optInt("height"), j.text("frameRate").ifBlank { j.text("frame_rate") },
        json.optBoolean("is_preview") || json.optInt("is_preview") == 1 || json.text("play_video_type") == "preview")
    val videos = dash.optJSONArray("video").objects().map { stream(it, false) }.distinctBy { it.key }
    val audios = (dash.optJSONArray("audio").objects() + dash.optJSONObject("dolby")?.optJSONArray("audio").objects() +
        listOfNotNull(dash.optJSONObject("flac")?.optJSONObject("audio"))).map { stream(it, true) }.distinctBy { it.key }
    if (videos.isEmpty() && audios.isEmpty()) throw BangumiException("当前账号没有可下载的资源")
    return BiliStreams(videos, audios, json.optInt("quality"))
}

internal fun biliSelectedPart(input: String, parts: List<BiliPart>): Int {
    val pgc = parseBangumiReference(input)
    if (pgc != null) {
        if (!pgc.episode) return 0
        return parts.indexOfFirst { it.epId == pgc.id }.takeIf { it >= 0 }
            ?: throw BangumiException("未找到指定的番剧分集")
    }
    val reference = biliVideoReference(input) ?: throw BangumiException("无法识别当前视频")
    val page = Regex("[?&]p=([1-9][0-9]*)(?:[&#]|$)").find(input)?.groupValues?.get(1)?.toIntOrNull()
    val current = parts.withIndex().filter { (_, part) ->
        if (reference.first == "aid") part.aid.toString() == reference.second else part.bvid == reference.second
    }
    return (current.firstOrNull { it.value.page == page } ?: current.firstOrNull())?.index
        ?: throw BangumiException("当前视频没有可用分集")
}

internal fun biliSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    else -> String.format(Locale.ROOT, "%.1f KB", bytes.coerceAtLeast(0) / 1024.0)
}

/** OkHttp 自动解 gzip，但弹幕 CDN 的 deflate 需按压缩封装显式处理，并限制解压后大小。 */
internal fun decodeBiliPublicResource(bytes: ByteArray, encoding: String): String {
    var inflater: java.util.zip.Inflater? = null
    val stream = when (encoding.lowercase()) {
        "", "identity" -> bytes.inputStream()
        "deflate" -> {
            val cmf = bytes.getOrNull(0)?.toInt()?.and(255) ?: 0
            val flg = bytes.getOrNull(1)?.toInt()?.and(255) ?: 0
            val zlib = cmf and 15 == 8 && cmf ushr 4 <= 7 && (cmf * 256 + flg) % 31 == 0
            inflater = java.util.zip.Inflater(!zlib)
            java.util.zip.InflaterInputStream(bytes.inputStream(), inflater)
        }
        "gzip" -> java.util.zip.GZIPInputStream(bytes.inputStream())
        else -> throw BangumiException("附加资源使用了不支持的压缩格式")
    }
    return try { stream.use { input ->
        val result = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (result.size() + count > 4_194_304) throw BangumiException("附加资源超过 4 MB 大小限制")
            result.write(buffer, 0, count)
        }
        result.toString("UTF-8")
    } } finally { inflater?.end() }
}
internal fun biliFileName(title: String): String {
    val clean = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
    // 文件名组合包含标题、分集、语言；按 UTF-8 字节而非 UTF-16 长度限制，避免中文长名超出文件系统上限。
    val result = StringBuilder()
    var bytes = 0
    for (codePoint in clean.codePoints().toArray()) {
        val text = String(Character.toChars(codePoint))
        val size = text.toByteArray(Charsets.UTF_8).size
        if (bytes + size > 72) break
        result.append(text); bytes += size
    }
    return result.toString().ifBlank { "哔哩视频" }
}

internal fun biliSubtitleText(json: JSONObject, format: BiliSubtitleFormat): String {
    if (format == BiliSubtitleFormat.JSON) return json.toString(2)
    val lines = json.optJSONArray("body").objects()
    fun time(seconds: Double, ass: Boolean): String {
        require(seconds.isFinite() && seconds >= 0 && seconds < 360000)
        val units = (seconds * if (ass) 100 else 1000).toLong()
        val scale = if (ass) 100 else 1000
        return String.format(Locale.ROOT, if (ass) "%d:%02d:%02d.%02d" else "%02d:%02d:%02d,%03d",
            units / scale / 3600, units / scale / 60 % 60, units / scale % 60, units % scale)
    }
    val body = lines.mapIndexed { index, line ->
        val start = line.getDouble("from"); val end = line.getDouble("to")
        require(end >= start)
        val content = line.text("content").replace("\r", "").replace("\u0000", "")
        if (format == BiliSubtitleFormat.SRT) "${index + 1}\n${time(start, false)} --> ${time(end, false)}\n$content\n"
        else "Dialogue: 0,${time(start, true)},${time(end, true)},Default,,0,0,0,," +
            content.replace("\\", "\\\\").replace("{", "\\{").replace("}", "\\}").replace("\n", "\\N")
    }.joinToString("\n")
    return if (format == BiliSubtitleFormat.SRT) body else
        "[Script Info]\nScriptType: v4.00+\nPlayResX: 1920\nPlayResY: 1080\n\n[V4+ Styles]\n" +
        "Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n" +
        "Style: Default,sans-serif,48,&H00FFFFFF,&H00FFFFFF,&H00000000,&H80000000,0,0,0,0,100,100,0,0,1,2,0,2,30,30,40,1\n\n[Events]\n" +
        "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n$body\n"
}
