package com.kiyori.runtime.api.chat.enhance

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class ToolExecutionSchedulingTest {
    @Test fun readingIsBoundedAndReplenishesBeforeSlowSiblingFinishes() = runBlocking {
        val started = mutableListOf<Int>()
        val unblockFirst = CompletableDeferred<Unit>()
        val allStarted = CompletableDeferred<Unit>()
        val job = launch {
            runReadWave((0..9).toList()) { index ->
                started += index
                if (index == 9) allStarted.complete(Unit)
                if (index < 3) unblockFirst.await()
            }
        }
        withTimeout(5000) { allStarted.await() }
        unblockFirst.complete(Unit)
        job.join()
        assertEquals((0..9).toList(), started)
    }

    @Test fun cancellationStopsAdmissionAndDownloadsAreBarriers() = runBlocking {
        val started = mutableListOf<Int>()
        val full = CompletableDeferred<Unit>()
        val job = launch {
            runReadWave((0..100).toList()) { index ->
                started += index
                if (index == 3) full.complete(Unit)
                awaitCancellation()
            }
        }
        withTimeout(5000) { full.await() }
        job.cancelAndJoin()
        assertEquals(listOf(0, 1, 2, 3), started)
        assertEquals(emptySet<String>(), parallelReadTools.intersect(setOf("download_file", "visit_web", "edit_file")))
    }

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
