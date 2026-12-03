package com.kiyori.feature.documents

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 办公画布的多层渲染计划（纯 JVM 可测逻辑，不依赖 Android Bitmap 或 Compose）。
 *
 * 设计目标：
 * 1. Word / PPT 以“整页单次绘制（Whole-Page Layer）”为底图，打开后先绘制当前可见页，
 *    随即按预算预渲染邻页；旧图保留到对应新页就绪，实际闪烁和帧率仍需现场验证。
 * 2. 缩放采用量化档位（Quantized Scale Tiers），捏合过程中直接由 GPU 缩放已有底图，
 *    缩放跨档或停稳后才按 768px 大瓦片叠加高清细节层，避免逐帧冲刷瓦片缓存。
 * 3. Excel 表格优先绘制当前视口，随后立即预渲染周边一屏 Overscan 区域，
 *    常规表格打开后一次性覆盖全部已用数据区。
 */
internal const val OFFICE_DETAIL_TILE_PIXELS = 768
internal const val OFFICE_WHOLE_PAGE_CACHE_BYTES = 96L * 1024 * 1024
internal const val OFFICE_DETAIL_TILE_CACHE_BYTES = 48L * 1024 * 1024
internal const val OFFICE_DETAIL_ZOOM_THRESHOLD = 1.28

/** 流式长页的整页底图受像素预算缩小，默认字号也必须由可见区域细节瓦片保证清晰度。 */
internal fun documentOfficeNeedsDetailTiles(mobileLayout: Boolean, scale: Double, fitScale: Double): Boolean =
    mobileLayout || scale > fitScale * OFFICE_DETAIL_ZOOM_THRESHOLD

private val OFFICE_ZOOM_MULTIPLIERS = doubleArrayOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 3.0, 4.0, 6.0, 8.0)

/**
 * 将连续双指缩放比例量化到离散渲染档位，防止每次 0.01 的缩放抖动都触发整屏重绘。
 * 返回值始终落在 `[minimumScale, maximumScale]` 范围内且不小于 `baseScale * 0.5`。
 */
internal fun documentOfficeQuantizedScale(
    scale: Double,
    baseScale: Double,
    minimumScale: Double,
    maximumScale: Double,
): Double {
    require(scale.isFinite() && scale > 0 && baseScale.isFinite() && baseScale > 0)
    require(minimumScale.isFinite() && minimumScale > 0 && maximumScale >= minimumScale)
    val ratio = scale / baseScale
    val chosenMultiplier = OFFICE_ZOOM_MULTIPLIERS.firstOrNull { it >= ratio * 0.94 } ?: OFFICE_ZOOM_MULTIPLIERS.last()
    return (baseScale * chosenMultiplier).coerceIn(minimumScale, maximumScale)
}

/**
 * 为整页预渲染计算单页像素宽度上限。
 * - 短文档（<= 25 页）：使用全视口宽度（上限 1200 px），每一页都是高清全分辨率。
 * - 中等文档（26–60 页）：适度收敛到 960 px，降低后台预热成本，常驻页数仍由字节预算决定。
 * - 超长文档（> 60 页）：收敛到 800 px，淘汰后在再次可见时补画，放大或静止时再叠加高清层。
 */
internal fun documentOfficeWholePageMaxWidth(viewportWidthPx: Int, pageCount: Int): Int {
    val safeViewport = viewportWidthPx.coerceAtLeast(360)
    val tierCap = when {
        pageCount <= 25 -> 1200
        pageCount <= 60 -> 960
        else -> 800
    }
    return min(safeViewport, tierCap).coerceIn(360, DocumentOfficeEngineLimits.maxTileDimension)
}

/**
 * 构造单页（Word 纸张或 PPT 幻灯片）的整页单次 LOK 绘制请求。
 * 严格约束在 `maxTileDimension (2048)` 与 `maxTilePixels (2048×2048)` 以内，保持原始宽高比不变形。
 */
