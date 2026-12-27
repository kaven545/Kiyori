package com.kiyori.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.tools.javascript.KiyoriQuickJsEngine
import com.ai.assistance.operit.core.tools.javascript.QuickJsNativeRuntime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickJsCloseContractTest {
    class EngineCalls(private val engine: KiyoriQuickJsEngine) {
        var nestedRejected = false
        var closeReturned = false
        var cleanupScriptRan = false

        fun finish() {
            nestedRejected = runCatching { engine.evaluate<Any>("1") }
                .exceptionOrNull() is IllegalStateException
            engine.close()
            closeReturned = true
        }

        fun cleanup() {
            cleanupScriptRan = true
        }
    }

    @Test(timeout = 10_000)
    fun closingInsideEngineCallbackNeverWaitsForTheSameExecutor() {
        val engine = KiyoriQuickJsEngine()
        val calls = EngineCalls(engine)
        try {
            engine.bindNativeInterface(calls)
            engine.evaluate<Any>(
                """
                setInterval(function() {}, 60000);
                globalThis.__operitClearAllTimers = function() { NativeInterface.cleanup(); };
                NativeInterface.finish();
                """.trimIndent(),
            )
        } finally {
            engine.close()
        }
        assertTrue(calls.nestedRejected)
        assertTrue(calls.closeReturned)
        assertFalse(calls.cleanupScriptRan)
        assertRejected { engine.evaluate<Any>("1") }
        assertRejected { engine.bindNativeInterface(calls) }
    }

    @Test(timeout = 10_000)
    fun callbackCanCloseDuringCallOrJobAndNoLaterJobStarts() {
        for (asJob in listOf(false, true)) {
            val calls = mutableListOf<String>()
            lateinit var runtime: QuickJsNativeRuntime
            runtime = runtimeWithHost { method ->
                calls.add(method)
                runtime.close()
                null
            }
            runtime.use {
                assertTrue(it.eval("function end() { NativeInterface.__call('end', null); }").success)
                if (asJob) {
                    assertTrue(it.eval(
                        """
                        Promise.resolve().then(end);
                        Promise.resolve().then(function() { NativeInterface.__call('later', null); });
                        """.trimIndent(),
                    ).success)
                    it.executePendingJobs()
                } else {
                    it.callFunction("end", "[]")
                }
                assertEquals(listOf("end"), calls)
                assertRejected { it.eval("1") }
                assertRejected { it.callFunction("end", "[]") }
                assertRejected { it.executePendingJobs() }
                it.interrupt()
            }
        }
    }

    @Test(timeout = 15_000)
    fun concurrentCloseSealsWhileHostIsStillInEvalAndInterruptsRemainingWork() {
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val runtime = executor.submit<QuickJsNativeRuntime> {
                runtimeWithHost {
                    entered.countDown()
                    check(resume.await(5, TimeUnit.SECONDS))
                    null
                }
            }.get(5, TimeUnit.SECONDS)
            runtime.use {
                val eval = executor.submit<QuickJsNativeRuntime.EvalResult> {
                    runtime.eval("NativeInterface.__call('hold', null); for (var i=0; i<1000000; ++i) {}")
                }
                try {
                    assertTrue(entered.await(5, TimeUnit.SECONDS))
                    runtime.close()
                    assertFalse(eval.isDone)
                    assertRejected { runtime.executePendingJobs() }
                } finally {
                    resume.countDown()
                }
                val result = eval.get(5, TimeUnit.SECONDS)
                assertFalse(result.success)
                assertTrue(result.errorMessage.orEmpty().contains("interrupted", ignoreCase = true))
            }
        } finally {
            resume.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun ordinaryInterruptNeitherRunsQueuedJobsNorCancelsNextBorrow() {
        lateinit var runtime: QuickJsNativeRuntime
        val calls = mutableListOf<String>()
        runtime = runtimeWithHost { method ->
            calls.add(method)
            if (method == "interrupt") runtime.interrupt()
            null
        }
        runtime.use {
            assertTrue(it.eval(
                "Promise.resolve().then(function() { NativeInterface.__call('job', null); });",
            ).success)
            val result = it.eval("NativeInterface.__call('interrupt', null); for (var i=0; i<1000000; ++i) {}")
            assertFalse(result.success)
            assertEquals(listOf("interrupt"), calls)
            assertTrue(it.executePendingJobs() > 0)
            assertEquals(listOf("interrupt", "job"), calls)
        }
    }

    @Test
    fun hostNullEmptyAndExceptionHaveDistinctResultsAndLeaveVmUsable() {
        runtimeWithHost {
            when (it) {
                "empty" -> ""
                "missing" -> null
                else -> throw IllegalStateException("callback marker", Exception("cause marker"))
            }
        }.use { runtime ->
            assertEquals("null", runtime.eval("NativeInterface.__call('missing', null)").valueJson)
            assertEquals("\"\"", runtime.eval("NativeInterface.__call('empty', '[]')").valueJson)
            repeat(64) {
                val result = runtime.eval("NativeInterface.__call('fail', null)")
                assertFalse(result.success)
                assertTrue(result.errorMessage.orEmpty().contains("callback marker"))
                assertTrue(result.errorMessage.orEmpty().contains("cause marker"))
            }
            assertEquals("42", runtime.eval("21 * 2").valueJson)
        }
    }

    private fun runtimeWithHost(callback: (String) -> String?): QuickJsNativeRuntime =
        QuickJsNativeRuntime.create(object : QuickJsNativeRuntime.HostBridge {
            override fun onCall(method: String, argsJson: String?): String? = callback(method)
        })

    private fun assertRejected(action: () -> Unit) {
        assertTrue(runCatching(action).exceptionOrNull() is IllegalStateException)
    }
}
