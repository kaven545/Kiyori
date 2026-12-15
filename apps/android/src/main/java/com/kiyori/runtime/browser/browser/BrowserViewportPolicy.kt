package com.kiyori.runtime.browser.browser

import kotlin.math.abs
import kotlin.math.roundToInt

internal data class BrowserViewportSize(
    val width: Int,
    val height: Int,
)

internal data class BrowserViewportMetrics(
    val innerWidth: Int,
    val innerHeight: Int,
    val clientWidth: Int,
    val clientHeight: Int,
    val visualWidth: Int? = null,
    val visualHeight: Int? = null,
) {
    fun describe(): String = buildString {
        append("${clientWidth}x$clientHeight client / ${innerWidth}x$innerHeight inner")
        if (visualWidth != null && visualHeight != null) append(" / ${visualWidth}x$visualHeight visual")
    }
}

internal object BrowserViewportPolicy {
    /**
     * 脚本原始测量到共享 metrics 的唯一入口。visualViewport 宽高在浏览器实现里是小数，
     * resize 文案与 screenshot 元数据都消费这份 metrics，因此在所有者这里统一成整数 CSS px。
     */
    fun viewportMetrics(
        innerWidth: Int,
        innerHeight: Int,
        clientWidth: Int,
        clientHeight: Int,
        visualWidth: Double? = null,
        visualHeight: Double? = null,
    ): BrowserViewportMetrics =
        BrowserViewportMetrics(
            innerWidth = innerWidth,
            innerHeight = innerHeight,
            clientWidth = clientWidth,
            clientHeight = clientHeight,
            visualWidth = integerCssPixels(visualWidth),
            visualHeight = integerCssPixels(visualHeight),
        )

    private fun integerCssPixels(value: Double?): Int? =
        value?.takeIf { it.isFinite() && it > 0.0 }?.roundToInt()?.takeIf { it > 0 }

    fun requestedSize(width: Int, height: Int): BrowserViewportSize {
        require(width > 0 && height > 0) {
            "Browser viewport width and height must be positive"
        }
        return BrowserViewportSize(width = width, height = height)
    }

    fun hostSize(
        requestedWidth: Int?,
        requestedHeight: Int?,
        defaultWidth: Int,
        defaultHeight: Int,
    ): BrowserViewportSize =
        if (requestedWidth != null && requestedHeight != null) {
            requestedSize(requestedWidth, requestedHeight)
        } else {
            requestedSize(defaultWidth, defaultHeight)
        }

    fun hostLayoutSize(
        requested: BrowserViewportSize,
        density: Float,
    ): BrowserViewportSize {
        require(density.isFinite() && density > 0f) {
            "Browser host density must be positive"
        }
        return BrowserViewportSize(
            width = (requested.width * density).roundToInt().coerceAtLeast(1),
            height = (requested.height * density).roundToInt().coerceAtLeast(1),
        )
    }

    fun mapCssCoordinate(
        cssCoordinate: Double,
        cssExtent: Double,
        viewExtent: Int,
    ): Int {
        require(cssExtent > 0.0 && viewExtent > 0) {
            "CSS and WebView extents must be positive"
        }
        return (cssCoordinate * viewExtent / cssExtent).roundToInt()
            .coerceIn(0, viewExtent)
    }

    fun matches(
        metrics: BrowserViewportMetrics,
        requested: BrowserViewportSize,
        tolerancePx: Int = 2,
    ): Boolean =
        metrics.innerWidth > 0 &&
            metrics.innerHeight > 0 &&
            metrics.clientWidth > 0 &&
            metrics.clientHeight > 0 &&
            // 固定宽内容或页面缩放可以改变 inner。布局由实测宿主和根元素 client 共同确认。
            abs(metrics.clientWidth - requested.width) <= tolerancePx &&
            abs(metrics.clientHeight - requested.height) <= tolerancePx

    fun checkedLayout(requested: BrowserViewportSize, density: Float): BrowserViewportSize {
        val size = hostLayoutSize(requested, density)
        // Android View 的测量结果仅低 24 位是尺寸；拒绝溢出，避免把无效值写进会话。
        require(size.width <= 0x00ffffff && size.height <= 0x00ffffff) {
            "Requested viewport exceeds Android layout dimensions"
        }
        return size
    }
}
