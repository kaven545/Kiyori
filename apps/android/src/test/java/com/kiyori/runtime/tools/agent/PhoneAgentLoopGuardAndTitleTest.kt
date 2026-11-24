package com.kiyori.runtime.tools.agent

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneAgentLoopGuardAndTitleTest {
    @Test
    fun `loop guard warns on first back-and-reenter oscillation and stops on second cycle`() {
        val guard = PhoneAgentLoopGuard()
        val clickVideo = ParsedAgentAction("do", "ClickNode", mapOf("action" to "ClickNode", "node" to "s1/10"))
        val back = ParsedAgentAction("do", "Back", mapOf("action" to "Back"))

        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, guard.recordAndEvaluate("tv.danmaku.bili", clickVideo, "GoPro相机评测"))
        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, guard.recordAndEvaluate("tv.danmaku.bili", back))

        val firstOscillation = guard.recordAndEvaluate("tv.danmaku.bili", clickVideo, "GoPro相机评测")
        assertTrue(firstOscillation is PhoneAgentLoopGuard.Verdict.Warn)
        assertTrue((firstOscillation as PhoneAgentLoopGuard.Verdict.Warn).guidance.contains("LOOP WARNING"))

        val secondOscillation = guard.recordAndEvaluate("tv.danmaku.bili", back)
        assertTrue(secondOscillation is PhoneAgentLoopGuard.Verdict.Stop)

        guard.reset()
        assertEquals(PhoneAgentLoopGuard.Verdict.Allow, guard.recordAndEvaluate("tv.danmaku.bili", clickVideo, "GoPro相机评测"))
    }

    @Test
    fun `loop guard ignores legitimate scrolling and waiting`() {
        val guard = PhoneAgentLoopGuard()
        val scroll = ParsedAgentAction("do", "ScrollNode", mapOf("action" to "ScrollNode", "node" to "s1/5", "direction" to "forward"))
        repeat(6) {
            assertEquals(PhoneAgentLoopGuard.Verdict.Allow, guard.recordAndEvaluate("tv.danmaku.bili", scroll))
        }
    }

    @Test
    fun `step title formatter prefers model title and falls back to natural Chinese action titles`() {
        val summary = "s1/12 role=TextView id=tv.danmaku.bili:id/search bounds=[100,200 - 500,300] enabled=true click=true text=影视飓风 description=\n"
        val clickAction = ParsedAgentAction("do", "ClickNode", mapOf("action" to "ClickNode", "node" to "s1/12"))

        assertEquals(
            "点击搜索框输入关键词",
            PhoneAgentStepTitleFormatter.formatTitle("  点击搜索框输入关键词。 ", clickAction, summary),
        )
        assertEquals(
            "点击「影视飓风」",
            PhoneAgentStepTitleFormatter.formatTitle(null, clickAction, summary),
        )
        assertEquals(
            "打开哔哩哔哩",
            PhoneAgentStepTitleFormatter.formatTitle(null, ParsedAgentAction("do", "Launch", mapOf("action" to "Launch", "app" to "tv.danmaku.bili"))),
        )
        assertEquals(
            "向上滑动浏览更多",
            PhoneAgentStepTitleFormatter.formatTitle(null, ParsedAgentAction("do", "Swipe", mapOf("action" to "Swipe", "start" to "500,800", "end" to "500,200"))),
        )
        assertEquals(
            "正在核验任务完成状态",
            PhoneAgentStepTitleFormatter.formatTitle(null, ParsedAgentAction("finish", null, mapOf("message" to "done"))),
        )

        val meta = PhoneAgentStepTitleFormatter.extractNodeMeta(summary, "s1/12")
        assertNotNull(meta)
        assertEquals("影视飓风", meta?.label)
        assertEquals("tv.danmaku.bili:id/search", meta?.resourceId)
    }

    @Test
    fun `task log store persists chat and toolbox tasks with steps, control events, and reload recovery`() {
        val dir = Files.createTempDirectory("kiyori-phone-task-log-test").toFile()
        try {
            val file = File(dir, "task_logs.json")
            val loggedLines = mutableListOf<String>()
            val store = PhoneAutomationTaskLogStore(storageFile = file, logSink = { loggedLines += it })

            val taskId = store.startTask(
                source = "chat",
                intent = "打开哔哩哔哩搜索影视飓风并播放最新视频",
                targetApp = "tv.danmaku.bili",
                agentId = "default",
                maxSteps = 20,
                startedAtMs = 1_000L,
            )
            store.appendStep(
                taskId = taskId,
                stepNumber = 1,
                title = "点击搜索框输入关键词",
                action = "SetNodeText",
                success = true,
                refreshRequired = false,
                message = "Node action accepted",
                elapsedMs = 1_200L,
                timestampMs = 2_200L,
            )
            store.appendControlEvent(
                taskId = taskId,
                action = "Supplement",
                title = "用户补充指令",
                message = "直接播放第一个视频",
                timestampMs = 3_000L,
            )
            store.finishTask(
                taskId = taskId,
                status = PhoneAutomationTaskStatus.VERIFIED,
                executedSteps = 2,
                finalMessage = "Screen evidence verified: video playing",
                finishedAtMs = 5_000L,
            )

            // 模拟一条进程重启时尚未结束的任务
            val runningId = store.startTask(
                source = "toolbox",
                intent = "未完成任务",
                targetApp = null,
                agentId = "default",
                maxSteps = 10,
                startedAtMs = 6_000L,
            )
            assertEquals(2, store.records.value.size)
            assertTrue(loggedLines.any { it.contains("TASK_START") })
            assertTrue(loggedLines.any { it.contains("TASK_STEP") })
            assertTrue(loggedLines.any { it.contains("TASK_CONTROL") })
            assertTrue(loggedLines.any { it.contains("TASK_FINISH") })

            val reloaded = PhoneAutomationTaskLogStore(storageFile = file, logSink = {})
            assertEquals(2, reloaded.records.value.size)
            val interrupted = reloaded.records.value.first { it.id == runningId }
            assertEquals(PhoneAutomationTaskStatus.CANCELLED, interrupted.status)
            val completed = reloaded.records.value.first { it.id == taskId }
            assertEquals(PhoneAutomationTaskStatus.VERIFIED, completed.status)
            assertEquals(2, completed.steps.size)
            assertTrue(reloaded.formatRecordForCopy(completed).contains("点击搜索框输入关键词"))

            reloaded.clearCompleted()
            assertTrue(reloaded.records.value.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
