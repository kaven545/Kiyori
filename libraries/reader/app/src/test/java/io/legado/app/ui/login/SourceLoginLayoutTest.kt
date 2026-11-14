package io.legado.app.ui.login

import org.junit.Assert.*
import org.junit.Test

class SourceLoginLayoutTest {
    private fun button(key: String, basis: Float = -1f, wrap: Boolean = false) = LoginRowUi.Button(
        key, key, null, LoginRowLayoutUi(basisPercent = basis, wrapBefore = wrap))

    @Test fun defaultAndExplicitThirdsNeverBecomeThreeColumns() {
        for (basis in listOf(-1f, 0.3333f, 0.5f)) {
            val rows = sourceLoginRows((1..5).map { button("$it", basis) })
            assertEquals(listOf(2, 2, 1), rows.map { it.size })
            assertEquals((1..5).map(Int::toString), rows.flatten().map { it.first.key })
            assertTrue(rows.all { row -> row.sumOf { it.second } == 2 })
        }
    }

    @Test fun textAndExplicitFullRowsKeepOrderAndDoNotSplitInputs() {
        val input = LoginRowUi.Text("account", "账号", null, LoginRowLayoutUi(), false)
        val result = sourceLoginRows(listOf(button("a"), input, button("b", 1f), button("c"), button("d")))
        assertEquals(listOf(listOf("a"), listOf("account"), listOf("b"), listOf("c", "d")),
            result.map { row -> row.map { it.first.key } })
    }

    @Test fun explicitBreakAndEmptyStateRemainValid() {
        assertTrue(sourceLoginRows(emptyList()).isEmpty())
        assertEquals(listOf(1, 1, 2), sourceLoginRows(listOf(button("a"), button("b", wrap = true),
            button("c"), button("d"))).map { it.size })
    }
}
