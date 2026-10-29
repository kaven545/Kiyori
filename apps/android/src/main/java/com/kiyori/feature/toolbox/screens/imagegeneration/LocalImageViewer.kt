package com.kiyori.feature.toolbox.screens.imagegeneration

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kiyori.data.anima.AnimaSavedImage
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.files.components.*

/** 复用文件管理的原图视口：区域解码、焦点缩放、边界拖动和相邻页预载共用一套实现。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalImageViewer(image: AnimaSavedImage, details: String, onDismiss: () -> Unit, onSave: () -> Unit,
    onReuse: () -> Unit, onUseImage: () -> Unit, onSaveAs: () -> Unit, onShare: () -> Unit,
    reuseEnabled: Boolean = true, busy: Boolean = false, saved: Boolean = false,
    queue: List<AnimaSavedImage> = listOf(image), onPage: (String) -> Unit = {}, onDelete: () -> Unit = {},
    parameters: String = "", message: String? = null, extraActions: @Composable () -> Unit = {}) {
    var chrome by rememberSaveable { mutableStateOf(true) }
    var info by rememberSaveable { mutableStateOf(false) }
    var imageState by remember { mutableStateOf<Triple<String, Boolean, String?>?>(null) }
    val pages = if (queue.any { it.id == image.id }) queue else listOf(image) + queue
    val position = pages.indexOfFirst { it.id == image.id }
    fun page(delta: Int) { if (!busy && !info) pages.getOrNull(position + delta)?.let { onPage(it.id) } }
    FileManagerCategoryTheme {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            val window = (LocalView.current.parent as DialogWindowProvider).window
            val lightNavigation = MaterialTheme.colorScheme.background.luminance() >= .5f
            DisposableEffect(window, chrome, info, lightNavigation) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = false
                bars.isAppearanceLightNavigationBars = (chrome || info) && lightNavigation
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (chrome || info) bars.show(WindowInsetsCompat.Type.systemBars()) else bars.hide(WindowInsetsCompat.Type.systemBars())
                onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
            }
            BackHandler(info) { info = false }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(factory = { OriginalImagePager(it) }, onRelease = { it.release() }, modifier = Modifier.fillMaxSize(), update = { view ->
                    view.onTap = { chrome = !chrome }
                    view.onPage = ::page
                    view.onState = { loading, error -> imageState = Triple(image.id, loading, error) }
                    fun AnimaSavedImage.page() = OriginalImagePage(Uri.fromFile(this.image), this.image.name)
                    view.bind(pages.getOrNull(position - 1)?.page(), image.page(), pages.getOrNull(position + 1)?.page(), !busy && !info)
                })
                imageState?.takeIf { it.first == image.id }?.let { (_, loading, error) ->
                    if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(30.dp), color = Color.White)
                    error?.let { Text(it, Modifier.align(Alignment.Center).padding(32.dp), color = Color.White) }
                }
                AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                    Surface(color = Color.Black.copy(alpha = .78f), contentColor = Color.White) {
                        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回作品") }
                                Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("作品预览", style = MaterialTheme.typography.titleMedium)
                                    Text(details, style = MaterialTheme.typography.bodySmall)
                                }
                                Text("${position + 1} / ${pages.size}", style = MaterialTheme.typography.labelMedium)
                            }
                            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            message?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                    Column {
                    if (pages.size > 1) Surface(color = Color.Black.copy(alpha = .78f), contentColor = Color.White) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            IconButton(enabled = !busy && position > 0, onClick = { page(-1) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一张作品") }
                            Text("${position + 1} / ${pages.size}", style = MaterialTheme.typography.labelLarge)
                            IconButton(enabled = !busy && position < pages.lastIndex, onClick = { page(1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "下一张作品") }
                        }
                    }
                    FileManagerCategorySelectionBar(listOf(
                        FileManagerCategoryBarAction("分享", Icons.Outlined.Share, WebSessionBrowserMenuTone.NETWORK_LOG, !busy, onShare),
                        FileManagerCategoryBarAction(if (saved) "已保存" else "保存", Icons.Outlined.SaveAlt, WebSessionBrowserMenuTone.ADD_BOOKMARK, !busy && !saved && android.os.Build.VERSION.SDK_INT >= 29, onSave),
                        FileManagerCategoryBarAction("复用", Icons.Outlined.AutoAwesome, WebSessionBrowserMenuTone.BOOKMARKS, !busy && reuseEnabled, onReuse),
                        FileManagerCategoryBarAction("删除", Icons.Outlined.DeleteOutline, WebSessionBrowserMenuTone.AD_MARKING, !busy, onDelete),
                        FileManagerCategoryBarAction("详情", Icons.Outlined.Info, WebSessionBrowserMenuTone.TOOLBOX, true) { info = true },
                    ))
                    }
                }
                if (info) ModalBottomSheet(onDismissRequest = { info = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                        Text("作品与生成参数", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleLarge)
                        LocalImageViewerActions(details, busy, saved, reuseEnabled, onSave, onSaveAs, onShare, onReuse, onUseImage, extraActions)
                        SelectionContainer {
                            Text(parameters.ifBlank { "没有可读取的生成参数。" }, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
