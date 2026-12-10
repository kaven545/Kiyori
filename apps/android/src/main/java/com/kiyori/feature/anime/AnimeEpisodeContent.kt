package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.ui.components.KiyoriModalDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

@Composable internal fun AnimeEpisodeContent(subject: AnimeSubject,initialNumber: Int,network: AnimeNetwork = remember { AnimeNetwork() }) {
    var episodes by remember(subject.id) { mutableStateOf(emptyList<AnimeEpisodeInfo>()) }
    var selectedId by remember(subject.id,initialNumber) { mutableStateOf<Long?>(null) }
    var detail by remember(subject.id) { mutableStateOf<AnimeEpisodeInfo?>(null) }
    var comments by remember(subject.id) { mutableStateOf(emptyList<AnimeEpisodeComment>()) }
    var error by remember(subject.id) { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var descending by remember { mutableStateOf(false) }
    LaunchedEffect(subject.id,initialNumber,selectedId,refresh) {
        loading = true; error = null; detail = null; comments = emptyList()
        try {
            if(episodes.isEmpty()) episodes = network.episodes(subject.id)
            val episode = episodes.firstOrNull { it.id == selectedId } ?: episodes.firstOrNull { it.number == initialNumber.toDouble() } ?: episodes.firstOrNull()
            detail = episode
            if(episode != null) supervisorScope {
                suspend fun <T> section(block: suspend () -> T): Result<T> = try { Result.success(block()) } catch(e: CancellationException) { throw e } catch(e: Exception) { Result.failure(e) }
                val info = async { section { network.episode(episode.id) } }
                val replies = async { section { network.episodeComments(episode.id) } }
                val infoResult = info.await(); val repliesResult = replies.await()
                infoResult.getOrNull()?.let { detail = it }; repliesResult.getOrNull()?.let { comments = it }
                error = listOfNotNull(infoResult.exceptionOrNull()?.let { "简介：${it.message}" },repliesResult.exceptionOrNull()?.let { "评论：${it.message}" }).joinToString("\n").takeIf(String::isNotBlank)
            }
        }
        catch(e: CancellationException) { throw e } catch(e: Exception) { error = e.message ?: "分集资料加载失败" }
        finally { loading = false }
    }
    Surface(Modifier.fillMaxSize(),color = MaterialTheme.colorScheme.surface,contentColor = MaterialTheme.colorScheme.onSurface) {
    Column(Modifier.fillMaxSize()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AnimeChoiceMenu(detail?.let { "${it.number} · ${it.title}" } ?: "选择分集",episodes.map { "${it.number} · ${it.title}" }) { label -> selectedId = episodes.first { "${it.number} · ${it.title}" == label }.id }
            TextButton({ descending = !descending }, shape = KiyoriUiShapes.control) { Text(if(descending) "评论正序" else "评论倒序") }
            TextButton({ refresh++ }, shape = KiyoriUiShapes.control) { Text("刷新分集") }
        }
        if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { AnimeErrorBanner(it) }
        LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(10.dp),contentPadding = PaddingValues(12.dp)) {
            detail?.let { ep -> item { Text(ep.title,style = MaterialTheme.typography.titleMedium); Text(ep.summary.ifBlank { "暂无分集简介" }) } }
            if(!loading && error == null && episodes.isEmpty()) item { Text("暂无分集资料") }
            if(!loading && error == null && episodes.isNotEmpty() && comments.isEmpty()) item { Text("暂无评论") }
            items(comments.sortedBy { it.created }.let { if(descending) it.reversed() else it },key = { it.id }) { comment ->
                Column { Text(comment.user,style = MaterialTheme.typography.titleSmall); Text(comment.content)
                    comment.replies.forEach { reply -> Text("${reply.user}：${reply.content}",Modifier.padding(start = 12.dp),style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
    }
}

@Composable internal fun AnimeCurrentEpisodeContent() {
    val context = LocalContext.current
    val session = remember(context) { PlayerSession.getInstance(context) }
    val player by session.state.collectAsState()
    val playback = remember(context) { AnimePlayback.getInstance(context) }
    val identity = remember(player.request?.requestId) { playback.currentIdentity() }
    if(identity == null) AnimeMessage("当前播放没有番剧集数关联")
    else if(identity.subject.isSourceSubject) AnimeMessage("当前为来源站点条目，没有关联 Bangumi 分集资料")
    else AnimeEpisodeContent(identity.subject,identity.episode+1)
}

@Composable internal fun AnimeEpisodeDialog(subject: AnimeSubject,number: Int,onClose: () -> Unit) {
    KiyoriModalDialog(onDismissRequest = onClose) {
        Surface(Modifier.fillMaxSize(), shape = KiyoriUiShapes.dialog, color = kiyoriSurfaceColors().popup) {
            Column(Modifier.fillMaxSize().padding(8.dp)) {
                TextButton(onClose, shape = KiyoriUiShapes.control) { Text("关闭分集评论") }
                Box(Modifier.weight(1f)) { AnimeEpisodeContent(subject,number) }
            }
        }
    }
}
