package com.kiyori.platform.logging

import android.app.Application
import android.util.Log
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class KiyoriLoggerSystemPrivacyTest {
    @Test fun `all throwable overloads redact messages causes and suppressed exceptions in Logcat`() {
        val error = IllegalArgumentException("password=system-secret",
            IllegalStateException("Authorization: Bearer cause-secret"))
        error.addSuppressed(IllegalStateException("api_key=suppressed-secret"))
        val tag = "LoggerPrivacy"
        ShadowLog.clear()
        ShadowLog.setWtfIsFatal(false)
        val message = "Operation failed password=message-secret"
        KiyoriLogger.v(tag, message, error)
        KiyoriLogger.d(tag, message, error)
        KiyoriLogger.i(tag, message, error)
        KiyoriLogger.w(tag, message, error)
        KiyoriLogger.w(tag, error)
        KiyoriLogger.e(tag, message, error)
        KiyoriLogger.wtf(tag, message, error)
        KiyoriLogger.wtf(tag, error)

        val logs = ShadowLog.getLogsForTag(tag)
        assertEquals(listOf(Log.VERBOSE, Log.DEBUG, Log.INFO, Log.WARN, Log.WARN,
            Log.ERROR, Log.ASSERT, Log.ASSERT), logs.map { it.type })
        logs.forEach { entry ->
            val rendered = entry.msg + (entry.throwable?.stackTraceToString() ?: "")
            listOf("system-secret", "cause-secret", "suppressed-secret", "message-secret").forEach {
                assertFalse("Raw credential reached Logcat", rendered.contains(it))
            }
            assertTrue(rendered.contains("IllegalArgumentException"))
            assertTrue(rendered.contains("Caused by:"))
            // 文件日志既有的有界格式化器保留 cause 链，不展开 suppressed。
            assertNotSame(error, entry.throwable)
            assertTrue(rendered.contains("<redacted>"))
        }
    }
}
