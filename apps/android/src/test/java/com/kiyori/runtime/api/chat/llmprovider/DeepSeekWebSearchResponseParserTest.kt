package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekWebSearchResponseParserTest {
    @Test
    fun `parses results with all fields and ignores unknown fields`() {
        val root =
            JSONObject()
                .put("unknown_top", JSONObject().put("x", 1))
                .put(
                    "results",
                    JSONArray()
                        .put(
                            item()
                                .put("title", "DeepSeek V4")
                                .put("url", "https://example.com/release?q=1&b=2")
                                .put("site_name", "Example")
                                .put("date", "2026-06-01T00:00:00+00:00")
                                .put("authority", 4)
                                .put("rerank_score", 3)
                                .put("unknown_item_field", "ignored"),
                        )
                        .put(
                            item()
                                .put("title", "No metadata")
                                .put("site_name", JSONObject.NULL)
                                .put("site_icon", JSONObject.NULL)
                                .put("date", JSONObject.NULL)
                                .put("authority", -1)
                                .put("rerank_score", 0),
                        ),
                )

        val results = DeepSeekWebSearchResponseParser.parseResults(root)

        assertEquals(2, results.size)
        assertEquals(1, results[0].rank)
        assertEquals("DeepSeek V4", results[0].title)
        assertEquals("https://example.com/release?q=1&b=2", results[0].url)
        assertEquals("Example", results[0].siteName)
        assertEquals(4, results[0].authority)
        assertEquals(3.0, results[0].rerankScore, 0.0)
        assertEquals(2, results[1].rank)
        assertEquals(null, results[1].siteName)
        assertEquals(null, results[1].siteIcon)
        assertEquals(null, results[1].date)
        assertEquals(-1, results[1].authority)
    }

    @Test
    fun `empty results array is a successful parse`() {
        val results = DeepSeekWebSearchResponseParser.parseResults(JSONObject().put("results", JSONArray()))
        assertTrue(results.isEmpty())
    }

    @Test
    fun `accepts valid http urls containing unescaped unicode or special query characters`() {
        val rawUrl = "https://example.com/新闻/张家港?q=恒昌 基金|查询"
        val root =
            JSONObject().put(
                "results",
                JSONArray().put(item().put("url", rawUrl)),
            )

        val results = DeepSeekWebSearchResponseParser.parseResults(root)

        assertEquals(1, results.size)
        assertEquals(rawUrl, results[0].url)
    }

    @Test
    fun `rejects missing or malformed result schema with field names`() {
        val cases =
            listOf(
                "missing" to JSONObject(),
                "not_array" to JSONObject().put("results", "nope"),
                "item_not_object" to JSONObject().put("results", JSONArray().put("nope")),
                "missing_title" to JSONObject().put("results", JSONArray().put(item().apply { remove("title") })),
                "wrong_title_type" to JSONObject().put("results", JSONArray().put(item().put("title", 1))),
                "wrong_summary_type" to JSONObject().put("results", JSONArray().put(item().put("summary", JSONObject.NULL))),
                "wrong_site_name_type" to JSONObject().put("results", JSONArray().put(item().put("site_name", 2))),
                "wrong_authority_type" to JSONObject().put("results", JSONArray().put(item().put("authority", "3"))),
                "fractional_authority" to JSONObject().put("results", JSONArray().put(item().put("authority", 2.5))),
                "authority_too_large" to JSONObject().put("results", JSONArray().put(item().put("authority", 5))),
                "rerank_too_large" to JSONObject().put("results", JSONArray().put(item().put("rerank_score", 3.1))),
                "rerank_negative" to JSONObject().put("results", JSONArray().put(item().put("rerank_score", -0.1))),
                "rerank_not_number" to JSONObject().put("results", JSONArray().put(item().put("rerank_score", "2.4"))),
                "https_only" to JSONObject().put("results", JSONArray().put(item().put("url", "javascript:alert(1)"))),
                "ftp_url" to JSONObject().put("results", JSONArray().put(item().put("url", "ftp://example.com/a"))),
                "relative_url" to JSONObject().put("results", JSONArray().put(item().put("url", "/relative"))),
                "missing_authority" to JSONObject().put("results", JSONArray().put(item().put("url", "https:example.com"))),
                "empty_host" to JSONObject().put("results", JSONArray().put(item().put("url", "https:///path"))),
                "embedded_newline" to JSONObject().put("results", JSONArray().put(item().put("url", "https://example.com/\npath"))),
                "backslash" to JSONObject().put("results", JSONArray().put(item().put("url", "https://example.com\\path"))),
            )
        cases.forEach { (name, root) ->
            val error =
                try {
                    DeepSeekWebSearchResponseParser.parseResults(root)
                    throw AssertionError("Expected schema failure for $name")
                } catch (failure: DeepSeekWebSearchException) {
                    failure
                }
            assertEquals(name, DeepSeekWebSearchErrorCode.RESPONSE_SCHEMA_INVALID, error.code)
            assertEquals(name, "response_started", error.submissionState)
            assertTrue(name, error.field != null)
        }
    }

    private fun item(): JSONObject =
        JSONObject()
            .put("title", "Title")
            .put("url", "https://example.com/a")
            .put("snippet", "Snippet")
            .put("summary", "Summary")
            .put("content", "")
            .put("site_name", JSONObject.NULL)
            .put("site_icon", JSONObject.NULL)
            .put("date", JSONObject.NULL)
            .put("authority", 3)
            .put("rerank_score", 2.4)
}
