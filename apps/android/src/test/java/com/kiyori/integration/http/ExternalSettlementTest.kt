package com.kiyori.integration.http

import com.ai.assistance.operit.integrations.externalchat.ExternalChatResult
import com.kiyori.data.backup.DataMaintenanceCoordinator
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalSettlementTest {
    @get:Rule val folder = TemporaryFolder()
    private val callback = "https://callback.invalid/result"
    private val answer = ExternalChatResult(requestId = "A", success = true, aiResponse = "original")

    @Before
    fun setUp() = DataMaintenanceCoordinator.resetForTesting()

    @After
    fun tearDown() = DataMaintenanceCoordinator.resetForTesting()

    @Test
    fun readFlushWake() = runTest {
        for (path in listOf("read", "commit", "timer")) {
            val root = folder.newFolder(path)
            val live = File(root, "live")
            val saved = File(root, "saved")
            val file = File(live, "jobs.json")
            val store = ExternalChatAsyncJobStore(file)
            val deliveries = mutableListOf<ExternalChatResult>()
            val faults = mutableListOf<Exception>()
            val observer = launch {
                observeExternalOutbox(store, onFault = { faults.add(it) }) { record ->
                    deliveries.add(requireNotNull(record.result))
                    store.recordCallbackOutcome(record.requestId, true, record.callbackAttempts + 1)
                }
            }
            runCurrent()
            val accepted = store.tryAccept("A", callback) as AsyncJobAcceptResult.NewlyAccepted
            store.tryAccept("B", callback)
            store.markRunning("A")
            assertTrue(live.renameTo(saved))
            live.writeText("synthetic write blocker")
            assertThrows(AsyncJobPersistenceException::class.java) { store.recordResult("A", answer) }
            runCurrent()
            assertTrue(faults.single() is AsyncJobPersistenceException)
            assertTrue(deliveries.isEmpty())
            assertTrue(live.delete())
            assertTrue(saved.renameTo(live))
            val revision = store.outboxRevision.value
            when (path) {
                "read" -> assertEquals(answer, store.getJob("A")?.result)
                "commit" -> store.markRunning("B")
                "timer" -> assertTrue(store.hasPendingCommits())
            }
            if (path != "timer") {
                assertFalse(store.hasPendingCommits())
                assertTrue(store.outboxRevision.value > revision)
            }
            advanceTimeBy(ExternalChatAsyncJobStore.computeBackoffDelayMs(1))
            runCurrent()
            assertEquals(listOf(answer), deliveries)
            store.signalOutbox()
            runCurrent()
            assertEquals(listOf(answer), deliveries)
            assertTrue(store.tryAccept("A", callback) is AsyncJobAcceptResult.Duplicate)
            val persisted = ExternalChatAsyncJobStore(file).getJob("A")
            assertEquals(accepted.record.deliveryId, persisted?.deliveryId)
            assertEquals(ExternalChatAsyncJobRecord.CALLBACK_DELIVERED, persisted?.callbackStatus)
            assertEquals(1, persisted?.callbackAttempts)
            observer.cancelAndJoin()
        }
    }

    @Test
    fun deliveryHandoff() = runTest {
        val store = ExternalChatAsyncJobStore(folder.root.resolve("jobs.json"))
        store.tryAccept("A", callback)
        val record = requireNotNull(store.recordResult("A", answer))
        val stopped = Job()
        val old = CoroutineScope(stopped + StandardTestDispatcher(testScheduler))
        old.scheduleExternalDelivery(store, record) { error("cancelled before entry") }
        assertNull(store.claimDelivery(record))
        stopped.cancel()
        runCurrent()
        val prior = requireNotNull(store.claimDelivery(record))
        store.releaseDelivery(prior)
        val current = requireNotNull(store.claimDelivery(record))
        store.releaseDelivery(prior)
        store.releaseDeliveryLease("A")
        assertNotNull(store.currentDelivery(current))
        var calls = 0
        val next = launch {
            observeExternalOutbox(store, onFault = { throw it }) {
                calls++
                store.recordCallbackOutcome(it.requestId, true, it.callbackAttempts + 1)
            }
        }
        runCurrent()
        assertEquals(0, calls)
        store.releaseDelivery(current)
        runCurrent()
        assertEquals(1, calls)
        assertTrue(store.pendingRedeliveryJobs().isEmpty())
        assertTrue(store.tryAcquireDeliveryLease("A"))
        store.releaseDeliveryLease("A")
        next.cancelAndJoin()
    }

    @Test
    fun cancellationDuringBackoffHandsOffInEitherScanOrder() = runTest {
        for (scanFirst in listOf(true, false)) {
            val store = ExternalChatAsyncJobStore(
                folder.newFolder().resolve("jobs.json"),
                nowProvider = { testScheduler.currentTime }
            )
            store.tryAccept("A", callback)
            store.recordResult("A", answer)
            val retry = requireNotNull(store.recordCallbackOutcome("A", false, 1, retryable = true))
            val old = launch {
                observeExternalOutbox(store, onFault = { throw it }) { error("old service") }
            }
            runCurrent()
            if (!scanFirst) old.cancelAndJoin()
            val calls = mutableListOf<String>()
            val replacement = launch {
                observeExternalOutbox(store, onFault = { throw it }) {
                    calls.add(it.deliveryId)
                    assertEquals(1, it.callbackAttempts)
                    store.recordCallbackOutcome(it.requestId, true, 2)
                }
            }
            runCurrent()
            if (scanFirst) old.cancelAndJoin()
            advanceTimeBy(ExternalChatAsyncJobStore.computeBackoffDelayMs(1))
            assertTrue(calls.isEmpty())
            runCurrent()
            assertEquals(listOf(retry.deliveryId), calls)
            replacement.cancelAndJoin()
        }
    }

    @Test
    fun changedAttemptAndUncommittedOutcomeCannotBeSentAgain() = runTest {
        val live = folder.newFolder("live")
        val saved = folder.root.resolve("saved")
        val store = ExternalChatAsyncJobStore(live.resolve("jobs.json"))
        store.tryAccept("A", callback)
        val record = requireNotNull(store.recordResult("A", answer))
        val old = requireNotNull(store.claimDelivery(record))
        val retry = requireNotNull(store.recordCallbackOutcome("A", false, 1, retryable = true))
        assertNull(store.currentDelivery(old))
        store.releaseDelivery(old)
        val current = requireNotNull(store.claimDelivery(retry))
        assertTrue(live.renameTo(saved))
        live.writeText("synthetic write blocker")
        assertThrows(AsyncJobPersistenceException::class.java) { store.recordCallbackOutcome("A", true, 2) }
        assertNull(store.currentDelivery(current))
        assertTrue(store.pendingRedeliveryJobs().isEmpty())
        store.releaseDelivery(current)
        assertTrue(live.delete())
        assertTrue(saved.renameTo(live))
        assertEquals(listOf("A"), store.flushPendingCommits())
        assertTrue(store.pendingRedeliveryJobs().isEmpty())
    }
}
