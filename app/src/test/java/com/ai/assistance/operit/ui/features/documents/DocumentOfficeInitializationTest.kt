package com.ai.assistance.operit.ui.features.documents

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentOfficeInitializationTest {
    @Test fun `bootstrap diagnostic preserves native stage and fixed reason without raw private details`() {
        val error = DocumentOfficeStartupException(DocumentOfficeStartupStage.BOOTSTRAP,
            DocumentOfficeBootstrapException(9, IllegalStateException("Office API version is incomplete")))
        assertTrue(error.message!!.contains("O06-N9-API_VERSION"))
        assertTrue(error.message!!.contains("接口不可用"))
        val unknown = DocumentOfficeStartupException(DocumentOfficeStartupStage.BOOTSTRAP,
            DocumentOfficeBootstrapException(8, IllegalStateException("/private/person.docx")))
        assertTrue(unknown.message!!.contains("O06-N8-FAILED"))
        assertFalse(unknown.message!!.contains("person"))
    }
    @Test fun `concurrent requests share one initialization and one result`() = runTest {
        val owner = DocumentOfficeInitialization<Any>()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val action: suspend ((DocumentOfficeStartupStage) -> Unit) -> Any = { report ->
            calls++; report(DocumentOfficeStartupStage.BOOTSTRAP); gate.await(); Any()
        }
        val first = async { owner.get(action) }; val second = async { owner.get(action) }
        runCurrent()
        assertEquals(1, calls)
        assertEquals(DocumentOfficeStartupStage.BOOTSTRAP, owner.state.value.stage)
        gate.complete(Unit)
        assertSame(first.await(), second.await())
        assertEquals(DocumentOfficeStartupStage.READY, owner.state.value.stage)
    }

    @Test fun `failure survives repeated requests without replay or private exception text`() = runTest {
        val owner = DocumentOfficeInitialization<Any>()
        var calls = 0
        var first: DocumentOfficeStartupException? = null
        repeat(2) {
            try {
                owner.get { report -> calls++; report(DocumentOfficeStartupStage.MANIFEST)
                    throw java.io.FileNotFoundException("/private/document/person.docx") }
                fail("missing resources must fail")
            } catch (failure: DocumentOfficeStartupException) {
                if (first == null) first = failure else assertSame(first, failure)
                assertTrue(failure.message!!.contains("O01-MISSING"))
                assertFalse(failure.message!!.contains("person"))
            }
        }
        assertEquals(1, calls)
        assertSame(first, owner.state.value.failure)
    }

    @Test fun `linkage error is retained as a visible startup failure`() = runTest {
        val owner = DocumentOfficeInitialization<Any>()
        try {
            owner.get { report -> report(DocumentOfficeStartupStage.BRIDGE); throw UnsatisfiedLinkError("private path") }
            fail()
        } catch (failure: DocumentOfficeStartupException) {
            assertTrue(failure.message!!.contains("O05-LINK"))
            assertFalse(failure.message!!.contains("private path"))
        }
    }

    @Test fun `cancelling caller waits for entered initialization and preserves the engine`() = runTest {
        val owner = DocumentOfficeInitialization<Any>()
        val gate = CompletableDeferred<Unit>()
        val engine = Any()
        val caller = launch { owner.get { report -> report(DocumentOfficeStartupStage.BOOTSTRAP); gate.await(); engine } }
        runCurrent(); caller.cancel(); runCurrent()
        assertFalse(caller.isCompleted)
        gate.complete(Unit); caller.join()
        assertSame(engine, owner.get { error("must not replay") })
    }

    @Test fun `cancelled queued request never invokes initialization`() = runTest {
        val owner = DocumentOfficeInitialization<Any>()
        val gate = CompletableDeferred<Unit>()
        val first = launch { owner.get { gate.await(); Any() } }
        runCurrent()
        val queued = launch { owner.get { error("must not enter") } }
        runCurrent(); queued.cancelAndJoin(); gate.complete(Unit); first.join()
        assertEquals(DocumentOfficeStartupStage.READY, owner.state.value.stage)
    }
}
