package com.kiyori.runtime.player

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal const val MUSIC_BACKUP_MAX_BYTES = 12 * 1024 * 1024
internal data class MusicListBackup(val format: String, val lists: List<MusicUserList>, val omittedLocalTracks: Int) {
    val trackCount: Int get() = lists.sumOf { it.tracks.size }
}
internal data class MusicLibraryImport(val favorites: List<MusicTrack>, val playlists: List<MusicUserList>)

/** 只迁移可重新解析的在线歌曲；文件路径、账户及脚本绝不能借列表恢复取得权限。 */
internal object MusicListBackups {
    private const val DEFAULT = "lx:default"
    private val oldFormats = setOf("defautlList", "playList", "playListPart", "allData")
    private fun scalar(json: JSONObject, key: String): String {
        val value = json.opt(key)
        if (value is String) return value
        if (value is Number) return value.toString()
        return ""
    }
    private fun required(json: JSONObject, key: String, limit: Int = 512): String = scalar(json, key).also {
        require(it.isNotBlank() && it.length <= limit) { "备份字段 $key 缺失或过长" }
    }
    private fun optional(json: JSONObject, key: String, limit: Int = 2048): String = scalar(json, key).also {
        require(it.length <= limit) { "备份字段 $key 过长" }
    }
    private fun JSONObject.requiredArray(key: String): JSONArray =
        requireNotNull(optJSONArray(key)) { "备份字段 $key 缺失或不是数组" }
    private fun JSONObject.optionalArray(key: String): JSONArray? =
        if (has(key)) requiredArray(key) else null
    private fun JSONObject.requiredObject(key: String): JSONObject =
        requireNotNull(optJSONObject(key)) { "备份字段 $key 缺失或不是对象" }
    private fun JSONArray.objectAt(index: Int, field: String): JSONObject =
        requireNotNull(optJSONObject(index)) { "备份字段 $field 第 ${index + 1} 项不是对象" }
    private fun publicImage(value: String): String {
        if (value.isBlank()) return ""
        val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return ""
        return value.takeIf { uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank() &&
            uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null }.orEmpty()
    }
    private fun duration(value: String): Double {
        if (value.isBlank()) return 0.0
        val parts = value.split(':')
        require(parts.size in 2..3) { "备份歌曲时长格式无效" }
        val numbers = parts.map { it.toDoubleOrNull() ?: error("备份歌曲时长格式无效") }
        require(numbers.all { it.isFinite() && it >= 0 } && numbers.drop(1).all { it < 60 }) { "备份歌曲时长无效" }
        return numbers.fold(0.0) { total, part -> total * 60 + part }
    }
    private fun interval(seconds: Double): String {
        require(seconds.isFinite() && seconds >= 0) { "歌曲时长无效" }
        val total = seconds.toLong()
        return "%02d:%02d".format(java.util.Locale.ROOT, total / 60, total % 60)
    }

