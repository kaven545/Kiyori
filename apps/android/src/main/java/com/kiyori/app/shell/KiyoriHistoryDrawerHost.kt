package com.kiyori.app.shell

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.feature.browser.WebSessionHistorySheet
import com.kiyori.feature.browser.chrome.WebSessionBrowserBottomDrawer
import com.kiyori.feature.browser.chrome.resolveWebSessionBrowserChromeLayout
import com.kiyori.feature.documents.DocumentWorkspace
import com.kiyori.feature.documents.RecentDocument
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.browser.browser.BrowserHistoryMediaLaunchMode
import com.kiyori.runtime.browser.browser.WebSessionHistoryStore
import com.kiyori.runtime.browser.browser.playHistoryMedia
import com.kiyori.runtime.player.MusicTrack
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import com.kiyori.ui.components.KiyoriAlertDialog

@Composable
internal fun KiyoriHistoryDrawerHost(
    isVisible: Boolean,
    onDismissRequest: () -> Unit,
    onOpenWebHistory: (String) -> Unit,
    onOpenDocument: (RecentDocument) -> Unit,
    onOpenMusic: (MusicTrack) -> Unit,
    favoritesOnly: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var keepMountedUntilHidden by remember { mutableStateOf(isVisible) }
    LaunchedEffect(isVisible) { if (isVisible) keepMountedUntilHidden = true }
    if (!shouldComposeKiyoriHistoryDrawer(isVisible, keepMountedUntilHidden)) return
    val context = LocalContext.current
    val store = remember(context) { WebSessionHistoryStore.getInstance(context) }
    val browserTools = remember(context) { StandardBrowserSessionTools.getSharedInstance(context.applicationContext) }
    val documents = remember(context) { DocumentWorkspace.getInstance(context) }
    val music = remember(context) { MusicWorkspace.getInstance(context) }
    LaunchedEffect(documents) { documents.prepareSettings() }
    val web by store.historySnapshotFlow.collectAsState(initial = emptyList<WebSessionHistoryEntry>())
    val folders by store.bookmarkFoldersFlow.collectAsState(initial = emptyList())
    val tracks = if (favoritesOnly) music.favorites else music.history
    val projection = remember(web, documents.recent, tracks, favoritesOnly) {
        projectKiyoriPersonalData(web.orEmpty(), documents.recent, tracks, favoritesOnly)
    }
    var actionId by remember(favoritesOnly) { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    suspend fun remove(keys: Set<WebSessionHistoryEntryKey>) {
        val request = projection.removal(keys)
        fun validate() {
            check(request.documents.isEmpty() || documents.settingsReady)
            check(request.tracks.isEmpty() || music.canEdit)
            check(request.matches(documents.recent, if (favoritesOnly) music.favorites else music.history))
        }
        validate()
        if (request.browser.isNotEmpty()) {
            store.deleteHistoryEntries(request.browser)
            // 浏览器写事务会挂起，恢复后必须再次核对其他 owner。
            validate()
        }
        val trackKeys = request.tracks.mapTo(hashSetOf()) { it.key }
        if (favoritesOnly) {
            if (request.documents.isNotEmpty()) documents.setRecordsFavorite(request.documents, false)
            if (trackKeys.isNotEmpty()) music.removeLibraryTracks(null, trackKeys)
        } else {
            if (request.documents.isNotEmpty()) documents.removeHistoryRecords(request.documents)
            if (trackKeys.isNotEmpty()) music.removeHistoryTracks(trackKeys)
        }
    }
    fun open(entry: WebSessionHistoryEntry): Boolean {
        if (!isVisible) return false
        return try {
            val doc = projection.documents[entry.url]
            val track = projection.music[entry.url]
            when {
                doc != null -> { onOpenDocument(doc); true }
                track != null -> { onOpenMusic(track); true }
                entry.category == WebSessionHistoryCategory.WEB -> { onOpenWebHistory(entry.url); true }
                entry.category == WebSessionHistoryCategory.VIDEO -> {
                    val accepted = browserTools.playHistoryMedia(entry, BrowserHistoryMediaLaunchMode.DIRECT_FULLSCREEN_ACTIVITY)
                    if (shouldDismissKiyoriHistoryDrawerAfterEntryOpen(entry.category, accepted)) onDismissRequest()
                    else failure = "无法打开这条播放记录"
                    accepted
                }
                else -> false
            }
        } catch (error: Exception) {
            KiyoriLogger.e("PersonalData", "打开记录失败：${error.javaClass.simpleName}")
            failure = "无法打开这条记录，请检查文件或播放器状态"
            false
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val layout = remember(maxWidth, maxHeight) { resolveWebSessionBrowserChromeLayout(maxWidth.value, maxHeight.value) }
        WebSessionBrowserBottomDrawer(isVisible, layout, onDismissRequest, { keepMountedUntilHidden = false }) {
            key(favoritesOnly) {
                WebSessionHistorySheet(
                    entries = projection.entries, bookmarkFolders = folders, systemBackEnabled = isVisible,
                    onOpenEntry = ::open, onOpenWebUrl = onOpenWebHistory,
                    onBookmarkMutation = store::applyBookmarkMutation,
                    onDeleteHistoryEntries = ::remove,
                    title = if (favoritesOnly) "收藏" else "历史",
                    mode = if (favoritesOnly) {
                        com.kiyori.feature.browser.HistorySheetMode.FAVORITES
                    } else {
                        com.kiyori.feature.browser.HistorySheetMode.HISTORY
                    },
                    accentTone = if (favoritesOnly) KiyoriSemanticTone.RED else null,
                    filters = if (favoritesOnly) listOf(WebSessionHistoryFilter.ALL, WebSessionHistoryFilter.NOVEL, WebSessionHistoryFilter.MUSIC)
                        else listOf(WebSessionHistoryFilter.ALL, WebSessionHistoryFilter.WEB, WebSessionHistoryFilter.VIDEO, WebSessionHistoryFilter.MUSIC, WebSessionHistoryFilter.NOVEL),
                    filterLabels = mapOf(WebSessionHistoryFilter.NOVEL to "文档"),
                    entryDescriptions = projection.descriptions,
                    onCustomEntryAction = { actionId = it.url },
                    deleteBySelectionOnly = true,
                    removalLabel = if (favoritesOnly) "取消收藏" else "移除记录",
                    removalMessage = if (favoritesOnly) "取消所选项目的收藏，不删除文件、歌曲或历史。"
                        else "移除所选访问记录，保留文档和歌曲收藏，不删除源文件。",
                    statusContent = {
                        val error = failure ?: documents.settingsError ?: documents.error ?: music.error
                            ?: if (!favoritesOnly && web == null) "浏览历史读取失败，原记录已保留" else null
                        if ((!documents.settingsReady && documents.settingsError == null) || !music.loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
                        error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall) }
                    },
                )
            }
        }
    }
    val selected = projection.entries.firstOrNull { it.url == actionId }
    if (selected != null && isVisible) {
        val doc = projection.documents[selected.url]
        val track = projection.music[selected.url]
        val favorite = doc?.favorite ?: music.favorites.any { it.key == track?.key }
        KiyoriAlertDialog(onDismissRequest = { actionId = null }, title = { Text(selected.title) },
            text = { Column {
                TextButton(onClick = { actionId = null; open(selected) }) { Text(if (doc != null) "继续阅读" else "播放歌曲") }
                TextButton(enabled = if (doc != null) documents.settingsReady else music.canEdit, onClick = {
                    if (doc != null) documents.toggleFavorite(doc) else track?.let(music::toggleFavorite)
                    actionId = null
                }) { Text(if (favorite) "取消收藏" else "加入收藏") }
                Text("可使用顶部“选择”批量管理；移除历史不会删除源文件。", style = MaterialTheme.typography.bodySmall)
            } }, confirmButton = { TextButton(onClick = { actionId = null }) { Text("关闭") } })
    }
}

internal fun shouldComposeKiyoriHistoryDrawer(isVisible: Boolean, keepMountedUntilHidden: Boolean): Boolean =
    isVisible || keepMountedUntilHidden

internal fun shouldDismissKiyoriHistoryDrawerAfterEntryOpen(category: WebSessionHistoryCategory, accepted: Boolean): Boolean =
    accepted && (category == WebSessionHistoryCategory.VIDEO || category == WebSessionHistoryCategory.MUSIC)
