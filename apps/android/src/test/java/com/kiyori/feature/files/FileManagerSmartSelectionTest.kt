package com.kiyori.feature.files

import com.kiyori.feature.files.models.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class FileManagerSmartSelectionTest {
    private val zone = ZoneId.of("UTC")
    private fun millis(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private val refToday = FileItem("IMG_001.jpg", isDirectory = false, size = 500_000L, lastModified = millis(2026, 6, 10, 9))
    private val sameDayPng = FileItem("notes.png", isDirectory = false, size = 0L, lastModified = millis(2026, 6, 10, 18))
    private val sameWeekJpg = FileItem("IMG_002.jpg", isDirectory = false, size = 5L * 1024 * 1024, lastModified = millis(2026, 6, 12, 10))
    private val sameMonthPdf = FileItem("report_2026.pdf", isDirectory = false, size = 25L * 1024 * 1024, lastModified = millis(2026, 6, 28, 10))
    private val sameYearZip = FileItem("archive.zip", isDirectory = false, size = 150L * 1024 * 1024, lastModified = millis(2026, 1, 15, 10))
    private val prevYearTxt = FileItem("old_log.txt", isDirectory = false, size = 200L, lastModified = millis(2025, 12, 20, 10))
    private val folder = FileItem("Docs", isDirectory = true, size = 0L, lastModified = millis(2026, 6, 10, 12), directoryContentSize = 2_000_000L)
    private val parentDir = FileItem("..", isDirectory = true, size = 0L, lastModified = millis(2026, 6, 10, 12))

    private val allFiles = listOf(parentDir, refToday, sameDayPng, sameWeekJpg, sameMonthPdf, sameYearZip, prevYearTxt, folder)

    @Test
    fun `relative date selection matches same day week month and year against reference file`() {
        val now = millis(2026, 6, 10, 20)
        assertEquals(
            listOf("IMG_001.jpg", "notes.png", "Docs"),
            evaluateSmartSelection(allFiles, refToday, FileManagerSmartSelectionCriteria(relativeTime = SmartSelectRelativeTime.SAME_DAY), now, zone).map { it.name },
        )
        assertEquals(
            listOf("IMG_001.jpg", "notes.png", "IMG_002.jpg", "Docs"),
            evaluateSmartSelection(allFiles, refToday, FileManagerSmartSelectionCriteria(relativeTime = SmartSelectRelativeTime.SAME_WEEK), now, zone).map { it.name },
        )
        assertEquals(
            listOf("IMG_001.jpg", "notes.png", "IMG_002.jpg", "report_2026.pdf", "Docs"),
            evaluateSmartSelection(allFiles, refToday, FileManagerSmartSelectionCriteria(relativeTime = SmartSelectRelativeTime.SAME_MONTH), now, zone).map { it.name },
        )
        assertEquals(
            listOf("IMG_001.jpg", "notes.png", "IMG_002.jpg", "report_2026.pdf", "archive.zip", "Docs"),
            evaluateSmartSelection(allFiles, refToday, FileManagerSmartSelectionCriteria(relativeTime = SmartSelectRelativeTime.SAME_YEAR), now, zone).map { it.name },
        )
    }

    @Test
    fun `size keyword extension and apply modes work accurately`() {
        val now = millis(2026, 6, 10, 20)
        // 空文件
        assertEquals(
            listOf("notes.png"),
            evaluateSmartSelection(allFiles, refToday, FileManagerSmartSelectionCriteria(sizePreset = SmartSelectSizePreset.EMPTY), now, zone).map { it.name },
        )
        // 正则关键词 + 仅文件
        val imgMatched = evaluateSmartSelection(
            allFiles,
            refToday,
            FileManagerSmartSelectionCriteria(
                itemKind = SmartSelectItemKind.FILES_ONLY,
                keyword = "^img_\\d+\\.jpg$",
                keywordMode = SmartSelectKeywordMode.REGEX,
                caseSensitive = false,
            ),
            now,
            zone,
        )
        assertEquals(listOf("IMG_001.jpg", "IMG_002.jpg"), imgMatched.map { it.name })

        // 自定义日期区间
        val rangeMatched = evaluateSmartSelection(
            allFiles,
            refToday,
            FileManagerSmartSelectionCriteria(
                timePreset = SmartSelectTimePreset.CUSTOM,
                customDateFrom = "2026-06-11",
                customDateTo = "2026-06-30",
            ),
            now,
            zone,
        )
        assertEquals(listOf("IMG_002.jpg", "report_2026.pdf"), rangeMatched.map { it.name })

        // APPEND 与 SUBTRACT 模式
        val appended = applySmartSelection(listOf(refToday), listOf(sameWeekJpg), SmartSelectApplyMode.APPEND)
        assertEquals(listOf("IMG_001.jpg", "IMG_002.jpg"), appended.map { it.name })
        val subtracted = applySmartSelection(appended, listOf(refToday), SmartSelectApplyMode.SUBTRACT)
        assertEquals(listOf("IMG_002.jpg"), subtracted.map { it.name })
    }

    @Test
    fun `validation rejects malformed regex and inverted ranges`() {
        assertNotNull(validateSmartSelectionCriteria(FileManagerSmartSelectionCriteria(keyword = "[unclosed", keywordMode = SmartSelectKeywordMode.REGEX)))
        assertNotNull(validateSmartSelectionCriteria(FileManagerSmartSelectionCriteria(timePreset = SmartSelectTimePreset.CUSTOM, customDateFrom = "2026-06-20", customDateTo = "2026-06-10")))
        assertNotNull(validateSmartSelectionCriteria(FileManagerSmartSelectionCriteria(sizePreset = SmartSelectSizePreset.CUSTOM, customMinSize = "10", customMaxSize = "5")))
    }
}
