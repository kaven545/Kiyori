package com.kiyori.feature.files

import com.kiyori.feature.chat.components.style.input.agent.resolveComposerMaxLines
import com.kiyori.feature.chat.components.style.input.agent.shouldShowComposerFullscreenButton
import com.kiyori.feature.files.components.FileBreadcrumbSegment
import com.kiyori.feature.files.components.formatFileRelativeTimestamp
import com.kiyori.feature.files.components.resolveFileBreadcrumbSegments
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileManagerChromeAndListRefactorTest {

    private val testZone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun epochMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0,
    ): Long = ZonedDateTime.of(year, month, day, hour, minute, second, 0, testZone)
        .toInstant()
        .toEpochMilli()

    @Test
    fun `formatFileRelativeTimestamp formats today yesterday same year and previous year`() {
        val now = epochMillis(2026, 6, 15, 16, 30, 0)

        assertEquals("", formatFileRelativeTimestamp(0L, nowMillis = now, zoneId = testZone))
        assertEquals("", formatFileRelativeTimestamp(-42L, nowMillis = now, zoneId = testZone))

        // Today -> HH:mm (or HH:mm:ss when showSeconds = true)
        val todayMorning = epochMillis(2026, 6, 15, 9, 5, 42)
        assertEquals(
            "09:05",
            formatFileRelativeTimestamp(todayMorning, nowMillis = now, showSeconds = false, zoneId = testZone),
        )
        assertEquals(
            "09:05:42",
            formatFileRelativeTimestamp(todayMorning, nowMillis = now, showSeconds = true, zoneId = testZone),
        )

        // Yesterday -> 昨天 HH:mm (even when < 24 hours ago or > 24 hours ago across calendar day)
        val yesterdayLate = epochMillis(2026, 6, 14, 23, 58, 7)
        assertEquals(
            "昨天 23:58",
            formatFileRelativeTimestamp(yesterdayLate, nowMillis = now, showSeconds = false, zoneId = testZone),
        )
        assertEquals(
            "昨天 23:58:07",
            formatFileRelativeTimestamp(yesterdayLate, nowMillis = now, showSeconds = true, zoneId = testZone),
        )

        // Earlier in the same year -> MM-dd
        val sameYear = epochMillis(2026, 2, 3, 14, 20, 0)
        assertEquals(
            "02-03",
            formatFileRelativeTimestamp(sameYear, nowMillis = now, showSeconds = false, zoneId = testZone),
        )

        // Previous year -> yyyy-MM-dd
        val previousYear = epochMillis(2025, 11, 29, 8, 0, 0)
        assertEquals(
            "2025-11-29",
            formatFileRelativeTimestamp(previousYear, nowMillis = now, showSeconds = false, zoneId = testZone),
        )

        // Year boundary: Jan 1 viewing Dec 31 of prior year is still "昨天 HH:mm"
        val newYearsDay = epochMillis(2026, 1, 1, 1, 10, 0)
        val newYearsEve = epochMillis(2025, 12, 31, 22, 45, 0)
        assertEquals(
            "昨天 22:45",
            formatFileRelativeTimestamp(newYearsEve, nowMillis = newYearsDay, showSeconds = false, zoneId = testZone),
        )
    }

    @Test
    fun `resolveFileBreadcrumbSegments handles root Android Linux recycle and archive virtual paths`() {
        // Root and blank
        assertEquals(
            listOf(FileBreadcrumbSegment("/", "/")),
            resolveFileBreadcrumbSegments("/"),
        )
        assertEquals(
            listOf(FileBreadcrumbSegment("/", "/")),
            resolveFileBreadcrumbSegments("   "),
        )

        // Recycle bin
        assertEquals(
            listOf(FileBreadcrumbSegment("回收站", "/回收站")),
            resolveFileBreadcrumbSegments("/回收站"),
        )

        // Android internal storage root and nested paths
        assertEquals(
            listOf(FileBreadcrumbSegment("内部存储", "/storage/emulated/0")),
            resolveFileBreadcrumbSegments("/storage/emulated/0"),
        )
        assertEquals(
            listOf(
                FileBreadcrumbSegment("内部存储", "/storage/emulated/0"),
                FileBreadcrumbSegment("Download", "/storage/emulated/0/Download"),
                FileBreadcrumbSegment("Kiyori", "/storage/emulated/0/Download/Kiyori"),
            ),
            resolveFileBreadcrumbSegments("/storage/emulated/0/Download/Kiyori/"),
        )
        assertEquals(
            listOf(
                FileBreadcrumbSegment("内部存储", "/sdcard"),
                FileBreadcrumbSegment("DCIM", "/sdcard/DCIM"),
                FileBreadcrumbSegment("Camera", "/sdcard/DCIM/Camera"),
            ),
            resolveFileBreadcrumbSegments("/sdcard/DCIM/Camera"),
        )

        // Linux nested paths (including duplicate slashes)
        assertEquals(
            listOf(
                FileBreadcrumbSegment("/", "/"),
                FileBreadcrumbSegment("etc", "/etc"),
                FileBreadcrumbSegment("nginx", "/etc/nginx"),
                FileBreadcrumbSegment("conf.d", "/etc/nginx/conf.d"),
            ),
            resolveFileBreadcrumbSegments("/etc//nginx/conf.d/"),
        )

        // Archive virtual path (root & inner folder)
        assertEquals(
            listOf(
                FileBreadcrumbSegment("内部存储", "/storage/emulated/0"),
                FileBreadcrumbSegment("Download", "/storage/emulated/0/Download"),
                FileBreadcrumbSegment("demo.zip", "/storage/emulated/0/Download/demo.zip!/"),
            ),
            resolveFileBreadcrumbSegments("/storage/emulated/0/Download/demo.zip!/"),
        )
        assertEquals(
            listOf(
                FileBreadcrumbSegment("内部存储", "/storage/emulated/0"),
                FileBreadcrumbSegment("Download", "/storage/emulated/0/Download"),
                FileBreadcrumbSegment("demo.zip", "/storage/emulated/0/Download/demo.zip!/"),
                FileBreadcrumbSegment("src", "/storage/emulated/0/Download/demo.zip!/src"),
                FileBreadcrumbSegment("main", "/storage/emulated/0/Download/demo.zip!/src/main"),
            ),
            resolveFileBreadcrumbSegments("/storage/emulated/0/Download/demo.zip!/src/main"),
        )

        // Nested archive virtual path
        assertEquals(
            listOf(
                FileBreadcrumbSegment("/", "/"),
                FileBreadcrumbSegment("tmp", "/tmp"),
                FileBreadcrumbSegment("outer.zip", "/tmp/outer.zip!/"),
                FileBreadcrumbSegment("sub", "/tmp/outer.zip!/sub"),
                FileBreadcrumbSegment("inner.zip", "/tmp/outer.zip!/sub/inner.zip!/"),
                FileBreadcrumbSegment("docs", "/tmp/outer.zip!/sub/inner.zip!/docs"),
            ),
            resolveFileBreadcrumbSegments("/tmp/outer.zip!/sub/inner.zip!/docs"),
        )
    }

    @Test
    fun `resolveComposerMaxLines adapts gracefully to IME state and font scale`() {
        // IME closed
        assertEquals(6, resolveComposerMaxLines(imeVisible = false, fontScale = 1.0f))
        assertEquals(5, resolveComposerMaxLines(imeVisible = false, fontScale = 1.3f))
        assertEquals(4, resolveComposerMaxLines(imeVisible = false, fontScale = 1.6f))
        assertEquals(3, resolveComposerMaxLines(imeVisible = false, fontScale = 2.0f))

        // IME open
        assertEquals(4, resolveComposerMaxLines(imeVisible = true, fontScale = 1.0f))
        assertEquals(3, resolveComposerMaxLines(imeVisible = true, fontScale = 1.25f))
        assertEquals(2, resolveComposerMaxLines(imeVisible = true, fontScale = 1.5f))
        assertEquals(2, resolveComposerMaxLines(imeVisible = true, fontScale = 2.2f))

        // Invariants across a wide range of font scales
        val scales = listOf(0.5f, 0.85f, 1.0f, 1.15f, 1.3f, 1.5f, 1.8f, 2.5f, 4.0f)
        for (scale in scales) {
            val closed = resolveComposerMaxLines(imeVisible = false, fontScale = scale)
            val open = resolveComposerMaxLines(imeVisible = true, fontScale = scale)
            assertTrue("Closed lines out of bounds for scale=$scale: $closed", closed in 2..6)
            assertTrue("Open lines out of bounds for scale=$scale: $open", open in 2..6)
            assertTrue("IME open ($open) should not exceed IME closed ($closed) for scale=$scale", open <= closed)
        }
    }

    @Test
    fun `shouldShowComposerFullscreenButton stays hidden for empty or short single line drafts`() {
        assertFalse(shouldShowComposerFullscreenButton(""))
        assertFalse(shouldShowComposerFullscreenButton("   "))
        assertFalse(shouldShowComposerFullscreenButton("你好，帮我看一下这段代码", measuredLineCount = 1))

        assertTrue(shouldShowComposerFullscreenButton("第一行\n第二行", measuredLineCount = 1))
        assertTrue(shouldShowComposerFullscreenButton("自动折行后的短文本", measuredLineCount = 2))
        assertTrue(shouldShowComposerFullscreenButton("a".repeat(48), measuredLineCount = 1))
    }
}
