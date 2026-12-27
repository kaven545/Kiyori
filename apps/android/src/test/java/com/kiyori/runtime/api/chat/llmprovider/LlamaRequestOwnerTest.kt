package com.kiyori.runtime.api.chat.llmprovider

import com.kiyori.platform.util.exceptions.UserCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaRequestOwnerTest {
    private val events = mutableListOf<String>()
    private var created = 0
    private val owner = LlamaRequestOwner(
        create = { ++created },
        cancel = { events.add("cancel $it") },
        release = { events.add("release $it") },
    )

    @Test(timeout = 5000)
    fun overlappingTemplateCannotReplaceGrammarAndCloseWaitsForTheOriginalRequest() = runBlocking {
        val failure = runCatching {
            owner.withRequest { epoch ->
                assertEquals(1, owner.sessionFor(epoch))
                withContext(Dispatchers.Default) {
                    val estimate = owner.withRequest(onBusy = { 0 }) { error("overwrote active template") }
                    assertEquals(0, estimate)
                    val nested = runCatching { owner.withRequest { error("unexpected entry") } }
                    assertEquals("llama.cpp session is busy", nested.exceptionOrNull()?.message)
                    owner.closeSession()
                    owner.closeSession()
                }
                assertEquals(listOf("cancel 1"), events)
                owner.checkActive(epoch)
            }
        }
        assertTrue(failure.exceptionOrNull() is UserCancellationException)
        assertEquals(listOf("cancel 1", "release 1"), events)
        owner.withRequest { epoch -> assertEquals(2, owner.sessionFor(epoch)) }
        owner.closeSession()
        assertEquals(listOf("cancel 1", "release 1", "release 2"), events)
    }

    @Test
    fun cancellationBeforeOpenDoesNotCreateASessionOrInvalidateTheNextRequest() = runBlocking {
        val failure = runCatching {
            owner.withRequest { epoch ->
                owner.cancelStreaming()
                owner.sessionFor(epoch)
            }
        }
        assertTrue(failure.exceptionOrNull() is UserCancellationException)
        assertEquals(0, created)
        owner.withRequest { epoch -> assertEquals(1, owner.sessionFor(epoch)) }
    }

    @Test
    fun callbackFailureSurvivesConcurrentClose() = runBlocking {
        val first = IllegalArgumentException("callback")
        val thrown = runCatching {
            owner.withRequest { epoch ->
                owner.sessionFor(epoch)
                owner.closeSession()
                throw first
            }
        }.exceptionOrNull()
        assertSame(first, thrown)
        assertEquals(listOf("cancel 1", "release 1"), events)
    }
}
