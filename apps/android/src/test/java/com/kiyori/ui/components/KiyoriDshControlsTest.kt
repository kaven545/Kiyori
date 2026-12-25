package com.kiyori.ui.components

import androidx.compose.ui.graphics.Color
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 统一 dsh-Go 晨雾玻璃控件的算法正确性与已重构模块零回归契约测试。
 */
class KiyoriDshControlsTest {
    @Test
    fun `contrast ratio distinguishes black on white and identical colors`() {
        assertEquals(21f, kiyoriContrastRatio(Color.Black, Color.White), 0.05f)
        assertEquals(1f, kiyoriContrastRatio(Color.White, Color.White), 0.001f)
        assertTrue(kiyoriContrastRatio(Color.White, Color(0xFF2B6CB0)) > 4.5f)
        assertTrue(kiyoriContrastRatio(Color.White, Color(0xFFE5ECFF)) < 1.6f)
    }

    @Test
    fun `refactored domains do not regress to raw material sliders switches filter chips or cards`() {
        val sourceRoot = resolveAndroidMainSourceRoot()
        val guardedRoots = listOf(
            "feature/about",
            "feature/anime",
            "feature/assistant",
            "feature/bilibili",
            "feature/browser",
            "feature/chat",
            "feature/demo",
            "feature/documents",
            "feature/extensions",
            "feature/files",
            "feature/floating",
            "feature/knowledge",
            "feature/player",
            "feature/reading",
            "feature/scanner",
            "feature/settings",
            "feature/token",
            "feature/toolbox",
            "feature/workflows",
            "ui/engines",
        )
        val rawControlPattern = Regex("""(?<![\w.])(Slider|Switch|FilterChip|ElevatedCard|OutlinedCard|Card)\(""")
        val allowedExceptions = setOf(
            // 音乐播放专用极细拖拽进度条（含自定义 Canvas 轨道与 keepThemeColor）
            "feature/toolbox/music/MusicPlayerSettingsDrawer.kt",
            // 文档阅读专用 Initial-pass 完整触摸独占进度条
            "feature/documents/DocumentReaderSlider.kt",
            // 工作流画布自定义拖拽与长按手势节点卡
            "feature/workflows/components/DraggableNodeCard.kt",
        )

        val violations = mutableListOf<String>()
        guardedRoots.forEach { relRoot ->
            val dir = File(sourceRoot, relRoot)
            assertTrue("Missing guarded UI root: ${dir.absolutePath}", dir.isDirectory)
            dir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val relPath = file.relativeTo(sourceRoot).invariantSeparatorsPath
                    if (relPath in allowedExceptions) return@forEach
                    file.readLines().forEachIndexed { idx, line ->
                        val trimmed = line.trimStart()
                        if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
                        val match = rawControlPattern.find(line)
                        if (match != null) {
                            violations += "$relPath:${idx + 1}: ${match.value}"
                        }
                    }
                }
        }
        assertEquals(
            "已统一 dsh-Go 控件的模块禁止回退至原生 Material3 Slider/Switch/FilterChip/Card/ElevatedCard/OutlinedCard，请改用 KiyoriSlider / KiyoriSwitch / KiyoriCapsuleChip / KiyoriGlassCard",
            emptyList<String>(),
            violations,
        )
    }

    private fun resolveAndroidMainSourceRoot(): File {
        val candidates = listOf(
            File("src/main/java/com/kiyori"),
            File("apps/android/src/main/java/com/kiyori"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Unable to locate Android main source root from ${File(".").absolutePath}")
    }
}
