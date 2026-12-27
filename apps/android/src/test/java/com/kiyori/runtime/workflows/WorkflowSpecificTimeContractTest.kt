package com.kiyori.runtime.workflows

import com.ai.assistance.operit.core.tools.WorkflowDetailResultData
import com.ai.assistance.operit.data.model.TriggerNode
import com.ai.assistance.operit.data.model.Workflow
import com.kiyori.data.repository.SavedWorkflowScheduleRejected
import com.kiyori.data.repository.ScheduleSubmission
import com.kiyori.data.repository.saveAndSchedule
import com.kiyori.feature.workflows.viewmodel.WorkflowSaveFeedback
import com.kiyori.runtime.tools.builtin.standard.StandardWorkflowTools
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowSpecificTimeContractTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val clock = Clock.fixed(Instant.parse("2032-02-28T01:00:00Z"), zone)

    private fun trigger(raw: String, enabled: String = "true") = TriggerNode(
        id = "timer",
        triggerType = "schedule",
        triggerConfig = mapOf("schedule_type" to "specific_time", "specific_time" to raw, "enabled" to enabled)
    )

    private fun plan(raw: String, enabled: String = "true") = WorkflowScheduler.prepareSchedule(
        Workflow(id = "sample", nodes = listOf(trigger(raw, enabled))), clock
    )

    @Test
    fun allFourFormsRoundTripWithoutChangingDigitsOrSeconds() {
        val locales = listOf(
            Locale.CHINA, Locale.US, Locale.forLanguageTag("ar-EG-u-nu-arab"),
            Locale.forLanguageTag("th-TH"), Locale.forLanguageTag("th-TH-u-nu-thai")
        )
        for (locale in locales) {
            val date = String.format(locale, "%04d-%02d-%02d", 2032, 2, 29)
            val time = String.format(locale, "%02d:%02d", 12, 5)
            val seconds = String.format(locale, "%02d", 47)
            val noon = LocalDateTime.of(2032, 2, 29, 12, 5, 47)
            val samples = mapOf(
                date to noon.toLocalDate().atStartOfDay(),
                "$date $time" to noon.withSecond(0),
                "$date $time:$seconds" to noon,
                "${date}T$time:$seconds" to noon
            )
            for ((raw, expected) in samples) {
                val parsed = requireNotNull(WorkflowScheduler.parseSpecificTime(raw, zone))
                assertEquals(expected, parsed.toLocalDateTime())
                assertEquals(raw, WorkflowScheduler.formatSpecificTime(parsed.toLocalDateTime(), zone, raw))
                assertEquals(parsed.toInstant().toEpochMilli(), (plan(raw) as WorkflowSchedule.Request).targetMillis)
                val changed = WorkflowScheduler.formatSpecificTime(noon.plusDays(1), zone, raw)
                assertEquals("2032-03-01 12:05:47", changed)
                assertEquals(noon.plusDays(1), WorkflowScheduler.parseSpecificTime(changed, zone)?.toLocalDateTime())
            }
        }
    }

    @Test
    fun strictCalendarAndCompleteConsumption() {
        for (raw in listOf(
            "", "2032-2-29", "2032-02-9", "0000-01-01", "2031-02-29", "2032-04-31",
            "2032-00-15", "2032-13-15", "2032-02-29 24:00", "2032-02-29 09:60:00",
            "2032-02-29T09:00:60", "2032-02-29T09:00", "2032-02-29 00:00:00Z",
            "2032-02-29T09:00:00+08:00", "2032-02-29 09:00:00.0", "2032-02-29junk",
            " 2032-02-29", "2032-02-29\n", "2032-٠٢-29", "๒๐๓๒-๐๒-29"
        )) {
            assertNull(raw, WorkflowScheduler.parseSpecificTime(raw, zone))
        }
        assertEquals(2101, WorkflowScheduler.parseSpecificTime("2101-01-01", zone)?.year)
    }

    @Test
    fun explicitZoneResolvesExactlyOneInstantOrRejects() {
        val berlin = ZoneId.of("Europe/Berlin")
        assertNull(WorkflowScheduler.parseSpecificTime("2025-03-30 02:30", berlin))
        assertNull(WorkflowScheduler.parseSpecificTime("2025-10-26 02:30", berlin))
        assertNull(WorkflowScheduler.parseSpecificTime("2011-12-30", ZoneId.of("Pacific/Apia")))
        val raw = "2032-02-29 09:00:01"
        assertEquals(Instant.parse("2032-02-29T01:00:01Z"), WorkflowScheduler.parseSpecificTime(raw, zone)?.toInstant())
        assertEquals(Instant.parse("2032-02-29T08:00:01Z"), WorkflowScheduler.parseSpecificTime(raw, berlin)?.toInstant())
    }

    @Test
    fun invalidUpdateDoesNotWriteOrCancelExistingSchedule() {
        val laterInvalid = Workflow(id = "sample", nodes = listOf(trigger("2032-02-29"), trigger("bad").copy(id = "other")))
        val missing = trigger("unused").let { it.copy(triggerConfig = it.triggerConfig - "specific_time") }
        val berlin = Clock.fixed(Instant.parse("2025-01-01T00:00:00Z"), ZoneId.of("Europe/Berlin"))
        for (invalid in listOf(
            plan("2032-02-30"), plan("2032-02-28 08:59:59"), plan("2032-02-28 09:00"),
            plan("2032-02-29", "typo"), WorkflowScheduler.prepareSchedule(laterInvalid, clock),
            WorkflowScheduler.prepareSchedule(Workflow("sample", nodes = listOf(missing)), clock),
            WorkflowScheduler.prepareSchedule(Workflow("sample", nodes = listOf(trigger("2025-03-30 02:30"))), berlin),
            WorkflowScheduler.prepareSchedule(Workflow("sample", nodes = listOf(trigger("2025-10-26 02:30"))), berlin)
        )) {
            assertEquals(ScheduleSubmission.INVALID, saveAndSchedule(
                invalid, { error("write") }, { error("cancel") }, { error("enqueue") }
            ))
        }
    }

    @Test
    fun disabledRejectedAndRequestedAreDistinctAfterSaving() {
        val events = mutableListOf<String>()
        fun apply(schedule: WorkflowSchedule, accept: () -> Boolean) = saveAndSchedule(
            schedule,
            save = { events += "save" },
            cancel = { events += "cancel" },
            request = { events += "request"; accept() }
        )
        val disabledWorkflow = Workflow(id = "sample", enabled = false, nodes = listOf(trigger("bad")))
        for (disabled in listOf(plan("bad", "false"), WorkflowScheduler.prepareSchedule(disabledWorkflow, clock))) {
            assertEquals(ScheduleSubmission.DISABLED, apply(disabled) { error("enqueue") })
            assertEquals(listOf("save", "cancel"), events)
            events.clear()
        }
        val valid = plan("2032-02-29")
        assertEquals(ScheduleSubmission.REJECTED, apply(valid) { false })
        assertEquals(ScheduleSubmission.REJECTED, apply(valid) { throw IllegalStateException() })
        assertEquals(ScheduleSubmission.REQUESTED, apply(valid) { true })
        assertEquals(List(3) { listOf("save", "request") }.flatten(), events)
        assertThrows(CancellationException::class.java) { apply(valid) { throw CancellationException() } }
        assertThrows(IOException::class.java) {
            saveAndSchedule(valid, { throw IOException() }, { error("cancel") }, { error("enqueue") })
        }
    }

    @Test
    fun rejectionAfterSavingKeepsTheSavedToggleAndSurvivesRefresh() {
        val previous = Workflow("sample", enabled = true)
        val saved = previous.copy(enabled = false)
        val outcome = Result.failure<Workflow>(SavedWorkflowScheduleRejected(saved, "saved, cancel rejected"))
        val feedback = WorkflowSaveFeedback()
        var displayed = previous
        feedback.consume(outcome, { displayed = it }, { error("unexpected rollback") })
        assertEquals(saved, displayed)
        feedback.operationError = null
        assertEquals("saved, cancel rejected", feedback.visibleError)
        feedback.operationError = "refresh failed"
        assertEquals("saved, cancel rejected", feedback.visibleError)
        feedback.dismiss()
        assertEquals("refresh failed", feedback.visibleError)
        feedback.dismiss()
        assertNull(feedback.visibleError)

        feedback.consume(Result.failure(IOException()), { error("unexpected save") }, { displayed = previous })
        assertEquals(previous, displayed)
        assertThrows(CancellationException::class.java) {
            feedback.consume(Result.failure(CancellationException()), { error("saved") }, { error("rolled back") })
        }
    }

    @Test
    fun rejectionReceiptRetainsTheCreatedIdWithoutEchoingNodeParameters() {
        val id = "a8a81b52-b066-49b3-8ad3-56f845ddaf8f"
        val saved = Workflow(id, nodes = listOf(trigger("private-marker")))
        val outcome = Result.failure<Workflow>(SavedWorkflowScheduleRejected(saved, "saved, schedule rejected"))
        val receipt = requireNotNull(StandardWorkflowTools.scheduleRejection("create_workflow", outcome))
        assertFalse(receipt.success)
        val detail = receipt.result as WorkflowDetailResultData
        assertEquals(id, detail.id)
        assertEquals(saved.updatedAt, detail.updatedAt)
        assertTrue(detail.nodes.isEmpty())
        assertTrue(receipt.error.orEmpty().contains(id))
        assertFalse(receipt.error.orEmpty().contains("private-marker"))
        assertNull(StandardWorkflowTools.scheduleRejection("create_workflow", Result.success(saved)))
        assertNull(StandardWorkflowTools.scheduleRejection("create_workflow", Result.failure(IOException())))

        val feedback = WorkflowSaveFeedback()
        var importedId: String? = null
        feedback.consume(outcome, { error("unexpected navigation") }, { error("unexpected retry") },
                         onSavedWithWarning = { importedId = it.id })
        assertEquals(saved.id, importedId)
        assertEquals("saved, schedule rejected", feedback.visibleError)
    }
}
