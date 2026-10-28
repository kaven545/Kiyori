package com.kiyori.feature.toolbox.screens.imagegeneration

import android.content.ClipData
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import com.kiyori.integration.anima.AnimaGenerationCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LocalImageGallery(refreshKey: String?, initialImage: String? = null, onReuse: (LocalImageRequest?, AnimaGenerationRequest?) -> Unit,
    onUseImage: (AnimaSavedImage) -> Unit, onSettings: () -> Unit) {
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
    var savedIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(refreshKey, reload) {
        loading = true
        try { images = withContext(Dispatchers.IO) { store.list(100) }; selected = selected.filter { id -> images.any { it.id == id } } }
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
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("作品", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
        Text("最近 100 张 · 原始 PNG 与生成参数 · 长按多选", style = MaterialTheme.typography.bodySmall)
        if (Build.VERSION.SDK_INT < 29) Text("保存到相册需要 Android 10；单张作品仍可保存到选定目录。", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(enabled = !busy && !pickerOpen && !loading, onClick = { reload++ }) { Text("刷新") }
            if (images.isNotEmpty()) TextButton(enabled = !busy && !pickerOpen, onClick = { selected = images.map { it.id } }) { Text("全选") }
            if (selected.isNotEmpty()) {
                TextButton(enabled = !busy && !pickerOpen && Build.VERSION.SDK_INT >= 29 && selected.any { it !in savedIds }, onClick = { val ids = selected.toList(); busy = true; scope.launch { saveToGallery(ids) } }) { Text("保存 ${selected.size} 张") }
                TextButton(enabled = !busy && !pickerOpen, onClick = { deleting = selected.toList() }) { Text("删除") }
                TextButton(enabled = !busy && !pickerOpen, onClick = { selected = emptyList() }) { Text("取消选择") }
            }
        }
        if (busy || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (images.isEmpty() && !loading) Text("还没有作品。成功生成后会自动保存在这里。", style = MaterialTheme.typography.bodyMedium)
        LazyVerticalGrid(GridCells.Adaptive(140.dp), modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(images, key = { it.id }) { image ->
                Card(Modifier.fillMaxWidth().combinedClickable(enabled = !busy && !pickerOpen,
                    onClick = { if (selected.isEmpty()) currentId = image.id else selected = if (image.id in selected) selected - image.id else selected + image.id },
                    onLongClick = { selected = if (image.id in selected) selected - image.id else selected + image.id })) {
                    Box {
                        AsyncImage(image.image, "作品缩略图", Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Crop)
                        if (selected.isNotEmpty()) Checkbox(image.id in selected, onCheckedChange = null, modifier = Modifier.align(Alignment.TopEnd))
                    }
                    Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                        .format(java.util.Date(image.metadata.lastModified())), Modifier.padding(10.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    currentId?.let { id ->
        var image by remember(id) { mutableStateOf<AnimaSavedImage?>(null) }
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
                        val parent = withContext(Dispatchers.IO) { org.json.JSONObject(found.metadata.readText(Charsets.UTF_8)).optString("parent_id") }
                        details += when {
                            parent.isNotEmpty() && parent != "null" -> " · 派生放大"
                            portable.aspectRatio != "1:1" -> " · 比例区域裁出"
                            else -> " · 原生画布"
                        }
                    }
                }
            } catch (failure: Exception) { details += " · 参数不可读取"; error = localImageFailure(failure) }
        }
        image?.let { chosen -> LocalImageViewer(chosen, details, onDismiss = { currentId = null },
            onSave = { currentId = null; busy = true; scope.launch { saveToGallery(listOf(chosen.id)) } }, reuseEnabled = local != null || harem != null,
            busy = busy || pickerOpen, saved = chosen.id in savedIds,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalImageViewer(image: AnimaSavedImage, details: String, onDismiss: () -> Unit, onSave: () -> Unit,
    onReuse: () -> Unit, onUseImage: () -> Unit, onSaveAs: () -> Unit, onShare: () -> Unit,
    reuseEnabled: Boolean = true, busy: Boolean = false, saved: Boolean = false, extraActions: @Composable () -> Unit = {}) {
    var scale by remember(image.id) { mutableFloatStateOf(1f) }
    var offset by remember(image.id) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 8f)
        offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else (offset + pan).let {
            androidx.compose.ui.geometry.Offset(it.x.coerceIn(-2000f, 2000f), it.y.coerceIn(-2000f, 2000f)) }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("作品预览", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().transformable(transform).pointerInput(image.id) {
                detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; offset = androidx.compose.ui.geometry.Offset.Zero })
            }, contentAlignment = Alignment.Center) {
                AsyncImage(image.image, "生成作品，可双指缩放和拖动，双击复位", Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                }, contentScale = ContentScale.Fit)
            }
            LocalImageViewerActions(details, busy, saved, reuseEnabled, onSave, onSaveAs, onShare, onReuse, onUseImage, extraActions)
        } }
    }
}

@Composable
internal fun LocalImageViewerActions(details: String, busy: Boolean, saved: Boolean, reuseEnabled: Boolean,
    onSave: () -> Unit, onSaveAs: () -> Unit, onShare: () -> Unit, onReuse: () -> Unit, onUseImage: () -> Unit,
    extraActions: @Composable () -> Unit = {}) {
    // 限制操作区高度并独立滚动，横屏或大字体时仍为图片保留预览空间。
    Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(details, style = MaterialTheme.typography.bodySmall)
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
