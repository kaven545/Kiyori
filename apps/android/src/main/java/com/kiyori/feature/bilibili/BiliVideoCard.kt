package com.kiyori.feature.bilibili

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import android.content.ClipData
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.platform.bilibili.BiliItem
import com.kiyori.ui.components.kiyoriIconColor
import java.util.Locale
import kotlinx.coroutines.launch

/** 用户参考图的双列卡片：封面无内边距，统计叠图，标题/作者区保持紧凑且不裁切大字体。 */
@Composable
internal fun BiliVideoCard(item: BiliItem, onOpen: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            if (item.cover.isNotBlank()) AsyncImage(item.cover, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            else Icon(if (item.folderId > 0) Icons.Outlined.Folder else Icons.Outlined.VideoLibrary, null,
                Modifier.align(Alignment.Center).size(40.dp), tint = kiyoriIconColor(Icons.Outlined.VideoLibrary))
            if (item.playCount != null || item.danmakuCount != null || item.duration.isNotBlank()) {
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))))
                    .padding(start = 7.dp, end = 7.dp, top = 16.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        item.playCount?.let { count -> CoverCount(Icons.Outlined.SmartDisplay, count, Modifier.weight(1f)) }
                        item.danmakuCount?.let { count -> CoverCount(Icons.Outlined.Subtitles, count, Modifier.weight(1f)) }
                    }
                    if (item.duration.isNotBlank()) Text(item.duration, style = MaterialTheme.typography.labelSmall,
                        color = Color.White, maxLines = 1)
                }
            }
        }
        Text(item.title, Modifier.padding(start = 9.dp, end = 9.dp, top = 10.dp), minLines = 2, maxLines = 2,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().padding(start = 9.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(if (item.folderId > 0) Icons.Outlined.Folder else Icons.Outlined.AccountBox, null,
                Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(item.description, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.MoreVert, "更多操作", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(if (item.folderId > 0) "打开收藏夹" else "播放或下载") },
                        leadingIcon = { Icon(Icons.Outlined.PlayCircle, null, tint = kiyoriIconColor(Icons.Outlined.PlayCircle)) },
                        onClick = { menu = false; onOpen() })
                    if (item.target.isNotBlank()) DropdownMenuItem(text = { Text("复制链接") },
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, tint = kiyoriIconColor(Icons.Outlined.ContentCopy)) },
                        onClick = {
                            val link = if (item.target.startsWith("ep") || item.target.startsWith("ss"))
                                "https://www.bilibili.com/bangumi/play/${item.target}" else "https://www.bilibili.com/video/${item.target}"
                            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", link))) }; menu = false
                        })
                }
            }
        }
    }
}

@Composable
private fun CoverCount(icon: androidx.compose.ui.graphics.vector.ImageVector, count: Long, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Icon(icon, null, Modifier.size(13.dp), tint = Color.White)
        Text(when {
            count >= 100_000_000 -> String.format(Locale.ROOT, "%.1f亿", count / 100_000_000.0)
            count >= 10_000 -> String.format(Locale.ROOT, "%.1f万", count / 10_000.0)
            else -> count.toString()
        }, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
