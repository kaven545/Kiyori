package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.player.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** AI 协议适配器：只调用产品 owner，不持有播放、搜索 UI 或音源设置。 */
class StandardMusicLibraryTools(context: Context) {
    private val appContext = context.applicationContext

    suspend fun execute(tool: AITool): ToolResult {
        return try {
            val raw = tool.parameters.firstOrNull { it.name == "request" }?.value.orEmpty()
            musicToolCheck(raw.length in 2..16_384, "INVALID_ARGUMENT", "request 必须是有界 JSON 对象")
            val request = try { JSONObject(raw) } catch (_: Exception) {
                throw MusicToolException("INVALID_ARGUMENT", "request 必须是 JSON 对象")
            }
            val action = musicToolString(request, "action")
            val allowed = when (action) {
                "capabilities", "status" -> setOf("action")
                "search" -> setOf("action", "query", "platform", "type", "page")
                "discover" -> setOf("action", "kind", "platform", "chart_id", "catalog_ref", "category", "order", "page")
                "library" -> setOf("action", "collection", "list_id", "offset", "limit")
                "manage_library" -> setOf("action", "command", "track_refs", "list_id", "name")
                "play", "enqueue" -> setOf("action", "track_refs", "start_index", "next", "expected_entry_id")
                "lyrics" -> setOf("action", "track_ref", "lyric_ref", "kind", "offset", "limit")
                "comments" -> setOf("action", "track_ref", "sort", "page")
                "queue" -> setOf("action", "offset", "limit")
                "control" -> setOf("action", "command", "entry_id", "expected_entry_id", "position_ms", "volume", "repeat", "speed", "minutes", "to_index")
                else -> throw MusicToolException("INVALID_ARGUMENT", "未知音乐操作，请使用 music.help")
            }
            musicToolCheck(request.keys().asSequence().all { it in allowed }, "INVALID_ARGUMENT", "存在不支持的参数，请查阅 music.help")
            val result = withTimeoutOrNull(25_000) {
                withContext(Dispatchers.Main.immediate) {
                    val workspace = MusicWorkspace.getInstance(appContext)
                    // 曲库损坏或尚在加载时，仍允许查询、暂停和停止唯一播放器。
                    if (action !in setOf("status", "queue", "control")) workspace.awaitToolReady()
                    dispatch(action, request, workspace, PlayerSession.getInstance(appContext))
                }
            } ?: throw MusicToolException("TIMEOUT", "音乐查询超时；播放操作请先查询 status，避免重复播放")
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(result.put("schema_version", 2).put("action", action).toString()),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: MusicToolException) {
            failure(tool, "${failure.code}: ${failure.message}")
        } catch (_: Exception) {
            failure(tool, "MUSIC_OPERATION_FAILED: 音乐操作失败，请检查网络、音乐页面或参数后显式重试；不会自动换源")
        }
    }

    private fun failure(tool: AITool, message: String) = ToolResult(
        toolName = tool.name,
        success = false,
        result = StringResultData(""),
        error = message,
    )

    private fun track(workspace: MusicWorkspace, item: MusicTrack) =
        musicToolTrack(item, workspace.toolReferences.put(item))

    private fun catalogEntry(workspace: MusicWorkspace, item: MusicCatalogEntry) =
        musicToolCatalogEntry(item, workspace.toolCatalogReferences.put(item))

    private fun status(workspace: MusicWorkspace, session: PlayerSession): JSONObject {
        val music = session.music.value
        val playerState = session.state.value
        val currentTrack = MusicWorkspace.track(music.queue.getOrNull(music.index))
        return musicToolStatus(playerState, music)
            .put("current_track", currentTrack?.let { track(workspace, it) } ?: JSONObject.NULL)
            .put("speed", if (playerState.presentation == PlayerPresentation.AUDIO_ONLY) playerState.speed else 1.0)
            .put("sleep_timer_remaining_ms", workspace.remainingSleepMillis())
            .put("is_favorite", currentTrack != null && workspace.favorites.any { it.key == currentTrack.key })
    }