internal fun documentOfficeWholePageRequest(
    generation: Long,
    renderRevision: Long,
    part: Int,
    leftTwips: Int,
    topTwips: Int,
    widthTwips: Int,
    heightTwips: Int,
    targetPixelWidth: Int,
): DocumentOfficeTileRequest {
    require(widthTwips > 0 && heightTwips > 0 && targetPixelWidth > 0)
    var pixelWidth = targetPixelWidth.toDouble()
    var pixelHeight = pixelWidth * heightTwips.toDouble() / widthTwips.toDouble()
    val maxDim = DocumentOfficeEngineLimits.maxTileDimension.toDouble()
    if (pixelWidth > maxDim || pixelHeight > maxDim) {
        val shrink = min(maxDim / pixelWidth, maxDim / pixelHeight)
        pixelWidth *= shrink
        pixelHeight *= shrink
    }
    val maxPixels = DocumentOfficeEngineLimits.maxTilePixels.toDouble()
    if (pixelWidth * pixelHeight > maxPixels) {
        val shrink = sqrt(maxPixels / (pixelWidth * pixelHeight))
        pixelWidth *= shrink
        pixelHeight *= shrink
    }
    val finalW = pixelWidth.roundToInt().coerceIn(1, DocumentOfficeEngineLimits.maxTileDimension)
    val finalH = pixelHeight.roundToInt().coerceIn(1, DocumentOfficeEngineLimits.maxTileDimension)
    return DocumentOfficeTileRequest(
        generation = generation,
        renderRevision = renderRevision,
        part = part,
        leftTwips = leftTwips,
        topTwips = topTwips,
        widthTwips = widthTwips,
        heightTwips = heightTwips,
        pixelWidth = finalW,
        pixelHeight = finalH,
    ).also { it.validate() }
}

/**
 * 计算从当前阅读页向外扩散的整文档预渲染顺序。
 * 顺序规则：当前页 -> 下一页 -> 上一页 -> 后第2页 -> 前第2页 ...
 * 确保首屏立刻显示、向下翻页零等待，并最终覆盖整份文档（受 [maxPages] 限制防止极端千页文档耗尽内存）。
 */
internal fun documentOfficePageRenderOrder(
    currentPage: Int,
    pageCount: Int,
    maxPages: Int = 120,
): List<Int> {
    if (pageCount <= 0 || maxPages <= 0) return emptyList()
    val anchor = currentPage.coerceIn(0, pageCount - 1)
    val limit = min(pageCount, maxPages)
    val result = ArrayList<Int>(limit)
    result += anchor
    var delta = 1
    while (result.size < limit && (anchor + delta < pageCount || anchor - delta >= 0)) {
        if (anchor + delta < pageCount && result.size < limit) result += anchor + delta
        if (anchor - delta >= 0 && result.size < limit) result += anchor - delta
        delta++
    }
    return result
}

/**
 * 为 Calc 工作表（或任意大画布）计算“可见视口优先 + 周边一屏 Overscan 预渲染”的去重请求序列。
 * 先返回全部当前可见瓦片（按距视口中心由近及远），再追加四周预渲染瓦片（不重复）。
 */
internal fun documentOfficeOverscanRequests(
    grid: DocumentOfficeTileGrid,
    generation: Long,
    renderRevision: Long,
    part: Int,
    leftTwips: Double,
    topTwips: Double,
    viewportWidthTwips: Double,
    viewportHeightTwips: Double,
    visibleBudget: Int = 48,
    overscanBudget: Int = 64,
): List<DocumentOfficeTileRequest> {
    if (viewportWidthTwips <= 0 || viewportHeightTwips <= 0) return emptyList()
    val visLeft = floor(leftTwips).toInt().coerceAtLeast(0)
    val visTop = floor(topTwips).toInt().coerceAtLeast(0)
    val visWidth = ceil(viewportWidthTwips).toInt().coerceAtLeast(1)
    val visHeight = ceil(viewportHeightTwips).toInt().coerceAtLeast(1)
    val visible = grid.requests(generation, renderRevision, part, visLeft, visTop, visWidth, visHeight, visibleBudget)
    val seen = HashSet<DocumentOfficeTileKey>(visible.size * 2)
    visible.forEach { seen += grid.keyOf(part, it) }

    val padX = viewportWidthTwips * 0.75
    val padY = viewportHeightTwips * 1.25
    val extLeft = floor((leftTwips - padX).coerceAtLeast(0.0)).toInt()
    val extTop = floor((topTwips - padY).coerceAtLeast(0.0)).toInt()
    val extRight = ceil(leftTwips + viewportWidthTwips + padX).toDouble()
    val extBottom = ceil(topTwips + viewportHeightTwips + padY).toDouble()
    val extWidth = (extRight - extLeft).toInt().coerceAtLeast(1)
    val extHeight = (extBottom - extTop).toInt().coerceAtLeast(1)
    val expanded = grid.requests(
        generation,
        renderRevision,
        part,
        extLeft,
        extTop,
        extWidth,
        extHeight,
        min(256, visibleBudget + overscanBudget),
    )
    return buildList(visible.size + overscanBudget) {
        addAll(visible)
        var added = 0
        for (req in expanded) {
            if (added >= overscanBudget) break
            if (seen.add(grid.keyOf(part, req))) {
                add(req)
                added++
            }
        }
    }
}

