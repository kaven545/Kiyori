package com.ai.assistance.operit.ui.features.toolbox

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.ui.components.KiyoriDrawerTitle
import com.ai.assistance.operit.ui.components.KiyoriModalNavigationDrawer
import com.kiyori.design.theme.calculateKiyoriDrawerWidthDp
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_TOP_SPACING_DP
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_HORIZONTAL_PADDING_DP
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_VERTICAL_PADDING_DP
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.fileManagerCategoryAccessKey
import com.kiyori.capability.files.FileManagerCategory
import kotlinx.coroutines.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicPlayerPage(onBack: () -> Unit, fileManager: FileManagerViewModel?) {
    val context = LocalContext.current
    val workspace = remember(context) { MusicWorkspace.getInstance(context) }
    val session = remember(context) { PlayerSession.getInstance(context) }
    val music by session.music.collectAsState()
    val scope = rememberCoroutineScope()
    var drawerOpen by remember { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var detail by rememberSaveable { mutableStateOf(false) }
    var queue by remember { mutableStateOf(false) }
    var localQuery by rememberSaveable { mutableStateOf("") }
    var menuTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var directLink by remember { mutableStateOf<String?>(null) }
    var directLinkError by remember { mutableStateOf<String?>(null) }
    var listName by remember { mutableStateOf<String?>(null) }
    var renamingList by remember { mutableStateOf(false) }
    var deleteList by remember { mutableStateOf<String?>(null) }
    var addTrack by remember { mutableStateOf<MusicTrack?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun perform(action: () -> Unit) { try { action(); error = null } catch (_: Exception) { error = "音乐操作失败，请稍后重试" } }
    fun play(tracks: List<MusicTrack>, index: Int) = perform {
        val start = if (workspace.flag("list.clickPlayList", false)) (index - 1999).coerceAtLeast(0) else index
        val selected = if (workspace.flag("list.clickPlayList", false)) tracks.drop(start).take(2000) else listOf(tracks[index])
        session.playMusic(workspace.requests(selected), index - start, music.repeat, music.volume)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            try {
                val tracks = withContext(Dispatchers.IO) {
                    require(uris.size <= 2000)
                    uris.map { uri ->
                        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "本地音乐"
                        MusicTrack(uri.toString(), "local", name.substringBeforeLast('.'), localUri = uri.toString())
                    }
                }
                session.playMusic(workspace.requests(tracks), repeat = music.repeat, volume = music.volume)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "读取文件失败，请重新授权音频文件" }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val catalog = fileManager?.categoryCatalog
    LaunchedEffect(catalog, lifecycle, workspace.tab) {
        if (workspace.tab == "本地音乐" && catalog != null) lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            catalog.attach(fileManagerCategoryAccessKey(context))
            try { awaitCancellation() } finally { catalog.detach() }
        }
    }
    val localIndex = catalog?.allIndex
    val local by produceState(emptyList<MusicTrack>(), localIndex, localQuery) {
        value = withContext(Dispatchers.Default) {
            localIndex?.byCategory?.get(FileManagerCategory.AUDIO).orEmpty().asSequence()
                .filter { !it.fullPath.isNullOrBlank() && it.name.contains(localQuery.trim(), true) }.map { file ->
                    MusicTrack(file.fullPath.orEmpty(), "local", file.displayName.substringBeforeLast('.'), album = file.name.substringBeforeLast('/', ""),
                        localUri = Uri.fromFile(java.io.File(file.fullPath ?: "")).toString())
                }.toList()
        }
    }
    val selectedList = workspace.playlists.firstOrNull { it.id == workspace.selectedList }
    val tracks = when (workspace.tab) { "本地音乐" -> local; "我的列表" -> selectedList?.tracks ?: workspace.favorites; "播放历史" -> workspace.history; else -> workspace.results }
    fun back() {
        when {
            queue -> queue = false
            settingsOpen -> settingsOpen = false
            drawerOpen -> drawerOpen = false
            detail -> detail = false
            else -> onBack()
        }
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
            BackHandler(onBack = ::back)
            KiyoriModalNavigationDrawer(isOpen = drawerOpen,
                width = calculateKiyoriDrawerWidthDp(maxWidth.value).dp,
                onDismiss = { drawerOpen = false }, dismissLabel = "关闭音乐导航", drawerContent = {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
                        Spacer(Modifier.height(KIYORI_DRAWER_HEADER_TOP_SPACING_DP.dp))
                        KiyoriBrowserTheme {
                            KiyoriDrawerTitle(Modifier.padding(horizontal = KIYORI_DRAWER_HEADER_HORIZONTAL_PADDING_DP.dp,
                                vertical = KIYORI_DRAWER_HEADER_VERTICAL_PADDING_DP.dp))
                        }
                        Text("音乐播放器", Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        listOf("搜索" to Icons.Filled.Search, "我的列表" to Icons.Filled.FavoriteBorder,
                            "本地音乐" to Icons.Filled.AudioFile, "排行榜" to Icons.Filled.Leaderboard,
                            "歌单" to Icons.AutoMirrored.Filled.QueueMusic, "播放历史" to Icons.Filled.History,
                            "下载管理" to Icons.Filled.Download, "设置" to Icons.Filled.Settings).forEach { (label, icon) ->
                            val selected = workspace.tab == label
                            Surface(color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                                shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected) {
                                    keyboard?.hide(); drawerOpen = false
                                    if (label == "设置") settingsOpen = true else { error = null; workspace.selectTab(label) }
                                }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(icon, null, Modifier.size(22.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(label, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                        TextButton(onClick = { session.stopMusic(); onBack() }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("停止播放并返回") }
                    }
                }
            }) {
                Column(Modifier.fillMaxSize().then(if (settingsOpen) Modifier.clearAndSetSemantics {} else Modifier).safeDrawingPadding().imePadding()) {
                    if (detail) {
                        (error ?: workspace.error ?: workspace.notice)?.let { message ->
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(message, Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                                    color = if (error != null || workspace.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                IconButton(onClick = { error = null; workspace.dismissMessage() }) { Icon(Icons.Filled.Close, "关闭提示") }
                            }
                        }
                        MusicSongPage(session, workspace, onBack = { detail = false }, onQueue = { queue = true }, onMenu = { menuTrack = it }, onSettings = { settingsOpen = true }, visible = !settingsOpen)

                    } else {
                        TopAppBar(title = { Text(workspace.tab) }, navigationIcon = {
                            IconButton(onClick = { keyboard?.hide(); drawerOpen = true }) { Icon(Icons.Filled.Menu, "打开音乐导航") }
                        }, actions = {
                            IconButton(onClick = { directLinkError = null; directLink = "" }) { Icon(Icons.Filled.Link, "播放音频直链") }
                            IconButton(onClick = onBack) { Icon(Icons.Filled.KeyboardArrowDown, "最小化音乐播放器") }
                        })
                        if (workspace.tab == "搜索" || workspace.tab == "本地音乐") {
                            val online = workspace.tab == "搜索"
                            OutlinedTextField(if (online) workspace.query else localQuery,
                                { if (online) workspace.query = it else localQuery = it }, singleLine = true,
                                placeholder = { Text(if (online) "搜索歌曲、歌手" else "搜索本地音乐文件") },
                                leadingIcon = { Icon(Icons.Filled.Search, null) }, trailingIcon = {
                                    IconButton(onClick = { if (online) { workspace.search(); keyboard?.hide() } else picker.launch(arrayOf("audio/*")) }) {
                                        Icon(if (online) Icons.Filled.Search else Icons.Filled.FolderOpen, if (online) "搜索" else "选择音频文件")
                                    }
                                }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { if (online) workspace.search(); keyboard?.hide() }),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                            if (online) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MUSIC_PLATFORMS.forEach { (id, name) -> FilterChip(workspace.platform == id, { workspace.selectPlatform(id) }, label = { Text(name) }) }
                            } else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("文件管理索引 · ${local.size} 首", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                TextButton(onClick = { catalog?.refresh() }, enabled = catalog?.loading != true) { Text("刷新") }
                            }
                        }
                        if (workspace.tab == "排行榜") Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                            listOf("热歌榜" to "3778678", "新歌榜" to "3779629", "飙升榜" to "19723756", "原创榜" to "2884035").forEach { (name, id) -> TextButton(onClick = { workspace.loadChart(id) }) { Text(name) } }
                        }
                        if (workspace.tab == "我的列表") {
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selectedList == null, { workspace.selectedList = "" }, label = { Text("我的收藏") })
                                workspace.playlists.forEach { list -> FilterChip(selectedList?.id == list.id, { workspace.selectedList = list.id }, label = { Text(list.name) }) }
                                TextButton(onClick = { renamingList = false; listName = "" }) { Text("新建列表") }
                            }
                            selectedList?.let { list -> Row(Modifier.padding(horizontal = 16.dp)) {
                                TextButton(onClick = { renamingList = true; listName = list.name }) { Text("重命名") }
                                TextButton(onClick = { deleteList = list.id }) { Text("删除列表") }
                            } }
                        }
                        if (workspace.tab == "歌单") {
                            var playlist by rememberSaveable { mutableStateOf("") }
                            OutlinedTextField(playlist, { playlist = it }, label = { Text("网易云歌单 ID 或分享链接") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                            TextButton(onClick = {
                                val id = musicPlaylistId(playlist)
                                if (id == null) error = "请输入有效的网易云歌单 ID" else { error = null; keyboard?.hide(); workspace.loadChart(id) }
                            }) { Text("打开歌单") }
                        }
                        if (workspace.searching || (workspace.tab == "本地音乐" && catalog?.loading == true)) LinearProgressIndicator(Modifier.fillMaxWidth())
                        val message = error ?: workspace.error ?: music.error ?: (if (workspace.tab == "本地音乐") catalog?.error else null)
                        if (message != null) Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error)
                        workspace.notice?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.primary) }
                        if (workspace.tab == "下载管理") MusicDownloads(Modifier.weight(1f))
                        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                            if (workspace.tab == "搜索" && tracks.isEmpty() && workspace.searches.isNotEmpty() && workspace.flag("search.history")) {
                                item { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("搜索历史", Modifier.weight(1f)); TextButton(onClick = workspace::clearSearches) { Text("清空") }
                                } }
                                items(workspace.searches, key = { "search:$it" }) { term -> ListItem(headlineContent = { Text(term) }, leadingContent = { Icon(Icons.Filled.History, null) }, modifier = Modifier.clickable { workspace.query = term; workspace.search() }) }
                            }
                            if (tracks.isNotEmpty()) item { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${tracks.size} 首", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                TextButton(onClick = { perform { session.playMusic(workspace.requests(tracks), repeat = music.repeat, volume = music.volume) } }) { Text("播放全部") }
                                if (workspace.tab == "播放历史") TextButton(onClick = workspace::clearHistory) { Text("清空") }
                            } }
                            items(tracks, key = { it.key }) { track -> MusicTrackRow(track, workspace,
                                selected = MusicWorkspace.track(music.queue.getOrNull(music.index))?.key == track.key,
                                onClick = { play(tracks, tracks.indexOf(track)) }, onMore = { menuTrack = track }) }
                            if (tracks.isEmpty() && !workspace.searching) item {
                                Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Filled.MusicNote, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
                                    Spacer(Modifier.height(16.dp)); Text(when (workspace.tab) { "本地音乐" -> "索引中暂无匹配音乐，也可选择音频文件"; "我的列表" -> if (selectedList == null) "收藏歌曲后会显示在这里" else "通过歌曲的更多操作添加到此列表"; "播放历史" -> "播放过的歌曲会显示在这里"; "歌单" -> "输入歌单链接，浏览并播放歌曲"; "排行榜" -> "暂无榜单歌曲，点击上方榜单重试"; else -> "搜索喜欢的音乐" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (workspace.tab == "搜索" && tracks.size < workspace.total && tracks.isNotEmpty()) item { TextButton(onClick = { workspace.search(true) }, enabled = !workspace.searching, modifier = Modifier.fillMaxWidth()) { Text("加载更多") } }
                        }
                    }
                    if (!detail) MusicBottomBar(session, onOpen = { detail = true }, onQueue = { queue = true })
                }
            }
            // 设置叠放在工作台上，返回保留业务 tab、滚动位置与歌曲详情。
            if (settingsOpen) MusicSettingsContent(workspace, onBack = { settingsOpen = false })
            }
        }
        if (queue) MusicQueueSheet(session, onDismiss = { queue = false })
        menuTrack?.let { track ->
            ModalBottomSheet(onDismissRequest = { menuTrack = null }) {
                Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                Text(track.title, Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge)
                listOf("播放" to Icons.Filled.PlayArrow, (if (workspace.favorites.any { it.key == track.key }) "取消收藏" else "收藏歌曲") to Icons.Filled.FavoriteBorder,
                    "下载音乐" to Icons.Filled.Download, "下载歌词" to Icons.Filled.Lyrics,
                    "下一首播放" to Icons.AutoMirrored.Filled.PlaylistPlay, "加入播放队列" to Icons.AutoMirrored.Filled.PlaylistAdd,
                    "添加到列表" to Icons.Filled.LibraryMusic).forEachIndexed { index, (name, icon) ->
                    ListItem(headlineContent = { Text(name) }, leadingContent = { Icon(icon, null) }, modifier = Modifier.clickable {
                        menuTrack = null
                        when (index) {
                            0 -> play(listOf(track), 0)
                            1 -> workspace.toggleFavorite(track)
                            4 -> perform { session.enqueueMusic(workspace.requests(listOf(track)), next = true) }
                            5 -> perform { session.enqueueMusic(workspace.requests(listOf(track))) }
                            6 -> addTrack = track
                            else -> scope.launch { try { workspace.download(track, index == 3) }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (failure: Exception) { error = failure.message?.takeIf { !it.contains("http") } ?: "下载失败，请重试" } }
                        }
                    })
                }
                if (workspace.tab == "我的列表" && selectedList != null) ListItem(headlineContent = { Text("从当前列表移除") }, modifier = Modifier.clickable {
                    workspace.removeFromList(selectedList.id, track); menuTrack = null
                })
                Text("${musicSourceLabel(track.source)} · ${track.album}", Modifier.padding(20.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        directLink?.let { value -> AlertDialog(onDismissRequest = { directLink = null }, title = { Text("播放音频直链") }, text = {
            Column {
                OutlinedTextField(value, { directLink = it; directLinkError = null }, label = { Text("HTTP(S) 音频地址") }, maxLines = 4,
                    isError = directLinkError != null)
                directLinkError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }, confirmButton = { TextButton(onClick = {
            val uri = Uri.parse(value.trim())
            if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank() || !uri.userInfo.isNullOrBlank()) directLinkError = "请输入不含用户名和密码的有效 HTTP(S) 音频地址"
            else { play(listOf(MusicTrack(value, "direct", uri.lastPathSegment ?: "在线音乐", localUri = value.trim())), 0); directLink = null }
        }) { Text("播放") } }, dismissButton = { TextButton(onClick = { directLink = null }) { Text("取消") } }) }
        listName?.let { name -> AlertDialog(onDismissRequest = { listName = null }, title = { Text(if (renamingList) "重命名列表" else "新建列表") }, text = {
            OutlinedTextField(name, { listName = it.take(80) }, singleLine = true, label = { Text("列表名称") })
        }, confirmButton = { TextButton(enabled = name.isNotBlank() && workspace.canEdit, onClick = {
            perform { if (renamingList && selectedList != null) workspace.renameList(selectedList.id, name) else workspace.createList(name) }; listName = null
        }) { Text("保存") } }, dismissButton = { TextButton(onClick = { listName = null }) { Text("取消") } }) }
        deleteList?.let { id -> AlertDialog(onDismissRequest = { deleteList = null }, title = { Text("删除这个列表？") }, text = { Text("仅删除列表记录，保留音乐文件和下载。") },
            confirmButton = { TextButton(onClick = { workspace.deleteList(id); deleteList = null }) { Text("删除") } }, dismissButton = { TextButton(onClick = { deleteList = null }) { Text("取消") } }) }
        addTrack?.let { track -> ModalBottomSheet(onDismissRequest = { addTrack = null }) {
            Text("添加到列表", Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge)
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                if (workspace.playlists.isEmpty()) item { Text("请先在“我的列表”新建一个列表", Modifier.padding(20.dp)) }
                items(workspace.playlists, key = { it.id }) { list -> ListItem(headlineContent = { Text(list.name) }, modifier = Modifier.clickable { perform { workspace.addToList(list.id, track) }; addTrack = null }) }
            }
        } }
    }
}

@Composable
internal fun MusicTrackRow(track: MusicTrack, workspace: MusicWorkspace, selected: Boolean, onClick: () -> Unit, onMore: () -> Unit) {
    ListItem(headlineContent = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
        supportingContent = { Text(listOfNotNull(track.artist.takeIf { it.isNotBlank() }, track.album.takeIf { it.isNotBlank() && workspace.flag("list.album") },
            musicSourceLabel(track.source).takeIf { workspace.flag("list.source") }).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = if (workspace.flag("list.cover")) { { MusicCover(track.cover, Modifier.size(44.dp)) } } else null,
        trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) {
            if (workspace.flag("list.duration") && track.duration > 0) Text(musicTime(track.duration), style = MaterialTheme.typography.labelSmall)
            IconButton(onClick = onMore) { Icon(Icons.Filled.MoreVert, "${track.title}的更多操作") }
        } }, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
internal fun MusicCover(url: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        if (url.isBlank()) Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.MusicNote, null, tint = MaterialTheme.colorScheme.primary) }
        else AsyncImage(url, "专辑封面", contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    }
}

internal fun musicTime(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

internal fun musicSourceLabel(source: String): String = MUSIC_PLATFORMS[source] ?: if (source == "direct") "音频直链" else "本地"