    private fun resolveTrackRefs(input: JSONObject, workspace: MusicWorkspace): List<MusicTrack> {
        val refs = input.optJSONArray("track_refs")
        musicToolCheck(refs != null && refs.length() in 1..50, "INVALID_ARGUMENT", "track_refs 必须含 1..50 个歌曲引用")
        return (0 until refs!!.length()).map {
            val ref = refs.opt(it) as? String
            musicToolCheck(!ref.isNullOrBlank(), "INVALID_ARGUMENT", "track_refs 每一项必须是字符串")
            workspace.toolReferences.get(ref!!)
        }
    }

    private suspend fun dispatch(
        action: String,
        input: JSONObject,
        workspace: MusicWorkspace,
        session: PlayerSession,
    ): JSONObject {
        when (action) {
            "capabilities" -> {
                val capabilities = workspace.sourceCapabilities
                val playerState = session.state.value
                return JSONObject().put("platforms", JSONArray(MUSIC_PLATFORMS.map { (id, name) ->
                    val source = capabilities.optJSONObject(id)
                    val actions = source?.optJSONArray("actions") ?: JSONArray()
                    val qualities = source?.optJSONArray("qualitys") ?: JSONArray()
                    JSONObject().put("id", id).put("name", name)
                        .put("actions", JSONArray((0 until actions.length()).map { actions.optString(it) }.filter { it in setOf("musicUrl", "lyric", "pic") }.distinct()))
                        .put("qualities", JSONArray((0 until qualities.length()).map { qualities.optString(it) }.filter { it in musicQualityNames }.distinct()))
                }))
                    .put("source_enabled", workspace.sourceEnabled)
                    .put("active_source_name", workspace.sourceName.ifBlank { JSONObject.NULL })
                    .put("preferred_quality", workspace.text("player.quality", "320k"))
                    .put("default_search_platform", workspace.defaultSearchPlatform())
                    .put("discovery_platforms", JSONArray(MUSIC_DISCOVERY_PLATFORMS.keys.toList()))
                    .put("search_types", JSONArray(listOf("song", "playlist", "album", "artist")))
                    .put("playback_speed", if (playerState.presentation == PlayerPresentation.AUDIO_ONLY) playerState.speed else 1.0)
                    .put("sleep_timer_remaining_ms", workspace.remainingSleepMillis())
                    .put("favorites_count", workspace.favorites.size)
                    .put("playlists_count", workspace.playlists.size)
                    .put("history_count", workspace.history.size)
                    .put("reference_lifetime_minutes", 30)
                    .put("reference_capacity", 256)
                    .put("setup", "在线播放使用音乐设置中已启用的音源；搜索、榜单、发现歌单、评论与在线歌词不需要导入音源。工具不会修改音源或暴露密钥。")
            }
            "search" -> {
                val query = musicToolString(input, "query")
                val typeStr = musicToolString(input, "type", "song").lowercase()
                val searchType = when (typeStr) {
                    "song" -> MusicSearchType.SONG
                    "playlist" -> MusicSearchType.PLAYLIST
                    "album" -> MusicSearchType.ALBUM
                    "artist" -> MusicSearchType.ARTIST
                    else -> throw MusicToolException("INVALID_ARGUMENT", "type 必须是 song/playlist/album/artist")
                }
                val defaultPlatform = workspace.defaultSearchPlatform()
                val rawPlatform = if (input.has("platform")) musicToolString(input, "platform") else defaultPlatform
                val platform = if (!input.has("platform") && rawPlatform != "all" && rawPlatform !in searchType.sources()) {
                    searchType.sources().first()
                } else {
                    rawPlatform
                }
                musicToolCheck(
                    platform == "all" || platform in searchType.sources(),
                    "INVALID_ARGUMENT",
                    "platform 必须是 ${searchType.sources().joinToString("/")} 或 all",
                )
                val page = musicToolInt(input, "page", 1, 1..1000)
                val result = workspace.searchCatalogForTool(platform, searchType, query, page)
                return JSONObject()
                    .put("query", query)
                    .put("platform", platform)
                    .put("type", typeStr)
                    .put("page", page)
                    .put("total", result.total)
                    .put("next_page", if (result.hasMore && page < 1000) page + 1 else JSONObject.NULL)
                    .apply {
                        if (searchType == MusicSearchType.SONG) {
                            put("tracks", JSONArray(result.tracks.map { track(workspace, it) }))
                        } else {
                            put("entries", JSONArray(result.entries.map { catalogEntry(workspace, it) }))
                        }
                    }
            }
            "discover" -> {
                val kind = musicToolString(input, "kind").lowercase()
                val defaultDiscovery = workspace.defaultSearchPlatform().takeIf { it in MUSIC_DISCOVERY_PLATFORMS } ?: "wy"
                val page = musicToolInt(input, "page", 1, 1..1000)
                return when (kind) {
                    "charts" -> {
                        val platform = musicToolString(input, "platform", defaultDiscovery)
                        musicToolCheck(platform in MUSIC_DISCOVERY_PLATFORMS, "INVALID_ARGUMENT", "platform 必须是 wy/tx/kg/kw")
                        val list = withContext(Dispatchers.IO) { MusicDiscoveryApi.charts(platform) }
                        JSONObject().put("kind", kind).put("platform", platform).put("charts", JSONArray(list.map {
                            JSONObject().put("chart_id", it.id).put("name", it.name)
                                .put("update_frequency", it.updateFrequency).put("description", it.description)
                        }))
                    }
                    "chart_tracks" -> {
                        val platform = musicToolString(input, "platform", defaultDiscovery)
                        musicToolCheck(platform in MUSIC_DISCOVERY_PLATFORMS, "INVALID_ARGUMENT", "platform 必须是 wy/tx/kg/kw")
                        val chartId = musicToolString(input, "chart_id")
                        val result = withContext(Dispatchers.IO) { MusicDiscoveryApi.chartTracks(platform, chartId, page) }
                        JSONObject().put("kind", kind).put("platform", platform).put("chart_id", chartId)
                            .put("page", page).put("total", result.total)
                            .put("next_page", if (result.hasMore && page < 1000) page + 1 else JSONObject.NULL)
                            .put("tracks", JSONArray(result.tracks.take(50).map { track(workspace, it) }))
                    }
                    "playlists" -> {
                        val platform = musicToolString(input, "platform", defaultDiscovery)
                        musicToolCheck(platform in MUSIC_DISCOVERY_PLATFORMS, "INVALID_ARGUMENT", "platform 必须是 wy/tx/kg/kw")
                        val category = if (input.has("category")) musicToolString(input, "category") else ""
                        val order = musicToolString(input, "order", "hot").lowercase()
                        musicToolCheck(order in setOf("hot", "new"), "INVALID_ARGUMENT", "order 必须是 hot 或 new")
                        val result = withContext(Dispatchers.IO) { MusicDiscoveryApi.discoverPlaylists(platform, category, order, page, 20) }
                        JSONObject().put("kind", kind).put("platform", platform).put("category", category.ifBlank { "全部" })
                            .put("order", order).put("page", page).put("total", result.total)
                            .put("next_page", if (result.hasMore && page < 1000) page + 1 else JSONObject.NULL)
                            .put("playlists", JSONArray(result.items.map {
                                catalogEntry(workspace, it.toCatalogEntry())
                                    .put("author", it.author)
                                    .put("track_count", it.trackCount)
                                    .put("play_count", it.playCount)
                            }))
                    }
                    "catalog" -> {
                        val ref = musicToolString(input, "catalog_ref")
                        val entry = workspace.toolCatalogReferences.get(ref)
                        val result = withContext(Dispatchers.IO) { MusicCatalogSearch.detail(entry, page) }
                        JSONObject().put("kind", kind).put("catalog_ref", ref)
                            .put("platform", entry.source).put("type", entry.type.name.lowercase())
                            .put("title", MusicCatalogApi.clean(entry.title))
                            .put("page", page).put("total", result.total)
                            .put("next_page", if (result.hasMore && page < 1000) page + 1 else JSONObject.NULL)
                            .put("tracks", JSONArray(result.tracks.take(50).map { track(workspace, it) }))
                    }
                    "hot_search" -> {
                        val platform = musicToolString(input, "platform", workspace.defaultSearchPlatform())
                        musicToolCheck(platform in MUSIC_SEARCH_SOURCES, "INVALID_ARGUMENT", "platform 必须是 wy/tx/kg/kw/mg/all")
                        val terms = withContext(Dispatchers.IO) { MusicCatalogApi.hotSearch(platform) }
                        JSONObject().put("kind", kind).put("platform", platform).put("keywords", JSONArray(terms))
                    }
                    else -> throw MusicToolException("INVALID_ARGUMENT", "kind 必须是 charts/chart_tracks/playlists/catalog/hot_search")
                }
            }
            "library" -> {
                val collection = musicToolString(input, "collection", "favorites")
                val offset = musicToolInt(input, "offset", 0, 0..2000)
                val limit = musicToolInt(input, "limit", 20, 1..50)
                musicToolCheck(collection == "playlist" || !input.has("list_id"), "INVALID_ARGUMENT", "list_id 只用于 collection=playlist")
                val listId = if (collection == "playlist") musicToolString(input, "list_id") else null
                if (collection == "playlists") return page(workspace.playlists.map {
                    JSONObject().put("list_id", it.id).put("name", it.name).put("track_count", it.tracks.size)
                }, offset, limit, "lists")
                val tracks = when (collection) {
                    "favorites" -> workspace.favorites
                    "history" -> workspace.history
                    "playlist" -> workspace.playlists.firstOrNull { it.id == listId }?.tracks
                        ?: throw MusicToolException("LIST_NOT_FOUND", "列表已不存在，请重新读取 playlists")
                    else -> throw MusicToolException("INVALID_ARGUMENT", "collection 必须是 favorites/history/playlists/playlist")
                }
                // 只登记返回页，避免查询末尾页时把刚返回的引用挤出有界表。
                return trackPage(tracks, offset, limit, workspace)
            }
            "manage_library" -> {
                musicToolCheck(workspace.canEdit, "LIBRARY_UNAVAILABLE", "音乐资料正在保存或不可编辑，请稍后重试")
                val command = musicToolString(input, "command").lowercase()
                return when (command) {
                    "favorite" -> {
                        val tracks = resolveTrackRefs(input, workspace)
                        val ok = workspace.addTracksToLibrary(null, tracks)
                        musicToolCheck(ok, "MUSIC_OPERATION_FAILED", workspace.error ?: "收藏失败")
                        JSONObject().put("accepted", true).put("command", command).put("favorites_count", workspace.favorites.size)
                    }
                    "unfavorite" -> {
                        val tracks = resolveTrackRefs(input, workspace)
                        val ok = workspace.removeLibraryTracks(null, tracks.mapTo(mutableSetOf()) { it.key })
                        musicToolCheck(ok, "MUSIC_OPERATION_FAILED", workspace.error ?: "取消收藏失败")
                        JSONObject().put("accepted", true).put("command", command).put("favorites_count", workspace.favorites.size)
                    }
                    "create_playlist" -> {
                        val name = musicToolString(input, "name")
                        musicToolCheck(name.length in 1..80, "INVALID_ARGUMENT", "歌单名称需为 1..80 个字符")
                        musicToolCheck(workspace.playlists.size < 100, "PLAYLIST_LIMIT", "自建歌单已达 100 个上限")
                        workspace.createList(name)
                        val created = workspace.playlists.last()
                        JSONObject().put("accepted", true).put("command", command)
                            .put("list_id", created.id).put("name", created.name)
                    }
                    "rename_playlist" -> {
                        val listId = musicToolString(input, "list_id")
                        val name = musicToolString(input, "name")
                        musicToolCheck(name.length in 1..80, "INVALID_ARGUMENT", "歌单名称需为 1..80 个字符")
                        musicToolCheck(workspace.playlists.any { it.id == listId }, "LIST_NOT_FOUND", "歌单不存在，请先读取 library(collection=playlists)")
                        workspace.renameList(listId, name)
                        JSONObject().put("accepted", true).put("command", command).put("list_id", listId).put("name", name)
                    }
                    "add_to_playlist" -> {
                        val listId = musicToolString(input, "list_id")
                        musicToolCheck(workspace.playlists.any { it.id == listId }, "LIST_NOT_FOUND", "歌单不存在，请先读取 library(collection=playlists)")
                        val tracks = resolveTrackRefs(input, workspace)
                        val ok = workspace.addTracksToLibrary(listId, tracks)
                        musicToolCheck(ok, "MUSIC_OPERATION_FAILED", workspace.error ?: "添加到歌单失败")
                        val count = workspace.playlists.first { it.id == listId }.tracks.size
                        JSONObject().put("accepted", true).put("command", command).put("list_id", listId).put("track_count", count)
                    }
                    "remove_from_playlist" -> {
                        val listId = musicToolString(input, "list_id")
                        musicToolCheck(workspace.playlists.any { it.id == listId }, "LIST_NOT_FOUND", "歌单不存在，请先读取 library(collection=playlists)")
                        val tracks = resolveTrackRefs(input, workspace)
                        val ok = workspace.removeLibraryTracks(listId, tracks.mapTo(mutableSetOf()) { it.key })
                        musicToolCheck(ok, "MUSIC_OPERATION_FAILED", workspace.error ?: "从歌单移除失败")
                        val count = workspace.playlists.first { it.id == listId }.tracks.size
                        JSONObject().put("accepted", true).put("command", command).put("list_id", listId).put("track_count", count)
                    }
                    else -> throw MusicToolException("INVALID_ARGUMENT", "command 必须是 favorite/unfavorite/create_playlist/rename_playlist/add_to_playlist/remove_from_playlist")
                }
            }
            "status" -> return status(workspace, session)
            "queue" -> {
                val offset = musicToolInt(input, "offset", 0, 0..2000)
                val limit = musicToolInt(input, "limit", 20, 1..50)
                val music = session.music.value
                val result = page(music.queue.mapIndexed { index, item ->
                    JSONObject().put("entry_id", item.requestId).put("index", index).put("title", item.title)
                        .put("artist", item.artist ?: "").put("current", index == music.index)
                }, offset, limit, "items")
                val items = result.getJSONArray("items")
                for (i in 0 until items.length()) {
                    MusicWorkspace.track(music.queue[offset + i])?.let { items.getJSONObject(i).put("track", track(workspace, it)) }
                }
                return result.put("status", status(workspace, session))
            }
            "lyrics" -> {
                val kind = musicToolString(input, "kind", "original")
                musicToolCheck(kind in setOf("original", "translation", "romanized"), "INVALID_ARGUMENT", "kind 必须是 original/translation/romanized")
                val offset = musicToolInt(input, "offset", 0, 0..2_097_152)
                val limit = musicToolInt(input, "limit", 4000, 256..8000)
                musicToolCheck(!input.has("lyric_ref") || !input.has("track_ref"), "INVALID_ARGUMENT", "track_ref 与 lyric_ref 不能同时提供")
                musicToolCheck(offset == 0 || input.has("lyric_ref"), "INVALID_ARGUMENT", "后续分页必须提供上次返回的 lyric_ref")
                val lyricRef = if (input.has("lyric_ref")) musicToolString(input, "lyric_ref") else {
                    val ref = if (input.has("track_ref")) musicToolString(input, "track_ref") else null
                    val current = session.music.value.let { it.queue.getOrNull(it.index) }
                    val item = ref?.let(workspace.toolReferences::get) ?: MusicWorkspace.track(current)
                        ?: throw MusicToolException("TRACK_REQUIRED", "请提供查询返回的 track_ref，或先播放一首有歌曲资料的音乐")
                    workspace.toolLyrics.put(item, workspace.lyricsFull(item))
                }
                val snapshot = workspace.toolLyrics.get(lyricRef)
                val content = when (kind) {
                    "translation" -> snapshot.translation
                    "romanized" -> snapshot.romanized
                    else -> snapshot.original
                }
                return musicToolLyricPage(content, offset, limit)
                    .put("track", track(workspace, snapshot.track))
                    .put("kind", kind)
                    .put("lyric_ref", lyricRef)
                    .put("format", if (Regex("\\[\\d+:\\d{1,2}(?:[.:]\\d+)?]").containsMatchIn(content)) "lrc" else "text")
                    .put("available", content.isNotBlank())
            }
            "comments" -> {
                val ref = if (input.has("track_ref")) musicToolString(input, "track_ref") else null
                val current = session.music.value.let { it.queue.getOrNull(it.index) }
                val rawItem = ref?.let(workspace.toolReferences::get) ?: MusicWorkspace.track(current)
                    ?: throw MusicToolException("TRACK_REQUIRED", "请提供查询返回的 track_ref，或先播放一首音乐")
                val target = workspace.relatedOnlineTrack(rawItem) ?: rawItem
                val sort = musicToolString(input, "sort", "hot").lowercase()
                musicToolCheck(sort in setOf("hot", "latest"), "INVALID_ARGUMENT", "sort 必须是 hot 或 latest")
                val pageNum = musicToolInt(input, "page", 1, 1..50)
                val loaded = withContext(Dispatchers.IO) { MusicComments.load(target, pageNum, sort == "hot", "") }
                return JSONObject()
                    .put("track", track(workspace, target))
                    .put("sort", sort)
                    .put("page", pageNum)
                    .put("total", loaded.total)
                    .put("comments", JSONArray(loaded.comments.map { c ->
                        JSONObject().put("user", c.user).put("text", c.text.take(1000)).put("time", c.time).put("likes", c.likes)
                    }))
            }
            "play", "enqueue" -> {
                expectCurrent(input, session)
                val tracks = resolveTrackRefs(input, workspace)
                workspace.validateToolPlayback(tracks)
                val index = musicToolInt(input, "start_index", 0, tracks.indices)
                val next = input.opt("next")
                musicToolCheck(!input.has("next") || next is Boolean, "INVALID_ARGUMENT", "next 必须是布尔值")
                musicToolCheck(action != "play" || !input.has("next"), "INVALID_ARGUMENT", "play 不接受 next")
                musicToolCheck(action != "enqueue" || !input.has("start_index"), "INVALID_ARGUMENT", "enqueue 不接受 start_index")
                val music = session.music.value
                musicToolCheck(action != "enqueue" || music.queue.size + tracks.size <= 2000, "QUEUE_FULL", "播放队列最多 2000 首")
                val requests = workspace.requests(tracks)
                if (action == "play") session.playMusic(requests, index, music.repeat, music.volume)
                else session.enqueueMusic(requests, next == true)
                return JSONObject().put("accepted", true).put("playback_confirmed", false)
                    .put("message", if (action == "play") "已提交播放，请查询 status 确认结果；不要自动重复 play" else "已加入队列；未启动播放")
                    .put("status", status(workspace, session))
            }
            "control" -> {
                expectCurrent(input, session)
                control(input, workspace, session)
                return JSONObject().put("accepted", true).put("status", status(workspace, session))
            }
        }
        throw MusicToolException("INVALID_ARGUMENT", "未知操作")
    }

