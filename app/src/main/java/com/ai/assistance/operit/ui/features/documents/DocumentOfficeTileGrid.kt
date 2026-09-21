package com.ai.assistance.operit.ui.features.documents

import kotlin.math.roundToInt
import kotlin.math.ceil
import java.util.PriorityQueue

/** 首页预览使用真实首个纸张矩形；没有纸张的表格只取首张表左上区域，不缩扁整个巨型网格。 */
internal fun documentFirstPageTile(view: DocumentOfficeView): DocumentOfficeTileRequest? {
    val geometry = view.geometry
    if (geometry.currentPart != 0) return null
    val page = geometry.pages.firstOrNull()
    val width = page?.width ?: geometry.widthTwips.coerceAtMost(18000)
    val height = page?.height ?: geometry.heightTwips.coerceAtMost(12000)
    require(width > 0 && height > 0) { "首页尺寸无效" }
    val pixelWidth = (360.0 * width / maxOf(width, height)).toInt().coerceAtLeast(1)
    val pixelHeight = (360.0 * height / maxOf(width, height)).toInt().coerceAtLeast(1)
    return DocumentOfficeTileRequest(view.generation, view.renderRevision, 0, page?.left ?: 0, page?.top ?: 0,
        width, height, pixelWidth, pixelHeight).also { it.validate() }
}

/**
 * 瓦片缓存键只描述几何位置与缩放档位。代际与渲染修订不进入键：它们决定整批缓存是否作废，
 * 由 [DocumentOfficeTileCache] 统一换代，避免旧文档的瓦片按坐标命中新文档。
 */
internal data class DocumentOfficeTileKey(val part: Int, val column: Int, val row: Int, val tileTwips: Int,
    val widthTwips: Int = tileTwips, val heightTwips: Int = tileTwips,
    val pixelWidth: Int = 512, val pixelHeight: Int = 512)

/**
 * 可见视口驱动的瓦片网格，只做纯几何计算：不持有位图、不调用后端、不决定线程。
 *
 * LOK 把一个 twips 矩形绘制到给定像素画布，缩放由两者比值决定。网格固定在 twips 空间对齐，
 * 缩放只改变每块覆盖的 twips，输出像素恒定为 [tilePixels]，因此同一缩放档位的瓦片可以整块复用，
 * 不同缩放各自成组而不互相污染。文档边缘的瓦片按实际剩余范围裁剪，不向 native 请求画布外区域。
 */
