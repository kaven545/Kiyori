package com.kiyori.platform.network

import java.io.IOException
import java.net.ConnectException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.StreamResetException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression test for crash report 8bee1eff-c555-4220-aeb1-ee7fc7df35ad:
 * OkHttp's RealCall.AsyncCall.run() only catches IOException and forwards it to Callback.onFailure.
 * KiyoriNetworkException MUST extend IOException so throwing it from an OkHttp Interceptor never
 * crashes the OkHttp Dispatcher thread with APP_FATAL.
 */
class KiyoriNetworkExceptionContractTest {

    @Test
    fun kiyoriNetworkExceptionIsDeliveredToOkHttpAsyncCallbackWithoutCrashingDispatcher() {
        val failureRef = AtomicReference<IOException?>()
        val uncaughtRef = AtomicReference<Throwable?>()
        val latch = CountDownLatch(1)

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            uncaughtRef.set(throwable)
            latch.countDown()
        }

        try {
            val client =
                OkHttpClient.Builder()
                    .addInterceptor {
                        throw KiyoriNetworkException(
                            code = KiyoriNetworkErrorCode.HTTP_FAILED,
                            message = "Simulated HTTP/2 stream reset over Mihomo",
                            cause = StreamResetException(ErrorCode.REFUSED_STREAM),
                        )
                    }
                    .build()

            val request = Request.Builder().url("https://example.com/script-test").build()
            client.newCall(request).enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        failureRef.set(e)
                        latch.countDown()
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.close()
                        latch.countDown()
                    }
                },
            )

            assertTrue("Async callback did not finish in time", latch.await(5, TimeUnit.SECONDS))
            assertEquals("Uncaught exception must not escape OkHttp Dispatcher", null, uncaughtRef.get())
            val received = failureRef.get()
            assertTrue("Expected KiyoriNetworkException in Callback.onFailure, got $received", received is KiyoriNetworkException)
            assertEquals(KiyoriNetworkErrorCode.HTTP_FAILED, (received as KiyoriNetworkException).code)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        }
    }

    @Test
    fun kiyoriNetworkExceptionExtendsIOExceptionAndPreservesCause() {
        val root = ConnectException("Connection refused")
        val error =
            KiyoriNetworkException(
                code = KiyoriNetworkErrorCode.PROXY_CONNECT_FAILED,
                message = "Proxy connect failed",
                cause = root,
            )
        assertTrue(error is IOException)
        assertEquals(root, error.cause)
        assertTrue(error.message.orEmpty().startsWith("PROXY_CONNECT_FAILED:"))
    }
}