    private fun expectCurrent(input: JSONObject, session: PlayerSession) {
        if (!input.has("expected_entry_id")) return
        val expected = musicToolString(input, "expected_entry_id")
        val actual = session.music.value.let { it.queue.getOrNull(it.index)?.requestId }
        musicToolCheck(expected == actual, "CURRENT_TRACK_CHANGED", "当前歌曲已改变，请重新读取 status 后决定操作")
    }

    private fun control(input: JSONObject, workspace: MusicWorkspace, session: PlayerSession) {
        val command = musicToolString(input, "command")
        val extras = when (command) {
            "select", "remove" -> setOf("entry_id")
            "move" -> setOf("entry_id", "to_index")
            "seek" -> setOf("position_ms")
            "volume" -> setOf("volume")
            "repeat" -> setOf("repeat")
            "speed" -> setOf("speed")
            "sleep_timer" -> setOf("minutes")
            "pause", "resume", "stop", "next", "previous" -> emptySet()
            else -> throw MusicToolException("INVALID_ARGUMENT", "未知控制命令")
        }
        musicToolCheck(
            input.keys().asSequence().all { it in (setOf("action", "command", "expected_entry_id") + extras) },
            "INVALID_ARGUMENT",
            "控制命令包含无关参数",
        )
        val music = session.music.value
        musicToolCheck(
            command in setOf("stop", "volume", "repeat", "sleep_timer") || music.queue.isNotEmpty(),
            "NO_QUEUE",
            "没有音乐队列，请先搜索并播放或加入队列",
        )
        when (command) {
            "pause" -> session.pauseMusic()
            "resume" -> session.resumeMusic()
            "stop" -> session.stopMusic()
            "select", "remove" -> {
                val index = musicToolEntryIndex(music.queue, musicToolString(input, "entry_id"))
                if (command == "select") session.playMusicItem(index) else session.removeMusicItem(index)
            }
            "move" -> {
                val from = musicToolEntryIndex(music.queue, musicToolString(input, "entry_id"))
                musicToolCheck(input.has("to_index"), "INVALID_ARGUMENT", "move 需要 to_index")
                val to = musicToolInt(input, "to_index", 0, music.queue.indices)
                session.moveMusicItem(from, to)
            }
            "next", "previous" -> {
                // 直接使用音乐队列，视频占用时也不能误调用视频的上下集。
                val index = if (command == "next") nextMusicIndex(
                    music.index,
                    music.queue.size,
                    if (music.repeat in setOf(MusicRepeatMode.ONE, MusicRepeatMode.SINGLE)) MusicRepeatMode.ALL else music.repeat,
                )
                else if (music.index > 0) music.index - 1 else if (music.repeat != MusicRepeatMode.OFF) music.queue.lastIndex else null
                musicToolCheck(index != null, "QUEUE_BOUNDARY", "已到队列边界，可读取队列或明确修改循环模式")
                session.playMusicItem(index!!)
            }
            "seek" -> {
                musicToolCheck(input.has("position_ms"), "INVALID_ARGUMENT", "seek 需要 position_ms")
                val position = musicToolInt(input, "position_ms", 0, 0..Int.MAX_VALUE)
                val projection = projectMusicSystem(session.state.value, music)
                musicToolCheck(projection.controls.canSeek, "SEEK_UNAVAILABLE", "当前音乐未就绪或视频占用，请先查询 status")
                musicToolCheck(position <= projection.metadata.durationMillis, "INVALID_ARGUMENT", "position_ms 超过歌曲时长")
                session.seekTo(position / 1000.0)
            }
            "volume" -> {
                val value = (input.opt("volume") as? Number)?.toDouble()
                musicToolCheck(value != null && value.isFinite() && value in 0.0..1.0, "INVALID_ARGUMENT", "volume 必须是 0..1 的有限数字")
                session.setMusicVolume(value!!)
            }
            "repeat" -> {
                val value = musicToolString(input, "repeat")
                val mode = MusicRepeatMode.entries.firstOrNull { it.name.lowercase() == value }
                musicToolCheck(mode != null, "INVALID_ARGUMENT", "repeat 必须是 off/one/all/shuffle/single")
                session.setMusicRepeat(mode!!)
            }
            "speed" -> {
                val value = (input.opt("speed") as? Number)?.toDouble()
                musicToolCheck(value != null && value.isFinite() && value in 0.5..2.0, "INVALID_ARGUMENT", "speed 必须是 0.5..2.0 的有限数字")
                val projection = projectMusicSystem(session.state.value, music)
                musicToolCheck(projection.ownsRuntime && !music.resolving, "SPEED_UNAVAILABLE", "当前未处于音乐播放状态，请先播放音乐")
                session.setSpeed(value!!)
            }
            "sleep_timer" -> {
                musicToolCheck(input.has("minutes"), "INVALID_ARGUMENT", "sleep_timer 需要 minutes（0..480，0 表示关闭）")
                val minutes = musicToolInt(input, "minutes", 0, 0..480)
                workspace.sleep(minutes)
            }
        }
    }

    private fun trackPage(tracks: List<MusicTrack>, offset: Int, limit: Int, workspace: MusicWorkspace): JSONObject {
        musicToolCheck(offset <= tracks.size, "INVALID_ARGUMENT", "offset 超出列表范围")
        val end = minOf(tracks.size, offset + limit)
        return JSONObject().put("tracks", JSONArray(tracks.subList(offset, end).map { track(workspace, it) }))
            .put("offset", offset).put("total", tracks.size).put("next_offset", if (end < tracks.size) end else JSONObject.NULL)
    }

    private fun page(items: List<JSONObject>, offset: Int, limit: Int, key: String): JSONObject {
        musicToolCheck(offset <= items.size, "INVALID_ARGUMENT", "offset 超出列表范围")
        val end = minOf(items.size, offset + limit)
        return JSONObject().put(key, JSONArray(items.subList(offset, end))).put("offset", offset).put("total", items.size)
            .put("next_offset", if (end < items.size) end else JSONObject.NULL)
    }
}
