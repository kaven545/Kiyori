package com.kiyori.integration.ai.onboarding

import com.kiyori.runtime.tools.system.ShizukuStatusSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PermissionSnapshotRefreshTest {
    private fun reading(granted: Boolean) = PermissionReading(
        snapshot = KiyoriPermissionSnapshot(KiyoriPermissionId.entries.associateWith {
            if (granted) KiyoriPermissionStatus.GRANTED else KiyoriPermissionStatus.NOT_GRANTED
        }),
        capabilities = ActiveCapabilitiesState(
            accessibilityEnabled = granted,
            accessibilityConnected = granted,
            legacyAccessibilityEnabled = false,
            shizukuInstalled = false,
            shizukuSnapshot = ShizukuStatusSnapshot(false, false, null, false, null, "", ""),
            deviceRooted = granted,
            rootGranted = granted,
        ),
    )

    private suspend fun PermissionSnapshotRefresh.publish(value: PermissionReading) {
        assertTrue(refreshing)
        read(refreshRequestId, onFailure = { throw AssertionError(it) }) { value }
        assertFalse(refreshing)
    }

    @Test
    fun olderSuccessAndFailureCannotReplaceTheNewerPairOrItsStatus() = runTest {
        for (failOld in listOf(false, true)) {
            val refresh = PermissionSnapshotRefresh()
            refresh.resume()
            val gate = CompletableDeferred<Unit>()
            val old = launch(start = CoroutineStart.UNDISPATCHED) {
                refresh.read(refresh.refreshRequestId, onFailure = { fail("stale failure") }) { probeRoot ->
                    assertTrue(probeRoot)
                    gate.await()
                    if (failOld) error("old")
                    reading(false)
                }
            }
            refresh.requestRefresh(probeRoot = false)
            val latest = reading(true)
            refresh.read(refresh.refreshRequestId, onFailure = { throw AssertionError(it) }) { probeRoot ->
                assertFalse(probeRoot)
                latest
            }
            gate.complete(Unit)
            old.join()
            assertSame(latest, refresh.reading)
            assertFalse(refresh.refreshFailed)
            assertFalse(refresh.refreshing)
        }
    }

    @Test
    fun lateCompletionCannotClearBusyStateAfterResumeOrPublishOffscreen() = runTest {
        val refresh = PermissionSnapshotRefresh()
        refresh.resume()
        val gate = CompletableDeferred<Unit>()
        val old = launch(start = CoroutineStart.UNDISPATCHED) {
            refresh.read(refresh.refreshRequestId, onFailure = { fail() }) {
                gate.await()
                reading(false)
            }
        }
        refresh.pause()
        refresh.requestRefresh()
        assertFalse(refresh.refreshing)
        refresh.resume()
        gate.complete(Unit)
        old.join()
        assertTrue(refresh.refreshing)
        assertNull(refresh.reading)
        refresh.read(refresh.refreshRequestId, onFailure = { fail() }) {
            refresh.dispose()
            reading(true)
        }
        assertNull(refresh.reading)
        assertFalse(refresh.refreshing)
    }

    @Test
    fun firstFailureHasNoGrantProjectionAndLaterFailureKeepsTheLastPairMarkedStale() = runTest {
        val refresh = PermissionSnapshotRefresh()
        var failures = 0
        suspend fun failRefresh() {
            refresh.read(refresh.refreshRequestId, onFailure = { failures++ }) { error("fixture") }
            assertTrue(refresh.refreshFailed)
            assertFalse(refresh.refreshing)
        }
        refresh.resume()
        failRefresh()
        assertNull(refresh.reading)
        assertNull(refresh.beginOperation(KiyoriPermissionId.CAMERA, false))
        val previous = reading(false)
        refresh.requestRefresh()
        refresh.publish(previous)
        assertFalse(refresh.refreshFailed)
        val gate = CompletableDeferred<Unit>()
        refresh.requestRefresh()
        val old = launch(start = CoroutineStart.UNDISPATCHED) {
            refresh.read(refresh.refreshRequestId, onFailure = { fail() }) {
                gate.await()
                reading(true)
            }
        }
        refresh.requestRefresh()
        failRefresh()
        gate.complete(Unit)
        old.join()
        assertEquals(2, failures)
        assertSame(previous, refresh.reading)
        assertTrue(refresh.refreshFailed)
        refresh.requestRefresh()
        refresh.publish(reading(true))
        assertTrue(requireNotNull(refresh.reading).capabilities.rootGranted)
        assertFalse(refresh.refreshFailed)
    }

    @Test
    fun cancellationPropagatesAndNonCooperativeReadersCannotPublish() = runTest {
        val refresh = PermissionSnapshotRefresh()
        refresh.resume()
        val cancelled = CancellationException("cancelled")
        try {
            refresh.read(refresh.refreshRequestId, onFailure = { fail() }) { throw cancelled }
            fail("cancellation swallowed")
        } catch (caught: CancellationException) {
            assertSame(cancelled, caught)
        }
        assertFalse(refresh.refreshing)
        refresh.requestRefresh()
        val gate = CompletableDeferred<Unit>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            refresh.read(refresh.refreshRequestId, onFailure = { fail() }) {
                withContext(NonCancellable) { gate.await() }
                reading(true)
            }
        }
        job.cancel()
        gate.complete(Unit)
        job.join()
        assertNull(refresh.reading)
        assertFalse(refresh.refreshFailed)
        assertFalse(refresh.refreshing)
    }

    @Test
    fun activityReturnUnlocksButCallbackOperationsKeepTheirOwnGeneration() = runTest {
        val refresh = PermissionSnapshotRefresh()
        refresh.resume()
        refresh.requestRefresh(probeRoot = false)
        refresh.read(refresh.refreshRequestId, onFailure = { fail() }) { probeRoot ->
            assertTrue(probeRoot)
            reading(false)
        }
        val activity = requireNotNull(refresh.beginOperation(KiyoriPermissionId.OVERLAY, true))
        refresh.pause()
        refresh.resume()
        assertNull(refresh.activePermissionId)
        assertNull(refresh.beginOperation(KiyoriPermissionId.ROOT, false))
        refresh.publish(reading(false))
        for (permission in listOf(KiyoriPermissionId.SHIZUKU, KiyoriPermissionId.ROOT, KiyoriPermissionId.CAMERA)) {
            val generation = requireNotNull(refresh.beginOperation(permission, permission == KiyoriPermissionId.SHIZUKU))
            if (permission == KiyoriPermissionId.SHIZUKU) refresh.setActivityReturn(generation, false)
            refresh.pause()
            refresh.resume()
            refresh.publish(reading(false))
            refresh.finishOperation(activity)
            assertEquals(permission, refresh.activePermissionId)
            assertNull(refresh.beginOperation(KiyoriPermissionId.OVERLAY, true))
            refresh.finishOperation(generation)
            assertNull(refresh.activePermissionId)
            refresh.publish(reading(true))
        }
    }
}
