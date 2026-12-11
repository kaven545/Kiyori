package com.kiyori.runtime.performance.monitor

import android.app.Application
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class PerformanceMonitorLifecycleTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `atomic prefs writes preserve valid JSON across rapid updates without leftover tmp files`() {
        val dir = tempFolder.newFolder("perf-prefs")
        val target = File(dir, "prefs.json")

        for (i in 1..60) {
            assertTrue(
                PerformanceMonitor.writePrefsAtomically(
                    target = target,
                    intervalMs = if (i % 2 == 0) 1_000L else 500L,
                    overlayConfig = OverlayConfig(
                        style = OverlayStyle.entries[i % OverlayStyle.entries.size],
                        opacity = (0.5f + (i % 5) * 0.1f).coerceIn(0.45f, 1.0f),
                        snapToEdge = i % 2 == 0,
                    ),
                ),
            )
        }

        // 写盘后最终文件必须是完整合法 JSON，且不遗留 .tmp 临时文件。
        val parsed = JSONObject(target.readText(Charsets.UTF_8))
        assertTrue(parsed.getLong("interval_ms") in MonitorConfig.SUPPORTED_INTERVALS)
        assertTrue(dir.listFiles()?.none { it.name.endsWith(".tmp") } == true)

        // 明确提交最终版本后，必须精确落盘该版本。
        val expectedStyle = OverlayStyle.entries.last()
        assertTrue(
            PerformanceMonitor.writePrefsAtomically(
                target = target,
                intervalMs = 2_000L,
                overlayConfig = OverlayConfig(style = expectedStyle, opacity = 0.72f, snapToEdge = false),
            ),
        )
        val latest = JSONObject(target.readText(Charsets.UTF_8))
        assertEquals(2_000L, latest.getLong("interval_ms"))
        assertEquals(expectedStyle.name, latest.getString("overlay_style"))
        assertEquals(0.72, latest.getDouble("overlay_opacity"), 0.001)
        assertEquals(false, latest.getBoolean("overlay_snap"))
    }
}
