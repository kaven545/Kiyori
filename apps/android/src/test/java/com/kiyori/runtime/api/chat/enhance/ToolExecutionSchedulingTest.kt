package com.kiyori.runtime.api.chat.enhance

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolExecutionSchedulingTest {
    private val parallelNames = setOf("read_file", "find_files", "calculate")

    private fun waves(vararg names: String): List<ToolExecutionWave<IndexedValue<String>>> {
        val items = names.mapIndexed { index, name -> IndexedValue(index, name) }
        return planToolExecutionWaves(items) { it.value in parallelNames }
    }

    @Test
    fun consecutiveReadOnlyCallsFormOneWaveAndSerialCallsAreBarriers() {
        assertEquals(
            listOf(
                ToolExecutionWave(
                    parallel = listOf(IndexedValue(0, "read_file"), IndexedValue(1, "find_files")),
                ),
                ToolExecutionWave(serial = IndexedValue(2, "edit_file")),
                ToolExecutionWave(parallel = listOf(IndexedValue(3, "read_file"))),
                ToolExecutionWave(serial = IndexedValue(4, "edit_file")),
                ToolExecutionWave(serial = IndexedValue(5, "delete_file")),
                ToolExecutionWave(parallel = listOf(IndexedValue(6, "calculate"))),
            ),
            waves("read_file", "find_files", "edit_file", "read_file", "edit_file", "delete_file", "calculate"),
        )
    }

    @Test
    fun serialOnlyAndEmptyInputsKeepModelOrder() {
        assertEquals(
            listOf(
                ToolExecutionWave(serial = IndexedValue(0, "edit_file")),
                ToolExecutionWave(serial = IndexedValue(1, "create_file")),
            ),
            waves("edit_file", "create_file"),
        )
        assertEquals(emptyList<ToolExecutionWave<IndexedValue<String>>>(), waves())
    }
}
