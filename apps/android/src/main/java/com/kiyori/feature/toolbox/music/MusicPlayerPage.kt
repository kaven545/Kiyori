package com.kiyori.feature.toolbox.music

import android.content.ClipData
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.platform.ClipEntry
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import com.kiyori.design.theme.resolveColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.ai.assistance.operit.core.player.*
import com.kiyori.capability.files.FileManagerCategory
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.feature.files.components.FileManagerScrollIndicator
import com.kiyori.feature.files.models.fileManagerCategoryAccessKey
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MUSIC_PLATFORMS
import com.kiyori.runtime.player.MusicCatalogApi
import com.kiyori.runtime.player.MusicCatalogEntry
import com.kiyori.runtime.player.MusicListOrder
import com.kiyori.runtime.player.MusicSearchType
import com.kiyori.runtime.player.MusicTrack
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.musicCompletedDownloads
import com.kiyori.runtime.player.musicDownloadLocation
import com.kiyori.runtime.player.musicDownloadTrack
import com.kiyori.runtime.player.musicLocalFile
import com.kiyori.runtime.player.musicLocalReadable
import com.kiyori.runtime.player.musicLocalSearch
import com.kiyori.runtime.player.musicLocationKey
import com.kiyori.runtime.player.musicPlaylistId
import com.kiyori.runtime.player.next
import com.kiyori.runtime.player.projectMusicTracks
import com.kiyori.runtime.player.resolveLocalMusicArtworkUri
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriSearchField
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicPlayerPage(onBack: () -> Unit, onClose: () -> Unit, fileManager: FileManagerViewModel?) {
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboard.current
    val workspace = remember(context) { MusicWorkspace.getInstance(context) }
    val session = remember(context) { PlayerSession.getInstance(context) }
    val music by session.music.collectAsStateWithLifecycle()
    // 仅订阅播放态布尔值，彻底隔离 session.state 每秒 4-10 次 positionSeconds 刷新对整个音乐主页的重组轰炸。
    val isPlayingFlow = remember(session) {
        combine(session.state, session.music) { playerState, musicState ->
            projectMusicSystem(playerState, musicState).status == MusicSystemStatus.PLAYING
        }.distinctUntilChanged()
    }
    val isPlayingNow by isPlayingFlow.collectAsStateWithLifecycle(
        initialValue = projectMusicSystem(session.state.value, session.music.value).status == MusicSystemStatus.PLAYING,
    )
    val listening = music.queue.getOrNull(music.index)?.isVideoListening == true
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    val reducedMotion = rememberKiyoriReducedMotion()
    val sheetController = remember { MusicOverlaySheetController() }
    LaunchedEffect(workspace.notice) {
        workspace.takeNotice()?.let(feedback::show)
    }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var detail by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(music.queue.getOrNull(music.index)?.requestId) {
        if (music.queue.getOrNull(music.index)?.isVideoListening == true || MusicWorkspace.track(music.queue.getOrNull(music.index))?.localUri?.isNotBlank() == true) detail = true
    }
    var queue by remember { mutableStateOf(false) }
    var localQuery by rememberSaveable { mutableStateOf("") }
    var menuTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var menuExcerpt by remember(detail, music.queue.getOrNull(music.index)?.requestId) { mutableStateOf<(() -> Unit)?>(null) }
    var infoTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var downloadTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var commentsTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var duplicateCleanOpen by remember { mutableStateOf(false) }
    var createAndAddName by remember { mutableStateOf<String?>(null) }
    var pendingCreateAndAddTracks by remember { mutableStateOf<List<MusicTrack>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var listName by remember { mutableStateOf<String?>(null) }
    var renamingList by remember { mutableStateOf(false) }
    var deleteList by remember { mutableStateOf<String?>(null) }
    var addTracks by remember { mutableStateOf<List<MusicTrack>?>(null) }
    var removeTracks by remember { mutableStateOf<MusicRemovalRequest?>(null) }
    var listFilter by rememberSaveable(workspace.tab, workspace.selectedList, workspace.query, workspace.platform, workspace.searchType, workspace.catalogEntry) { mutableStateOf("") }
    var listOrder by rememberSaveable(workspace.tab, workspace.selectedList, workspace.query, workspace.platform, workspace.searchType, workspace.catalogEntry) { mutableStateOf(MusicListOrder.ORIGINAL) }
    var selecting by remember(workspace.tab, workspace.selectedList, workspace.platform, workspace.searchType, workspace.catalogEntry) { mutableStateOf(false) }
    var selectedKeys by remember(workspace.tab, workspace.selectedList, workspace.platform, workspace.searchType, workspace.catalogEntry) { mutableStateOf(emptySet<String>()) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    var bottomBarHeight by remember { mutableIntStateOf(0) }
    val resultListState = rememberLazyListState()
    val detailListState = rememberLazyListState()
    val discoverListState = rememberLazyListState()
    LaunchedEffect(workspace.tab, workspace.selectedList, workspace.query, workspace.platform, workspace.searchType) { resultListState.scrollToItem(0) }
    LaunchedEffect(workspace.catalogEntry) { detailListState.scrollToItem(0) }
    fun submitSearch() { focus.clearFocus(); keyboard?.hide(); workspace.search() }
    fun perform(action: () -> Unit): Boolean {
        return try { action(); error = null; true }
        catch (_: Exception) { error = "音乐操作失败，请检查队列容量和播放器状态后重试"; false }
    }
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
    var localRevision by remember { mutableIntStateOf(0) }
    val downloadTasks = rememberMusicDownloads(workspace.tab in setOf("本地音乐", "下载管理") && !settingsOpen)
    val completedDownloads = remember(downloadTasks) { musicCompletedDownloads(downloadTasks) }
    val downloadedFiles = remember(downloadTasks) {
        downloadTasks.filter { it.status == com.kiyori.runtime.browser.browser.BrowserDownloadStatus.COMPLETED && musicDownloadTrack(it) != null }
            .mapNotNull { task -> musicDownloadLocation(task)?.let { musicLocalFile(it, task.fileName) } }
    }
    val localInputs by produceState(emptyList<MusicTrack>(), localIndex, downloadedFiles, localRevision) {
        value = withContext(Dispatchers.IO) {
            val indexed = localIndex?.byCategory?.get(FileManagerCategory.AUDIO).orEmpty()
                .filter { !it.fullPath.isNullOrBlank() }.map { file ->
                    musicLocalFile(Uri.fromFile(java.io.File(file.fullPath!!)).toString(), file.displayName)
                }
            // 下载完成后无需等待文件索引扫描；SAF 文档也进入同一本地列表。
            (indexed + downloadedFiles.filter { musicLocalReadable(context, it.localUri) })
                .distinctBy { musicLocationKey(it.localUri) }
        }
    }
    val localTags = rememberMusicLocalTags(localInputs, workspace.tab in setOf("本地音乐", "下载管理") && !settingsOpen, localRevision)
    val localLibrary = remember(localInputs, localTags, completedDownloads, workspace.loaded, workspace.localMatchRevision) {
        localInputs.map { raw -> workspace.localLibraryTrack(localTags[raw.localUri] ?: raw, completedDownloads[musicLocationKey(raw.localUri)]) }
    }
    val local = remember(localLibrary, localQuery) { localLibrary.filter { musicLocalSearch(it, localQuery) } }
    val selectedList = workspace.playlists.firstOrNull { it.id == workspace.selectedList }
    val sourceTracks = when (workspace.tab) { "本地音乐" -> local; "我的列表" -> selectedList?.tracks ?: workspace.favorites; "播放历史" -> workspace.history; else -> if (workspace.catalogEntry != null) workspace.catalogTracks else workspace.results }
    val tracks = remember(sourceTracks, listFilter, listOrder) { projectMusicTracks(sourceTracks, listFilter, listOrder) }
    val selectedTracks = remember(tracks, selectedKeys) { tracks.filter { it.key in selectedKeys } }
    LaunchedEffect(tracks) {
        // 数据刷新或过滤后只保留仍可见的选择，不能批量操作屏幕外的旧结果。
        selectedKeys = selectedKeys.intersect(tracks.mapTo(mutableSetOf()) { it.key })
    }
    fun finishSelection() { selecting = false; selectedKeys = emptySet() }
    fun selectTrack(track: MusicTrack) {
        selecting = true
        selectedKeys = if (track.key in selectedKeys) selectedKeys - track.key else selectedKeys + track.key
    }
    fun batchPlay(next: Boolean? = null) {
        if (selectedTracks.isEmpty()) return
        if (selectedTracks.size > 2000 || (next != null && music.queue.size + selectedTracks.size > 2000)) {
            error = "播放队列最多容纳 2000 首，请减少选择或清理队列"; return
        }
        if (perform {
            val requests = workspace.requests(selectedTracks)
            if (next == null) session.playMusic(requests, repeat = music.repeat, volume = music.volume)
            else session.enqueueMusic(requests, next = next)
        }) finishSelection()
    }
    fun playShuffle(list: List<MusicTrack>) {
        if (list.isEmpty()) return
        if (list.size > 2000) {
            error = "当前有 ${list.size} 首，队列最多 2000 首，请筛选或多选歌曲"
            return
        }
        val shuffled = list.shuffled()
        perform {
            session.playMusic(workspace.requests(shuffled), 0, MusicRepeatMode.SHUFFLE, music.volume)
        }
    }
    fun switchTab(tab: String) {
        focus.clearFocus()
        keyboard?.hide()
        error = null
        feedback.hostState.currentSnackbarData?.dismiss()
        finishSelection()
        workspace.selectTab(tab)
    }
    fun back() {
        // 同窗口底部抽屉优先消费返回键，平滑收起零闪烁。
        if (sheetController.handleBack()) return
        when (musicBackTarget(queue, settingsOpen, musicLibraryChild(workspace.tab), selecting, detail, listening, workspace.catalogEntry != null)) {
            MusicBackTarget.QUEUE -> queue = false
            MusicBackTarget.SETTINGS -> settingsOpen = false
            MusicBackTarget.LIBRARY -> switchTab("我的列表")
            MusicBackTarget.SELECTION -> finishSelection()
            MusicBackTarget.LIST -> detail = false
            MusicBackTarget.CATALOG -> workspace.closeCatalog()
            MusicBackTarget.SOURCE -> onBack()
        }
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        com.kiyori.ui.components.KiyoriDialogOwnsScrim()
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        DisposableEffect(window) {
            val previous = window?.attributes?.softInputMode
            window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            onDispose { if (previous != null) window.setSoftInputMode(previous) }
        }
        val mist = kiyoriMistBackdropColors()
        CompositionLocalProvider(LocalMusicOverlaySheetHost provides sheetController) {
        Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
            com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox(
                modifier = Modifier.fillMaxSize(),
                content = {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).kiyoriMistBackdrop(mist))
                },
                overlay = {
            Box(Modifier.fillMaxSize()) {
                BackHandler(onBack = ::back)
                // 仅背景延伸至系统栏边缘，迷你播放器浮在导航栏安全区上方。
                Column(Modifier.fillMaxSize()
                    .then(if (settingsOpen) Modifier.clearAndSetSemantics {} else Modifier)
                    .musicSheetBackgroundSemantics(sheetController.hasActiveSheet)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                    AnimatedContent(
                        targetState = detail,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        transitionSpec = {
                            KiyoriMotion.sharedHorizontalTransition(forward = targetState, reducedMotion = reducedMotion)
                        },
                        label = "musicDetailTransition",
                    ) { showDetail ->
                        if (showDetail) {
                            // 极光流光底景需完整延伸至状态栏与导航栏背后，安全区由 MusicSongPage 内部前景控件单次消费。
                            Column(Modifier.fillMaxSize()) {
                                (error ?: workspace.error)?.let { message ->
                                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(message, Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                                            color = MaterialTheme.colorScheme.error)
                                        IconButton(onClick = { error = null; workspace.dismissMessage() }) { Icon(Icons.Filled.Close, "关闭提示") }
                                    }
                                }
                                MusicSongPage(
                                    session,
                                    workspace,
                                    onBack = ::back,
                                    onVideoOpened = onBack,
                                    onQueue = { queue = true },
                                    onMenu = { song, excerpt ->
                                        menuExcerpt = excerpt
                                        menuTrack = song
                                    },
                                    onDownload = { downloadTrack = it },
                                    onComments = { commentsTrack = it },
                                    visible = !settingsOpen && !sheetController.hasActiveSheet,
                                    onFeedback = feedback::show,
                                )
                            }
                        } else {
                            Column(Modifier.fillMaxSize()
                                .consumeWindowInsets(PaddingValues(bottom = with(density) { bottomBarHeight.toDp() })).imePadding()) {
                            MusicBrowseTopBar(workspace, onBack = ::back, onDownload = { switchTab("下载管理") },
                                onSettings = { focus.clearFocus(); keyboard?.hide(); settingsOpen = true }, onClose = onClose)
                            if ((workspace.tab == "搜索" && workspace.catalogEntry == null) || workspace.tab == "本地音乐") {
                                val online = workspace.tab == "搜索"
                                val hasSearchQuery = (online && workspace.query.isNotEmpty()) || (!online && localQuery.isNotEmpty())
                                KiyoriSearchField(if (online) workspace.query else localQuery,
                                    { if (online) workspace.updateQuery(it) else localQuery = it }, singleLine = true,
                                    placeholder = if (online) "搜索${workspace.searchType.label}" else "搜索歌名、歌手、专辑或文件名",
                                    flexibleLeading = online,
                                    trailingWidth = if (hasSearchQuery) 96.dp else 48.dp,
                                    leadingIcon = { if (online) MusicSourceSelector(workspace) else Icon(Icons.Filled.Search, null) }, trailingIcon = {
                                        Row {
                                        if (hasSearchQuery) IconButton(onClick = { if (online) workspace.updateQuery("") else localQuery = "" }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Close, "清空搜索词", Modifier.size(18.dp)) }
                                        IconButton(onClick = { if (online) submitSearch() else picker.launch(arrayOf("audio/*")) }, modifier = Modifier.size(48.dp)) {
                                            Icon(if (online) Icons.Filled.Search else Icons.Filled.FolderOpen, if (online) "搜索" else "选择音频文件")
                                        }
                                        }
                                    }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { if (online) submitSearch() else { focus.clearFocus(); keyboard?.hide() } }),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                                if (online && workspace.catalogEntry == null) {
                                    com.kiyori.ui.components.KiyoriSegmentedPill(
                                        segments = MusicSearchType.entries.map { it to it.label },
                                        selected = workspace.searchType, enabled = true,
                                        onSelect = { workspace.selectSearchType(it) },
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                    )
                                    if (!workspace.searched && workspace.searchSuggestions.isNotEmpty()) {
                                        MusicSearchSuggestions(workspace.searchSuggestions) { term ->
                                            workspace.updateQuery(term)
                                            submitSearch()
                                        }
                                    }
                                }
                                if (online && workspace.searchType in setOf(MusicSearchType.ALBUM, MusicSearchType.ARTIST)) Text("${workspace.searchType.label}搜索来自网易音乐", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (!online) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("本地歌曲 · ${local.size} 首", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                    TextButton(onClick = { localRevision++; catalog?.refresh() }, enabled = catalog?.loading != true) {
                                        Text(if (catalog?.loading == true) "扫描中" else "刷新")
                                    }
                                }
                            }
                            if (workspace.tab == "排行榜") {
                                MusicChartsSelectorHeader(
                                    workspace = workspace,
                                    trackCount = tracks.size,
                                    onPlayAll = {
                                        if (tracks.size > 2000) error = "当前有 ${tracks.size} 首，队列最多 2000 首，请筛选或多选歌曲"
                                        else if (tracks.isNotEmpty()) perform { session.playMusic(workspace.requests(tracks), repeat = music.repeat, volume = music.volume) }
                                    },
                                    onShufflePlay = { playShuffle(tracks) },
                                )
                            }
                            if (workspace.tab == "歌单" && workspace.catalogEntry == null) {
                                var playlist by rememberSaveable { mutableStateOf("") }
                                var importSource by rememberSaveable { mutableStateOf("wy") }
                                fun submitPlaylist(raw: String = playlist) {
                                    val parsed = parseMusicPlaylistInput(raw, importSource)
                                    if (parsed == null) {
                                        error = "请输入有效的歌单 ID，或粘贴网易云 / QQ / 酷狗 / 酷我歌单分享链接"
                                    } else {
                                        error = null; focus.clearFocus(); keyboard?.hide()
                                        val (src, id) = parsed
                                        workspace.openCatalog(MusicCatalogEntry(id, src, MusicSearchType.PLAYLIST, "${MUSIC_PLATFORMS[src] ?: src}歌单 #$id"))
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    MUSIC_DISCOVERY_PLATFORMS.forEach { (id, name) ->
                                        KiyoriCapsuleChip(name, selected = importSource == id, onClick = { importSource = id }, compact = true)
                                    }
                                }
                                KiyoriCompactTextField(
                                    value = playlist,
                                    onValueChange = { playlist = it },
                                    label = { Text("歌单 ID 或网易云 / QQ / 酷狗 / 酷我分享链接") },
                                    singleLine = true,
                                    trailingIcon = if (playlist.isNotEmpty()) {
                                        {
                                            IconButton(onClick = { playlist = "" }) {
                                                Icon(Icons.Outlined.Close, "清空歌单输入", Modifier.size(18.dp))
                                            }
                                        }
                                    } else null,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { submitPlaylist() }),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                )
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            val clip = clipboard.getClipEntry()?.clipData
                                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                            if (text.isBlank()) {
                                                feedback.show("剪贴板为空")
                                            } else {
                                                playlist = text
                                                parseMusicPlaylistInput(text, importSource)?.let { (src, _) ->
                                                    if (src in MUSIC_DISCOVERY_PLATFORMS) importSource = src
                                                    submitPlaylist(text)
                                                }
                                            }
                                        }
                                    }) {
                                        Icon(Icons.Outlined.ContentPaste, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("粘贴并解析")
                                    }
                                    FilledTonalButton(onClick = { submitPlaylist() }, enabled = playlist.isNotBlank()) { Text("解析并打开歌单") }
                                }
                            }
                            if (workspace.tab != "下载管理" && !(workspace.tab == "发现" && workspace.catalogEntry == null) && sourceTracks.isNotEmpty()) {
                                MusicListToolbar(
                                    query = listFilter, onQuery = { listFilter = it }, order = listOrder, onOrder = { listOrder = it },
                                    selecting = selecting, selectedCount = selectedTracks.size, visibleCount = tracks.size,
                                    onSelect = { selecting = true }, onCancel = ::finishSelection,
                                    onSelectAll = { selectedKeys = if (selectedTracks.size == tracks.size) emptySet() else tracks.mapTo(mutableSetOf()) { it.key } },
                                    onAction = { action -> when (action) {
                                        "播放" -> batchPlay()
                                        "下一首播放" -> batchPlay(true)
                                        "加入队列" -> batchPlay(false)
                                        "收藏" -> if (workspace.addTracksToLibrary(null, selectedTracks)) finishSelection()
                                        "添加到列表" -> addTracks = selectedTracks.toList()
                                        "移除" -> removeTracks = MusicRemovalRequest(workspace.tab, selectedList?.id, selectedTracks.mapTo(mutableSetOf()) { it.key })
                                        "移至顶部", "移至末尾" -> if (workspace.positionLibraryTracks(selectedList?.id,
                                            selectedTracks.mapTo(mutableSetOf()) { it.key }, action == "移至末尾")) {
                                            listOrder = MusicListOrder.ORIGINAL; finishSelection()
                                        }
                                    } },
                                    editable = workspace.canEdit,
                                    canRemove = workspace.tab in setOf("我的列表", "播放历史"),
                                    canPosition = workspace.tab == "我的列表",
                                )
                            }
                            workspace.catalogEntry?.let { entry ->
                                val catalogDuration = remember(tracks) { musicTotalDurationSummary(tracks) }
                                MusicCatalogHeaderCard(
                                    entry = entry,
                                    trackCount = tracks.size,
                                    durationSummary = catalogDuration,
                                    canEdit = workspace.canEdit,
                                    onBack = workspace::closeCatalog,
                                    onPlayAll = {
                                        if (tracks.size > 2000) error = "当前有 ${tracks.size} 首，队列最多 2000 首，请筛选或多选歌曲"
                                        else if (tracks.isNotEmpty()) perform { session.playMusic(workspace.requests(tracks), repeat = music.repeat, volume = music.volume) }
                                    },
                                    onShufflePlay = { playShuffle(tracks) },
                                    onFavoriteAll = { if (tracks.isNotEmpty()) workspace.addTracksToLibrary(null, tracks) },
                                    onAddToPlaylist = { if (tracks.isNotEmpty()) addTracks = tracks.toList() },
                                )
                            }
                            if (workspace.searching || workspace.catalogLoading || workspace.chartsLoading || (workspace.tab == "本地音乐" && catalog?.loading == true)) LinearProgressIndicator(Modifier.fillMaxWidth())
                            val message = error ?: workspace.error ?: music.error ?: (if (workspace.tab == "本地音乐") catalog?.error else null)
                            if (message != null) Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error)
                            if (workspace.tab == "搜索" && workspace.catalogEntry == null) {
                                workspace.searchWarning?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall) }
                                if (workspace.error != null || workspace.searchWarning != null) TextButton(onClick = workspace::retrySearch, enabled = !workspace.searching) { Text("重试搜索") }
                            }
                            workspace.catalogError?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { workspace.loadCatalog(more = workspace.catalogTracks.isNotEmpty()) }) { Text("重试加载") } }
                            if (workspace.tab == "下载管理") MusicDownloads(workspace, downloadTasks, localTags,
                                currentUri = MusicWorkspace.track(music.queue.getOrNull(music.index))?.localUri,
                                onPlay = { play(listOf(it), 0) }, onSongMenu = { menuTrack = it }, modifier = Modifier.weight(1f))
                            else if (workspace.tab == "发现" && workspace.catalogEntry == null) MusicDiscoverView(
                                workspace = workspace,
                                listState = discoverListState,
                                onOpenPlaylist = { pl ->
                                    listFilter = ""; listOrder = MusicListOrder.ORIGINAL
                                    workspace.openCatalog(pl.toCatalogEntry())
                                },
                                modifier = Modifier.weight(1f),
                            )
                            else Box(Modifier.weight(1f).fillMaxWidth()) {
                            val listState = if (workspace.catalogEntry == null) resultListState else detailListState
                            val inCatalog = workspace.catalogEntry != null
                            val inChart = workspace.tab == "排行榜" && !inCatalog && workspace.selectedChart != null
                            val showHistory = workspace.tab == "搜索" && !inCatalog && !workspace.searched
                            val showEmpty = tracks.isEmpty() && !workspace.searching && !workspace.catalogLoading && !workspace.chartsLoading &&
                                (inCatalog || workspace.entries.isEmpty()) && (workspace.tab != "搜索" || workspace.searched || inCatalog)
                            val showMore = listFilter.isBlank() && !selecting && when {
                                inCatalog -> workspace.catalogHasMore
                                inChart -> workspace.chartHasMore
                                else -> workspace.tab == "搜索" && workspace.searched && workspace.searchHasMore
                            }
                            val loadNext = {
                                when {
                                    inCatalog -> workspace.loadCatalog(true)
                                    inChart -> workspace.selectedChart?.let { workspace.openChart(it, more = true) } ?: Unit
                                    else -> workspace.search(true)
                                }
                            }
                            MusicAutoPagination(listState,
                                listOf(workspace.tab, workspace.query, workspace.platform, workspace.searchType, workspace.catalogEntry, workspace.selectedChart),
                                loaded = if (inCatalog) workspace.catalogTracks.size else workspace.results.size + workspace.entries.size,
                                renderedCount = tracks.size + (if (tracks.isNotEmpty()) 1 else 0) +
                                    (if (workspace.tab == "搜索" && !inCatalog) workspace.entries.size else 0) +
                                    (if (showHistory) 1 else 0) + (if (showEmpty) 1 else 0) + (if (showMore) 1 else 0),
                                ready = !settingsOpen && !sheetController.hasActiveSheet &&
                                    listFilter.isBlank() && !selecting && when {
                                        inCatalog -> workspace.catalogHasMore && !workspace.catalogLoading && workspace.catalogError == null
                                        inChart -> workspace.chartHasMore && !workspace.searching && workspace.error == null
                                        else -> workspace.tab == "搜索" && workspace.searched && workspace.searchHasMore && !workspace.searching && workspace.error == null && workspace.searchWarning == null
                                    },
                                onLoad = loadNext)
                            LazyColumn(Modifier.fillMaxSize(), state = listState,
                                contentPadding = PaddingValues(bottom = 16.dp)) {
                                if (workspace.tab == "我的列表") {
                                    item(key = "music-library-header") {
                                        Column {
                                            if (!selecting) MusicLibraryShortcuts(workspace, ::switchTab)
                                            val libraryDuplicates = remember(sourceTracks) { findMusicPlaylistDuplicates(sourceTracks) }
                                            val removableDupCount = remember(libraryDuplicates) { musicDuplicateRemovableKeys(libraryDuplicates).size }
                                            val libraryDuration = remember(sourceTracks) { musicTotalDurationSummary(sourceTracks) }
                                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                KiyoriCapsuleChip("我的收藏", selected = selectedList == null, onClick = { workspace.selectedList = "" }, compact = true)
                                                workspace.playlists.forEach { list ->
                                                    KiyoriCapsuleChip(list.name, selected = selectedList?.id == list.id, onClick = { workspace.selectedList = list.id }, compact = true)
                                                }
                                                TextButton(onClick = { renamingList = false; listName = "" }) { Text("+ 新建列表") }
                                            }
                                            MusicMyLibraryHeaderCard(
                                                title = selectedList?.name ?: "我的收藏",
                                                trackCount = sourceTracks.size,
                                                durationSummary = libraryDuration,
                                                duplicateCount = removableDupCount,
                                                canEdit = workspace.canEdit,
                                                isCustomList = selectedList != null,
                                                onPlayAll = {
                                                    if (tracks.size > 2000) error = "当前有 ${tracks.size} 首，队列最多 2000 首，请筛选或多选歌曲"
                                                    else if (tracks.isNotEmpty()) perform { session.playMusic(workspace.requests(tracks), repeat = music.repeat, volume = music.volume) }
                                                },
                                                onShufflePlay = { playShuffle(tracks) },
                                                onCleanDuplicates = { duplicateCleanOpen = true },
                                                onRename = { selectedList?.let { renamingList = true; listName = it.name } },
                                                onDelete = { selectedList?.let { deleteList = it.id } },
                                            )
                                        }
                                    }
                                }
                                if (showHistory) {
                                    item { MusicSearchHistory(workspace, active = !settingsOpen && !sheetController.hasActiveSheet) { term -> workspace.updateQuery(term); submitSearch() } }
                                }
                                if (workspace.tab == "搜索" && workspace.catalogEntry == null) items(workspace.entries, key = { it.key }) { entry ->
                                    MusicCatalogRow(entry) { focus.clearFocus(); keyboard?.hide(); listFilter = ""; listOrder = MusicListOrder.ORIGINAL; workspace.openCatalog(entry) }
                                }
                                if (tracks.isNotEmpty()) item { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(if (listFilter.isBlank()) "${tracks.size} 首" else "${tracks.size} / ${sourceTracks.size} 首", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TextButton(onClick = {
                                        if (tracks.size > 2000) error = "当前有 ${tracks.size} 首，队列最多 2000 首，请筛选或多选歌曲"
                                        else perform { session.playMusic(workspace.requests(tracks), repeat = music.repeat, volume = music.volume) }
                                    }) { Text("播放全部") }
                                    if (workspace.tab == "播放历史") TextButton(
                                        onClick = {
                                            removeTracks = MusicRemovalRequest("播放历史", null, tracks.mapTo(mutableSetOf()) { it.key })
                                        },
                                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    ) { Text("清空") }
                                } }
                                itemsIndexed(tracks, key = { _, track -> track.key }) { idx, track ->
                                    val isCurrentTrack = MusicWorkspace.track(music.queue.getOrNull(music.index))?.key == track.key
                                    MusicTrackRow(
                                        track = track,
                                        workspace = workspace,
                                        selected = isCurrentTrack,
                                        isPlaying = isCurrentTrack && isPlayingNow,
                                        isFavorite = workspace.favorites.any { it.key == track.key },
                                        onClick = { if (selecting) selectTrack(track) else play(tracks, idx) },
                                        onMore = { menuTrack = track },
                                        onLongClick = { selectTrack(track) },
                                        checked = if (selecting) track.key in selectedKeys else null,
                                        rank = if (inChart && listOrder == MusicListOrder.ORIGINAL && listFilter.isBlank()) idx + 1 else null,
                                    )
                                }
                                if (showEmpty) item {
                                    KiyoriStateMessage(
                                        title = if (listFilter.isNotBlank()) "未找到匹配歌曲" else "暂无歌曲",
                                        description = if (listFilter.isNotBlank()) "没有匹配的歌曲，试试其他关键词" else if (workspace.catalogEntry != null) "暂无可显示的歌曲" else when (workspace.tab) {
                                            "本地音乐" -> "索引中暂无匹配音乐，也可选择音频文件"
                                            "我的列表" -> if (selectedList == null) "收藏歌曲后会显示在这里" else "通过歌曲的更多操作添加到此列表"
                                            "播放历史" -> "播放过的歌曲会显示在这里"
                                            "歌单" -> "输入歌单链接，浏览并播放歌曲"
                                            "排行榜" -> "暂无榜单歌曲，点击上方榜单重试"
                                            else -> if (workspace.error != null) "搜索未完成，请重试" else "没有找到相关${workspace.searchType.label}，试试其他关键词或平台"
                                        },
                                        icon = Icons.Outlined.MusicNote,
                                    )
                                }
                                if (showMore) item(key = "pagination") {
                                    MusicPaginationFooter(if (inCatalog) workspace.catalogLoading else workspace.searching,
                                        enabled = !settingsOpen, onLoad = loadNext)
                                }
                            }
                            FileManagerScrollIndicator(listState, Modifier.fillMaxSize())
                            }
                            }
                        }
                    }
                    if (!detail) Column(Modifier.fillMaxWidth().onSizeChanged { bottomBarHeight = it.height }) {
                        val showTabs = workspace.catalogEntry == null && !musicLibraryChild(workspace.tab)
                        if (WindowInsets.ime.getBottom(density) == 0) {
                            if (music.queue.isNotEmpty()) {
                                MusicBottomBar(session, onOpen = { focus.clearFocus(); keyboard?.hide(); detail = true },
                                    onQueue = { focus.clearFocus(); keyboard?.hide(); queue = true })
                            }
                            if (showTabs) {
                                com.kiyori.ui.components.KiyoriMediaBottomBar(musicRootTabs, workspace.tab, ::switchTab)
                            } else {
                                Spacer(Modifier.navigationBarsPadding())
                            }
                        }
                    }
                }
            // 设置叠放在工作台上，返回保留业务 tab、滚动位置与歌曲详情。
            AnimatedVisibility(
                visible = settingsOpen,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                MusicSettingsContent(workspace, onBack = { settingsOpen = false })
            }
            // 同窗口底部抽屉宿主：所有音乐抽屉均在此单窗口层内平滑进退场，彻底杜绝嵌套 Dialog 回退闪烁。
            MusicOverlaySheetHost(
                controller = sheetController,
                modifier = Modifier.fillMaxSize(),
            )
            SnackbarHost(
                hostState = feedback.hostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (detail) 72.dp else with(density) { bottomBarHeight.toDp() } + 8.dp)
                    .imePadding(),
            )
            }
                },
            )
        }
        if (queue) MusicQueueSheet(session, onDismiss = { queue = false }, onFeedback = feedback::show)
        downloadTrack?.let { MusicDownloadDrawer(it, workspace, onDismiss = { downloadTrack = null }) }
        commentsTrack?.let { MusicCommentsDrawer(workspace.relatedOnlineTrack(it) ?: it, onDismiss = { commentsTrack = null }, onFeedback = feedback::show) }
        if (duplicateCleanOpen && workspace.tab == "我的列表") {
            val dupGroups = remember(sourceTracks) { findMusicPlaylistDuplicates(sourceTracks) }
            if (dupGroups.isNotEmpty()) {
                MusicDuplicateCleanerDrawer(
                    listTitle = selectedList?.name ?: "我的收藏",
                    groups = dupGroups,
                    editable = workspace.canEdit,
                    onRemoveKeys = { keys ->
                        if (workspace.removeLibraryTracks(selectedList?.id, keys)) {
                            feedback.show("已清理 ${keys.size} 首重复歌曲")
                        }
                    },
                    onDismiss = { duplicateCleanOpen = false },
                )
            } else {
                LaunchedEffect(Unit) { duplicateCleanOpen = false }
            }
        }
        menuTrack?.let { track ->
            MusicDrawerEx(
                title = track.title,
                subtitle = listOfNotNull(track.artist.takeIf(String::isNotBlank), track.album.takeIf(String::isNotBlank)).joinToString(" · "),
                onDismiss = { menuTrack = null; menuExcerpt = null },
            ) { close, closeThen ->
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                listOf("播放" to Icons.Filled.PlayArrow, (if (workspace.favorites.any { it.key == track.key }) "取消收藏" else "收藏歌曲") to Icons.Filled.FavoriteBorder,
                    "下载音乐" to Icons.Filled.Download, "下载歌词" to Icons.Filled.Lyrics,
                    "下一首播放" to Icons.AutoMirrored.Filled.PlaylistPlay, "加入播放队列" to Icons.AutoMirrored.Filled.PlaylistAdd,
                    "添加到列表" to Icons.Filled.LibraryMusic, "多选歌曲" to Icons.Filled.Checklist)
                    .let { actions -> if (detail || tracks.none { it.key == track.key }) actions.dropLast(1) else actions }
                    .forEachIndexed { index, (name, icon) ->
                    MusicActionRow(name, icon, listOf(KiyoriSemanticTone.BLUE, KiyoriSemanticTone.RED, KiyoriSemanticTone.GREEN, KiyoriSemanticTone.PURPLE)[index % 4], enabled = index != 2 || track.localUri.isBlank()) {
                        when (index) {
                            0 -> { close(); play(listOf(track), 0) }
                            1 -> { close(); workspace.toggleFavorite(track) }
                            2 -> closeThen { downloadTrack = track }
                            4 -> { close(); perform { session.enqueueMusic(workspace.requests(listOf(track)), next = true) }; feedback.show("已设为下一首播放") }
                            5 -> { close(); perform { session.enqueueMusic(workspace.requests(listOf(track))) }; feedback.show("已加入播放队列") }
                            6 -> closeThen { addTracks = listOf(track) }
                            7 -> { close(); detail = false; selectTrack(track) }
                            else -> {
                                close()
                                scope.launch { try { workspace.download(track, index == 3) }
                                    catch (cancelled: CancellationException) { throw cancelled }
                                    catch (failure: Exception) { error = failure.message?.takeIf { !it.contains("http") } ?: "下载失败，请重试" } }
                            }
                        }
                    }
                }
                menuExcerpt?.let { excerpt ->
                    MusicActionRow("摘录歌词", Icons.Outlined.ContentCopy, KiyoriSemanticTone.PURPLE) {
                        closeThen { excerpt() }
                    }
                }
                MusicActionRow("评论", Icons.Outlined.ChatBubbleOutline, KiyoriSemanticTone.CYAN) { closeThen { commentsTrack = track } }
                MusicActionRow("在其他平台搜索同曲", Icons.Outlined.TravelExplore, KiyoriSemanticTone.BLUE) {
                    close()
                    detail = false
                    workspace.searchSameTrackOnPlatform(track, "all")
                }
                MusicActionRow("歌曲详细信息", Icons.Outlined.Info, KiyoriSemanticTone.GREEN) {
                    closeThen { infoTrack = track }
                }
                MusicActionRow("复制歌曲信息", Icons.Outlined.ContentCopy, KiyoriSemanticTone.PURPLE) {
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", "${track.title} - ${track.artist}"))) }
                    feedback.show("已复制歌曲信息")
                    close()
                }
                if (track.source == "wy") {
                    val info = safeMusicInfoJson(track.info)
                    val albumId = info.optString("albumId")
                    if (albumId.isNotBlank() && albumId != "0") MusicActionRow("查看专辑 · ${track.album}", Icons.Outlined.Album, KiyoriSemanticTone.ORANGE) {
                        workspace.selectTab("搜索"); workspace.openCatalog(MusicCatalogEntry(albumId, "wy", MusicSearchType.ALBUM, track.album, track.artist, track.cover)); detail = false; close()
                    }
                    val artists = info.optJSONArray("artists")
                    for (artistIndex in 0 until (artists?.length() ?: 0)) {
                        val artist = artists?.optJSONObject(artistIndex) ?: continue
                        val id = artist.optString("id"); val name = artist.optString("name")
                        if (id.isNotBlank() && id != "0") MusicActionRow("查看歌手 · $name", Icons.Outlined.PersonOutline, KiyoriSemanticTone.BLUE) {
                            workspace.selectTab("搜索"); workspace.openCatalog(MusicCatalogEntry(id, "wy", MusicSearchType.ARTIST, name)); detail = false; close()
                        }
                    }
                }
                if (workspace.tab == "我的列表" && selectedList != null) MusicActionRow("从当前列表移除", Icons.Outlined.DeleteOutline, KiyoriSemanticTone.RED) {
                    workspace.removeFromList(selectedList.id, track); close()
                }
                Text("${musicSourceLabel(track.source)} · ${track.album}", Modifier.padding(20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        listName?.let { name -> KiyoriAlertDialog(onDismissRequest = { listName = null }, title = { Text(if (renamingList) "重命名列表" else "新建列表") }, text = {
            KiyoriCompactTextField(name, { listName = it.take(80) }, singleLine = true, label = { Text("列表名称") })
        }, confirmButton = { TextButton(enabled = name.isNotBlank() && workspace.canEdit, onClick = {
            perform { if (renamingList && selectedList != null) workspace.renameList(selectedList.id, name) else workspace.createList(name) }; listName = null
        }) { Text("保存") } }, dismissButton = { TextButton(onClick = { listName = null }) { Text("取消") } }) }
        createAndAddName?.let { name ->
            KiyoriAlertDialog(
                onDismissRequest = { createAndAddName = null; pendingCreateAndAddTracks = null },
                title = { Text("新建列表并添加") },
                text = {
                    KiyoriCompactTextField(name, { createAndAddName = it.take(80) }, singleLine = true, label = { Text("新列表名称") })
                },
                confirmButton = {
                    TextButton(
                        enabled = name.isNotBlank() && workspace.canEdit,
                        onClick = {
                            val batch = pendingCreateAndAddTracks.orEmpty()
                            perform {
                                workspace.createList(name)
                                workspace.playlists.lastOrNull()?.let { created ->
                                    if (batch.isNotEmpty()) workspace.addTracksToLibrary(created.id, batch)
                                }
                            }
                            feedback.show("已新建「${name.trim()}」并添加 ${batch.size} 首歌曲")
                            createAndAddName = null
                            pendingCreateAndAddTracks = null
                            finishSelection()
                        },
                    ) { Text("创建并添加") }
                },
                dismissButton = {
                    TextButton(onClick = { createAndAddName = null; pendingCreateAndAddTracks = null }) { Text("取消") }
                },
            )
        }
        deleteList?.let { id ->
            KiyoriConfirmDialog(
                title = "删除这个列表？",
                message = "仅删除列表记录，保留音乐文件和下载。",
                confirmText = "删除",
                destructive = true,
                onConfirm = { workspace.deleteList(id); deleteList = null },
                onDismiss = { deleteList = null },
            )
        }
        removeTracks?.let { request ->
            KiyoriConfirmDialog(
                title = "移除 ${request.keys.size} 首歌曲？",
                message = if (request.tab == "播放历史") "仅清除选中的播放记录，不删除文件、收藏或正在播放的队列。" else "仅从当前收藏或列表移除记录，不删除文件，也不影响正在播放的队列。",
                confirmText = "移除",
                destructive = true,
                confirmEnabled = workspace.canEdit,
                onConfirm = {
                    val success = if (request.tab == "播放历史") workspace.removeHistoryTracks(request.keys)
                    else workspace.removeLibraryTracks(request.listId, request.keys)
                    if (success) { removeTracks = null; finishSelection() }
                },
                onDismiss = { removeTracks = null },
            )
        }
        addTracks?.let { batch -> MusicDrawerEx("添加 ${batch.size} 首到列表", onDismiss = { addTracks = null }) { close, closeThen ->
            LazyColumn(Modifier.weight(1f)) {
                item {
                    MusicActionRow("新建列表并添加", Icons.Outlined.CreateNewFolder, KiyoriSemanticTone.GREEN, enabled = workspace.canEdit) {
                        closeThen {
                            pendingCreateAndAddTracks = batch
                            createAndAddName = ""
                        }
                    }
                }
                item { MusicActionRow("我的收藏", Icons.Outlined.FavoriteBorder, KiyoriSemanticTone.RED, enabled = workspace.canEdit) {
                    if (workspace.addTracksToLibrary(null, batch)) { close(); finishSelection() }
                } }
                items(workspace.playlists, key = { it.id }) { list -> MusicActionRow(list.name, Icons.Outlined.LibraryMusic,
                    subtitle = "${list.tracks.size} 首", enabled = workspace.canEdit) {
                        if (workspace.addTracksToLibrary(list.id, batch)) { close(); finishSelection() }
                    } }
                workspace.error?.let { message ->
                    item(key = "workspace_error") {
                        KiyoriInlineNotice(
                            title = message,
                            tone = KiyoriSemanticTone.RED,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        } }
        infoTrack?.let { item ->
            val info = remember(item.key) { safeMusicInfoJson(item.info) }
            val alias = info.optString("alias").takeIf { it.isNotBlank() }
            val qualities = remember(item.key) { musicQualityBytes(info).keys.mapNotNull { musicQualityNames[it] } }
            KiyoriAlertDialog(
                onDismissRequest = { infoTrack = null },
                title = { Text("歌曲信息") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("歌名：${item.title}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        if (alias != null) Text("别名：$alias", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (item.artist.isNotBlank()) Text("歌手：${item.artist}", style = MaterialTheme.typography.bodySmall)
                        if (item.album.isNotBlank()) Text("专辑：${item.album}", style = MaterialTheme.typography.bodySmall)
                        Text("平台：${musicSourceLabel(item.source)}", style = MaterialTheme.typography.bodySmall)
                        if (item.localUri.isBlank()) Text("曲目 ID：${item.id}", style = MaterialTheme.typography.bodySmall)
                        if (item.duration > 0) Text("时长：${musicTime(item.duration)}", style = MaterialTheme.typography.bodySmall)
                        if (qualities.isNotEmpty()) Text("平台音质：${qualities.joinToString(" / ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                },
                confirmButton = { TextButton(onClick = { infoTrack = null }) { Text("关闭") } },
            )
        }
        }
    }
}

private data class MusicRemovalRequest(val tab: String, val listId: String?, val keys: Set<String>)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MusicTrackRow(track: MusicTrack, workspace: MusicWorkspace, selected: Boolean, onClick: () -> Unit,
    onMore: () -> Unit, onLongClick: () -> Unit, checked: Boolean? = null,
    status: String? = null, statusError: Boolean = false, progress: Float? = null, rank: Int? = null,
    isPlaying: Boolean = selected, isFavorite: Boolean = false) {
    val qualityBadge = remember(track.key, track.info, track.localUri) { musicTrackQualityBadge(track) }
    // 不使用 ListItem 固定的左右/槽位间距，把剩余宽度全部交给歌名；操作仍保留 48dp 触摸区域。
    // 使用透明雾底（选中时柔和染色）与全屏晨雾背景融合，消除生硬实底色块。
    Surface(color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f) else androidx.compose.ui.graphics.Color.Transparent) {
        Row(Modifier.fillMaxWidth().heightIn(min = 58.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "选择歌曲")
            .padding(start = 10.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (checked != null) {
                Checkbox(checked, onCheckedChange = { onClick() }, modifier = Modifier.size(48.dp))
                Spacer(Modifier.width(4.dp))
            } else if (rank != null) {
                val rankColor = when (rank) {
                    1 -> KiyoriSemanticTone.RED.resolveColors().icon
                    2 -> KiyoriSemanticTone.ORANGE.resolveColors().icon
                    3 -> KiyoriSemanticTone.PURPLE.resolveColors().icon
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                    "$rank",
                    modifier = Modifier.width(28.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.Medium,
                    color = rankColor,
                )
                Spacer(Modifier.width(6.dp))
            }
            if (checked == null && workspace.flag("list.cover")) {
                MusicCover(track.cover, Modifier.size(42.dp).clip(com.kiyori.design.theme.KiyoriUiShapes.small), track.localUri)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (selected) MusicPlayingWave(playing = isPlaying)
                    Text(
                        track.title,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    if (isFavorite) {
                        Icon(
                            Icons.Filled.Favorite,
                            contentDescription = "已收藏",
                            modifier = Modifier.size(13.dp),
                            tint = KiyoriSemanticTone.RED.resolveColors().icon.copy(alpha = 0.85f),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (workspace.flag("list.source")) MusicSourceBadge(track.source)
                    qualityBadge?.let { MusicQualityBadge(it) }
                    val subtitle = listOfNotNull(
                        track.artist.takeIf { it.isNotBlank() },
                        track.album.takeIf { it.isNotBlank() && workspace.flag("list.album") },
                    ).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                status?.let { Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (statusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                progress?.let { LinearProgressIndicator(progress = { it.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp).height(2.dp), drawStopIndicator = {}) }
            }
            if (workspace.flag("list.duration") && track.duration > 0) {
                Text(musicTime(track.duration), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onMore, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.MoreVert, "${track.title}的更多操作", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun MusicCover(url: String, modifier: Modifier = Modifier, localUri: String = "") {
    val context = LocalContext.current
    // 本地内嵌封面优先命中进程内有界 LRU 缓存，避免列表滑入视口重复打开 MediaMetadataRetriever 与扫描磁盘。
    val hasLocalFile = localUri.startsWith("file:") || localUri.startsWith("content:")
    val artwork by produceState(if (hasLocalFile) "" else url, url, localUri) {
        value = if (hasLocalFile) "" else url
        if (hasLocalFile) {
            val resolved = resolveLocalMusicArtworkUri(context, localUri)
            value = resolved.ifBlank { url }
        }
    }
    Surface(modifier, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.MusicNote, null, tint = MaterialTheme.colorScheme.primary)
            if (artwork.isNotBlank()) AsyncImage(artwork, "专辑封面", Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
    }
}

internal fun musicTime(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

internal fun musicSourceLabel(source: String): String = MUSIC_PLATFORMS[source] ?: if (source == "direct") "音频直链" else "本地"

internal enum class MusicBackTarget { QUEUE, SETTINGS, LIBRARY, SELECTION, LIST, CATALOG, SOURCE }

/** 听视频只借用歌曲页；不能让历史音乐目录成为视频来源的返回层级。 */
internal fun musicBackTarget(
    queue: Boolean, settings: Boolean, libraryChild: Boolean, selecting: Boolean,
    detail: Boolean, listening: Boolean, catalog: Boolean,
): MusicBackTarget = when {
    queue -> MusicBackTarget.QUEUE
    settings -> MusicBackTarget.SETTINGS
    selecting && !detail -> MusicBackTarget.SELECTION
    listening -> MusicBackTarget.SOURCE
    detail -> MusicBackTarget.LIST
    catalog -> MusicBackTarget.CATALOG
    libraryChild -> MusicBackTarget.LIBRARY
    else -> MusicBackTarget.SOURCE
}
