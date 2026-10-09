package com.kiyori.feature.settings.screens

import com.ai.assistance.operit.data.model.CharacterCard
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterCardFieldSaveCoordinatorTest {
    @Test
    fun `queued edits to one field retain the newest value`() = runBlocking {
        var stored = CharacterCard(id = "card", name = "before")
        val firstLoadStarted = CompletableDeferred<Unit>()
        val releaseFirstLoad = CompletableDeferred<Unit>()
        var loads = 0
        val coordinator = CharacterCardFieldSaveCoordinator(
            load = {
                if (loads++ == 0) {
                    firstLoadStarted.complete(Unit)
                    releaseFirstLoad.await()
                }
                stored
            },
            save = { stored = it },
        )
        val first = async { coordinator.update("card") { it.copy(name = "a") } }
        firstLoadStarted.await()
        val secondQueued = CompletableDeferred<Unit>()
        val second = async {
            secondQueued.complete(Unit)
            coordinator.update("card") { it.copy(name = "ab") }
        }
        secondQueued.await()
        val thirdQueued = CompletableDeferred<Unit>()
        val third = async {
            thirdQueued.complete(Unit)
            coordinator.update("card") { it.copy(name = "abc") }
        }
        thirdQueued.await()
        releaseFirstLoad.complete(Unit)
        first.await()
        second.await()
        third.await()
        assertEquals("abc", stored.name)
        assertEquals(3, loads)
    }

    @Test
    fun `overlapping field edits preserve both values and binding metadata`() = runBlocking {
        var stored = CharacterCard(id = "card", name = "before", description = "before", chatModelConfigId = "model")
        val firstSaveStarted = CompletableDeferred<Unit>()
        val secondEditStarted = CompletableDeferred<Unit>()
        val releaseFirstSave = CompletableDeferred<Unit>()
        var saves = 0
        val coordinator = CharacterCardFieldSaveCoordinator(
            load = { stored },
            save = {
                if (saves++ == 0) {
                    firstSaveStarted.complete(Unit)
                    releaseFirstSave.await()
                }
                stored = it
            },
        )
        val name = async { coordinator.update("card") { it.copy(name = "new name") } }
        firstSaveStarted.await()
        val description = async {
            secondEditStarted.complete(Unit)
            coordinator.update("card") { it.copy(description = "new description") }
        }
        secondEditStarted.await()
        releaseFirstSave.complete(Unit)
        name.await()
        description.await()
        assertEquals("new name", stored.name)
        assertEquals("new description", stored.description)
        assertEquals("model", stored.chatModelConfigId)
        assertEquals(2, saves)
    }

    @Test
    fun `failed save propagates and releases the next edit`() = runBlocking {
        var stored = CharacterCard(id = "card", name = "before")
        var fail = true
        val coordinator = CharacterCardFieldSaveCoordinator(load = { stored }, save = {
            if (fail) throw java.io.IOException("storage unavailable")
            stored = it
        })
        var propagated = false
        try { coordinator.update("card") { it.copy(name = "failed") } }
        catch (_: java.io.IOException) { propagated = true }
        assertTrue(propagated)
        assertEquals("before", stored.name)
        fail = false
        coordinator.update("card") { it.copy(description = "saved") }
        assertEquals("before", stored.name)
        assertEquals("saved", stored.description)
    }
}
