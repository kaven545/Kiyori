package com.abrah.nightmare.embedded

import com.abrah.nightmare.ModelCatalog
import com.abrah.nightmare.Res
import com.abrah.nightmare.canvas.RunLine
import com.abrah.nightmare.canvas.RunLogState
import com.abrah.nightmare.ui.ModelRow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class GenerationLogStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun failedSnapshotAndCancellationStayWithTheNewTask() = runBlocking {
        val root = temporary.newFolder()
        val store = GenerationLogStore(root)
        val first = checkNotNull(store.openRecord("first"))
        store.attachSnapshot(first) { GenerationLogStore.Snapshot("graph-A", "model-A", "device-A") }
        store.finishRecord(first, "完成", null)
        assertFalse(store.sessions().single().running)
        assertEquals(first, store.activeId)
        val original = File(root, "$first.jsonl").readBytes()

        val second = checkNotNull(store.openRecord("second"))
        store.attachSnapshot(second) { throw IllegalStateException("unavailable synthetic detail") }
        store.append("资源", "sample-B")
        store.attachSnapshot(first) { GenerationLogStore.Snapshot("late-A", "old", "old") }
        store.attachSnapshot(first) { throw IllegalArgumentException("late failure") }
        store.finishRecord(first, "失败", "late-A")
        assertTrue(store.sessions().single { it.id == second }.running)
        try {
            store.delete(second)
            fail("snapshot failure allowed deletion of a live task")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("正在运行"))
        }
        store.finishRecord(second, "已取消", null)
        store.finishRecord(second, "完成", "duplicate")
        store.append("应用", "health")
        val sessions = store.sessions()
        assertFalse(sessions.any { it.running })
        val environment = sessions.single { it.id != first && it.id != second }
        assertEquals("health", store.page(environment.id, "", 1, false, 10).entries.single().message)
        assertArrayEquals(original, File(root, "$first.jsonl").readBytes())
        val events = GenerationLogStore(root).page(second, "", 1, false, 10).entries
        assertEquals(listOf("任务", "记录错误", "资源", "终态"), events.map { it.source })
        assertEquals(listOf(1L, 2L, 3L, 4L), events.map { it.sequence })
        assertTrue(events[1].error)
        assertTrue(events[1].message.contains("IllegalStateException"))
        assertFalse(events[1].message.contains("synthetic detail"))
        assertEquals("sample-B", events[2].message)
        assertEquals("已取消", events.last().message)
        store.delete(second)
        assertTrue(GenerationLogStore(root).sessions().none { it.id == second })
    }

    @Test fun firstSnapshotFailureStillCreatesAProtectedRecord() = runBlocking {
        val store = GenerationLogStore(temporary.newFolder())
        val id = checkNotNull(store.openRecord("first"))
        store.attachSnapshot(id) { throw IllegalArgumentException("synthetic") }
        assertEquals(0, store.clearArchived())
        assertEquals(id, store.sessions().single { it.running }.id)
        store.finishRecord(id, "完成", null)
        assertEquals(listOf("任务", "记录错误", "终态"), store.page(id, "", 1, false, 10).entries.map { it.source })
        assertEquals(1, store.clearArchived())
        assertTrue(store.sessions().isEmpty())
    }

    @Test fun deletionProtectsLiveTasksAndDoesNotRecreateDeletedArchives() = runBlocking {
        val store = GenerationLogStore(temporary.newFolder())
        store.begin("first", "{}", "model", "device")
        val first = store.sessions().single().id
        try { store.delete(first); fail("live task deleted") } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("正在运行"))
        }
        assertEquals(0, store.clearArchived())
        store.end("完成", null)
        store.begin("second", "{}", "model", "device")
        val second = store.sessions().first { it.id != first }.id
        store.delete(first)
        assertEquals(listOf(second), store.sessions().map { it.id })
        store.end("完成", null)
        assertEquals(1, store.clearArchived())
        store.append("应用", "task-independent event")
        assertTrue(store.sessions().none { it.id == first || it.id == second })
        assertEquals(1, store.sessions().size)
    }

    @Test fun blankLinesSeverityLegacyAndSummaryDoNotDependOnFiltering() = runBlocking {
        val root = temporary.newFolder()
        val store = GenerationLogStore(root)
        store.begin("canvas", "{\"prompt\":\"```\"}", "Anima BF16", "device")
        store.append("后端", "\r\n  ")
        store.append("后端", "\u001B[31m[ ERROR ] failed\u001B[0m")
        store.append("后端", "[WARNING] optional capability")
        store.append("后端", "0 errors, sampling completed, taking 96.14s")
        store.append("资源", "{\"systemAvailableBytes\":2147483648,\"thermalStatus\":2}")
        store.end("完成", null)
        val id = store.sessions().single().id
        val page = store.page(id, "does-not-match", 1, false, 200)
        assertEquals(0, page.matches)
        assertEquals("96.14 秒", page.summary.toMap()["采样阶段（含准备）"])
        assertTrue(page.summary.toMap()["诊断标记"]!!.startsWith("1 条错误 · 1 条告警"))
        assertTrue(page.summary.toMap()["系统最低可用内存（采样）"]!!.contains("2.00 GiB"))
        assertEquals(1, store.page(id, "", 1, true, 200).matches)
        val all = store.page(id, "", 1, false, 200).entries
        assertFalse(all.any { it.message.isBlank() || it.message.contains('\u001B') })
        // 旧文件无 warning 字段且有空事件，也应得到一致的阅读/导出结果。
        File(root, "$id.jsonl").appendText("\n" + JSONObject().put("sequence", 100).put("time", "legacy")
            .put("source", "后端").put("message", "[WARNING] legacy warning").toString() + "\n")
        val reopened = GenerationLogStore(root)
        assertTrue(reopened.page(id, "legacy", 1, false, 200).entries.single().warning)
        val md = reopened.snapshot(id, File(temporary.root, "summary.md"), false).readText()
        assertTrue(md.contains("## 运行摘要"))
        assertTrue(md.contains("````json"))
    }

    @Test fun longTaskRemainsCompleteAfterReopeningAndExportsBothFormats() = runBlocking {
        val directory = temporary.newFolder("logs")
        val store = GenerationLogStore(directory)
        store.begin("canvas", "{\"width\":2048,\"height\":2048,\"seed\":4242}", "Anima BF16", "test device")
        repeat(1200) { store.append(if (it % 2 == 0) "后端" else "应用", "line-$it") }
        store.end("完成", null)
        val session = store.sessions().single()
        val fresh = GenerationLogStore(directory)
        val page = fresh.page(session.id, "", 1, false, 200)
        assertEquals(1205, page.matches)
        assertEquals(200, page.entries.size)
        val all = fresh.page(session.id, "", 1, false, 2000).entries
        assertEquals((1L..1205L).toList(), all.map { it.sequence })
        assertTrue(all.any { it.message == "line-0" })
        assertTrue(all.any { it.message == "line-1199" })
        val md = fresh.snapshot(session.id, File(temporary.root, "report.md"), false).readText()
        assertTrue(md.contains("line-0"))
        assertTrue(md.contains("line-1199"))
        assertTrue(md.contains("4242"))
        val json = fresh.snapshot(session.id, File(temporary.root, "report.jsonl"), true).readLines()
        assertEquals(1205, json.size)
        json.forEach { JSONObject(it) }
    }

    @Test fun credentialsAreRedactedBeforePersistenceWhileUsefulParametersSurvive() = runBlocking {
        val store = GenerationLogStore(temporary.newFolder())
        store.begin("canvas", """{"api_key":"secret-a","prompt":"a mountain","seed":42}""", "model", "device")
        store.append("后端", "exec --token secret-b --width 2048; Authorization: Bearer secret-c")
        store.append("应用", "Cookie: session=secret-d; other=secret-cookie\nhttps://host/path?access_token=secret-e&width=2048")
        store.append("应用", "-----BEGIN PRIVATE KEY-----\nsecret-f\n-----END PRIVATE KEY-----")
        val id = store.sessions().single().id
        val f = store.snapshot(id, File(temporary.root, "redacted.jsonl"), true)
        val text = f.readText()
        ('a'..'f').forEach { assertFalse("secret-$it leaked", text.contains("secret-$it")) }
        assertFalse(text.contains("secret-cookie"))
        f.readLines().forEach { JSONObject(it) }
        assertTrue(text.contains("a mountain"))
        assertTrue(text.contains("2048"))
        assertTrue(text.contains("[已脱敏]"))
    }

    @Test fun nodeProgressErrorsAndCancellationStayOrderedWithoutDuplicatingLines() = runBlocking {
        val store = GenerationLogStore(temporary.newFolder())
        store.begin("batch", "{}", "model", "device")
        var state = RunLogState(startedAtMs = 1, now = "sample", step = 1 to 11, askedSteps = 10)
        store.recordState(state)
        state = state.copy(lines = listOf(RunLine("sample", "failed DSP", true)), step = 2 to 11)
        store.recordState(state)
        store.recordState(state)
        store.recordState(RunLogState()) // 画布清理不清除旁车历史。
        store.end("已取消", "user cancelled")
        val id = store.sessions().single().id
        val all = store.page(id, "", 1, false, 200).entries
        assertEquals(1, all.count { it.message == "failed DSP" })
        assertEquals(2, all.count { it.source == "进度" && it.message.contains("/11") })
        assertEquals(1, store.page(id, "DSP", 1, true, 200).matches)
        assertTrue(all.last().message.contains("已取消"))
        assertFalse(store.page(id, "", 0, false, 200).entries.any { it.source == "参数" })
        assertEquals(3, store.page(id, "", 2, false, 200).matches)
    }

    @Test fun consecutiveTasksDoNotMixAndAnUnterminatedTaskIsStillReadable() = runBlocking {
        val store = GenerationLogStore(temporary.newFolder())
        store.begin("canvas", "first-workflow", "first-model", "device")
        store.append("后端", "first-run-line")
        val first = store.sessions().single().id
        store.begin("batch", "second-workflow", "second-model", "device")
        store.append("后端", "second-run-line")
        val second = store.sessions().first { it.id != first }.id
        assertEquals(1, store.page(first, "first-run", 1, false, 200).matches)
        assertEquals(0, store.page(first, "second-run", 1, false, 200).matches)
        assertEquals(0, store.page(second, "first-run", 1, false, 200).matches)
        assertEquals(1, store.page(second, "second-run", 1, false, 200).matches)
    }

    @Test fun loggingFailureIsVisibleAndCannotEscapeIntoTheExecutor() = runBlocking {
        val invalidDirectory = temporary.newFile("not-a-directory")
        val store = GenerationLogStore(invalidDirectory)
        store.append("后端", "line")
        store.sessions() // 队列屏障
        assertNotNull(store.failure.value)
    }

    @Test fun failedTerminalWriteStillReleasesTheDeletionGuard() = runBlocking {
        val root = temporary.newFolder()
        val store = GenerationLogStore(root)
        store.begin("canvas", "{}", "model", "device")
        val id = store.sessions().single().id
        val path = File(root, "$id.jsonl")
        assertTrue(path.delete())
        assertTrue(path.mkdir()) // 将日志路径变成目录，确定性模拟写入失败，不依赖宿主 chmod 语义。
        store.end("完成", null)
        store.sessions()
        assertNotNull(store.failure.value)
        store.delete(id) // 若终态失败后 guard 未释放，这里会抛出“正在运行”。
        assertFalse(path.exists())
    }

    @Test fun anInterruptedFinalWriteIsExplicitAndDoesNotHideEarlierEvents() = runBlocking {
        val root = temporary.newFolder()
        val store = GenerationLogStore(root)
        store.begin("canvas", "{}", "model", "device")
        store.append("后端", "valid event")
        val id = store.sessions().single().id
        File(root, "$id.jsonl").appendText("{\"unfinished\":")
        val reopened = GenerationLogStore(root)
        val entries = reopened.page(id, "", 1, false, 200).entries
        assertTrue(entries.any { it.message == "valid event" })
        assertEquals("记录错误", entries.last().source)
        assertTrue(entries.last().error)
        val json = reopened.snapshot(id, File(temporary.root, "recovered.jsonl"), true).readLines()
        json.forEach { JSONObject(it) }
        assertTrue(json.last().contains("不完整或损坏"))
    }

    @Test fun resolutionDescribesCapabilitiesAndKeepsTheOriginalDefaultAndRequest() {
        val model = ModelCatalog.builtIn.first { it.id == "anima_turbo_1_1" }
        val imported = model.copy(id = "imported-anima-bf16-2048", isCustom = true, builds = emptyList())
        assertEquals("最高 2048 × 2048 · 可变", modelResolutionLabel(imported))
        assertEquals(Res(1024, 1024), imported.native)
        val row = ModelRow(imported, installed = true, selected = true, onDisk = 5L * 1024 * 1024 * 1024)
        assertTrue(installedModelDetails(row).endsWith("5.00 GiB"))
        val fixed = ModelCatalog.builtIn.first { !it.isDit }
        assertEquals("${fixed.native.width} × ${fixed.native.height}", modelResolutionLabel(fixed))
        val bucketed = model.copy(fixedSizes = true, resolutions = listOf(Res(1024, 1024), Res(896, 1200)))
        assertEquals("1024 × 1024 等 2 种", modelResolutionLabel(bucketed))
    }
}
