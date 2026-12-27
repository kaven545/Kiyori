package com.kiyori.feature.settings.sections

import com.kiyori.feature.settings.ModelConfigSaveCoordinator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RequestQueueInputTest {
    private val initial = RequestQueueLimits(12, 3)
    private val overflow = "2147483648"

    @Test
    fun bothFieldsDistinguishEmptyZeroAndOutOfRangeNumbers() {
        for ((text, value) in listOf("" to 0, "0" to 0, "1" to 1, "2147483647" to Int.MAX_VALUE)) {
            assertEquals(RequestQueueLimits(value, 3), RequestQueueInput(text, "3").limits())
            assertEquals(RequestQueueLimits(12, value), RequestQueueInput("12", text).limits())
        }
        for (bad in listOf(overflow, "9".repeat(80), "-1", "+1", " ", "2.3", "abc")) {
            assertNull(RequestQueueInput(bad, "3").limits())
            assertNull(RequestQueueInput("12", bad).limits())
        }
    }

    @Test
    fun overflowBlocksDebounceAndManualFlushUntilCorrected() = runTest {
        val writes = mutableListOf<RequestQueueLimits>()
        var refreshes = 0
        var failures = 0
        val editor = RequestQueueEditor(initial, { writes += it }, { refreshes++ })
        val coordinator = ModelConfigSaveCoordinator(backgroundScope)
        coordinator.register("request-queue:config") { editor.save() }
        backgroundScope.launch { editor.autoSave { failures++ } }
        runCurrent()

        for (invalid in listOf(RequestQueueInput(overflow, "5"), RequestQueueInput("9", overflow))) {
            editor.input.value = invalid
            advanceTimeBy(700)
            runCurrent()
            assertTrue(runCatching { coordinator.flushAll() }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(invalid, editor.input.value)
            assertTrue(writes.isEmpty())
            assertEquals(0, refreshes)
        }
        assertEquals(2, failures)
        editor.input.value = RequestQueueInput("9", "2147483647")
        advanceTimeBy(699)
        runCurrent()
        assertTrue(writes.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(RequestQueueLimits(9, Int.MAX_VALUE)), writes)
        assertEquals(1, refreshes)
        coordinator.flushAll()
        assertEquals(1, writes.size)

        editor.input.value = RequestQueueInput("0", "")
        coordinator.flushAll()
        advanceTimeBy(700)
        runCurrent()
        assertEquals(listOf(RequestQueueLimits(9, Int.MAX_VALUE), RequestQueueLimits(0, 0)), writes)
        assertEquals(2, refreshes)
    }

    @Test
    fun validEditsReachBothSavePathsWithoutDuplicateRefreshes() = runTest {
        val writes = mutableListOf<RequestQueueLimits>()
        var refreshes = 0
        val editor = RequestQueueEditor(initial, { writes += it }, { refreshes++ })
        val coordinator = ModelConfigSaveCoordinator(backgroundScope)
        coordinator.register("request-queue:config") { editor.save() }
        backgroundScope.launch { editor.autoSave { throw AssertionError(it) } }
        runCurrent()
        for ((text, value) in listOf("" to 0, "0" to 0, "1" to 1, "2147483647" to Int.MAX_VALUE)) {
            val before = writes.size
            editor.input.value = RequestQueueInput(text, "3")
            advanceTimeBy(700)
            runCurrent()
            assertEquals(RequestQueueLimits(value, 3), writes.last())
            coordinator.flushAll()
            editor.input.value = RequestQueueInput("12", text)
            coordinator.flushAll()
            assertEquals(RequestQueueLimits(12, value), writes.last())
            advanceTimeBy(700)
            runCurrent()
            assertEquals(before + 2, writes.size)
            assertEquals(writes.size, refreshes)
        }
    }

    @Test
    fun savingAgainAfterARefreshFailureDoesNotRepeatTheWrite() = runTest {
        var writes = 0
        var attempts = 0
        val editor = RequestQueueEditor(initial, { writes++ }, {
            if (++attempts == 1) error("refresh")
        })
        editor.input.value = RequestQueueInput("7", "2")
        assertTrue(runCatching { editor.save() }.exceptionOrNull() is IllegalStateException)
        editor.sync(RequestQueueLimits(7, 2))
        editor.save()
        editor.save()
        assertEquals(1, writes)
        assertEquals(2, attempts)
    }

    @Test
    fun configurationUpdatesPreserveInvalidTextAndUnrelatedEdits() = runTest {
        val editor = RequestQueueEditor(initial, { throw AssertionError("unexpected write") }, {})
        editor.input.value = RequestQueueInput("12", overflow)
        editor.sync(RequestQueueLimits(20, 8))
        assertEquals(RequestQueueInput("20", overflow), editor.input.value)
        editor.input.value = RequestQueueInput("21", overflow)
        editor.sync(RequestQueueLimits(30, 9))
        assertEquals(RequestQueueInput("21", overflow), editor.input.value)
    }

    @Test
    fun waitingSaveValidatesTheTextAfterAcquiringTheLock() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val writes = mutableListOf<RequestQueueLimits>()
        val editor = RequestQueueEditor(initial, { limits ->
            writes += limits
            started.complete(Unit)
            release.await()
        }, {})
        editor.input.value = RequestQueueInput("8", "3")
        val writer = launch { editor.save() }
        started.await()
        editor.input.value = RequestQueueInput("7", "4")
        val waiter = launch {
            assertTrue(runCatching { editor.save() }.exceptionOrNull() is IllegalArgumentException)
        }
        runCurrent()
        editor.input.value = RequestQueueInput("7", overflow)
        release.complete(Unit)
        writer.join()
        waiter.join()
        assertEquals(listOf(RequestQueueLimits(8, 3)), writes)
        assertEquals(RequestQueueInput("7", overflow), editor.input.value)
    }
}
