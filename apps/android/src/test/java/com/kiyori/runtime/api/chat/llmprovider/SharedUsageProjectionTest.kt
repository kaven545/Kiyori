package com.kiyori.runtime.api.chat.llmprovider

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** 与 Rust 和真实 Windows engine 读取同一份期望值，经过生产 JNI 和 DTO。 */
class SharedUsageProjectionTest {
    private fun fixtures(): JSONObject {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "toolchains.json").isFile }
        return JSONObject(File(root, "tools/cross_platform/test/usage_parity.json").readText(Charsets.UTF_8))
    }

    private fun assertProjection(label: String, expected: Any, actual: OpenAIResponsesPayloadAdapter.UsageCounts?) {
        assertEquals(label, JsonParser.parseString(expected.toString()), Gson().toJsonTree(actual))
    }

    @Test
    fun standaloneUsageUsesSharedExactNumbersAndCoverageStates() {
        val cases = fixtures().getJSONArray("cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            assertProjection(case.getString("name"), case.get("expected"),
                OpenAIResponsesPayloadAdapter.parseUsageCounts(case.optJSONObject("usage")))
        }
    }

    @Test
    fun cumulativeUsageUsesSharedMergeAndClearPreventsCrossRequestLeak() {
        val cases = fixtures().getJSONArray("sequences")
        val observation = OpenAIUsageObservation()
        for (index in 0 until cases.length()) {
            observation.clear()
            val case = cases.getJSONObject(index)
            val updates = case.getJSONArray("updates")
            for (step in 0 until updates.length()) {
                assertProjection("${case.getString("name")} step $step", case.getJSONArray("expected").get(step),
                    observation.observe(updates.getJSONObject(step)))
            }
        }
        observation.clear()
        assertEquals(null, observation.observe(JSONObject().put("output_tokens", 3)))
    }
}
