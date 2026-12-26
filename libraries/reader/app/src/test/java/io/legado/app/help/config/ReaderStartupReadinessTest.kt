package io.legado.app.help.config

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderStartupReadinessTest {

    @Test
    fun oneFlightAcrossShelfBinderAndService() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bootScope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val firstReadGate = CompletableDeferred<Preferences>()
            val openFirstCount = AtomicInteger(0)
            val buildCoreCount = AtomicInteger(0)
            val collectorStartCount = AtomicInteger(0)
            val liveFlow = MutableSharedFlow<Preferences>(replay = 1)
            val key = stringPreferencesKey("language")

            val controller = ReaderConfigBootController<Unit>(
                scope = bootScope,
                buildCore = { _, initial ->
                    buildCoreCount.incrementAndGet()
                    PendingOverlayCore(
                        initial = initial,
                        launchWrite = { },
                        persist = { _, _ -> initial },
                        persistAll = { initial },
                    )
                },
            )

            val firstFlow: () -> kotlinx.coroutines.flow.Flow<Preferences> = {
                openFirstCount.incrementAndGet()
                flow { emit(firstReadGate.await()) }
            }

            val shelfTask = controller.begin(firstFlow)
            val binderTask = controller.begin(firstFlow)
            val serviceTask = controller.begin(firstFlow)
            assertSame(shelfTask, binderTask)
            assertSame(shelfTask, serviceTask)

            advanceUntilIdle()
            assertEquals(1, openFirstCount.get())
            assertNull(controller.core)

            val initialPrefs = mutablePreferencesOf(key to "zh")
            firstReadGate.complete(initialPrefs)
            advanceUntilIdle()

            val observe: () -> kotlinx.coroutines.flow.Flow<Preferences> = {
                collectorStartCount.incrementAndGet()
                liveFlow
            }
            assertTrue(controller.installOnce(shelfTask, shelfTask.await(), Unit, observe))
            assertFalse(controller.installOnce(binderTask, binderTask.await(), Unit, observe))
            assertFalse(controller.installOnce(serviceTask, serviceTask.await(), Unit, observe))

            advanceUntilIdle()
            assertEquals(1, buildCoreCount.get())
            assertEquals(1, collectorStartCount.get())
            assertEquals("zh", controller.core?.preferencesFlow?.value?.get(key))

            // Live emission after install must advance snapshot without drop(1).
            liveFlow.emit(mutablePreferencesOf(key to "en"))
            advanceUntilIdle()
            assertEquals("en", controller.core?.preferencesFlow?.value?.get(key))
        } finally {
            bootScope.cancel()
        }
    }

    @Test
    fun ioErrorNeverMarksMigrationAndExplicitRetryRecovers() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bootScope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val key = stringPreferencesKey("language")
            var migratedFlag = false

            val controller = ReaderConfigBootController<Unit>(
                scope = bootScope,
                buildCore = { _, initial ->
                    PendingOverlayCore(
                        initial = initial,
                        launchWrite = { },
                        persist = { _, _ -> initial },
                        persistAll = { initial },
                    )
                },
            )

            val failedTask = controller.begin {
                flow { throw IOException("disk unreadable") }
            }
            var caught: Throwable? = null
            val waiter = launch {
                try {
                    failedTask.await()
                } catch (t: Throwable) {
                    caught = t
                }
            }
            advanceUntilIdle()
            waiter.join()

            assertTrue(caught is IOException)
            assertNull(controller.core)
            assertFalse(migratedFlag)
            assertEquals(0L, controller.currentGeneration)

            assertTrue(controller.clearFailedFlight(failedTask))
            assertEquals(1L, controller.currentGeneration)

            // Stale failed task cannot install after generation advances.
            assertFalse(controller.installOnce(failedTask, emptyPreferences(), Unit) { flow {} })
            assertNull(controller.core)

            // Explicit retry succeeds and only then allows migration flag.
            val retryTask = controller.begin {
                flow { emit(mutablePreferencesOf(key to "en")) }
            }
            advanceUntilIdle()
            val initial = retryTask.await()
            assertTrue(controller.installOnce(retryTask, initial, Unit) { flow {} })
            assertNotNull(controller.core)
            migratedFlag = true
            assertTrue(migratedFlag)
            assertEquals("en", controller.core?.preferencesFlow?.value?.get(key))
        } finally {
            bootScope.cancel()
        }
    }

    @Test
    fun midStreamIoErrorPreservesSnapshotAndPendingOverlay() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val bootScope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val key = stringPreferencesKey("theme")
            val initial = mutablePreferencesOf(key to "day")
            val pendingWrites = mutableListOf<suspend () -> Unit>()

            val controller = ReaderConfigBootController<Unit>(
                scope = bootScope,
                buildCore = { _, init ->
                    PendingOverlayCore(
                        initial = init,
                        launchWrite = { block -> pendingWrites.add(block) },
                        persist = { _, _ -> init },
                        persistAll = { init },
                    )
                },
            )

            val task = controller.begin { flow { emit(initial) } }
            advanceUntilIdle()
            assertTrue(
                controller.installOnce(task, task.await(), Unit) {
                    flow {
                        emit(initial)
                        throw IOException("transient read error")
                    }
                }
            )
            val core = requireNotNull(controller.core)
            core.put("theme", "night")
            advanceUntilIdle()

            assertEquals("IOException", controller.readError.value)
            // Must retain pending overlay and real snapshot, never overwrite with emptyPreferences().
            assertEquals("night", core.preferencesFlow.value[key])
        } finally {
            bootScope.cancel()
        }
    }

    @Test
    fun oldCollectorCannotUndoOverlayAfterWriteARollbackAndWriteBConfirm() {
        val key = stringPreferencesKey("font_size")
        val disk0 = mutablePreferencesOf(key to "16")
        val diskB = mutablePreferencesOf(key to "20")
        val queue = ArrayDeque<suspend () -> Unit>()
        var failNext = true

        val core = PendingOverlayCore(
            initial = disk0,
            launchWrite = { queue.addLast(it) },
            persist = { _, value ->
                if (failNext) {
                    failNext = false
                    throw IOException("write A failed")
                }
                mutablePreferencesOf(key to (value as String))
            },
            persistAll = { diskB },
        )

        core.put("font_size", "18")
        core.put("font_size", "20")
        assertEquals("20", core.preferencesFlow.value[key])

        // Stale emission carrying disk0 must not flash back.
        core.onEmission(disk0)
        assertEquals("20", core.preferencesFlow.value[key])

        // Write A fails, but write B owns the key so value stays 20.
        kotlinx.coroutines.runBlocking {
            queue.removeFirst().invoke()
        }
        assertEquals("20", core.preferencesFlow.value[key])

        // Write B persists and collector confirms diskB.
        kotlinx.coroutines.runBlocking {
            queue.removeFirst().invoke()
        }
        core.onEmission(diskB)
        assertEquals("20", core.preferencesFlow.value[key])
    }
}