    fun decode(bytes: ByteArray): MusicListBackup {
        require(bytes.size <= MUSIC_BACKUP_MAX_BYTES) { "备份文件超过 12 MiB" }
        val zipped = bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
        val raw = if (zipped) GZIPInputStream(ByteArrayInputStream(bytes)).use {
            it.readBytesBounded(minOf(MUSIC_BACKUP_MAX_BYTES, maxOf(1024 * 1024, bytes.size * 200)))
        } else bytes
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(raw)).toString().removePrefix("\uFEFF")
        checkDepth(text)
        val outer = JSONTokener(text)
        val value = outer.nextValue()
        require(outer.nextClean() == '\u0000') { "备份包含多余内容" }
        // LX PC 1.14.0 曾双重序列化；只允许这一层已知历史格式。
        val root = if (value is String) {
            checkDepth(value)
            val inner = JSONTokener(value)
            val parsed = inner.nextValue()
            require(inner.nextClean() == '\u0000') { "备份包含多余内容" }
            parsed as? JSONObject ?: error("备份根对象无效")
        } else value as? JSONObject ?: error("备份根对象无效")
        val format = required(root, "type", 40)
        val old = format in oldFormats
        val arrays = when (format) {
            "playList_v2", "playList" -> root.requiredArray("data")
            "playListPart_v2", "playListPart", "defautlList" -> JSONArray().put(root.requiredObject("data"))
            "allData_v2" -> root.requiredArray("playList")
            "allData" -> {
                // 沿用旧单列表优先级，显式损坏的字段不能借另一分支通过校验。
                val playlists = root.optionalArray("playList")
                if (root.has("defaultList")) JSONArray().put(root.requiredObject("defaultList"))
                else requireNotNull(playlists) { "备份字段 playList 缺失" }
            }
            "allData_v3" -> {
                val lists = root.requiredObject("data").requiredObject("lists")
                JSONArray().apply {
                    lists.optionalArray("defaultList")?.let { put(listJson("default", "试听列表", it)) }
                    lists.optionalArray("loveList")?.let { put(listJson("love", "我的收藏", it)) }
                    val users = lists.requiredArray("userList")
                    for (i in 0 until users.length()) put(users.objectAt(i, "userList"))
                    lists.optionalArray("tempList")?.takeIf { it.length() > 0 }?.let { put(listJson("lx:temporary", "LX 临时列表", it)) }
                }
            }
            else -> error("不支持的 LX 备份 type 字段")
        }
        require(arrays.length() in 1..102) { "备份列表数量须为 1–102" }
        var omitted = 0
        val ids = mutableSetOf<String>()
        val result = List(arrays.length()) { index ->
            val list = arrays.objectAt(index, "列表")
            val originalId = if (format == "defautlList") "default" else required(list, "id", 200)
            val id = if (originalId == "default") DEFAULT else originalId
            require(ids.add(id)) { "备份包含重复列表 ID" }
            val name = required(list, "name", 80)
            val songs = list.requiredArray("list")
            require(songs.length() <= 2000) { "每个列表最多容纳 2000 首" }
            val tracks = (0 until songs.length()).mapNotNull { i ->
                val song = songs.objectAt(i, "list")
                if (required(song, "source", 16) == "local") { omitted++; null }
                else fromLx(song, old)
            }
            require(tracks.map { it.key }.distinct().size == tracks.size) { "备份列表包含重复歌曲，请先在 LX 整理" }
            MusicUserList(id, name, tracks)
        }
        require(result.count { it.id != "love" } <= 100) { "自建列表最多 100 个" }
        return MusicListBackup(format, result, omitted)
    }

    private fun fromLx(song: JSONObject, old: Boolean): MusicTrack {
        val source = required(song, "source", 16)
        require(source in MUSIC_PLATFORMS) { "备份歌曲 source 字段不受支持" }
        val meta = if (old) song else song.requiredObject("meta")
        val songId = required(meta, if (old) "songmid" else "songId")
        val hash = optional(meta, "hash", 512)
        if (source == "kg") require(hash.isNotBlank()) { "酷狗曲目缺少 hash" }
        val id = if (source == "kg") hash else songId
        val title = required(song, "name")
        val artist = optional(song, "singer")
        val album = optional(meta, "albumName")
        val info = JSONObject().put("songmid", songId).put("name", title).put("singer", artist)
            .put("source", source).put("albumName", album)
        optional(song, "alias").takeIf(String::isNotBlank)?.let { info.put("alias", it) }
        listOf("albumId", "hash", "strMediaMid", "albumMid", "copyrightId").forEach { key ->
            optional(meta, key).takeIf { it.isNotEmpty() }?.let { info.put(key, it) }
        }
        val numericId = scalar(meta, if (old) "songId" else "id")
        if (numericId.isNotEmpty()) info.put("songId", numericId)
        // 仅保存公开元数据，不复制任意扩展字段、下载 URL 或凭据。
        listOf("lrcUrl", "mrcUrl", "trcUrl").forEach { key ->
            publicImage(optional(meta, key)).takeIf { it.isNotEmpty() }?.let { info.put(key, it) }
        }
        if (source == "mg" && !info.has("copyrightId")) info.put("copyrightId", songId)
        return MusicTrack(id, source, title, artist, album,
            publicImage(optional(meta, if (old) "img" else "picUrl")), duration(optional(song, "interval", 40)), info = info.toString())
    }

    fun merge(currentFavorites: List<MusicTrack>, currentLists: List<MusicUserList>, backup: MusicListBackup, replace: Boolean): MusicLibraryImport {
        var favorites = currentFavorites
        val lists = currentLists.toMutableList()
        backup.lists.forEach { imported ->
            // 原批量添加把第二个参数放在顶部；导入合并则优先保留本机顺序和已有元数据。
            if (imported.id == "love") favorites = if (replace) imported.tracks else mergeMusicTracks(imported.tracks, favorites)
            else {
                val index = lists.indexOfFirst { it.id == imported.id }
                if (index < 0) lists.add(imported)
                else lists[index] = lists[index].copy(tracks = if (replace) imported.tracks else mergeMusicTracks(imported.tracks, lists[index].tracks))
            }
        }
        require(lists.size <= 100 && favorites.size <= 2000 && lists.all { it.tracks.size <= 2000 }) { "导入后超出音乐列表容量" }
        return MusicLibraryImport(favorites, lists)
    }

    fun encode(favorites: List<MusicTrack>, lists: List<MusicUserList>): ByteArray {
        require(favorites.size <= 2000 && lists.size <= 100 && lists.all { it.tracks.size <= 2000 }) { "列表容量超限" }
        require((favorites + lists.flatMap { it.tracks }).none { it.source == "local" || it.localUri.isNotBlank() }) {
            "列表包含本地文件或直链，无法完整导出为 LX 在线列表，请先移至单独列表"
        }
        val data = JSONArray().put(listJson("love", "我的收藏", JSONArray(favorites.map(::toLx))))
        lists.forEach { data.put(listJson(if (it.id == DEFAULT) "default" else it.id, it.name, JSONArray(it.tracks.map(::toLx)))) }
        return JSONObject().put("type", "playList_v2").put("data", data).toString().toByteArray(Charsets.UTF_8).also {
            require(it.size <= MUSIC_BACKUP_MAX_BYTES) { "导出文件超过 12 MiB" }
            // 仅能解析还不能证明身份未变。交给文档提供器前逐项核对有序列表与平台曲目键。
            val restored = decode(it).lists
            require(restored.size == lists.size + 1) { "导出列表数不一致" }
            restored.forEachIndexed { index, actual ->
                val expectedId = if (index == 0) "love" else lists[index - 1].id
                val tracks = if (index == 0) favorites else lists[index - 1].tracks
                require(actual.id == expectedId && actual.tracks.size == tracks.size &&
                    tracks.indices.all { i -> actual.tracks[i].key == tracks[i].key }
                ) { "导出第 ${index + 1} 个列表的身份或曲目顺序不一致" }
            }
        }
    }

    private fun toLx(track: MusicTrack): JSONObject {
        require(track.source in MUSIC_PLATFORMS) { "尚不支持导出该平台" }
        val info = JSONObject(track.info)
        val songId = scalar(info, "songmid").ifBlank { track.id }
        val meta = JSONObject().put("songId", songId).put("albumName", track.album).put("picUrl", publicImage(track.cover))
            .put("qualitys", JSONArray()).put("_qualitys", JSONObject())
        listOf("albumId", "hash", "strMediaMid", "albumMid", "copyrightId").forEach { key ->
            scalar(info, key).takeIf { it.isNotBlank() }?.let { meta.put(key, it) }
        }
        scalar(info, "songId").takeIf { it.isNotBlank() }?.let { meta.put("id", it) }
        listOf("lrcUrl", "mrcUrl", "trcUrl").forEach { key ->
            publicImage(scalar(info, key)).takeIf { it.isNotBlank() }?.let { meta.put(key, it) }
        }
        return JSONObject().put("id", if (track.source == "kg") "${songId}_${meta.optString("hash")}" else "${track.source}_$songId")
            .put("name", track.title).put("singer", track.artist).put("source", track.source)
            .put("alias", scalar(info, "alias"))
            .put("interval", interval(track.duration)).put("meta", meta)
    }
    private fun listJson(id: String, name: String, songs: JSONArray) = JSONObject().put("id", id).put("name", name).put("list", songs)

    private fun checkDepth(text: String) {
        var depth = 0
        var quoted = false
        var escaped = false
        text.forEach { c ->
            if (quoted) {
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false
            } else when (c) {
                '\'' -> error("备份必须使用标准 JSON 双引号")
                '"' -> quoted = true
                '{', '[' -> { depth++; require(depth <= 40) { "备份嵌套过深" } }
                '}', ']' -> depth--
            }
        }
    }
}
