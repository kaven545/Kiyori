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
