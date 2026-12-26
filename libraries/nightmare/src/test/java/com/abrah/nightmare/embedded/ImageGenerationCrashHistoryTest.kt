package com.abrah.nightmare.embedded

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.CrashReport
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

@Implements(ApplicationExitInfo::class)
class TestTraceApplicationExitInfoShadow {
    companion object {
        @Volatile
        var traceStream: InputStream? = null
    }

    @Implementation
    fun getTraceInputStream(): InputStream? = traceStream
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN", shadows = [TestTraceApplicationExitInfoShadow::class])
class ImageGenerationCrashHistoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager get() = context.getSystemService(ActivityManager::class.java)
    private val now = System.currentTimeMillis()

    @Before fun reset() {
        TestTraceApplicationExitInfoShadow.traceStream = null
        CrashReport.clear(context)
        File(context.filesDir, "last-crash.txt").delete()
        context.getSharedPreferences("crash-report", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun tearDown() {
        TestTraceApplicationExitInfoShadow.traceStream = null
    }

    private fun exit(
        process: String?,
        reason: Int,
        at: Long = now,
        detail: String = "crash",
    ): ApplicationExitInfo {
        val info = ReflectionHelpers.newInstance(ApplicationExitInfo::class.java)
        ReflectionHelpers.setField(info, "mProcessName", process)
        ReflectionHelpers.setField(info, "mReason", reason)
        ReflectionHelpers.setField(info, "mTimestamp", at)
        ReflectionHelpers.setField(info, "mDescription", detail)
        shadowOf(manager).addApplicationExitInfo(info)
        return info
    }

    @Test fun mainAndOtherToolCrashesAreNeverReportedAsImageGenerationCrashes() {
        exit(context.packageName, ApplicationExitInfo.REASON_CRASH)
        exit("${context.packageName}:reader", ApplicationExitInfo.REASON_CRASH_NATIVE)
        exit("${context.packageName}:webtoapp", ApplicationExitInfo.REASON_ANR)
        assertNull(CrashReport.pending(context))
        assertEquals(0L, context.getSharedPreferences("crash-report", 0).getLong("last_shown_ms", 0L))
    }

    @Test fun ownCrashStillReportsOnceWithReadableLocalizedReason() {
        exit("${context.packageName}:nightmare", ApplicationExitInfo.REASON_CRASH)
        val report = requireNotNull(CrashReport.pending(context))
        assertEquals(now, report.whenMs)
        assertEquals("图片生成进程因应用错误而停止。", report.headline)
        assertNull(CrashReport.pending(context))
    }

    @Test fun unrelatedExitsCannotHideAnOwnCrashBeyondTheOldEightRecordLimit() {
        exit("${context.packageName}:nightmare", ApplicationExitInfo.REASON_CRASH, now - 100)
        repeat(12) { exit(context.packageName, ApplicationExitInfo.REASON_CRASH, now + it) }
        assertEquals(now - 100, CrashReport.pending(context)?.whenMs)
    }

    @Test fun nativeAndAnrRemainReportableAndUsefulSystemDetailsArePreserved() {
        exit("${context.packageName}:nightmare", ApplicationExitInfo.REASON_CRASH_NATIVE, detail = "SIGSEGV")
        assertTrue(requireNotNull(CrashReport.pending(context)).headline.contains("SIGSEGV"))
        exit("${context.packageName}:nightmare", ApplicationExitInfo.REASON_ANR, now + 1, "ANR")
        assertEquals("图片生成进程停止响应。", CrashReport.pending(context)?.headline)
    }

    @Test fun idleMemoryReclaimIsSilentButAnInterruptedJobRemainsVisible() {
        exit("${context.packageName}:nightmare", ApplicationExitInfo.REASON_LOW_MEMORY)
        assertNull(CrashReport.pending(context))
        CrashReport.mark(context, "generating fixture")
        val report = requireNotNull(CrashReport.pending(context))
        assertEquals("generating fixture", report.doing)
        assertTrue(report.headline.contains("内存"))
        assertNull(CrashReport.pending(context))
    }

    @Test fun missingProcessIdentityCannotBeAttributedToImageGeneration() {
        exit(null, ApplicationExitInfo.REASON_CRASH)
        exit("", ApplicationExitInfo.REASON_CRASH_NATIVE, now + 1)
        assertNull(CrashReport.pending(context))
    }

    @Test fun longTraceIsPreservedAndTraceStreamIsClosed() {
        val closed = AtomicBoolean(false)
        val payload = buildString {
            repeat(500) { append("frame #$it native_backtrace_line\n") }
        }
        TestTraceApplicationExitInfoShadow.traceStream =
            object : ByteArrayInputStream(payload.toByteArray(Charsets.UTF_8)) {
                override fun close() {
                    closed.set(true)
                    super.close()
                }
            }
        exit(
            process = "${context.packageName}:nightmare",
            reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
            at = now,
            detail = "SIGABRT",
        )
        val report = requireNotNull(CrashReport.pending(context))
        assertTrue("Trace stream must be closed after reading", closed.get())
        assertTrue(requireNotNull(report.trace).contains("frame #499"))
        assertFalse(File(context.filesDir, "last-crash.txt").exists())
    }
}
