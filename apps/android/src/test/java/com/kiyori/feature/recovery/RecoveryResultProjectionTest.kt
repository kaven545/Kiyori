package com.kiyori.feature.recovery

import com.kiyori.feature.recovery.DataRecoveryViewModel.Operation
import com.kiyori.feature.recovery.DataRecoveryViewModel.QueryResult
import com.kiyori.feature.recovery.DataRecoveryViewModel.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryResultProjectionTest {
    private fun State.start(operation: Operation) = checkNotNull(begin(operation))

    private fun State.result() =
        QueryResult(listOf("col"), listOf(listOf("row")), operationId, inputRevision)

    private val first = State(sqlText = "A").start(Operation.SQL)
    private val success = first.finishQuery(first.result())

    @Test
    fun editingBackToTheSubmittedTextDoesNotRebindAnOldTable() {
        assertSame(success.lastQueryResult, success.queryResult)
        assertSame(success, success.editSql("A"))
        val edited = success.editSql("B").editSql("A")
        assertTrue(edited.isPreviousResult)
        assertSame(success.queryResult, edited.lastQueryResult)
        assertNull(edited.queryResult)
        assertNull(edited.status)
    }

    @Test
    fun blankSubmissionAndFailedRetryEachOwnTheirError() {
        val blank = success.editSql("").start(Operation.EMPTY_SQL)
        assertEquals(Operation.EMPTY_SQL, blank.failure)
        assertFalse(blank.isRunning)
        assertEquals(first.operationId + 1, blank.lastSqlAttempt)
        assertNull(blank.queryResult)
        assertNull(blank.editSql("B").error)
        val retry = blank.editSql("B").start(Operation.SQL)
        assertNull(retry.error)
        val failed = retry.fail(retry.operationId, "failed B")
        assertEquals(Operation.SQL, failed.failure)
        assertEquals("failed B", failed.error)
        assertTrue(failed.isPreviousResult)
        assertNull(failed.queryResult)
        assertSame(success.queryResult, failed.lastQueryResult)
    }

    @Test
    fun sameTextRetryRejectsLateSuccessFailureAndDuplicateExecution() {
        val retry = success.start(Operation.SQL)
        assertTrue(retry.isPreviousResult)
        assertNull(retry.queryResult)
        assertNull(retry.begin(Operation.SQL))
        assertNull(retry.begin(Operation.RESTORE))
        assertSame(retry, retry.finishQuery(first.result()))
        assertSame(retry, retry.fail(first.operationId, "old failure"))
        val result = retry.result()
        val done = retry.finishQuery(result)
        assertSame(result, done.queryResult)
        assertFalse(done.isPreviousResult)
        assertSame(done, done.fail(retry.operationId, "late failure"))
    }

    @Test
    fun editingDuringExecutionKeepsTheOriginalRevisionOnTheResult() {
        val edited = first.editSql("B")
        val done = edited.finishQuery(first.result())
        assertFalse(done.isRunning)
        assertEquals("B", done.sqlText)
        assertTrue(done.isPreviousResult)
        assertEquals(first.inputRevision, checkNotNull(done.lastQueryResult).inputRevision)
        assertNull(done.queryResult)
        assertNull(done.status)
    }

    @Test
    fun exportKeepsTheQueryButLateProgressCannotReplaceFailureOrRetry() {
        val export = success.start(Operation.EXPORT)
        assertSame(success.queryResult, export.queryResult)
        val failed = export.fail(export.operationId, "export failed")
        assertEquals(Operation.EXPORT, failed.failure)
        assertSame(failed, failed.whileRunning(export.operationId) { copy(operationStatus = "late") })
        val retry = failed.start(Operation.EXPORT)
        assertSame(retry, retry.whileRunning(export.operationId) { copy(operationStatus = "late") })
    }

    @Test
    fun writeDropsTheOldTableAndRestoreDropsTheChangeCount() {
        val write = success.editSql("write").start(Operation.SQL)
        val done = write.finishWrite(write.operationId, 4)
        assertNull(done.lastQueryResult)
        assertEquals(4, done.affectedRows)
        assertNull(done.start(Operation.RESTORE).affectedRows)
    }

    @Test
    fun editsBeforeOrAfterCompletionKeepWriteAndFailureReceiptsWithTheOldSubmission() {
        val id = first.operationId
        val edited = first.editSql("B")
        val written = edited.finishWrite(id, 4)
        assertEquals(first.finishWrite(id, 4).editSql("B"), written)
        assertNull(written.affectedRows)
        assertEquals("上次 SQL 执行完成，受影响行数：4", written.status)
        val failed = edited.fail(id, "failed A")
        assertEquals(first.fail(id, "failed A").editSql("B"), failed)
        assertEquals("上次 SQL：failed A", failed.editSql("C").error)
    }

    @Test
    fun incompleteRestoreKeepsTheOriginalErrorAcrossRepeatedActions() {
        val restore = success.start(Operation.RESTORE)
        val failed = restore.fail(restore.operationId, "incomplete")
        val afterSql = failed.begin(Operation.SQL, recoveryRequired = true) ?: failed
        val afterExport = afterSql.begin(Operation.EXPORT, recoveryRequired = true) ?: afterSql
        assertSame(failed, afterExport)
        assertEquals(Operation.RESTORE, afterExport.failure)
        assertEquals("incomplete", afterExport.error)
        assertNull(afterExport.begin(Operation.RESTORE, recoveryRequired = true))
    }

    @Test
    fun restoreInvalidatesOldDataEvenOnFailureAndOnlySuccessAllowsRestart() {
        val restore = success.start(Operation.RESTORE)
        assertNull(restore.lastQueryResult)
        assertNull(restore.begin(Operation.SQL))
        val failed = restore.fail(restore.operationId, "restore failed")
        assertFalse(failed.restoreCompleted)
        assertEquals(Operation.RESTORE, failed.failure)
        assertNull(failed.lastQueryResult)
        assertSame(failed, failed.finishRestore(restore.operationId))
        val done = restore.finishRestore(restore.operationId)
        assertTrue(done.restoreCompleted)
        assertNull(done.lastQueryResult)
        assertNull(done.begin(Operation.SQL))
        assertNull(done.begin(Operation.RESTORE))
    }
}
