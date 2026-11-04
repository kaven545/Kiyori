package com.kiyori.feature.toolbox.screens.imagegeneration

import android.content.ClipData
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.shape.RoundedCornerShape
import com.kiyori.data.imagegeneration.LocalImageWorkspaceStore
import com.kiyori.ui.components.KiyoriCompactTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.data.anima.*
import com.kiyori.data.imagegeneration.LocalImageRequest
import com.kiyori.data.imagegeneration.LocalImageLibrary
import com.kiyori.data.imagegeneration.LocalImageExports
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CancellationException
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.integration.ai.anima.AnimaGenerationCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LocalImageGallery(refreshKey: String?, initialImage: String? = null, onReuse: (LocalImageRequest?, AnimaGenerationRequest?) -> Unit,
    onUseImage: (AnimaSavedImage) -> Unit, onSettings: () -> Unit, onLogs: () -> Unit = {}, onBack: () -> Unit = {},
    loadDispatcher: CoroutineDispatcher = Dispatchers.IO) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { AnimaResultStore(KiyoriPaths.animaResultsDir(context)) }
    val generation by remember(context) { AnimaGenerationCoordinator.get(context) }.state.collectAsState()
    var images by remember { mutableStateOf<List<AnimaSavedImage>>(emptyList()) }
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var currentId by rememberSaveable(initialImage) { mutableStateOf(initialImage) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<List<String>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    var savedIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val preferences = remember(context) { LocalImageWorkspaceStore(context) }
    var favorites by remember { mutableStateOf(preferences.favoriteImageIds()) }
    var filter by rememberSaveable { mutableStateOf("全部") }
    var menu by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    BackHandler(searching) { searching = false; query = "" }
    var favoriteBusy by remember { mutableStateOf(false) }
    fun toggleFavorite(id: String) {
        if (favoriteBusy) return
        val next = if (id in favorites) favorites - id else favorites + id
        favoriteBusy = true
        scope.launch {
            try { withContext(Dispatchers.IO) { preferences.saveFavoriteImageIds(next) }; favorites = next }
            catch (failure: Exception) { error = localImageFailure(failure) }
            finally { favoriteBusy = false }
        }
    }
    LaunchedEffect(refreshKey, reload) {
        loading = true
        try { images = withContext(loadDispatcher) { store.list(100) }; selected = selected.filter { id -> images.any { it.id == id } } }
        catch (failure: Exception) { error = localImageFailure(failure) }
        finally { loading = false }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        pickerOpen = false
        val id = pendingExportId; pendingExportId = null
        if (uri != null && id != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val job = coroutineContext
                        LocalImageExports.saveNewDocument(context, store.get(id).image, uri) { !job.isActive }
                    }
                    error = "已导出完整原始 PNG。"
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = "另存未完成，请检查所选目录。${localImageFailure(failure)}" }
                finally { busy = false }
            }
        }
    }
    suspend fun saveToGallery(ids: List<String>) {
        busy = true
        var completed = 0
        try {
            for (id in ids.filterNot { it in savedIds }) {
                withContext(Dispatchers.IO) {
                    val job = coroutineContext
                    LocalImageExports.saveToGallery(context, store.get(id).image, id) { !job.isActive }
                    // 发布和记账在同一不可取消段内完成，切页取消不能漏记已发布项而导致重试重复保存。
                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { savedIds = (savedIds + id).distinct(); completed++ }
                }
            }
            error = "已保存到 Pictures/Kiyori；本次会话已保存项会自动跳过。"
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = "本次已保存 $completed 张；其余保存未完成，可重试。${localImageFailure(failure)}" }
        finally { busy = false }
    }
    val visible = (if (newestFirst) images else images.reversed()).filter { image ->
        filter != "失败" && (filter != "收藏" || image.id in favorites) && (query.isBlank() || image.id.contains(query.trim(), true) ||
            java.time.Instant.ofEpochMilli(image.metadata.lastModified()).atZone(java.time.ZoneId.systemDefault()).toLocalDate().let { day ->
                day.toString().contains(query.trim()) || "${day.monthValue}月${day.dayOfMonth}日".contains(query.trim())
            })
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        LocalImageHeader(LocalImageTab.HISTORY, onBack, {}, {}) {
            com.kiyori.ui.components.KiyoriTopBarIconButton(onClick = { searching = !searching; if (!searching) query = ""; selected = emptyList() }) {
                Icon(Icons.Outlined.Search, "搜索作品")
            }
            Box {
                com.kiyori.ui.components.KiyoriTopBarIconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "历史操作") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(if (newestFirst) "最早在前 ↑" else "最新在前 ↓") }, onClick = { newestFirst = !newestFirst; menu = false })
                    DropdownMenuItem(text = { Text("刷新") }, enabled = !busy && !pickerOpen && !loading, onClick = { reload++; menu = false })
                    DropdownMenuItem(text = { Text("全选") }, enabled = visible.isNotEmpty() && !busy && !pickerOpen,
                        onClick = { selected = visible.map { it.id }; menu = false })
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (searching) KiyoriCompactTextField(query, { query = it.take(128); selected = emptyList() }, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("搜索作品编号或日期") }, singleLine = true, shape = MaterialTheme.shapes.medium,
            trailingIcon = { IconButton(onClick = { query = ""; searching = false }) { Icon(Icons.Outlined.Close, "关闭作品搜索") } })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("全部", "成功", "失败", "收藏").forEach { value ->
                FilterChip(filter == value, { filter = value; selected = emptyList() }, label = { Text(value) })
            }
        }
        Text("最近 100 张 · 原始 PNG", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (Build.VERSION.SDK_INT < 29) Text("保存到相册需要 Android 10；单张作品仍可保存到选定目录。", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (selected.isNotEmpty()) {
                TextButton(enabled = !busy && !pickerOpen && Build.VERSION.SDK_INT >= 29 && selected.any { it !in savedIds }, onClick = { val ids = selected.toList(); busy = true; scope.launch { saveToGallery(ids) } }) { Text("保存 ${selected.size} 张") }
                TextButton(enabled = !busy && !pickerOpen, onClick = { deleting = selected.toList() }) { Text("删除") }
                TextButton(enabled = !busy && !pickerOpen, onClick = { selected = emptyList() }) { Text("取消选择") }
            }
        }
        if (busy || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (filter == "失败") {
            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (generation.errorCode != null) "最近一次生成失败" else "当前没有失败任务", style = MaterialTheme.typography.titleSmall)
                generation.errorCode?.let { Text(localImageError(it), style = MaterialTheme.typography.bodySmall) }
                Text("失败任务没有作品图片；阶段、错误与已有记录可在诊断日志中查看。", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onLogs) { Text("查看失败诊断") }
            } }
        } else if (images.isEmpty() && !loading) Text("还没有作品。成功生成后会自动保存在这里。", style = MaterialTheme.typography.bodyMedium)
        else if (filter == "收藏" && images.none { it.id in favorites }) Text("暂无收藏，在作品详情中点击收藏。", style = MaterialTheme.typography.bodyMedium)
        else if (visible.isEmpty() && !loading) Text("没有匹配的作品。", style = MaterialTheme.typography.bodyMedium)
        LazyVerticalGrid(GridCells.Adaptive(140.dp), modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val today = java.time.LocalDate.now()
            visible.groupBy { java.time.Instant.ofEpochMilli(it.metadata.lastModified()).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
                .forEach { (day, group) ->
                item(key = "date-$day", span = { GridItemSpan(maxLineSpan) }) {
                    Text(when (day) { today -> "今天"; today.minusDays(1) -> "昨天"; else -> "${if (day.year == today.year) "" else "${day.year}年"}${day.monthValue}月${day.dayOfMonth}日" },
                        Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
                }
                items(group, key = { it.id }) { image ->
                Card(Modifier.fillMaxWidth().combinedClickable(enabled = !busy && !pickerOpen,
                    onClick = { if (selected.isEmpty()) { error = null; currentId = image.id } else selected = if (image.id in selected) selected - image.id else selected + image.id },
                    onLongClick = { selected = if (image.id in selected) selected - image.id else selected + image.id }), shape = RoundedCornerShape(14.dp)) {
                    Box {
                        AsyncImage(image.image, "作品缩略图", Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Crop)
                        if (selected.isNotEmpty()) Checkbox(image.id in selected, onCheckedChange = null, modifier = Modifier.align(Alignment.TopEnd))
                        else if (image.id in favorites) Icon(Icons.Outlined.Favorite, "已收藏", Modifier.align(Alignment.TopEnd).padding(8.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            } }
        }
    } }
    currentId?.let { id ->
        // 分页时先展示列表中已知的原图，参数在后台核对；不能因参数 I/O 重建整个 Dialog。
        var image by remember(id) { mutableStateOf(images.firstOrNull { it.id == id }) }
        var local by remember(id) { mutableStateOf<LocalImageRequest?>(null) }
        var harem by remember(id) { mutableStateOf<AnimaGenerationRequest?>(null) }
        var details by remember(id) { mutableStateOf("") }
        LaunchedEffect(id) {
            try {
                val found = withContext(Dispatchers.IO) { store.get(id) }
                image = found
                details = withContext(Dispatchers.IO) { LocalImageLibrary.resultDimensions(found.image).let { "${it.first} × ${it.second}" } }
                withContext(Dispatchers.IO) {
                val portable = store.localParameters(id)
                val old = if (portable == null) store.parameters(id).request else null
                portable to old
                }.let { (portable, old) -> local = portable; harem = old
                    details += " · ${portable?.steps ?: old?.steps} 步 · 种子 ${portable?.seed ?: old?.seed}"
                    if (portable != null) {
                        val metadata = withContext(Dispatchers.IO) { org.json.JSONObject(found.metadata.readText(Charsets.UTF_8)) }
                        val parent = metadata.optString("parent_id")
                        details += when {
                            parent.isNotEmpty() && parent != "null" && metadata.optInt("width") == portable.outputWidth &&
                                metadata.optInt("height") == portable.outputHeight && portable.colorCorrection > 0 -> " · 色彩校正 ${portable.colorCorrection}"
                            parent.isNotEmpty() && parent != "null" -> " · 派生放大"
                            portable.animaFlexible || portable.animaNativeGlobal -> " · 全局原生扩散"
                            portable.animaNativeTiled -> " · 旧局部分块"
                            portable.aspectRatio != "1:1" -> " · 比例区域裁出"
                            else -> " · 原生画布"
                        }
                    }
                }
            } catch (failure: Exception) { details += " · 参数不可读取"; error = localImageFailure(failure) }
        }
        image?.let { chosen -> LocalImageViewer(chosen, details, onDismiss = { currentId = null },
            onSave = { busy = true; scope.launch { saveToGallery(listOf(chosen.id)) } }, reuseEnabled = local != null || harem != null,
            busy = busy || pickerOpen, saved = chosen.id in savedIds,
            queue = images, onPage = { error = null; currentId = it }, message = error,
            parameters = buildString {
                local?.let { append("模型：${it.format.title}\n采样器：${it.scheduler}\nCFG：${it.cfg}\n\n画面描述\n${it.prompt}\n\n负面描述\n${it.negativePrompt.ifBlank { "未填写" }}") }
                harem?.let { append("画面描述\n${it.prompt}") }
            },
            onDelete = { currentId = null; deleting = listOf(chosen.id) },
            onSaveAs = { pendingExportId = chosen.id; pickerOpen = true; export.launch("Kiyori-${chosen.id}.png") },
            onShare = {
                busy = true
                scope.launch {
                    var copy: File? = null
                    var handedOff = false
                    try {
                        val uri = withContext(Dispatchers.IO) {
                            val target = File(KiyoriPaths.imageProcessingShareDir(context), "${java.util.UUID.randomUUID()}.png")
                            copy = target; chosen.image.copyTo(target)
                            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
                        }
                        val intent = Intent(Intent.ACTION_SEND).apply { type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = ClipData.newRawUri("图片", uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                        context.startActivity(Intent.createChooser(intent, "分享原始 PNG")); handedOff = true
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = localImageFailure(failure) }
                    finally { if (!handedOff) withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { copy?.delete() }; busy = false }
                }
            },
            onReuse = { onReuse(local, harem); currentId = null },
            onUseImage = { onUseImage(chosen); currentId = null }, extraActions = {
                TextButton(enabled = !favoriteBusy, onClick = { toggleFavorite(chosen.id) }) {
                    Icon(if (chosen.id in favorites) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text(if (chosen.id in favorites) "取消收藏" else "收藏作品")
                }
                com.kiyori.feature.toolbox.screens.anima.AnimaOutputCopyActions(chosen, generation, generation.running || busy) {
                    currentId = null; onSettings()
                }
            }) }
    }
    deleting?.let { ids -> AlertDialog(onDismissRequest = { if (!busy) deleting = null }, title = { Text("删除 ${ids.size} 张作品？") },
        text = { Text("删除本机原图和参数，无法撤销。已导出的副本保留；确认后生成的新作品不在本次范围内。") },
        confirmButton = { TextButton(enabled = !busy, onClick = { scope.launch {
            busy = true
            val removed = mutableSetOf<String>()
            try { withContext(Dispatchers.IO) { ids.forEach { store.delete(it); removed += it } }; error = "已删除 ${removed.size} 张作品。" }
            catch (failure: Exception) { if (failure is AnimaResultDeletionException) removed += failure.removedId; error = localImageFailure(failure) }
            finally { AnimaGenerationCoordinator.get(context).forgetDeletedResults(removed); deleting = null; selected = selected.filterNot { it in removed }; busy = false; reload++ }
        } }) { Text("确认删除") } }, dismissButton = { TextButton(enabled = !busy, onClick = { deleting = null }) { Text("取消") } }) }
}

@Composable
internal fun LocalImageViewerActions(details: String, busy: Boolean, saved: Boolean, reuseEnabled: Boolean,
    onSave: () -> Unit, onSaveAs: () -> Unit, onShare: () -> Unit, onReuse: () -> Unit, onUseImage: () -> Unit,
    extraActions: @Composable () -> Unit = {}) {
    // 限制操作区高度并独立滚动，横屏或大字体时仍为图片保留预览空间。
    Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer { Text(details, style = MaterialTheme.typography.bodySmall) }
        extraActions()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && !saved && Build.VERSION.SDK_INT >= 29, onClick = onSave) { Text(if (saved) "已保存到相册" else "保存到相册") }
            OutlinedButton(enabled = !busy, onClick = onSaveAs) { Text("另存原始 PNG") }
            OutlinedButton(enabled = !busy, onClick = onShare) { Text("分享") }
            OutlinedButton(enabled = !busy && reuseEnabled, onClick = onReuse) { Text("复用参数") }
            TextButton(enabled = !busy, onClick = onUseImage) { Text("送往图生图") }
        }
    }
}
