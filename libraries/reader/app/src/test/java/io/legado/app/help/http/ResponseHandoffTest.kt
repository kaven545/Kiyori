package io.legado.app.help.http

import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResponseHandoffTest {
    private class PendingCall : Call by OkHttpClient().newCall(
        Request.Builder().url("https://reader.invalid/").build()
    ) {
        lateinit var callback: Callback
        var cancelled = false
        var closes = 0

        override fun enqueue(responseCallback: Callback) { callback = responseCallback }
        override fun execute(): Response = error("Unexpected synchronous call")
        override fun cancel() { cancelled = true }
        override fun isCanceled() = cancelled

        fun respond() {
            val source = object : ForwardingSource(Buffer().writeUtf8("book")) {
                override fun close() {
                    closes++
                    super.close()
                }
            }
            val response = Response.Builder().request(request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(source.buffer().asResponseBody()).build()
            callback.onResponse(this, response)
        }
    }

    @Test fun cancellationBeforeCallbackClosesLateResponse() = runTest {
        val call = PendingCall()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            call.await()
            error("Late response reached caller")
        }
        job.cancel()
        assertTrue(call.cancelled)
        call.respond()
        job.join()
        assertEquals(1, call.closes)
    }

    @Test fun cancellationAfterResumeButBeforeDispatchClosesUndeliveredResponse() = runTest {
        val call = PendingCall()
        var received = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            call.await()
            received = true
        }
        call.respond()
        assertFalse(received)
        assertEquals(0, call.closes)
        job.cancel()
        runCurrent()
        assertTrue(job.isCancelled)
        assertFalse(received)
        assertEquals(1, call.closes)
    }

    @Test fun successfulHandoffLeavesBodyOpenForItsConsumer() = runTest {
        val call = PendingCall()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            call.await().use { response ->
                assertEquals(0, call.closes)
                assertEquals("book", response.body.source().readUtf8())
            }
        }
        call.respond()
        job.join()
        assertFalse(call.cancelled)
        assertEquals(1, call.closes)
    }

    @Test fun failureKeepsTheOriginalException() = runTest {
        val call = PendingCall()
        val failure = IOException("response unavailable")
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            val actual = runCatching { call.await() }.exceptionOrNull()
            assertTrue(actual is IOException)
            assertEquals(failure.message, actual?.message)
            // 协程恢复异步堆栈时可能复制异常，并把原异常保留为 cause。
            assertTrue(actual === failure || actual?.cause === failure)
        }
        call.callback.onFailure(call, failure)
        job.join()
        assertEquals(0, call.closes)
    }
}
