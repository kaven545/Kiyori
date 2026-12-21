package io.legado.app.ui.book.source.manage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class SourceImportBudgetTest {
    @Test fun limitsAreSharedAndCountUtf8Bytes() {
        val budget = SourceImportBudget(5)
        assertEquals("书", budget.inline("书"))
        assertEquals("[]", budget.read("[]".byteInputStream()) {})
        assertTrue(runCatching { budget.read("x".byteInputStream()) {} }.isFailure)
    }

    @Test fun rejectsCyclesAndExcessDepth() {
        val budget = SourceImportBudget(maxDepth = 1, maxDocuments = 2)
        budget.visit("https://a.test/index", 0)
        assertTrue(runCatching { budget.visit("https://a.test/index#requestWithoutUA", 1) }.isFailure)
        assertTrue(runCatching { budget.visit("https://b.test", 2) }.isFailure)
        budget.visit("https://b.test", 1)
        assertTrue(runCatching { budget.visit("https://c.test", 1) }.isFailure)
    }

    @Test fun closesStreamsOnCancellation() {
        var closed = false
        val stream = object : ByteArrayInputStream(ByteArray(32)) {
            override fun close() { closed = true }
        }
        val result = runCatching { SourceImportBudget().read(stream) { error("cancel") } }
        assertTrue(result.isFailure && closed)
    }
}
