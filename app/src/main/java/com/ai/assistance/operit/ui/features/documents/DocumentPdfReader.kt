package com.ai.assistance.operit.ui.features.documents

import androidx.core.graphics.createBitmap
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class DocumentPdfPageSize(val width: Int, val height: Int)

/** PDF 使用一条连续的纵向列表；页码只是滚动位置投影，不再是正文的分页状态。 */
@Composable
internal fun DocumentPdfReader(file: File, initialPage: Int, onPageChanged: (Int) -> Unit,
    navigation: DocumentCanvasNavigation, busy: Boolean, onScroll: (Float, Boolean) -> Unit,
    onTap: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var openError by remember(file) { mutableStateOf<String?>(null) }
    val latestScroll by rememberUpdatedState(onScroll)
    val latestTap by rememberUpdatedState(onTap)
    val latestPageChanged by rememberUpdatedState(onPageChanged)
    val pages by produceState<List<DocumentPdfPageSize>>(emptyList(), file) {
        try { value = withContext(Dispatchers.IO) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    (0 until renderer.pageCount).map { index ->
                        currentCoroutineContext().ensureActive()
                        renderer.openPage(index).use { DocumentPdfPageSize(it.width, it.height) }
                    }
                }
            }
        } } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { openError = failure.message ?: "PDF 无法打开" }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val scrollConnection = remember(listState) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset, source: NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (source == NestedScrollSource.UserInput) {
                    latestScroll(consumed.y + available.y,
                        listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    LaunchedEffect(pages, listState) {
        if (pages.isNotEmpty() && initialPage in pages.indices) listState.scrollToItem(initialPage)
        snapshotFlow { listState.firstVisibleItemIndex }.distinctUntilChanged().collectLatest { index ->
            if (index in pages.indices) latestPageChanged(index)
        }
    }
    DisposableEffect(navigation) { onDispose { navigation.snapshot = DocumentCanvasNavigationSnapshot() } }
    SideEffect {
        navigation.snapshot = DocumentCanvasNavigationSnapshot(
            DocumentNavigationFacts(pages.isNotEmpty() && !busy, busy, listState.firstVisibleItemIndex,
                pages.size, scale = 1.0, minimum = 1.0, maximum = 1.0),
            invoke = { action ->
                when (action) {
                    DocumentNavigationAction.PREVIOUS -> scope.launch { listState.animateScrollToItem((listState.firstVisibleItemIndex - 1).coerceAtLeast(0)) }
                    DocumentNavigationAction.NEXT -> scope.launch { listState.animateScrollToItem((listState.firstVisibleItemIndex + 1).coerceAtMost((pages.size - 1).coerceAtLeast(0))) }
                    else -> Unit
                }
            })
    }
    if (pages.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (openError != null) Text(openError.orEmpty(), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
            else CircularProgressIndicator()
        }
        return
    }
    LazyColumn(state = listState, modifier = modifier.fillMaxSize().nestedScroll(scrollConnection)
        .pointerInput(file) { detectTapGestures { latestTap(false) } },
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(vertical = 8.dp)) {
        itemsIndexed(pages, key = { index, _ -> "pdf-page-$index" }) { index, size ->
            DocumentPdfPage(file, index, size)
        }
    }
}

@Composable
private fun DocumentPdfPage(file: File, index: Int, size: DocumentPdfPageSize) {
    var bitmap by remember(file, index) { mutableStateOf<Bitmap?>(null) }
    var error by remember(file, index) { mutableStateOf<String?>(null) }
    // Lazy 项离场时 RenderThread 可能仍持有上一帧；与 Office 瓦片相同，由 GC 回收，禁止提前 recycle。
    LaunchedEffect(file, index) {
        try {
            val rendered = withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        renderer.openPage(index).use { page ->
                            val factor = minOf(1800f / maxOf(page.width, page.height).coerceAtLeast(1),
                                kotlin.math.sqrt(3_000_000f / (page.width.toFloat() * page.height).coerceAtLeast(1f)))
                            createBitmap((page.width * factor).toInt().coerceAtLeast(1),
                                (page.height * factor).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(android.graphics.Color.WHITE)
                                page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            bitmap = rendered
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) { error = failure.message ?: "PDF 页面无法显示" }
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)
        .aspectRatio(size.width.toFloat() / size.height.coerceAtLeast(1)), contentAlignment = Alignment.Center) {
        when {
            bitmap != null -> Image(bitmap!!.asImageBitmap(), "第 ${index + 1} 页", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
            else -> CircularProgressIndicator()
        }
    }
}
