package com.kiyori.platform.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ProxyReadinessSettlementTest {
    @Test
    fun `unreadable configuration wakes both startup waiters with the same error`() = runBlocking {
        withTimeout(5_000) {
            val readiness = ProxyReadiness()
            val generation = readiness.begin()
            val waiters = List(2) {
                async(start = CoroutineStart.UNDISPATCHED) {
                    runCatching { readiness.await() }.exceptionOrNull()
                }
            }
            val error = KiyoriNetworkException(KiyoriNetworkErrorCode.CONFIG_INVALID, "unreadable")
            var reads = 0
            val failure = runCatching {
                readiness.readConfig(readiness.begin()) {
                    reads++
                    throw error
                }
            }

            assertSame(error, failure.exceptionOrNull())
            assertEquals(1, reads)
            assertEquals(generation, readiness.generation)
            assertEquals(KiyoriNetworkProxyReadiness.FAILED, readiness.state)
            waiters.forEach { assertSame(error, it.await()) }
            assertSame(error, runCatching { readiness.await() }.exceptionOrNull())
        }
    }

    @Test
    fun `empty store uses the default config and waits for actual reconciliation`() = runBlocking {
        withTimeout(5_000) {
            val readiness = ProxyReadiness()
            val generation = readiness.begin()
            val config = readiness.readConfig(generation) { KiyoriNetworkProxyConfig() }

            assertEquals(KiyoriNetworkProxyConfig(), config)
            assertEquals(KiyoriNetworkProxyReadiness.RECONCILING, readiness.state)
            readiness.complete(generation, Result.success(Unit))
            readiness.await()
            assertEquals(KiyoriNetworkProxyReadiness.READY, readiness.state)
        }
    }

    @Test
    fun `cancelled read settles its generation without poisoning the next attempt`() = runBlocking {
        withTimeout(5_000) {
            val readiness = ProxyReadiness()
            val first = readiness.begin()
            val cancellation = CancellationException("cancelled read")
            assertSame(cancellation, runCatching {
                readiness.readConfig(first) { throw cancellation }
            }.exceptionOrNull())
            assertSame(cancellation, runCatching { readiness.await() }.exceptionOrNull())

            val next = readiness.begin()
            assertEquals(first + 1, next)
            readiness.complete(first, Result.failure(cancellation))
            assertEquals(KiyoriNetworkProxyReadiness.RECONCILING, readiness.state)
            readiness.complete(next, Result.success(Unit))
            readiness.await()
            assertEquals(KiyoriNetworkProxyReadiness.READY, readiness.state)
        }
    }

    @Test
    fun `runtime failure invalidates old waiters before stale config completion`() = runBlocking {
        withTimeout(5_000) {
            val readiness = ProxyReadiness()
            val first = readiness.begin()
            val waiting = async(start = CoroutineStart.UNDISPATCHED) {
                runCatching { readiness.await() }.exceptionOrNull()
            }
            val failure = KiyoriNetworkException(KiyoriNetworkErrorCode.CORE_START_FAILED, "exit")
            val next = readiness.begin(supersededBy = failure)
            readiness.complete(first, Result.success(Unit))

            assertSame(failure, waiting.await())
            assertEquals(KiyoriNetworkProxyReadiness.RECONCILING, readiness.state)
            readiness.complete(next, Result.success(Unit))
            readiness.await()
        }
    }
}