internal class DocumentOfficeTileGrid(
    val documentWidthTwips: Int,
    val documentHeightTwips: Int,
    val tilePixels: Int,
    val pixelsPerTwip: Double,
) {
    val tileTwips: Int
    val columns: Int
    val rows: Int

    init {
        require(documentWidthTwips >= 1 && documentHeightTwips >= 1) { "文档画布尺寸必须为正数" }
        require(tilePixels in 16..DocumentOfficeEngineLimits.maxTileDimension) { "瓦片边长超出像素预算" }
        require(pixelsPerTwip.isFinite() && pixelsPerTwip > 0.0) { "缩放比例无效" }
        // 每块至少覆盖 1 twip；否则极端放大会让网格退化为无限多块。
        tileTwips = (tilePixels / pixelsPerTwip).roundToInt().coerceAtLeast(1)
        columns = ceilDivide(documentWidthTwips, tileTwips)
        rows = ceilDivide(documentHeightTwips, tileTwips)
    }

    private fun ceilDivide(value: Int, divisor: Int): Int = ((value.toLong() + divisor - 1) / divisor).toInt()

    /** 边缘块按剩余 twips 裁剪，像素数同比缩小，保证内容比例不被拉伸。 */
    private fun extent(index: Int, limit: Int): Pair<Int, Int> {
        val start = index.toLong() * tileTwips
        val twips = minOf(tileTwips.toLong(), limit - start).toInt()
        val pixels = (twips * pixelsPerTwip).roundToInt().coerceIn(1, tilePixels)
        return twips to pixels
    }

    /**
     * 返回可见区域内、按距视口中心由近及远排序的瓦片请求，最多 [maxTiles] 块。
     * 排序让用户先看到正在注视的位置；预算阻止一次滚动把整份文档排进渲染队列。
     */
    fun requests(
        generation: Long,
        renderRevision: Long,
        part: Int,
        leftTwips: Int,
        topTwips: Int,
        widthTwips: Int,
        heightTwips: Int,
        maxTiles: Int,
    ): List<DocumentOfficeTileRequest> {
        require(leftTwips >= 0 && topTwips >= 0) { "视口坐标不能为负数" }
        require(widthTwips >= 1 && heightTwips >= 1) { "视口尺寸必须为正数" }
        require(maxTiles in 1..256) { "瓦片调度预算超出范围" }
        // 视口完全滚出画布时不能退化为夹取到最后一块，否则会重复请求文档末尾的瓦片。
        if (leftTwips >= documentWidthTwips || topTwips >= documentHeightTwips) return emptyList()
        val lastVisibleColumn = (leftTwips.toLong() + widthTwips - 1) / tileTwips
        val lastVisibleRow = (topTwips.toLong() + heightTwips - 1) / tileTwips
        val columnRange = (leftTwips / tileTwips)..minOf(lastVisibleColumn, (columns - 1).toLong()).toInt()
        val rowRange = (topTwips / tileTwips)..minOf(lastVisibleRow, (rows - 1).toLong()).toInt()
        if (columnRange.isEmpty() || rowRange.isEmpty()) return emptyList()
        val centerX = leftTwips + widthTwips / 2.0
        val centerY = topTwips + heightTwips / 2.0
        // 从距离最小的格子向四邻域展开。距离在离开中心的每条轴上单调递增，因此堆顶始终
        // 是尚未取出的最近块；中间集合最多 1+4*maxTiles，不能先枚举整张巨型网格再 take。
        val pending = PriorityQueue(compareBy<Pair<Int, Int>>({ (row, column) ->
            val tileX = column.toLong() * tileTwips + tileTwips / 2.0
            val tileY = row.toLong() * tileTwips + tileTwips / 2.0
            (tileX - centerX) * (tileX - centerX) + (tileY - centerY) * (tileY - centerY)
        }, { it.first }, { it.second }))
        val visited = HashSet<Pair<Int, Int>>()
        fun offer(row: Int, column: Int) {
            if (row in rowRange && column in columnRange && visited.add(row to column)) pending.add(row to column)
        }
        // 两块等距时选较小行列，与后续堆排序保持相同的稳定规则。
        offer((ceil(centerY / tileTwips) - 1).toInt().coerceIn(rowRange),
            (ceil(centerX / tileTwips) - 1).toInt().coerceIn(columnRange))
        return buildList {
            while (pending.isNotEmpty() && size < maxTiles) {
                val (row, column) = pending.remove()
                val (tileWidth, pixelWidth) = extent(column, documentWidthTwips)
                val (tileHeight, pixelHeight) = extent(row, documentHeightTwips)
                add(DocumentOfficeTileRequest(generation, renderRevision, part,
                    column * tileTwips, row * tileTwips, tileWidth, tileHeight, pixelWidth, pixelHeight)
                    .also { it.validate() })
                offer(row - 1, column); offer(row + 1, column)
                offer(row, column - 1); offer(row, column + 1)
            }
        }
    }

    fun keyOf(part: Int, request: DocumentOfficeTileRequest): DocumentOfficeTileKey =
        // Calc 的尾部预算随视口尺寸变化；同一格可能从半块变为整块，不能复用旧尺寸位图。
        DocumentOfficeTileKey(part, request.leftTwips / tileTwips, request.topTwips / tileTwips, tileTwips,
            request.widthTwips, request.heightTwips, request.pixelWidth, request.pixelHeight)
}

/**
 * 按字节预算保留最近使用的瓦片。值类型由调用方决定，因此可以在 JVM 测试中验证淘汰与换代，
 * 不依赖 Android Bitmap。被淘汰或作废的值交回调用方释放，缓存自身不猜测资源生命周期。
 */
internal class DocumentOfficeTileCache<T>(private val maxBytes: Long, private val bytesOf: (T) -> Int) {
    private class Entry<T>(val value: T, val bytes: Int)

    private val entries = LinkedHashMap<DocumentOfficeTileKey, Entry<T>>(16, 0.75f, true)
    private var generation = -1L
    private var renderRevision = -1L
    var bytes = 0L
        private set

    init { require(maxBytes >= 1) { "瓦片缓存预算必须为正数" } }

    val size: Int get() = entries.size

    /**
     * 切换到新的代际或渲染修订时整批作废。内容一旦失效，按坐标命中的旧瓦片就是陈旧内容，
     * 不能因为几何相同而继续显示。返回需要释放的值。
     */
    fun retain(generation: Long, renderRevision: Long): List<T> {
        if (generation == this.generation && renderRevision == this.renderRevision) return emptyList()
        this.generation = generation
        this.renderRevision = renderRevision
        val discarded = entries.values.map { it.value }
        entries.clear()
        bytes = 0
        return discarded
    }

    fun get(key: DocumentOfficeTileKey): T? = entries[key]?.value

    /** 超预算时淘汰最久未使用的瓦片；单块超过预算的直接拒绝缓存并交回调用方。 */
    fun put(key: DocumentOfficeTileKey, value: T): List<T> {
        val bytesOfValue = bytesOf(value)
        require(bytesOfValue >= 0) { "瓦片字节数无效" }
        if (bytesOfValue > maxBytes) return listOf(value)
        val discarded = mutableListOf<T>()
        entries.remove(key)?.let { bytes -= it.bytes; discarded += it.value }
        entries[key] = Entry(value, bytesOfValue)
        bytes += bytesOfValue
        val iterator = entries.entries.iterator()
        while (bytes > maxBytes && iterator.hasNext()) {
            val eldest = iterator.next()
            if (eldest.key == key) continue
            bytes -= eldest.value.bytes
            discarded += eldest.value.value
            iterator.remove()
        }
        return discarded
    }
}
