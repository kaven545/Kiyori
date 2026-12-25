package com.kiyori.feature.bilibili

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.bilibili.*
import com.kiyori.platform.bilibili.BiliComment
import com.kiyori.platform.bilibili.BiliCommentOrder
import com.kiyori.platform.bilibili.BiliCommentsController
import com.kiyori.platform.bilibili.BiliLibraryApi
import com.kiyori.platform.bilibili.BiliPart
import com.kiyori.platform.bilibili.text
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.kiyoriIconColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 评论按用户进入时读取，不预抓整条视频的回复；两个列表分别保留滚动和游标。 */
@Composable
internal fun BiliCommentsScreen(part: BiliPart, title: String, api: BiliLibraryApi, active: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val main = remember { BiliCommentsController(scope, api::comments).apply { activate(false) } }
    val replies = remember { BiliCommentsController(scope, api::comments).apply { activate(false) } }
    val mainState by main.state.collectAsState()
    val replyState by replies.state.collectAsState()
    var order by rememberSaveable { mutableStateOf(BiliCommentOrder.HOT) }
    var root by remember { mutableStateOf<BiliComment?>(null) }
    val mainScroll = rememberLazyListState()
    val replyScroll = rememberLazyListState()
    LaunchedEffect(part.aid, order) {
        root = null; main.open(part.aid, order); mainScroll.scrollToItem(0)
    }
    LaunchedEffect(part.aid, root?.id, order) {
        replies.cancel()
        root?.let { replies.open(part.aid, order, it.id); replyScroll.scrollToItem(0) }
    }
    LaunchedEffect(active, root?.id) { main.activate(active && root == null); replies.activate(active && root != null) }
    DisposableEffect(Unit) { onDispose { main.activate(false); replies.activate(false) } }
    fun back() { if (root != null) root = null else onBack() }
    BackHandler(active) { back() }
    val controller = if (root == null) main else replies
    val state = if (root == null) mainState else replyState
    val scroll = if (root == null) mainScroll else replyScroll
    // 新首屏/主动刷新完成后再复位，不能只在请求发出前定位尚未出现的数据。
    LaunchedEffect(mainState.firstPageRevision) { if (mainState.firstPageRevision > 0) mainScroll.scrollToItem(0) }
    LaunchedEffect(replyState.firstPageRevision) { if (replyState.firstPageRevision > 0) replyScroll.scrollToItem(0) }
    val nearEnd by remember(scroll) { derivedStateOf {
        val layout = scroll.layoutInfo
        // 只有用户离开顶部后才自动翻页，避免首屏状态项锚定在末尾引发连锁请求。
        (scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > 0) &&
            layout.totalItemsCount > 0 && (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= layout.totalItemsCount - 4
    } }
    LaunchedEffect(nearEnd, state.next, state.loading, state.loaded, state.error, active, root?.id) {
        if (active && nearEnd && state.loaded && !state.loading && state.next != null) controller.load(automatic = true)
    }
    Scaffold(topBar = {
        BiliTopBar(if (root == null) "评论" else "评论回复", ::back) {
            KiyoriTopBarIconButton(onClick = controller::refresh, enabled = !state.loading) {
                Icon(Icons.Outlined.Refresh, "刷新评论", Modifier.size(22.dp), tint = kiyoriIconColor(Icons.Outlined.Refresh))
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (root == null) {
                Text(title, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(state.total?.let { "评论 $it" } ?: "评论区", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    BiliCommentOrder.entries.forEach { sort ->
                        com.kiyori.ui.components.KiyoriCapsuleChip(label = sort.label, selected = order == sort, onClick = { if (order != sort) order = sort }, compact = true)
                    }
                }
            }
            LazyColumn(state = scroll, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                // 首屏始终有顶部锚点；加载行的 key 不能被保持为插入评论后的首个可见项。
                item(key = "start") { Spacer(Modifier.height(1.dp)) }
                root?.let { original -> item(key = "root") {
                    BiliCommentCard(original, active = active, showReplies = false)
                    Text(state.total?.let { "全部回复 · $it" } ?: "全部回复", Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.titleSmall)
                } }
                if (state.notice.isNotBlank()) item(key = "notice") {
                    Text(state.notice, Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(state.items, key = { it.id }) { comment ->
                    BiliCommentCard(comment, active = active, showReplies = root == null, onReplies = {
                        main.cancel(); root = comment
                    })
                }
                item(key = if (state.loaded) "footer" else "initial-status") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                        when {
                            state.loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            state.error != null -> BiliError(state.error, controller::retry)
                            state.paginationError != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(state.paginationError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = controller::refresh) { Text("刷新评论区") }
                            }
                            state.loaded && state.next != null -> TextButton(onClick = { controller.load() }) {
                                Text(if (state.autoPaused) "本页没有新增评论，继续加载" else "加载更多评论")
                            }
                            state.loaded && state.items.isEmpty() && state.notice.isBlank() -> Text(if (root == null) "暂无评论" else "暂无可见回复", style = MaterialTheme.typography.bodySmall)
                            state.loaded && state.next == null && state.items.isNotEmpty() -> Text("已显示全部可见${if (root == null) "评论" else "回复"}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BiliCommentCard(comment: BiliComment, active: Boolean, showReplies: Boolean, onReplies: () -> Unit = {}) {
    var expanded by rememberSaveable(comment.id) { mutableStateOf(false) }
    var overflow by remember(comment.id) { mutableStateOf(false) }
    var picture by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(active) { if (!active) picture = null }
    val date = remember(comment.time) {
        if (comment.time > 0) SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(comment.time * 1000)) else ""
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (comment.avatar.isNotBlank()) AsyncImage(comment.avatar, null, Modifier.size(32.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            else Icon(Icons.Outlined.AccountCircle, null, Modifier.size(32.dp), tint = kiyoriIconColor(Icons.Outlined.AccountCircle))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(comment.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(date, comment.location).filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (comment.pinned) Text("置顶", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.Outlined.ThumbUp, "点赞数", Modifier.size(15.dp), tint = kiyoriIconColor(Icons.Outlined.ThumbUp))
            Text(comment.likes.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SelectionContainer {
            Text(comment.message, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 6,
                overflow = TextOverflow.Ellipsis, onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
        }
        if (expanded || overflow) TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(if (expanded) "收起" else "展开全文", style = MaterialTheme.typography.labelMedium)
        }
        if (comment.pictures.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(comment.pictures) { url -> AsyncImage(url, "查看评论配图", Modifier.size(88.dp).clip(KiyoriUiShapes.small).clickable { picture = url }, contentScale = ContentScale.Crop) }
        }
        if (showReplies && (comment.replyCount > 0 || comment.replies.isNotEmpty())) Surface(onClick = onReplies,
            modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                comment.replies.take(2).forEach { reply ->
                    Text("${reply.name}：${reply.message}", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                Text(if (comment.replyCount > 0) "查看 ${comment.replyCount} 条回复" else "查看回复", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        HorizontalDivider(Modifier.padding(top = 6.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
    picture?.takeIf { active }?.let { url -> KiyoriAlertDialog(onDismissRequest = { picture = null }, confirmButton = { TextButton(onClick = { picture = null }) { Text("关闭") } },
        text = { AsyncImage(url, "评论配图", Modifier.fillMaxWidth().heightIn(max = 480.dp), contentScale = ContentScale.Fit) }) }
}
