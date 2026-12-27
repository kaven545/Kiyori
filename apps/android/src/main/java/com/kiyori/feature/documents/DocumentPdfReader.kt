package com.kiyori.feature.documents

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

private data class DocumentPdfPageSize(val width: Int, val height: Int)

/**
 * WPS 级连续 PDF 查看器：
 * - 后台按当前页向外预渲染整份文档（短中篇一次性全部驻留内存缓存），滑动无白屏。
 * - 支持双击缩放、工具抽屉缩放预设、纸张阴影、护眼柔和滤镜与浮动页码胶囊。
 */
@Composable
internal fun DocumentPdfReader(
    file: File,
    initialPage: Int,
    onPageChanged: (Int) -> Unit,
    navigation: DocumentCanvasNavigation,
    busy: Boolean,
    onScroll: (Float, Boolean) -> Unit,
    onTap: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onRequestPageJump: () -> Unit = {},
    ink: DocumentInkState = DocumentInkState(),
    inkPreferences: DocumentInkPreferences = DocumentInkPreferences(),
    onInkStroke: (DocumentInkStroke) -> Unit = {},
    onEraseInk: (Int, List<DocumentInkPoint>) -> Unit = { _, _ -> },
) {
    var openError by remember(file) { mutableStateOf<String?>(null) }
    var zoomScale by remember(file) { mutableFloatStateOf(1f) }
    var panX by remember(file) { mutableFloatStateOf(0f) }
    var eyeCareFilter by remember(file) { mutableStateOf(false) }
    var hudVisible by remember(file) { mutableStateOf(false) }
    var hudCounter by remember(file) { mutableIntStateOf(0) }
    val darkTheme = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val reducedMotion = rememberKiyoriReducedMotion()
    val latestScroll by rememberUpdatedState(onScroll)
    val latestTap by rememberUpdatedState(onTap)
    val latestPageChanged by rememberUpdatedState(onPageChanged)

    val pages by produceState<List<DocumentPdfPageSize>>(emptyList(), file) {
        try {
            value = withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        (0 until renderer.pageCount).map { index ->
                            currentCoroutineContext().ensureActive()
                            renderer.openPage(index).use { DocumentPdfPageSize(it.width, it.height) }
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            openError = failure.message ?: "PDF 无法打开"
        }
    }

    val pageBitmaps = remember(file) { mutableStateMapOf<Int, Bitmap>() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // 单一 PdfRenderer 后台预渲染：从当前可见页向外扩散预渲染最多 40 页，避免滑动一页渲染一页。
    LaunchedEffect(file, pages, listState.firstVisibleItemIndex) {
        if (pages.isEmpty()) return@LaunchedEffect
        val order = documentOfficePageRenderOrder(listState.firstVisibleItemIndex, pages.size, maxPages = 40)
        val missing = order.filterNot { pageBitmaps.containsKey(it) }
        if (missing.isEmpty()) return@LaunchedEffect
        try {
            withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        for (index in missing) {
                            currentCoroutineContext().ensureActive()
                            if (index >= renderer.pageCount) continue
                            val rendered = renderer.openPage(index).use { page ->
                                val maxSide = if (pages.size <= 25) 1800f else 1440f
                                val factor = minOf(
                                    maxSide / maxOf(page.width, page.height).coerceAtLeast(1),
                                    kotlin.math.sqrt(2_800_000f / (page.width.toFloat() * page.height).coerceAtLeast(1f)),
                                )
                                createBitmap(
                                    (page.width * factor).toInt().coerceAtLeast(1),
                                    (page.height * factor).toInt().coerceAtLeast(1),
                                    Bitmap.Config.ARGB_8888,
                                ).also {
                                    it.eraseColor(android.graphics.Color.WHITE)
                                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                            withContext(Dispatchers.Main.immediate) {
                                pageBitmaps[index] = rendered
                                // 保持有界内存，淘汰远离当前视口的旧页
                                if (pageBitmaps.size > 44) {
                                    val anchor = listState.firstVisibleItemIndex
                                    val farthest = pageBitmaps.keys.maxByOrNull { kotlin.math.abs(it - anchor) }
                                    if (farthest != null && farthest != index) pageBitmaps.remove(farthest)
                                }
                            }
                            yield()
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (pageBitmaps.isEmpty()) openError = failure.message ?: "PDF 页面无法显示"
        }
    }

    val scrollConnection = remember(listState) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (source == NestedScrollSource.UserInput) {
                    latestScroll(
                        consumed.y + available.y,
                        listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0,
                    )
                    hudCounter++
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }

    LaunchedEffect(hudCounter) {
        if (hudCounter > 0) {
            hudVisible = true
            delay(1600)
            hudVisible = false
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
            facts = DocumentNavigationFacts(
                ready = pages.isNotEmpty() && !busy,
                busy = busy,
                index = listState.firstVisibleItemIndex,
                count = pages.size,
                scale = zoomScale.toDouble(),
                minimum = 1.0,
                maximum = 4.0,
            ),
            zoomPercent = (zoomScale * 100f).roundToInt(),
            invoke = { action ->
                when (action) {
                    DocumentNavigationAction.PREVIOUS -> scope.launch {
                        listState.animateScrollToItem((listState.firstVisibleItemIndex - 1).coerceAtLeast(0))
                        hudCounter++
                    }
                    DocumentNavigationAction.NEXT -> scope.launch {
                        listState.animateScrollToItem((listState.firstVisibleItemIndex + 1).coerceAtMost((pages.size - 1).coerceAtLeast(0)))
                        hudCounter++
                    }
                    DocumentNavigationAction.ZOOM_IN -> { zoomScale = (zoomScale * 1.25f).coerceIn(1f, 4f); hudCounter++ }
                    DocumentNavigationAction.ZOOM_OUT -> {
                        zoomScale = (zoomScale * 0.8f).coerceIn(1f, 4f)
                        if (zoomScale <= 1.01f) panX = 0f
                        hudCounter++
                    }
                    DocumentNavigationAction.FIT -> { zoomScale = 1f; panX = 0f; hudCounter++ }
                    else -> Unit
                }
            },
            seek = { fraction ->
                val target = documentOfficePageFromFraction(fraction, pages.size.coerceAtLeast(1))
                scope.launch { listState.scrollToItem(target); hudCounter++ }
            },
            jumpToPage = { pageIdx ->
                if (pages.isNotEmpty()) scope.launch {
                    listState.scrollToItem(pageIdx.coerceIn(0, pages.lastIndex))
                    hudCounter++
                }
            },
            setZoomRatio = { ratio ->
                zoomScale = ratio.toFloat().coerceIn(1f, 4f)
                if (zoomScale <= 1.01f) panX = 0f
                hudCounter++
            },
            eyeCareFilter = eyeCareFilter,
            toggleEyeCareFilter = { eyeCareFilter = !eyeCareFilter },
            preRenderedPages = pageBitmaps.size,
            totalPages = pages.size,
        )
    }

    if (pages.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (openError != null) Text(openError.orEmpty(), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
            else CircularProgressIndicator()
        }
        return
    }

    val deskColor = if (darkTheme) Color(0xFF16181D) else Color(0xFFECEEF2)
    DocumentPdfReaderFrame(
        modifier = modifier.fillMaxSize().background(deskColor),
        showInkLimit = inkPreferences.enabled && pages.size > DOCUMENT_INK_PAGE_LIMIT,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollConnection)
                .pointerInput(file) {
                    detectTapGestures(
                        onTap = { latestTap(false) },
                        onDoubleTap = {
                            zoomScale = if (zoomScale > 1.3f) 1f else 2f
                            if (zoomScale <= 1.01f) panX = 0f
                            hudCounter++
                        },
                    )
                }
                .pointerInput(file) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (zoom != 1f || zoomScale > 1.01f) {
                            zoomScale = (zoomScale * zoom).coerceIn(1f, 4f)
                            if (zoomScale > 1.01f) {
                                val maxPan = size.width * (zoomScale - 1f) / 2f
                                panX = (panX + pan.x).coerceIn(-maxPan, maxPan)
                            } else {
                                panX = 0f
                            }
                            hudCounter++
                        }
                    }
                }
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panX
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(pages, key = { index, _ -> "pdf-page-$index" }) { index, size ->
                val bitmap = pageBitmaps[index]
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .shadow(2.dp, KiyoriUiShapes.extraSmall)
                        .background(Color.White)
                        .aspectRatio(size.width.toFloat() / size.height.coerceAtLeast(1)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap.asImageBitmap(),
                            "第 ${index + 1} 页",
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    } else {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    }
                    if (canStoreDocumentInkPage(index)) {
                        DocumentInkLayer(index, ink, inkPreferences, onInkStroke, onEraseInk)
                    }
                }
            }
        }

        if (eyeCareFilter) {
            Box(Modifier.fillMaxSize().background(Color(0x1DF2DFB4)))
        }

        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            exit = fadeOut(KiyoriMotion.standardEffectsSpec(reducedMotion)),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 14.dp),
        ) {
            Surface(
                shape = KiyoriUiShapes.pill,
                color = Color(0xCC1E222B),
                contentColor = Color.White,
                modifier = Modifier.clickable(onClick = onRequestPageJump),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${listState.firstVisibleItemIndex + 1} / ${pages.size}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    if (zoomScale > 1.02f) {
                        Text("${(zoomScale * 100f).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
                    }
                }
            }
        }
    }
}

/** 提示放在缩放画布外，避免遮挡最后一页或随滚动反复改变纸张视口。 */
@Composable
private fun DocumentPdfReaderFrame(
    modifier: Modifier,
    showInkLimit: Boolean,
    content: @Composable BoxScope.() -> Unit,
) {
    Column(modifier) {
        if (showInkLimit) {
            Text(
                text = "仅前 ${DOCUMENT_INK_PAGE_LIMIT} 页支持批注，后续页面可继续阅读",
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        // 放大后的图层可能越过自身布局边界，不能盖住批注提示。
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds(), content = content)
    }
}
