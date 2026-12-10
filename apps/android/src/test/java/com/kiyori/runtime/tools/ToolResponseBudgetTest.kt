package com.kiyori.runtime.tools

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class ToolResponseBudgetTest {
    @Test fun smallResultsRemainIdenticalAndDoNotWrite() {
        val original = ToolResult("probe", true, StringResultData("小".repeat(24000)))
        assertSame(original, ToolResponseBudget.bound(original) { error("must not save") })
    }

    @Test fun fullUnicodeOutputAndFailureAreSavedWithoutChangingOutcome() {
        val text = "中文😀".repeat(7000)
        val original = ToolResult("probe", false, StringResultData(text), "real failure")
        var saved = ""
        val bounded = ToolResponseBudget.bound(original) { saved = it; "/sdcard/完整输出.txt" }
        assertEquals("Error: real failure\n\n$text", saved)
        assertFalse(bounded.success)
        assertEquals("real failure", bounded.error)
        assertTrue(bounded.result.toString().contains("/sdcard/完整输出.txt"))
        assertTrue(bounded.result.toString().length < 1000)
    }

    @Test fun writeFailureIsExplicitAndCannotChangeAnAlreadySuccessfulOperationToFailure() {
        val bounded = ToolResponseBudget.bound(ToolResult("create", true, StringResultData("x".repeat(25000)))) {
            throw java.io.IOException("private details must not be exposed")
        }
        assertTrue(bounded.success)
        assertTrue(bounded.result.toString().contains("could not be saved (IOException)"))
        assertFalse(bounded.result.toString().contains("private details"))
    }

    @Test fun cancellationIsNeverReplacedByATextResult() {
        assertThrows(CancellationException::class.java) {
            ToolResponseBudget.bound(ToolResult("probe", true, StringResultData("x".repeat(25000)))) { throw CancellationException("stop") }
        }
    }
}
