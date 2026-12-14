package com.kiyori.feature.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelConfigAutoSaveSupportTest {
    private fun testScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Test
    fun `failure from a disposed action is cleared when its key unregisters`() = runBlocking {
        val coordinator = ModelConfigSaveCoordinator(testScope())
        coordinator.register("disposed") { throw IllegalStateException("boom") }
        val failure = runCatching { coordinator.flushAll() }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)

        coordinator.unregister("disposed")

        var nextCalls = 0
        coordinator.register("next") { nextCalls++ }
        coordinator.flushAll()
        assertEquals(1, nextCalls)
    }

    @Test
    fun `failed background flush does not poison unrelated keys after dispose`() = runBlocking {
        val coordinator = ModelConfigSaveCoordinator(testScope())
        var oldCalls = 0
        coordinator.register("old") {
            oldCalls++
            throw IllegalStateException("native failure")
        }
        coordinator.flushInBackground("old")
        coordinator.unregister("old")

        var nextCalls = 0
        coordinator.register("next") { nextCalls++ }
        coordinator.flushAll()
        assertEquals(1, oldCalls)
        assertEquals(1, nextCalls)
    }

    @Test
    fun `failed background flush for an active key is cleared by a successful retry`() = runBlocking {
        val coordinator = ModelConfigSaveCoordinator(testScope())
        var attempts = 0
        coordinator.register("active") {
            attempts++
            if (attempts == 1) throw IllegalStateException("first failure")
        }
        coordinator.flushInBackground("active")

        // flushAll waits for the pending background job, retries the active action, then succeeds.
        coordinator.flushAll()
        assertEquals(2, attempts)

        // The successful retry must clear the recorded failure, otherwise this call would
        // rethrow the old exception even though every action succeeds.
        coordinator.flushAll()
        assertEquals(3, attempts)
    }

    @Test
    fun `registering a new owner for the same key does not inherit an old failure`() = runBlocking {
        val coordinator = ModelConfigSaveCoordinator(testScope())
        coordinator.register("same-key") { throw IllegalStateException("old owner") }
        assertTrue(runCatching { coordinator.flushAll() }.exceptionOrNull() is IllegalStateException)

        // Re-register without an explicit unregister (Compose replacement path).
        var newCalls = 0
        coordinator.register("same-key") { newCalls++ }
        coordinator.flushAll()
        assertEquals(1, newCalls)
    }
}
