package com.ai.assistance.operit.api.chat.enhance

import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock

class FileReplacementDiffTest {
    @Test fun wholeReplacementPreservesEveryLineAndReportsCompleteCounts() {
        val before = (1..10_000).joinToString("\n") { "before-$it" }
        val after = (1..10_000).joinToString("\n") { "after-$it" }
        val result = FileBindingService(mock()).generateUnifiedDiff(before, after, fullReplacement = true)
        assertTrue(result.startsWith("Changes: +10000 -10000 lines"))
        assertTrue(result.contains("before-10000"))
        assertTrue(result.contains("after-10000"))
    }

    @Test fun identicalAndEmptyReplacementHaveAccurateResults() {
        val service = FileBindingService(mock())
        assertEquals("No changes detected (files are identical)", service.generateUnifiedDiff("same", "same", true))
        assertTrue(service.generateUnifiedDiff("old", "", true).startsWith("Changes: +0 -1 lines"))
        assertTrue(service.generateUnifiedDiff("", "new", true).startsWith("Changes: +1 -0 lines"))
    }
}
