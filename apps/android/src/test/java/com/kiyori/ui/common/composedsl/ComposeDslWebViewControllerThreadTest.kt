package com.kiyori.ui.common.composedsl

import android.app.Application
import android.os.Looper
import android.webkit.ValueCallback
import android.webkit.WebView
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ComposeDslWebViewControllerThreadTest {
    @Test fun mainThreadDispatchCompletesInlineWithoutWaitingForTheLooper() {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        var calls = 0
        val dispatch = Class.forName("com.kiyori.ui.common.composedsl.ToolPkgComposeDslWebViewKt")
            .getDeclaredMethod("runOnMainBlocking", Long::class.javaPrimitiveType, Function0::class.java)
            .apply { isAccessible = true }
        dispatch.invoke(null, 1_000L, {
            assertSame(Looper.getMainLooper(), Looper.myLooper())
            calls++
        })
        assertEquals(1, calls)
    }

    @Test fun browserMainThreadDispatchReturnsItsTypedValueInline() {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        val tools = Mockito.mock(StandardBrowserSessionTools::class.java, Mockito.CALLS_REAL_METHODS)
        var calls = 0
        val result = tools.runOnMainSync {
            assertSame(Looper.getMainLooper(), Looper.myLooper())
            calls++
            "page" to 42
        }
        assertEquals("page" to 42, result)
        assertEquals(1, calls)
    }

    private fun command(command: String, payload: JSONObject = JSONObject()): JSONObject {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val future = executor.submit<String> {
                ComposeDslWebViewHostRegistry.handleControllerCommand(JSONObject()
                    .put("executionContextKey", "thread-test").put("key", "page")
                    .put("command", command).put("payload", payload).toString())
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (!future.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            return JSONObject(future.get(1, TimeUnit.SECONDS))
        } finally {
            executor.shutdownNow()
        }
    }

    private fun fixture(test: (WebView) -> Unit) {
        val view = Mockito.mock(WebView::class.java)
        val state = ComposeDslWebViewStateSnapshot("https://example.test", "page", false, 100, false, false)
        ComposeDslWebViewHostRegistry.bind("thread-test", "route", "page", view, AtomicReference(state))
        try {
            test(view)
        } finally {
            ComposeDslWebViewHostRegistry.clearExecutionContext("thread-test")
        }
    }

    @Test fun backgroundNavigationCallsWebViewOnMain() = fixture { view ->
        Mockito.doAnswer {
            assertSame(Looper.getMainLooper(), Looper.myLooper())
            null
        }.`when`(view).loadUrl("https://next.test")
        assertTrue(command("loadUrl", JSONObject().put("url", "https://next.test")).getBoolean("success"))
        Mockito.verify(view).loadUrl("https://next.test")
    }

    @Test fun backgroundJavascriptWaitsForMainCallbackAndReturnsItsResult() = fixture { view ->
        Mockito.doAnswer { call ->
            assertSame(Looper.getMainLooper(), Looper.myLooper())
            call.getArgument<ValueCallback<String>>(1).onReceiveValue("\"ready\"")
            null
        }.`when`(view).evaluateJavascript(Mockito.eq("document.title"), Mockito.any())
        val result = command("evaluateJavascript", JSONObject().put("script", "document.title"))
        assertTrue(result.getBoolean("success"))
        assertEquals("ready", result.getString("data"))
    }

    @Test fun backgroundStateReadUsesThePublishedSnapshot() = fixture { view ->
        val result = command("getState")
        assertTrue(result.getBoolean("success"))
        assertEquals("page", result.getJSONObject("data").getString("title"))
        Mockito.verifyNoInteractions(view)
    }
}
