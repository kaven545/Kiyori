package com.kiyori.codexruntime

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessSupervisorTest {
    private val attempts = mutableListOf<String>()
    private val closed = mutableListOf<String>()
    private val closeFailures = mutableMapOf<String, Throwable>()
    private val hostToRuntime = arrayOf(handle("first.read"), handle("first.write"))
    private val runtimeToHost = arrayOf(handle("second.read"), handle("second.write"))
    private val network = handle("network")
    private val process = Any()
    private val pipesInReverse = listOf("second.write", "second.read", "first.write", "first.read")

    private fun handle(name: String) = Closeable {
        closed.add(name)
        closeFailures[name]?.let { throw it }
    }

    private fun launch(failAt: String? = null, failure: Throwable = IOException()) =
        launchCodexProcess(
            createPipe = {
                val name = if (attempts.isEmpty()) "first" else "second"
                attempts.add(name)
                if (failAt == name) throw failure
                if (name == "first") hostToRuntime else runtimeToHost
            },
            createNetwork = {
                attempts.add("network")
                if (failAt == "network") throw failure
                network
            },
            start = {
                assertSame(network, it)
                attempts.add("start")
                if (failAt == "start") throw failure
                process
            },
        )

    @Test fun firstPipeFailureStopsBeforeAnyOtherAcquisition() {
        assertNull(launch("first"))
        assertEquals(listOf("first"), attempts)
        assertTrue(closed.isEmpty())
    }

    @Test fun secondPipeFailureClosesBothEndsOfTheFirstPipeOnce() {
        assertNull(launch("second"))
        assertEquals(listOf("first", "second"), attempts)
        assertEquals(listOf("first.write", "first.read"), closed)
    }

    @Test fun networkConstructionFailureClosesBothPipesBeforeReturning() {
        assertNull(launch("network"))
        assertEquals(listOf("first", "second", "network"), attempts)
        assertEquals(pipesInReverse, closed)
    }

    @Test fun launchFailureReleasesNetworkThenAllEndsEvenWhenMultipleClosesFail() {
        closeFailures["network"] = IOException()
        closeFailures["second.write"] = IllegalStateException()
        assertNull(launch("start"))
        assertEquals(listOf("first", "second", "network", "start"), attempts)
        assertEquals(listOf("network") + pipesInReverse, closed)
    }

    @Test fun cancellationStillReleasesResourcesAndEscapesAsCancellation() {
        val cancellation = CancellationException()
        closeFailures["network"] = IOException()
        assertSame(cancellation, assertThrows(CancellationException::class.java) {
            launch("start", cancellation)
        })
        assertEquals(listOf("network") + pipesInReverse, closed)
    }

    @Test fun cancellationDuringCleanupEscapesEvenAfterAnOrdinaryLaunchFailure() {
        val cancellation = CancellationException()
        closeFailures["network"] = cancellation
        assertSame(cancellation, assertThrows(CancellationException::class.java) { launch("start") })
        assertEquals(listOf("network") + pipesInReverse, closed)
    }

    @Test fun closeErrorEscapesAfterTheRemainingEndsHaveBeenReleased() {
        val failure = AssertionError()
        closeFailures["second.read"] = failure
        closeFailures["first.write"] = CancellationException()
        assertSame(failure, assertThrows(AssertionError::class.java) { launch("start") })
        assertEquals(listOf("network") + pipesInReverse, closed)
    }

    @Test fun successTransfersTheOriginalPipesNetworkAndProcessWithoutClosingThem() {
        val started = requireNotNull(launch())
        assertEquals(listOf("first", "second", "network", "start"), attempts)
        assertSame(hostToRuntime, started.hostToRuntime)
        assertSame(runtimeToHost, started.runtimeToHost)
        assertSame(network, started.network)
        assertSame(process, started.process)
        assertTrue(closed.isEmpty())
    }
}
