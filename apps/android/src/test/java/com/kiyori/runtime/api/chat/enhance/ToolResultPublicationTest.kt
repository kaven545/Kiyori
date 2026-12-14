package com.kiyori.runtime.api.chat.enhance

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ToolResultPublicationTest {
    private fun result(text: String) = ToolResult("read_file", true, StringResultData(text))

    @Test fun preparedProjectionIsSharedByPublicationAndModelResultsWithoutMutatingTheOriginal() = runBlocking {
        val raw = result("complete output")
        var prepared = 0
        val output = mutableListOf<ToolResult>()
        val batch = ToolResultPublication(1, prepare = {
            prepared++
            it.copy(result = StringResultData("saved output link"))
        }) { _, value -> output.add(value) }
        batch.complete(0, raw)
        assertEquals(1, prepared)
        assertEquals("complete output", raw.result.toString())
        assertEquals(output, batch.results())
        assertEquals("saved output link", output.single().result.toString())
    }

    @Test fun deniedResultsDoNotOvertakeEarlierExecutedCalls() = runBlocking {
        val output = mutableListOf<ToolResult>()
        val batch = ToolResultPublication(3) { _, value -> output.add(value) }
        val denied = result("denied").copy(success = false, error = "permission denied")
        batch.complete(1, denied)
        batch.complete(2, result("last"))
        assertEquals(emptyList<ToolResult>(), output)
        batch.complete(0, result("first"))
        assertEquals(listOf("first", "denied", "last"), batch.results().map { it.result.toString() })
        assertEquals(denied, output[1])
    }

    @Test fun outOfOrderCompletionPublishesOnlyTheCompletedPrefix() = runBlocking {
        val output = mutableListOf<String>()
        val batch = ToolResultPublication(3) { _, value -> output.add(value.result.toString()) }
        batch.complete(2, result("third"))
        batch.complete(0, result("first"))
        assertEquals(listOf("first"), output)
        batch.complete(1, result("second"))
        assertEquals(listOf("first", "second", "third"), output)
        assertEquals(output, batch.results().map { it.result.toString() })
    }

    @Test fun identicalResultsRemainDistinctAndConcurrentPublicationIsSerialized() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val output = mutableListOf<Int>()
        val batch = ToolResultPublication(2) { index, _ ->
            if (index == 0) { entered.complete(Unit); release.await() }
            output.add(index)
        }
        val identical = result("same")
        val first = async { batch.complete(0, identical) }
        entered.await()
        val second = async { batch.complete(1, identical) }
        release.complete(Unit)
        first.await(); second.await()
        assertEquals(listOf(0, 1), output)
        assertEquals(listOf(identical, identical), batch.results())
    }

    @Test fun incompleteDuplicateAndFailedPublicationCannotReportSuccess() {
        val incomplete = ToolResultPublication(1) { _, _ -> }
        assertThrows(IllegalStateException::class.java) { runBlocking { incomplete.results() } }
        runBlocking { incomplete.complete(0, result("one")) }
        assertThrows(IllegalStateException::class.java) { runBlocking { incomplete.complete(0, result("two")) } }
        val failed = ToolResultPublication(1) { _, _ -> error("sink failed") }
        assertThrows(IllegalStateException::class.java) { runBlocking { failed.complete(0, result("one")) } }
        assertThrows(IllegalStateException::class.java) { runBlocking { failed.results() } }
    }

    @Test fun laterCompletionCannotRetryPartiallyDeliveredOutput() {
        val output = mutableListOf<Int>()
        val batch = ToolResultPublication(2) { index, _ ->
            output.add(index)
            if (output.size == 1) error("sink failed after receiving content")
        }
        assertThrows(IllegalStateException::class.java) { runBlocking { batch.complete(0, result("first")) } }
        assertThrows(IllegalStateException::class.java) { runBlocking { batch.complete(1, result("second")) } }
        assertThrows(IllegalStateException::class.java) { runBlocking { batch.results() } }
        assertEquals(listOf(0), output)
    }

    @Test fun intermediateAndTerminalPublicationShareOneSerializedGate() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val output = mutableListOf<String>()
        val batch = ToolResultPublication(
            count = 2,
            publishIntermediate = { index, _ -> output.add("live-$index") },
        ) { index, _ ->
            if (index == 0) {
                entered.complete(Unit)
                release.await()
            }
            output.add("final-$index")
        }
        val first = async { batch.complete(0, result("first")) }
        entered.await()
        val live = async { batch.intermediate(1, result("live")) }
        yield()
        assertEquals(emptyList<String>(), output)
        release.complete(Unit)
        first.await()
        live.await()
        assertEquals(listOf("final-0", "live-1"), output)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { batch.intermediate(-1, result("bad")) }
        }
        Unit
    }

    @Test fun intermediateCannotBypassAPublicationFailure() {
        val failed = ToolResultPublication(1, publishIntermediate = { _, _ -> error("must not publish") }) { _, _ ->
            error("sink failed")
        }
        assertThrows(IllegalStateException::class.java) { runBlocking { failed.complete(0, result("one")) } }
        assertThrows(IllegalStateException::class.java) { runBlocking { failed.intermediate(0, result("live")) } }
    }
}
