package com.ai.assistance.operit.ui.features.documents

import kotlin.math.roundToInt

/**
 * 阅读态版式的纯策略：章内进度、全书进度与纸色主题。
 *
 * 进度条夹在「上一章」与「下一章」之间，两侧按钮换章，滑块只在**当前章内**定位，
 * 语义必须一致；跨章定位走目录抽屉。全书百分比按已分章的字符总数加权，不是章序号比例，
 * 否则一章 200 字与一章 24000 字会给出同样的推进量。本文件不依赖 Compose，可在 JVM 单测求值。
 */
internal data class DocumentReadingProgress(val chapter: Float, val book: Float) {
    val chapterPercent: Int get() = documentReadingPercent(chapter)
    val bookPercent: Int get() = documentReadingPercent(book)
    val label: String get() = "本章 $chapterPercent% · 全书 $bookPercent%"
}

internal fun documentReadingPercent(value: Float): Int =
    if (!value.isFinite()) 0 else (value * 100f).roundToInt().coerceIn(0, 100)

/**
 * 章内已阅读比例。
 *
 * @param max [androidx.compose.foundation.ScrollState.maxValue]。未测量时它是 `Int.MAX_VALUE`，
 *   此时返回 null——把未知当成 0% 会让刚进入长章节的读者看到一个会自己跳动的进度。
 *   测量完成且没有可滚动内容表示整章已在屏内，返回 1f。
 */
internal fun documentChapterFraction(scroll: Int, max: Int): Float? = when {
    max == Int.MAX_VALUE -> null
    max <= 0 -> 1f
    else -> (scroll.coerceAtLeast(0).toFloat() / max).coerceIn(0f, 1f)
}

/** 进度条回写滚动位置的唯一换算；与 [documentChapterFraction] 互为逆运算。 */
internal fun documentChapterScroll(fraction: Float, max: Int): Int {
    require(max in 0 until Int.MAX_VALUE) { "章内定位需要已测量的滚动范围" }
    if (!fraction.isFinite()) return 0
    return (fraction.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
}

/**
 * @param lengths 各章字符数，顺序与 [DocumentSection] 列表一致。
 * @param chapterFraction 章内比例；未测量时调用方传 0f。
 *
 * 全文没有任何字符时（空白新建文档只有一个空章）字符加权无从定义，此时全书等于本章，
 * 不退化成章序号比例——那会让空文档显示一个与内容无关的百分比。
 */
internal fun documentReadingProgress(lengths: List<Int>, section: Int, chapterFraction: Float): DocumentReadingProgress {
    require(lengths.all { it >= 0 }) { "章节字符数不能为负" }
    val chapter = if (chapterFraction.isFinite()) chapterFraction.coerceIn(0f, 1f) else 0f
    if (lengths.isEmpty()) return DocumentReadingProgress(chapter, chapter)
    val index = section.coerceIn(0, lengths.lastIndex)
    val total = lengths.sumOf { it.toLong() }
    if (total <= 0L) return DocumentReadingProgress(chapter, chapter)
    val before = lengths.take(index).sumOf { it.toLong() }
    // 全书字符可达千万级，Float 的 24 位尾数不足以区分相邻章；加权在 Double 下完成再收敛。
    val book = ((before + chapter.toDouble() * lengths[index]) / total).toFloat().coerceIn(0f, 1f)
    return DocumentReadingProgress(chapter, book)
}

/**
 * 阅读页边距（dp）的边界。下限留出可触的正文两侧空白，上限保证窄屏仍有一行可读宽度；
 * 与正文宽度是两个独立设定：宽度限制的是长行长度，边距决定的是纸张四周的留白。
 */
internal const val DOCUMENT_READING_MARGIN_MIN = 8
internal const val DOCUMENT_READING_MARGIN_MAX = 72
internal const val DOCUMENT_READING_MARGIN_STEP = 8

/**
 * 纸色主题。只作用于阅读画布的背景与正文颜色，不进入全局 ColorScheme——
 * 污染全局会连带改掉顶栏、抽屉与对话框，那不是一个阅读器纸张设定应该有的作用域。
 */
internal enum class DocumentPaperTheme(val label: String) {
    SYSTEM("跟随系统"), WHITE("纸白"), SEPIA("米黄"), GREEN("护眼绿"), NIGHT("夜间"),
}

/** 阅读画布的实际取色。ARGB 常量，由调用方转成 Compose Color。 */
internal data class DocumentPaperColors(val background: Long, val text: Long, val secondary: Long,
    val accent: Long? = null, val darkStatusIcons: Boolean? = null)

/** 系统深色下 [DocumentPaperTheme.SYSTEM] 解析为夜间；用户显式选择的纸色不受系统影响。 */
internal fun documentPaperThemeFor(preference: DocumentPaperTheme, systemDark: Boolean): DocumentPaperTheme = when {
    preference != DocumentPaperTheme.SYSTEM -> preference
    systemDark -> DocumentPaperTheme.NIGHT
    else -> DocumentPaperTheme.WHITE
}

internal fun documentPaperColors(resolved: DocumentPaperTheme): DocumentPaperColors {
    require(resolved != DocumentPaperTheme.SYSTEM) { "纸色必须先按系统深浅解析，再取具体颜色" }
    return when (resolved) {
        DocumentPaperTheme.WHITE -> DocumentPaperColors(0xFFFFFFFF, 0xFF1B1B1B, 0xFF5F5F5F)
        DocumentPaperTheme.SEPIA -> DocumentPaperColors(0xFFF5EBD8, 0xFF3B2F22, 0xFF6D5B45)
        DocumentPaperTheme.GREEN -> DocumentPaperColors(0xFFCCE8CF, 0xFF1F3322, 0xFF44614A)
        DocumentPaperTheme.NIGHT -> DocumentPaperColors(0xFF121212, 0xFFC8C8C8, 0xFF8A8A8A)
        DocumentPaperTheme.SYSTEM -> error("已在上方排除")
    }
}

/** 旧 state.json 没有纸色字段，未知名称也只可能来自更新的写入方；两者都落回跟随系统。 */
internal fun documentPaperThemeOf(name: String?): DocumentPaperTheme =
    DocumentPaperTheme.entries.firstOrNull { it.name == name } ?: DocumentPaperTheme.SYSTEM
