package io.legado.app.ui.widget.components.explore

import io.legado.app.data.entities.rule.ExploreKind
import kotlin.math.roundToInt

internal fun exploreColumns(widthDp: Int, fontScale: Float) = when {
    widthDp / fontScale < 300 -> 2
    widthDp / fontScale < 400 -> 3
    else -> 4
}

internal fun ExploreKind.isExploreLabel() =
    type == ExploreKind.Type.url && url.isNullOrBlank() && action.isNullOrBlank()

// 装饰线只在展示时去掉，标题仍用于书源状态、选中值和回调。
internal fun exploreHeading(text: String): String? =
    Regex("""^[-—─━]{2,}\s*(.+?)\s*[-—─━]{2,}$""").matchEntire(text.trim())
        ?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

fun calculateExploreKindRows(
    kinds: List<ExploreKind>,
    maxSpan: Int,
    columns: Int = 3,
): List<List<Pair<ExploreKind, Int>>> = calculateFlexRows(
    items = kinds,
    defaultSpan = (maxSpan / columns).coerceAtLeast(1),
    stretchTail = false,
    maxSpan = maxSpan,
    layout = { kind ->
        val style = kind.style()
        FlexItemLayout(
            flexGrow = style.layout_flexGrow,
            basisPercent = if (kind.isExploreLabel() && style.layout_flexBasisPercent <= 0f) 1f else style.layout_flexBasisPercent,
            wrapBefore = style.layout_wrapBefore,
        )
    },
)

data class FlexItemLayout(
    val flexGrow: Float = 0f,
    val basisPercent: Float = -1f,
    val wrapBefore: Boolean = false,
)

fun <T> calculateFlexRows(
    items: List<T>,
    maxSpan: Int,
    defaultSpan: Int = 2,
    stretchTail: Boolean = true,
    layout: (T) -> FlexItemLayout,
): List<List<Pair<T, Int>>> {
    val rows = mutableListOf<MutableList<Pair<T, Int>>>()
    var currentRow = mutableListOf<Pair<T, Int>>()
    var currentSpan = 0

    fun fillCurrentRowTail() {
        if (currentRow.isEmpty()) return
        val remain = maxSpan - currentSpan
        if (remain <= 0) return
        // 登录页仍使用原有补齐策略。发现页仅将余量分给明确声明 flexGrow 的项。
        if (!stretchTail) {
            val growing = currentRow.indices.filter { layout(currentRow[it].first).flexGrow > 0f }
            var free = remain
            var weight = growing.sumOf { layout(currentRow[it].first).flexGrow.toDouble() }
            growing.forEach { index ->
                val (item, span) = currentRow[index]
                val grow = layout(item).flexGrow.toDouble()
                val extra = (free * grow / weight).roundToInt().coerceIn(0, free)
                currentRow[index] = item to span + extra
                free -= extra
                weight -= grow
            }
            return
        }
        val allSameSpan = currentRow.map { it.second }.distinct().size == 1
        if (allSameSpan && currentRow.size > 1) {
            val addEach = remain / currentRow.size
            var extra = remain % currentRow.size
            currentRow.indices.forEach { index ->
                val (item, span) = currentRow[index]
                val add = addEach + if (extra > 0) {
                    extra -= 1
                    1
                } else {
                    0
                }
                currentRow[index] = item to (span + add)
            }
        } else {
            val (lastItem, lastSpan) = currentRow.last()
            currentRow[currentRow.lastIndex] = lastItem to (lastSpan + remain)
        }
        currentSpan += remain
    }

    items.forEach { item ->
        val style = layout(item)
        val span = when {
            style.wrapBefore || style.basisPercent >= 1.0f -> maxSpan
            style.basisPercent > 0 -> (maxSpan * style.basisPercent).roundToInt()
                .coerceIn(1, maxSpan)

            stretchTail && style.flexGrow > 0f -> 3
            else -> defaultSpan
        }
        if ((style.wrapBefore && currentRow.isNotEmpty()) || (currentSpan + span > maxSpan)) {
            fillCurrentRowTail()
            rows.add(currentRow)
            currentRow = mutableListOf()
            currentSpan = 0
        }
        currentRow.add(item to span)
        currentSpan += span
        if (currentSpan >= maxSpan) {
            rows.add(currentRow)
            currentRow = mutableListOf()
            currentSpan = 0
        }
    }
    if (currentRow.isNotEmpty()) {
        fillCurrentRowTail()
        rows.add(currentRow)
    }
    return rows
}
