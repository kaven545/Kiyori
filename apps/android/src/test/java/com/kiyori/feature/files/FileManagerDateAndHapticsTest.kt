package com.kiyori.feature.files

import com.kiyori.feature.files.components.FileBreadcrumbSegment
import com.kiyori.feature.files.components.FileSwipeHapticGuard
import com.kiyori.feature.files.components.computeFileRelativeDayKey
import com.kiyori.feature.files.components.formatFileRelativeTimestamp
import com.kiyori.feature.files.components.millisUntilNextLocalMidnight
import com.kiyori.feature.files.components.resolveFileBreadcrumbSegments
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileManagerDateAndHapticsTest {

    @Test
    fun `formatFileRelativeTimestamp updates across midnight and timezone shifts`() {
        val shanghai = ZoneId.of("Asia/Shanghai")
        val utc = ZoneId.of("UTC")
        val losAngeles = ZoneId.of("America/Los_Angeles")

        val fileTimestamp = ZonedDateTime.of(2026, 6, 15, 23, 55, 0, 0, shanghai).toInstant().toEpochMilli()
        val beforeMidnight = ZonedDateTime.of(2026, 6, 15, 23, 59, 59, 0, shanghai).toInstant().toEpochMilli()
        val afterMidnight = ZonedDateTime.of(2026, 6, 16, 0, 0, 1, 0, shanghai).toInstant().toEpochMilli()

        // Same instant transitions from today ("23:55") to yesterday ("昨天 23:55") after local midnight.
        assertEquals(
            "23:55",
            formatFileRelativeTimestamp(fileTimestamp, nowMillis = beforeMidnight, showSeconds = false, zoneId = shanghai),
        )
        assertEquals(
            "昨天 23:55",
            formatFileRelativeTimestamp(fileTimestamp, nowMillis = afterMidnight, showSeconds = false, zoneId = shanghai),
        )

        // Day key changes cleanly across midnight and across timezones.
        val keyBefore = computeFileRelativeDayKey(beforeMidnight, shanghai)
        val keyAfter = computeFileRelativeDayKey(afterMidnight, shanghai)
        val keyAfterUtc = computeFileRelativeDayKey(afterMidnight, utc)
        assertNotEquals(keyBefore, keyAfter)
        assertNotEquals(keyAfter, keyAfterUtc)

        // At 2026-06-16 00:00:01 Asia/Shanghai it is still 2026-06-15 16:00:01 UTC and 2026-06-15 09:00:01 PDT,
        // so the file (15:55 UTC / 08:55 PDT) is still "today" in UTC and Los Angeles!
        assertEquals(
            "15:55",
            formatFileRelativeTimestamp(fileTimestamp, nowMillis = afterMidnight, showSeconds = false, zoneId = utc),
        )
        assertEquals(
            "08:55",
            formatFileRelativeTimestamp(fileTimestamp, nowMillis = afterMidnight, showSeconds = false, zoneId = losAngeles),
        )

        // Next midnight delay is accurate down to the second and never drops below 1s.
        assertEquals(1_000L, millisUntilNextLocalMidnight(beforeMidnight, shanghai))
        val midDay = ZonedDateTime.of(2026, 6, 15, 12, 0, 0, 0, shanghai).toInstant().toEpochMilli()
        assertEquals(12L * 3600L * 1000L, millisUntilNextLocalMidnight(midDay, shanghai))
    }

    @Test
    fun `resolveFileBreadcrumbSegments preserves leading and trailing spaces including nested archives`() {
        // Pure whitespace still safely falls back to root.
        assertEquals(
            listOf(FileBreadcrumbSegment("/", "/")),
            resolveFileBreadcrumbSegments("   "),
        )

        // Directory and file names with leading/trailing spaces must never be corrupted by trim().
        assertEquals(
            listOf(
                FileBreadcrumbSegment("内部存储", "/storage/emulated/0"),
                FileBreadcrumbSegment("  drafts  ", "/storage/emulated/0/  drafts  "),
                FileBreadcrumbSegment("notes ", "/storage/emulated/0/  drafts  /notes "),
            ),
            resolveFileBreadcrumbSegments("/storage/emulated/0/  drafts  /notes "),
        )

        // Root-level spaced folder preserves spaces.
        assertEquals(
            listOf(
                FileBreadcrumbSegment("/", "/"),
                FileBreadcrumbSegment(" leading", "/ leading"),
                FileBreadcrumbSegment("trailing ", "/ leading/trailing "),
            ),
            resolveFileBreadcrumbSegments("/ leading/trailing "),
        )

        // Nested archive paths with spaces in archive names and inner directories preserve exact targets.
        assertEquals(
            listOf(
                FileBreadcrumbSegment("内部存储", "/storage/emulated/0"),
                FileBreadcrumbSegment(" my archive .zip", "/storage/emulated/0/ my archive .zip!/"),
                FileBreadcrumbSegment(" sub dir ", "/storage/emulated/0/ my archive .zip!/ sub dir "),
                FileBreadcrumbSegment("inner .zip", "/storage/emulated/0/ my archive .zip!/ sub dir /inner .zip!/"),
                FileBreadcrumbSegment(" final ", "/storage/emulated/0/ my archive .zip!/ sub dir /inner .zip!/ final "),
            ),
            resolveFileBreadcrumbSegments("/storage/emulated/0/ my archive .zip!/ sub dir /inner .zip!/ final "),
        )
    }

    @Test
    fun `swipe haptic guard prevents double-firing between threshold tick and drag end`() {
        val guard = FileSwipeHapticGuard()
        assertFalse(guard.hasFired())

        // Crossing 65% threshold fires once.
        assertTrue(guard.tryFireForGesture())
        assertTrue(guard.hasFired())

        // Fast swipe reaching onDragEnd in the same gesture must NOT fire a second haptic!
        assertFalse(guard.tryFireForGesture())

        // Retreating below threshold during the same drag resets the guard so re-crossing fires once.
        guard.onRetreatBelowThreshold()
        assertFalse(guard.hasFired())
        assertTrue(guard.tryFireForGesture())
        assertFalse(guard.tryFireForGesture())

        // Starting a new gesture resets the guard cleanly.
        guard.reset()
        assertFalse(guard.hasFired())
        assertTrue(guard.tryFireForGesture())
    }

    @Test
    fun `file manager chrome uses neutral shared action bar primitives without browser imports`() {
        val chromeSource = resolveFilesSource("components/FileManagerChrome.kt").readText()
        assertFalse(
            "FileManagerChrome must not import browser chrome primitives",
            chromeSource.contains("com.kiyori.feature.browser.chrome"),
        )
        assertTrue(
            "FileManagerChrome must use shared toolbar actions",
            chromeSource.contains("KiyoriToolbarAction(") && chromeSource.contains("KiyoriCompactTopBar("),
        )
        assertTrue(
            "FileManagerChrome must use shared floating action slots",
            chromeSource.contains("KiyoriFloatingCapsuleBottomBar {") &&
                chromeSource.contains("KiyoriFloatingCapsuleBottomBarItem("),
        )

        val listItemSource = resolveFilesSource("components/FileListItem.kt").readText()
        assertTrue(
            "FileListItem must track LocalFileListDayKey and include dayKey in remember",
            listItemSource.contains("LocalFileListDayKey") &&
                listItemSource.contains("displaySettings.showSeconds, dayKey"),
        )
        assertTrue(
            "FileListItem must capture LocalHapticFeedback via rememberUpdatedState",
            listItemSource.contains("rememberUpdatedState(LocalHapticFeedback.current)"),
        )
        assertTrue(
            "FileListItem LaunchedEffect must include file.fullPath in keys",
            listItemSource.contains("LaunchedEffect(dragging, swipeTriggered, file.name, file.fullPath)"),
        )
    }

    private fun resolveFilesSource(relativePath: String): File {
        val candidates = listOf(
            File("src/main/java/com/kiyori/feature/files/$relativePath"),
            File("apps/android/src/main/java/com/kiyori/feature/files/$relativePath"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Unable to locate files source $relativePath from ${File(".").absolutePath}")
    }
}
