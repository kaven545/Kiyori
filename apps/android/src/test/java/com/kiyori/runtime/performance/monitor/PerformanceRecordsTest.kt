package com.kiyori.runtime.performance.monitor

import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PerformanceRecordsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun sample(time: Long, cpu: Double = 25.0, temp: Double = 38.5) = MonitorSample(
        wallTimeMs = time,
        elapsedMs = time,
        readings = mapOf(
            "cpu" to MonitorReading(cpu, "/proc/stat"),
            "temperature" to MonitorReading(temp, "BatteryManager"),
            "fps" to MonitorReading(null, "SurfaceFlinger", "no \"frames\", unavailable"),
        ),
        frameTimesMs = listOf(10.0, 20.0),
    )

    @Test
    fun recordSealsAtomicallyAndExportsMissingDataWithoutZeroFabrication() {
        val store = PerformanceRecords(folder.root)
        val writer = store.create(MonitorConfig())
        writer.append(sample(1000))
        writer.append(sample(2000))
        assertTrue(store.list().single().interrupted)
        assertThrows(IllegalStateException::class.java) { store.delete(writer.id) }
        assertThrows(IllegalStateException::class.java) { store.summary(writer.id) }
        writer.finish()
        assertFalse(store.list().single().interrupted)
        assertEquals(2, store.summary(writer.id).samples)
        assertEquals(4, store.summary(writer.id).frameCount)
        assertEquals(1000, store.summary(writer.id).elapsedMs)
        val output = ByteArrayOutputStream()
        store.exportCsv(writer.id, output)
        val csv = output.toString("UTF-8")
        assertTrue(csv.contains("\"25.0\""))
        assertTrue(csv.contains("\"\",\"\",\"\""))
        assertTrue(csv.contains("no \"\"frames\"\", unavailable"))
        store.delete(writer.id)
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun interruptedFinalPartialLineCanBeRecoveredWithoutIgnoringMiddleCorruption() {
        val store = PerformanceRecords(folder.root)
        val writer = store.create(MonitorConfig())
        writer.append(sample(1000))
        writer.finish()
        val final = File(folder.root, "${writer.id}.jsonl")
        val pending = File(folder.root, "${writer.id}.pending")
        assertTrue(final.renameTo(pending))
        pending.appendText("{\"wall_ms\":")
        assertEquals(1, store.summary(writer.id).samples)
        pending.appendText("\n{\"wall_ms\":1}\n")
        assertThrows(org.json.JSONException::class.java) { store.summary(writer.id) }
    }

    @Test
    fun arbitraryRecordPathIsRejected() {
        val store = PerformanceRecords(folder.root)
        assertThrows(IllegalArgumentException::class.java) { store.delete("../other") }
        assertThrows(IllegalArgumentException::class.java) { store.summary("../../secret") }
    }

    @Test
    fun damagedMetadataIsVisibleAndDoesNotHideOtherRecords() {
        val store = PerformanceRecords(folder.root)
        val writer = store.create(MonitorConfig())
        writer.append(sample(1000))
        writer.finish()
        val damagedId = "00000000-0000-0000-0000-000000000001"
        File(folder.root, "$damagedId.pending").writeText("{")
        assertEquals(2, store.list().size)
        assertNotNull(store.list().first { it.id == damagedId }.error)
        store.delete(damagedId)
        assertEquals(writer.id, store.list().single().id)
    }

    @Test
    fun detailTimelineRenameAndMarkdownReportWorkEndToEnd() {
        val store = PerformanceRecords(folder.root)
        val writer = store.create(MonitorConfig(), deviceModel = "Kiyori TestPhone")
        writer.append(sample(1000, cpu = 20.0, temp = 36.0))
        writer.append(sample(2000, cpu = 40.0, temp = 41.0))
        writer.finish()

        store.rename(writer.id, "原神高画质跑图测试")
        val listed = store.list().single()
        assertEquals("原神高画质跑图测试", listed.title)
        assertEquals(30.0, listed.avgCpu!!, 0.01)
        assertEquals(41.0, listed.maxTemp!!, 0.01)

        assertThrows(IllegalArgumentException::class.java) {
            store.rename(writer.id, "x".repeat(81))
        }

        val detail = store.loadDetail(writer.id)
        assertEquals(2, detail.timeline.size)
        assertEquals(0L, detail.timeline[0].offsetMs)
        assertEquals(1000L, detail.timeline[1].offsetMs)
        assertEquals(30.0, detail.summary.cpu!!.avg, 0.01)
        assertEquals(41.0, detail.summary.temperature!!.max, 0.01)

        val report = store.exportMarkdownReport(writer.id)
        assertTrue(report.contains("原神高画质跑图测试"))
        assertTrue(report.contains("Kiyori TestPhone"))
        assertTrue(report.contains("帧率与流畅度分析"))

        store.rename(writer.id, "   ")
        assertNull(store.list().single().title)
    }
}
