package com.kiyori.feature.browser

import java.io.File
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BrowserConsoleScriptTest {
    @Test fun `production console scripts execute once await values and release stale results`() {
        val cases = listOf(
            BrowserConsoleMode.EXPRESSION to "document.title",
            BrowserConsoleMode.EXPRESSION to "await Promise.resolve({answer: 42})",
            BrowserConsoleMode.SCRIPT to "window.count = (window.count || 0) + 1; console.log('hello', window.count); return window.count;",
            BrowserConsoleMode.EXPRESSION to "undefined",
            BrowserConsoleMode.EXPRESSION to "null",
            BrowserConsoleMode.EXPRESSION to "9007199254740993n",
            BrowserConsoleMode.SCRIPT to "const value = {}; value.self = value; return value;",
            BrowserConsoleMode.EXPRESSION to "({ get password() { throw new Error('getter executed'); }, toJSON() { throw new Error('toJSON executed'); } })",
            BrowserConsoleMode.EXPRESSION to "'x'.repeat(50000)",
            BrowserConsoleMode.EXPRESSION to "Promise.reject(new Error('rejected fixture'))",
            BrowserConsoleMode.SCRIPT to "throw new Error('sync fixture');",
            BrowserConsoleMode.EXPRESSION to "new Error('error value')",
            BrowserConsoleMode.EXPRESSION to "document.title // trailing comment",
            BrowserConsoleMode.EXPRESSION to "Array.from({length: 100}, (_, i) => i)",
            BrowserConsoleMode.EXPRESSION to "new Promise(resolve => { window.finish = resolve; })",
            BrowserConsoleMode.SCRIPT to "window.count++;\nreturn window.count; // trailing comment",
            BrowserConsoleMode.EXPRESSION to "new Map([['answer', 42]])",
            BrowserConsoleMode.EXPRESSION to "new Set([1, 2, 3])",
            BrowserConsoleMode.EXPRESSION to "new Date('2026-11-09T00:00:00Z')",
        )
        val input = JSONArray(cases.mapIndexed { index, (mode, source) ->
            val key = "fixture-$index"
            JSONObject().put("start", browserConsoleStartScript(key, source, mode))
                .put("poll", browserConsolePollScript(key)).put("release", browserConsoleReleaseScript(key)).put("key", key)
        })
        val fixture = sequenceOf(File("tools/browser/console.fixture.mjs"), File("../../tools/browser/console.fixture.mjs")).first { it.isFile }
        val process = ProcessBuilder("node", fixture.canonicalPath).redirectErrorStream(true).start()
        process.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(input.toString()) }
        val ended = process.waitFor(20, TimeUnit.SECONDS)
        if (!ended) process.destroyForcibly()
        assertTrue("Console behavior fixture timed out", ended)
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(output, 0, process.exitValue())
        assertTrue(output, output.contains("console execution passed"))
    }

    @Test fun `empty and oversized input are rejected before execution`() {
        for (source in listOf(" ", "x".repeat(BROWSER_CONSOLE_SOURCE_LIMIT + 1))) {
            assertThrows(IllegalArgumentException::class.java) { browserConsoleStartScript("id", source, BrowserConsoleMode.SCRIPT) }
        }
    }

    @Test fun `aggregate clipboard output is bounded and explicitly marked`() {
        assertEquals("one\n\ntwo" to false, browserConsoleClipboardText(sequenceOf("one", "two")))
        val (text, truncated) = browserConsoleClipboardText(generateSequence { "x".repeat(12_000) })
        assertTrue(truncated)
        assertTrue(text.length < 100_032)
        assertTrue(text.endsWith("复制内容已截断"))
    }
}