/** 整页底图缓存键：只绑定页索引（Word 为页号，PPT 为 part）与目标像素尺寸。 */
internal data class DocumentOfficePageKey(val index: Int, val pixelWidth: Int, val pixelHeight: Int)

/**
 * 面向办公渲染的两级位图缓存，避免滑动或 LOK 瞬时失效时清空画面。
 *
 * - `wholePages`: Word/PPT 整页底图（按字节预算 LRU，默认 96 MiB）。
 * - `detailTiles`: 高清放大瓦片与 Excel 网格瓦片（按字节预算 LRU，默认 48 MiB）。
 * - 同一文档发生 `renderRevision` 递增时，将上一修订的快照短暂保留为 fallback，
 *   按页合并且只在该页新图入库后替换，避免连续修订时丢失尚未重绘的其他页。
 * - 淘汰的位图交由 GC 回收，禁止调用 `Bitmap.recycle()` 影响 RenderThread。
 */
internal class DocumentOfficeBitmapStore<T>(
    private val wholePageMaxBytes: Long = OFFICE_WHOLE_PAGE_CACHE_BYTES,
    private val detailTileMaxBytes: Long = OFFICE_DETAIL_TILE_CACHE_BYTES,
    private val bytesOf: (T) -> Int,
) {
    private class Entry<T>(val value: T, val bytes: Int)

    private val wholePages = LinkedHashMap<DocumentOfficePageKey, Entry<T>>(32, 0.75f, true)
    private val detailTiles = LinkedHashMap<DocumentOfficeTileKey, Entry<T>>(64, 0.75f, true)
    private var wholePageBytes = 0L
    private var detailTileBytes = 0L

    private val fallbackWholePages = LinkedHashMap<Int, Entry<T>>(32, 0.75f, true)
    private val fallbackDetailTiles = LinkedHashMap<DocumentOfficeTileKey, Entry<T>>(64, 0.75f, true)

    var generation: Long = -1L
        private set
    var renderRevision: Long = -1L
        private set

    fun retain(generation: Long, renderRevision: Long) {
        // 迟到的渲染任务不能把缓存修订倒退；负代际仅用于明确释放。
        if (generation == this.generation && renderRevision < this.renderRevision) return
        if (generation == this.generation && renderRevision == this.renderRevision) return
        if (generation == this.generation && this.renderRevision >= 0) {
            // 尺寸不属于页身份；只替换有新图的页，其他页跨多次修订继续保留。
            for ((key, entry) in wholePages) fallbackWholePages[key.index] = entry
            fallbackDetailTiles.putAll(detailTiles)
        } else {
            fallbackWholePages.clear()
            fallbackDetailTiles.clear()
        }
        this.generation = generation
        this.renderRevision = renderRevision
        wholePages.clear()
        detailTiles.clear()
        wholePageBytes = 0L
        detailTileBytes = 0L
        trimWholePages()
        trimDetailTiles()
    }

    fun clearFallback() {
        fallbackWholePages.clear()
        fallbackDetailTiles.clear()
    }

    fun getWholePage(key: DocumentOfficePageKey): T? = wholePages[key]?.value

    fun putWholePage(key: DocumentOfficePageKey, value: T) {
        if (bytesOf(value).toLong() > wholePageMaxBytes) return
        // 每页只保留最近一次像素尺寸；拒收超预算图时仍保留旧图。
        wholePages.keys.filter { it.index == key.index }.forEach { old ->
            wholePageBytes -= requireNotNull(wholePages.remove(old)).bytes
        }
        putBounded(wholePages, key, value, wholePageMaxBytes, { wholePageBytes }, { wholePageBytes = it })
        fallbackWholePages.remove(key.index)
        trimWholePages()
    }

    fun getDetailTile(key: DocumentOfficeTileKey): T? = detailTiles[key]?.value

    fun putDetailTile(key: DocumentOfficeTileKey, value: T) {
        if (bytesOf(value).toLong() > detailTileMaxBytes) return
        putBounded(detailTiles, key, value, detailTileMaxBytes, { detailTileBytes }, { detailTileBytes = it })
        fallbackDetailTiles.remove(key)
        trimDetailTiles()
    }

    /** 返回某页最佳可用的整页位图（优先当前修订，无则回退同文档上一修订过渡图）。 */
    fun bestWholePage(index: Int): T? {
        wholePages.keys.firstOrNull { it.index == index }?.let { return wholePages[it]?.value }
        fallbackWholePages[index]?.let { return it.value }
        return null
    }

    private fun trimWholePages() {
        var bytes = wholePageBytes + fallbackWholePages.values.sumOf { it.bytes.toLong() }
        val iterator = fallbackWholePages.entries.iterator()
        while (bytes > wholePageMaxBytes && iterator.hasNext()) {
            bytes -= iterator.next().value.bytes
            iterator.remove()
        }
    }

    private fun trimDetailTiles() {
        var bytes = detailTileBytes + fallbackDetailTiles.values.sumOf { it.bytes.toLong() }
        val iterator = fallbackDetailTiles.entries.iterator()
        while (bytes > detailTileMaxBytes && iterator.hasNext()) {
            bytes -= iterator.next().value.bytes
            iterator.remove()
        }
    }

    /** 返回所有当前修订缓存中的细节瓦片（以及当当前修订尚无同 part 瓦片时的过渡瓦片）。 */
    fun detailSnapshot(part: Int? = null): List<T> {
        val current = detailTiles.entries
            .filter { part == null || it.key.part == part }
            .map { it.value.value }
        return fallbackDetailTiles.entries
            .filter { part == null || it.key.part == part }
            .map { it.value.value } + current
    }

    fun detailSnapshotAtTileTwips(part: Int?, preferredTileTwips: Int): Pair<List<T>, List<T>> {
        val preferred = mutableListOf<T>()
        val other = mutableListOf<T>()
        for ((key, entry) in detailTiles) {
            if (part != null && key.part != part) continue
            if (key.tileTwips == preferredTileTwips) preferred += entry.value else other += entry.value
        }
        val previous = mutableListOf<T>()
        for ((key, entry) in fallbackDetailTiles) {
            if (part != null && key.part != part) continue
            previous += entry.value
        }
        return (previous + other) to preferred
    }

    val wholePageCount: Int get() = wholePages.size
    val detailTileCount: Int get() = detailTiles.size

    private fun <K> putBounded(
        map: LinkedHashMap<K, Entry<T>>,
        key: K,
        value: T,
        maxBytes: Long,
        getBytes: () -> Long,
        setBytes: (Long) -> Unit,
    ) {
        val size = bytesOf(value)
        require(size >= 0) { "位图字节数无效" }
        if (size > maxBytes) return
        var total = getBytes()
        map.remove(key)?.let { total -= it.bytes }
        map[key] = Entry(value, size)
        total += size
        val iterator = map.entries.iterator()
        while (total > maxBytes && iterator.hasNext()) {
            val eldest = iterator.next()
            if (eldest.key == key) continue
            total -= eldest.value.bytes
            iterator.remove()
        }
        setBytes(total)
    }
}
