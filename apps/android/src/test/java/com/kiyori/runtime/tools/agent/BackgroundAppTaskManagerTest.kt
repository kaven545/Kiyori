package com.kiyori.runtime.tools.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundAppTaskManagerTest {

    @Test
    fun transferRetainsDuplicatePackagesAndRequiresAnExactObservedDestination() {
        val tasks = BackgroundAppTaskManager.parseTasksFromDumpsys(
            """
            Display #0
              * Task{a #34 type=standard A=1000:com.demo.calc U=0}
            Display #169
              * Task{b #45 type=standard A=1000:com.demo.calc U=10}
              * Task{c #46 type=standard A=1000:com.demo.calc U=10}
            """.trimIndent(), "host", groupByPackage = false,
        )
        assertEquals(listOf(34, 45, 46), tasks.map { it.taskId })
        val source = tasks[1]
        assertEquals(10, source.userId)
        val main = source.copy(displayId = 0)
        assertTrue(BackgroundAppTaskManager.verifiedOnMain(source, listOf(tasks.first(), main)))
        for (after in listOf(emptyList(), tasks, listOf(main.copy(userId = 0)), listOf(main.copy(userId = null)),
            listOf(main.copy(packageName = "other")), listOf(source, main), listOf(tasks.first()))) {
            assertFalse(BackgroundAppTaskManager.verifiedOnMain(source, after))
        }
    }

    @Test
    fun `launch mode defaults depend on target presence and reject invalid modes`() {
        assertEquals(PhoneAgentLaunchMode.RESUME, PhoneAgentLaunchMode.parse(null, hasTargetApp = true))
        assertEquals(PhoneAgentLaunchMode.CURRENT, PhoneAgentLaunchMode.parse(null, hasTargetApp = false))
        assertEquals(PhoneAgentLaunchMode.RESUME, PhoneAgentLaunchMode.parse("keep_page", hasTargetApp = false))
        assertEquals(PhoneAgentLaunchMode.CURRENT, PhoneAgentLaunchMode.parse("current_screen", hasTargetApp = true))
        assertEquals(PhoneAgentLaunchMode.FRESH, PhoneAgentLaunchMode.parse("restart", hasTargetApp = true))

        var threw = false
        try {
            PhoneAgentLaunchMode.parse("unknown_mode", hasTargetApp = true)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `previous app aliases match common Chinese and English phrasing`() {
        assertTrue(BackgroundAppTaskManager.isPreviousAppAlias("previous"))
        assertTrue(BackgroundAppTaskManager.isPreviousAppAlias("LAST"))
        assertTrue(BackgroundAppTaskManager.isPreviousAppAlias("上一个应用"))
        assertTrue(BackgroundAppTaskManager.isPreviousAppAlias("后台应用"))
        assertFalse(BackgroundAppTaskManager.isPreviousAppAlias("tv.danmaku.bili"))
        assertFalse(BackgroundAppTaskManager.isPreviousAppAlias(""))
        assertFalse(BackgroundAppTaskManager.isPreviousAppAlias(null))
    }

    @Test
    fun `parseTasksFromDumpsys extracts MRU background tasks across main and virtual displays while filtering host and launcher`() {
        val sampleDumpsys = """
            Display #0 (activities from top to bottom):
              * Task{a1b2c3 #101 type=standard A=10255:com.kiyori.app U=0 visible=true}
                topResumedActivity=ActivityRecord{111 u0 com.kiyori.app/.MainActivity t101}
              * Task{d4e5f6 #102 type=home A=10010:com.hihonor.android.launcher U=0}
                realActivity=com.hihonor.android.launcher/.unihome.UniHomeLauncher
              * Task{789abc #205 type=standard A=10311:tv.danmaku.bili U=0 visible=false}
                realActivity=tv.danmaku.bili/.MainActivityV2
                topActivity=ComponentInfo{tv.danmaku.bili/com.bilibili.video.videodetail.VideoDetailsActivity}
              * Task{def012 #206 type=standard A=10312:com.tencent.mm U=0 visible=false}
                * Hist #0: ActivityRecord{222 u0 com.tencent.mm/.ui.chatting.ChattingUI t206}
            Display #2 (activities from top to bottom):
              * Task{345678 #309 type=standard A=10320:com.xingin.xhs U=0 visible=true mDisplayId=2}
                realActivity=com.xingin.xhs/.index.v2.IndexActivityV2
              * Task{999999 #310 type=standard A=10311:tv.danmaku.bili U=0 visible=false mDisplayId=2}
                realActivity=tv.danmaku.bili/.MainActivityV2
        """.trimIndent()

        val parsed = BackgroundAppTaskManager.parseTasksFromDumpsys(
            output = sampleDumpsys,
            hostPackage = "com.kiyori.app",
            launcherPackages = setOf("com.hihonor.android.launcher"),
        )

        assertEquals(3, parsed.size)

        val bili = parsed[0]
        assertEquals(205, bili.taskId)
        assertEquals("tv.danmaku.bili", bili.packageName)
        assertEquals("com.bilibili.video.videodetail.VideoDetailsActivity", bili.topActivity)
        assertEquals(0, bili.displayId)

        val wechat = parsed[1]
        assertEquals(206, wechat.taskId)
        assertEquals("com.tencent.mm", wechat.packageName)
        assertEquals("com.tencent.mm.ui.chatting.ChattingUI", wechat.topActivity)
        assertEquals(0, wechat.displayId)

        val xhs = parsed[2]
        assertEquals(309, xhs.taskId)
        assertEquals("com.xingin.xhs", xhs.packageName)
        assertEquals("com.xingin.xhs.index.v2.IndexActivityV2", xhs.topActivity)
        assertEquals(2, xhs.displayId)
    }
}
