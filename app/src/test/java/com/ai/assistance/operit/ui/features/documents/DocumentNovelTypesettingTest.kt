package com.ai.assistance.operit.ui.features.documents

import android.app.Application
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], manifest = Config.NONE, application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentNovelTypesettingTest {
    @Test fun `native paragraph layout remains continuous across fractional viewports and block boundaries`() {
        val source = (0..90).joinToString("\n") { "第${it}段：中文English😀与é组合文字，翻页后必须连续且完整。".repeat(it % 3 + 1) }
        for (fontScale in listOf(1f, 1.3f, 1.75f)) for (gap in listOf(0, 7, 21)) {
            val engine = TextMeasurer(createFontFamilyResolver(RuntimeEnvironment.getApplication()), Density(1.25f, fontScale), LayoutDirection.Ltr)
            val lines = ArrayList<DocumentNovelPageLine>()
            var origin = 0f
            for (block in documentNovelTextBlocks(source, paragraphSpacing = gap, indent = 2)) {
                val textStyle = style.copy(lineHeight = 33.3.sp)
                val measured = engine.measure(documentNovelJustifiedText(block, documentNovelAnnotatedBlock(block, gap.sp),
                    textStyle, 343, engine), textStyle, constraints = Constraints(maxWidth = 343))
                for (line in 0 until measured.lineCount) {
                    if (measured.getLineEnd(line, true) > measured.getLineStart(line))
                        lines += DocumentNovelPageLine(origin + measured.getLineTop(line), origin + measured.getLineBottom(line))
                }
                origin += measured.size.height + gap * 1.25f * fontScale
            }
            for (height in listOf(257.3f, 511.65f)) DocumentReadingContinuityTest.assertContinuousPages(lines, height)
        }
    }
    @Test fun `multiple paragraphs nonzero letter spacing and emoji preserve measured edges`() {
        val engine = measurer()
        val source = "风吹过树林，书页轻轻翻动，正在验证复杂段落的左右边缘。".repeat(6) + "\n" +
            "第二段包含😀和组合字符é，仍应保持文字完整与自然段末。".repeat(5)
        for (gap in listOf(0, 6)) for (spacing in listOf(-.1f, 0f, .15f)) {
            val block = documentNovelTextBlocks(source, paragraphSpacing = gap, indent = 2).single()
            assertEquals(java.text.Normalizer.normalize(source, java.text.Normalizer.Form.NFC), block.text.replace("　", ""))
            assertTrue(block.text.isNotEmpty())
            val textStyle = style.copy(letterSpacing = spacing.em)
            val result = engine.measure(documentNovelJustifiedText(block, documentNovelAnnotatedBlock(block, gap.sp),
                textStyle, 343, engine), textStyle, constraints = Constraints(maxWidth = 343))
            for (line in 0 until result.lineCount) {
                val start = result.getLineStart(line)
                val end = result.getLineEnd(line, true)
                if (!documentNovelLineNeedsJustification(block, start, end)) continue
                assertEquals("gap=$gap spacing=$spacing line=$line", 343f, result.getLineRight(line), 1f)
            }
        }
    }

    @Test fun `render representative reader page for visual inspection`() {
        val engine = measurer()
        val source = "雨后的街道映着灯光，远处传来轻轻的脚步声。阅读的每一行都应该完整、清晰，左右两端保持整齐。".repeat(3) +
            "\n短段落。\n" + "零段距保留自然换行，不额外插入空白行；段末短行保持自然长度。".repeat(3)
        val block = documentNovelTextBlocks(source, paragraphSpacing = 0, indent = 2).single()
        val measured = engine.measure(documentNovelJustifiedText(block, documentNovelAnnotatedBlock(block, 0.sp), style, 356, engine),
            style, constraints = Constraints(maxWidth = 356))
        val bitmap = android.graphics.Bitmap.createBitmap(400, measured.size.height + 44, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = androidx.compose.ui.graphics.Canvas(bitmap.asImageBitmap())
        canvas.translate(22f, 22f)
        bitmap.eraseColor(android.graphics.Color.rgb(246, 240, 224))
        measured.multiParagraph.paint(canvas, androidx.compose.ui.graphics.Color(0xFF29251E))
        val output = java.io.File("build/outputs/reader-layout-qa/api-${android.os.Build.VERSION.SDK_INT}.png")
        checkNotNull(output.parentFile).mkdirs()
        output.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }
    @Before fun initializeHostFileSystems() {
        // native 字体解压使用宿主 ZIP provider。SSHD 的 SPI 初始化依赖线程 loader，不能让
        // 宿主 FileSystemProvider 与 Robolectric sandbox 各加载一份 SecurityProviderRegistrar。
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
    }
    private fun measurer() = TextMeasurer(createFontFamilyResolver(RuntimeEnvironment.getApplication()), Density(1f), LayoutDirection.Ltr)
    private val style = TextStyle(fontSize = 24.sp, lineHeight = 40.sp, letterSpacing = 0.em,
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.None),
        textAlign = TextAlign.Justify, platformStyle = PlatformTextStyle(includeFontPadding = false))

    @Test fun `zero paragraph spacing does not create any empty visual lines`() {
        val block = documentNovelTextBlocks("第一段\n\n第二段\r\n第三段", paragraphSpacing = 0).single()
        val measured = measurer().measure(documentNovelAnnotatedBlock(block, 0.sp), style, constraints = Constraints(maxWidth = 300))
        val singleHeight = measurer().measure("第一段", style, constraints = Constraints(maxWidth = 300)).size.height
        val second = measured.getLineForOffset(block.text.indexOf("第二段"))
        val third = measured.getLineForOffset(block.text.indexOf("第三段"))
        assertEquals("no extra blank height before second paragraph", singleHeight.toFloat(), measured.getLineTop(second), .01f)
        assertEquals("no extra blank height before third paragraph", singleHeight * 2f, measured.getLineTop(third), .01f)
        assertEquals("three short paragraphs must occupy three body line heights", singleHeight * 3, measured.size.height)
    }

    @Test fun `paragraph gap adds only the requested distance`() {
        val engine = measurer()
        fun top(spacing: Int, gap: Int): Float {
            val block = documentNovelTextBlocks("第一段\n第二段", paragraphSpacing = spacing).single()
            val measured = engine.measure(documentNovelAnnotatedBlock(block, gap.sp), style, constraints = Constraints(maxWidth = 300))
            return measured.getLineTop(measured.getLineForOffset(block.text.indexOf("第二段")))
        }
        assertEquals(4f, top(1, 4) - top(0, 0), 1f)
        assertEquals(12f, top(3, 12) - top(0, 0), 1f)
    }

    @Test fun `Chinese lines fill both edges while final short line and indentation stay natural`() {
        val engine = measurer()
        val block = documentNovelTextBlocks("这是一个没有任何词间空格的中文长段落，用于验证不同行的左右边缘始终对齐，同时保留标点和所有文字。".repeat(4), paragraphSpacing = 0, indent = 2).single()
        for (width in listOf(211, 300, 397)) {
            val original = documentNovelAnnotatedBlock(block, 0.sp)
            val result = engine.measure(documentNovelJustifiedText(block, original, style, width, engine), style,
                constraints = Constraints(maxWidth = width))
            assertEquals(block.text, result.layoutInput.text.text)
            for (line in 0 until result.lineCount - 1) {
                assertEquals("width=$width line=$line", width.toFloat(), result.getLineRight(line), 1f)
                assertEquals(if (line == 0) 48f else 0f, result.getHorizontalPosition(result.getLineStart(line) + if (line == 0) 2 else 0, true), 1f)
            }
        }
    }
}
