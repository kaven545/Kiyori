package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAIHostedWebSearchIntegrityTest {
    private val tool = OpenAIHostedWebSearchContract.TOOL_NAME
    private val docs = "https://docs.example/article"
    private val atlas = "https://atlas.example/index"

    private fun search(vararg queries: String) = JSONObject()
        .put("type", "search")
        .put("queries", JSONArray(queries.toList()))

    private fun openPage(url: String) = JSONObject().put("type", "open_page").put("url", url)
    private fun urlSource(url: String) = JSONObject().put("type", "url").put("url", url)
    private fun JSONObject.source(source: JSONObject): JSONObject = put("sources", JSONArray().put(source))

    private fun response(vararg actions: JSONObject, citation: String? = null): JSONObject {
        // 非搜索输出也占原始索引，不能拿缺项索引去访问展开后的查询列表。
        val output = JSONArray()
        repeat(3) { output.put(JSONObject().put("type", "reasoning")) }
        actions.forEach { output.put(JSONObject().put("type", "web_search_call").put("action", it)) }
        val text = JSONObject().put("type", "output_text").put("text", "Result")
        if (citation != null) {
            val span = JSONObject().put("type", "url_citation").put("url", citation)
                .put("title", "Article").put("start_index", 0).put("end_index", 6)
            text.put("annotations", JSONArray().put(span))
        }
        output.put(JSONObject().put("type", "message").put("content", JSONArray().put(text)))
        val request = OpenAIHostedWebSearchTestFixtures.effectiveRequest()
        val binding = OpenAIHostedWebSearchTestFixtures.binding()
        val payload = OpenAIHostedWebSearchRequestCompiler.compile(binding, request)
        assertTrue(payload.getJSONArray("include").toString().contains("web_search_call.action.sources"))
        return OpenAIHostedWebSearchResponseParser.parse(
            JSONObject().put("id", "resp_test").put("status", "completed").put("output", output),
            request, binding,
        ).toJson()
    }

    private fun evidence(json: JSONObject): OpenAIHostedWebSearchEvidence {
        val serialized = json.toString()
        val parsed = OpenAIHostedWebSearchEvidenceParser.parse(tool, serialized)
        require(parsed is OpenAIHostedWebSearchEvidenceParseResult.Parsed) { "Evidence rejected: $parsed" }
        val model = JSONObject(requireNotNull(OpenAIHostedWebSearchMainModelProjection.project(tool, serialized)))
        assertTrue(model.getBoolean("success"))
        assertEquals(parsed.evidence.sourceSummary.allSourceCount,
            model.getJSONObject("source_summary").getInt("all_source_count"))
        assertEquals(parsed.evidence.citedSources.size, model.getJSONArray("cited_sources").length())
        return parsed.evidence
    }

    private fun assertInvalid(json: JSONObject) {
        val parsed = OpenAIHostedWebSearchEvidenceParser.parse(tool, json.toString())
        assertTrue(parsed is OpenAIHostedWebSearchEvidenceParseResult.Invalid)
    }

    @Test
    fun coverageUsesOriginalActionsAndPreservesOutputIndexes() {
        val one = evidence(response(search("one", "two"), citation = docs))
        assertEquals(1, one.usage.webSearchCalls)
        assertEquals(listOf("one", "two"), one.searchActions.map { it.query })
        assertEquals(listOf(3), one.sourceDiagnostics.missingSourceActionIndexes)
        assertEquals(OpenAIHostedWebSearchActionSourceCoverage.MISSING, one.sourceDiagnostics.actionSourceCoverage)
        assertEquals("Result[S1]", one.answerWithSourceMarkers)
        assertEquals(docs, one.citedSources.single().url)

        val mixed = evidence(response(search("one", "two"), search("three").source(urlSource(atlas))))
        assertEquals(OpenAIHostedWebSearchActionSourceCoverage.PARTIAL, mixed.sourceDiagnostics.actionSourceCoverage)
        val missing = evidence(response(search("one", "two"), search("three")))
        assertEquals(OpenAIHostedWebSearchActionSourceCoverage.MISSING, missing.sourceDiagnostics.actionSourceCoverage)
        assertEquals(listOf(3, 4), missing.sourceDiagnostics.missingSourceActionIndexes)
        val invalid = evidence(response(search("one").source(JSONObject().put("type", "url"))))
        assertEquals(OpenAIHostedWebSearchActionSourceCoverage.PARTIAL, invalid.sourceDiagnostics.actionSourceCoverage)
        assertEquals(1, invalid.sourceDiagnostics.invalidActionSourceCount)
    }

    @Test
    fun coverageRejectsDuplicateNegativeExcessAndContradictoryDiagnostics() {
        for (indexes in listOf(listOf(3, 3), listOf(-1), listOf(3, 4))) {
            val json = response(search("one", "two"), citation = docs)
            json.getJSONObject("source_diagnostics").put("missing_source_action_indexes", JSONArray(indexes))
            assertInvalid(json)
        }
        val partial = response(search("one", "two"), citation = docs)
        partial.getJSONObject("source_diagnostics").put("action_source_coverage", "partial")
        assertInvalid(partial)
        val missing = response(search("one"), search("two").source(urlSource(docs)))
        missing.getJSONObject("source_diagnostics").put("action_source_coverage", "missing")
        assertInvalid(missing)
    }

    @Test
    fun coverageAllowsSourcesReportedOnlyByOtherActions() {
        val json = response(search("one", "two"), openPage(docs).source(urlSource(atlas)))
        val record = evidence(json)
        assertEquals(OpenAIHostedWebSearchActionSourceCoverage.MISSING, record.sourceDiagnostics.actionSourceCoverage)
        assertEquals(listOf(atlas), record.sourceDiagnostics.actionSourceUrls)
        json.getJSONObject("source_diagnostics").put("action_source_coverage", "partial")
        assertInvalid(json)
    }

    @Test
    fun coveragePreservesBothPossibleGroupingsOfTheSameExpandedRows() {
        val missing = evidence(response(
            search("one", "two"),
            openPage(docs).put("query", "a").source(urlSource(atlas)),
            openPage(docs).put("query", "b"),
        ))
        val partial = evidence(response(
            search("one"),
            search("two").source(urlSource(atlas)),
            openPage(docs).put("queries", JSONArray().put("a").put("b")),
        ))
        assertEquals(missing.searchActions, partial.searchActions)
        assertEquals(missing.usage.webSearchCalls, partial.usage.webSearchCalls)
        assertEquals(OpenAIHostedWebSearchActionSourceCoverage.MISSING, missing.sourceDiagnostics.actionSourceCoverage)
        assertEquals(OpenAIHostedWebSearchActionSourceCoverage.PARTIAL, partial.sourceDiagnostics.actionSourceCoverage)
    }

    @Test
    fun openPageAloneIsDiagnosticAndFeedsRemainUnnumberedByOpenedUrls() {
        val empty = evidence(response(openPage(docs)))
        assertEquals(OpenAIHostedWebSearchEvidenceMode.NONE, empty.evidenceMode)
        assertEquals(OpenAIHostedWebSearchActionSourceCoverage.NOT_APPLICABLE, empty.sourceDiagnostics.actionSourceCoverage)
        assertTrue(empty.allSources.isEmpty() && "NO_WEB_EVIDENCE" in empty.warnings)
        assertEquals(listOf(docs), empty.sourceDiagnostics.openPageUrls)
        assertEquals(docs, empty.searchActions.single().url)

        val feed = evidence(response(openPage(docs), search("weather").source(JSONObject().put("type", "oai-weather"))))
        assertEquals(OpenAIHostedWebSearchEvidenceMode.STRUCTURED_FEEDS, feed.evidenceMode)
        assertEquals("oai-weather", feed.allSources.single().type)
        assertEquals("S1", feed.allSources.single().sourceId)
    }

    @Test
    fun openPageMatchesCitationButNeverAddsAnIndependentSource() {
        val cited = evidence(response(openPage(docs), citation = docs))
        assertEquals(OpenAIHostedWebSearchEvidenceMode.URL_CITATIONS, cited.evidenceMode)
        assertEquals(docs, cited.allSources.single().url)
        assertTrue(cited.sourceDiagnostics.citationsMissingFromActionSources.isEmpty())
        val separate = evidence(response(openPage(docs), search("atlas").source(urlSource(atlas))))
        assertEquals(atlas, separate.allSources.single().url)
        assertEquals(listOf(docs), separate.sourceDiagnostics.openPageUrls)
        assertEquals(1, separate.sourceSummary.urlSourceCount)
    }

    @Test
    fun openPageLegacyMixedRecordRetainsCitationNumbersAndRejectsDuplicateDiagnostics() {
        val json = response(openPage(docs), citation = atlas)
        val cited = json.getJSONArray("all_sources").getJSONObject(0).put("source_id", "S2")
        val opened = urlSource(docs).put("source_id", "S1").put("title", "docs.example")
        json.put("all_sources", JSONArray().put(opened).put(cited))
        json.put("answer_with_source_markers", "Result[S2]")
        json.getJSONArray("cited_sources").getJSONObject(0).put("source_id", "S2")
        json.getJSONArray("citations").getJSONObject(0).put("source_id", "S2")
        val summary = json.getJSONObject("source_summary").put("all_source_count", 2)
            .put("uncited_source_count", 1).put("url_source_count", 2)
        val record = evidence(json)
        assertEquals("S2", record.allSources.single().sourceId)
        assertEquals("S2", record.citations.single().sourceId)
        assertEquals("Result[S2]", record.answerWithSourceMarkers)
        json.getJSONArray("all_sources").put(JSONObject(opened.toString()).put("source_id", "S3"))
        summary.put("all_source_count", 3).put("uncited_source_count", 2).put("url_source_count", 3)
        assertInvalid(json)
    }

    @Test
    fun openPageLegacyDiagnosticCanBeHiddenWithoutRenumberingTheFeedOrChangingRawData() {
        val json = response(openPage(docs), search("weather").source(JSONObject().put("type", "oai-weather")))
        val feed = json.getJSONArray("all_sources").getJSONObject(0).put("source_id", "S2")
        val opened = urlSource(docs).put("source_id", "S1").put("title", "docs.example")
        json.put("all_sources", JSONArray().put(opened).put(feed))
        json.getJSONObject("source_summary").put("all_source_count", 2)
            .put("uncited_source_count", 2).put("url_source_count", 1)
        val saved = json.toString()
        val parsed = evidence(json)
        assertEquals("S2", parsed.allSources.single().sourceId)
        assertEquals(0, parsed.sourceSummary.urlSourceCount)
        assertEquals(1, parsed.sourceSummary.uncitedSourceCount)
        assertEquals(saved, json.toString())
        opened.put("url", atlas)
        assertInvalid(json)
    }
}
