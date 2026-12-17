package com.kiyori.feature.chat.components.part

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenericWebSearchEvidenceParserTest {
    @Test
    fun `parses brave web search with infobox and duration`() {
        val json =
            """
            {
              "success": true,
              "provider": "brave",
              "durationMs": 420,
              "data": {
                "query": { "original": "2026 FIFA World Cup winner" },
                "infobox": {
                  "results": [
                    { "title": "2026 FIFA World Cup", "description": "Spain defeated Argentina 1-0." }
                  ]
                },
                "web": {
                  "results": [
                    {
                      "title": "FIFA Final Report",
                      "url": "https://www.fifa.com/final",
                      "description": "Spain won in extra time.",
                      "age": "2 hours ago",
                      "meta_url": { "hostname": "fifa.com" }
                    }
                  ]
                }
              }
            }
            """.trimIndent()

        val parsed = GenericWebSearchEvidenceParser.parse("brave_search:web_search", json)
        assertNotNull(parsed)
        requireNotNull(parsed)
        assertEquals("brave", parsed.providerKey)
        assertEquals("Web", parsed.modeBadge)
        assertEquals(420L, parsed.durationMs)
        assertEquals("2026 FIFA World Cup winner", parsed.query)
        assertTrue(parsed.directAnswer.orEmpty().contains("Spain defeated Argentina"))
        assertEquals(1, parsed.results.size)
        assertEquals("FIFA Final Report", parsed.results.single().title)
        assertEquals("2 hours ago", parsed.results.single().date)
    }

    @Test
    fun `parses serpapi search with answer box and organic results`() {
        val json =
            """
            {
              "success": true,
              "provider": "serpapi",
              "durationMs": 1250,
              "data": {
                "search_parameters": { "engine": "google", "q": "StreamDLM" },
                "answer_box": { "answer": "Streaming diffusion language model" },
                "organic_results": [
                  {
                    "position": 1,
                    "title": "StreamDLM arXiv",
                    "link": "https://arxiv.org/abs/2611.38688",
                    "snippet": "A streaming diffusion language model.",
                    "source": "arXiv",
                    "date": "2026-12-09"
                  }
                ]
              }
            }
            """.trimIndent()

        val parsed = GenericWebSearchEvidenceParser.parse("serpapi_search:search", json)
        assertNotNull(parsed)
        requireNotNull(parsed)
        assertEquals("Google", parsed.modeBadge)
        assertEquals("Streaming diffusion language model", parsed.directAnswer)
        assertEquals("1.3 s", GenericWebSearchEvidenceParser.formatDuration(requireNotNull(parsed.durationMs)))
        assertEquals(1, parsed.results.size)
        assertEquals("https://arxiv.org/abs/2611.38688", parsed.results.single().url)
    }

    @Test
    fun `parses tavily and zhipu search payloads and ignores utility tools`() {
        val tavilyJson =
            """
            {
              "success": true,
              "provider": "tavily",
              "durationMs": 780,
              "data": {
                "query": "Kiyori",
                "answer": "Kiyori is an Android AI assistant.",
                "results": [
                  { "title": "Kiyori Repo", "url": "https://github.com/Kiyori-CN/Kiyori", "content": "Native Android app." }
                ]
              }
            }
            """.trimIndent()
        val tavily = GenericWebSearchEvidenceParser.parse("tavily_search:search", tavilyJson)
        assertNotNull(tavily)
        assertEquals("Kiyori is an Android AI assistant.", tavily?.directAnswer)

        val zhipuJson =
            """
            {
              "success": true,
              "provider": "zhipu",
              "durationMs": 950,
              "data": {
                "search_intent": [{ "query": "2026世界杯冠军" }],
                "search_result": [
                  { "title": "西班牙夺冠", "link": "https://example.com/wc", "content": "西班牙 1-0 阿根廷", "media": "体育网", "publish_date": "2026-07-20" }
                ]
              }
            }
            """.trimIndent()
        val zhipu = GenericWebSearchEvidenceParser.parse("zhipu_search:search", zhipuJson)
        assertNotNull(zhipu)
        assertEquals("体育网", zhipu?.results?.single()?.siteName)

        assertNull(GenericWebSearchEvidenceParser.parse("brave_search:test_keys", tavilyJson))
        assertNull(GenericWebSearchEvidenceParser.parse("serpapi_search:account", tavilyJson))
        assertFalse(GenericWebSearchEvidenceParser.isHttpUrl("javascript:alert(1)"))
        assertTrue(GenericWebSearchEvidenceParser.isHttpUrl("https://arxiv.org/abs/2611.38688"))
    }
}
