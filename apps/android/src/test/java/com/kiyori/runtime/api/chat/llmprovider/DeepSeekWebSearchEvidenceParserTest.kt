package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekWebSearchEvidenceParserTest {
    @Test
    fun `parses the exact structured tool result contract`() {
        val json = fullResult().toJson().toString()

        val parsed = DeepSeekWebSearchEvidenceParser.parse(DeepSeekWebSearchContract.TOOL_NAME, json)

        assertTrue(parsed is DeepSeekWebSearchEvidenceParseResult.Parsed)
        val evidence = (parsed as DeepSeekWebSearchEvidenceParseResult.Parsed).evidence
        assertEquals("dss_evidence", evidence.requestId)
        assertEquals("DeepSeek 搜索", evidence.query)
        assertEquals(10, evidence.count)
        assertTrue(evidence.needContent)
        assertEquals(1, evidence.resultCount)
        val item = evidence.results.single()
        assertEquals(1, item.rank)
        assertEquals("Title", item.title)
        assertEquals("https://example.com/a", item.url)
        assertEquals("Snippet", item.snippet)
        assertEquals("Summary", item.summary)
        assertEquals("FULL PAGE CONTENT", item.content)
        assertEquals("Example", item.siteName)
        assertEquals("https://example.com/icon.png", item.siteIcon)
        assertEquals("2026-06-01T00:00:00+00:00", item.date)
        assertEquals(3, item.authority)
        assertEquals(2.4, item.rerankScore, 0.0)
        assertEquals(2, evidence.executionDiagnostics.attempts)
        assertEquals(500L, evidence.executionDiagnostics.retryWaitMs)
        assertEquals(125L, evidence.executionDiagnostics.httpElapsedMs ?: -1L)
        assertEquals("req-123", evidence.executionDiagnostics.providerRequestId)
        assertEquals(DeepSeekWebSearchSubmissionState.RESPONSE_STARTED, evidence.executionDiagnostics.submissionState)
    }

    @Test
    fun `other tools are not applicable including lookalike names`() {
        val json = fullResult().toJson().toString()
        listOf(
            "openai_web_search:openai_search",
            "deepseek_web_search:search",
            "deepseek_web_search:deepseek_search_extra",
            "other:deepseek_web_search:deepseek_search",
            "",
        ).forEach { toolName ->
            assertEquals(
                toolName,
                DeepSeekWebSearchEvidenceParseResult.NotApplicable,
                DeepSeekWebSearchEvidenceParser.parse(toolName, json),
            )
        }
    }

    @Test
    fun `invalid documents return bounded diagnostics without raw content`() {
        val invalidJson =
            DeepSeekWebSearchEvidenceParser.parse(DeepSeekWebSearchContract.TOOL_NAME, "{broken")
                as DeepSeekWebSearchEvidenceParseResult.Invalid
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.INVALID_JSON, invalidJson.code)
        assertEquals("The DeepSeek Search result is not valid JSON.", invalidJson.sanitizedSummary)
        assertFalse(invalidJson.hasRequestId)
        assertEquals(null, invalidJson.schemaRevision)

        val rootArray =
            DeepSeekWebSearchEvidenceParser.parse(DeepSeekWebSearchContract.TOOL_NAME, "[]")
                as DeepSeekWebSearchEvidenceParseResult.Invalid
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.ROOT_NOT_OBJECT, rootArray.code)

        val revisionMismatch = invalidOf(fullResult().toJson().put("schema_version", 2))
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.SCHEMA_REVISION_MISMATCH, revisionMismatch.code)
        assertEquals(2, revisionMismatch.schemaRevision)
        assertTrue(revisionMismatch.hasRequestId)
        assertEquals("schema_version", revisionMismatch.fieldName)

        val wrongProvider = invalidOf(fullResult().toJson().put("provider", "openai"))
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.UNSUPPORTED_VALUE, wrongProvider.code)
        assertEquals("provider", wrongProvider.fieldName)

        val wrongBackend = invalidOf(fullResult().toJson().put("backend", "responses_web_search"))
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.UNSUPPORTED_VALUE, wrongBackend.code)
        assertEquals("backend", wrongBackend.fieldName)

        val notSuccess = invalidOf(fullResult().toJson().put("success", false))
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT, notSuccess.code)
        assertEquals("success", notSuccess.fieldName)

        val missingRequestId = invalidOf(fullResult().toJson().apply { remove("request_id") })
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID, missingRequestId.code)
        assertEquals("request_id", missingRequestId.fieldName)
        assertFalse(missingRequestId.hasRequestId)

        val missingResults = invalidOf(fullResult().toJson().apply { remove("results") })
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID, missingResults.code)
        assertEquals("results", missingResults.fieldName)

        val badUrlRoot = fullResult().toJson()
        badUrlRoot.getJSONArray("results").getJSONObject(0).put("url", "javascript:alert(SECRET)")
        val badUrl = invalidOf(badUrlRoot)
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.RESULT_INVALID, badUrl.code)
        assertEquals("results[0].url", badUrl.fieldName)
        assertFalse(badUrl.sanitizedSummary.contains("SECRET"))

        val countMismatch = invalidOf(fullResult().toJson().put("result_count", 2))
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT, countMismatch.code)
        assertEquals("result_count", countMismatch.fieldName)

        val missingDiagnostics = invalidOf(fullResult().toJson().apply { remove("execution_diagnostics") })
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID, missingDiagnostics.code)
        assertEquals("execution_diagnostics", missingDiagnostics.fieldName)

        val badWarningRoot = fullResult().toJson()
        badWarningRoot.put("warnings", JSONArray().put(1))
        val badWarning = invalidOf(badWarningRoot)
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT, badWarning.code)
        assertEquals("warnings[0]", badWarning.fieldName)

        val badSubmissionRoot = fullResult().toJson()
        badSubmissionRoot.getJSONObject("execution_diagnostics").put("submission_state", "unknown")
        val badSubmission = invalidOf(badSubmissionRoot)
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.UNSUPPORTED_VALUE, badSubmission.code)
        assertEquals("execution_diagnostics.submission_state", badSubmission.fieldName)
    }

    @Test
    fun `missing required execution diagnostics fields are invalid`() {
        val root = fullResult().toJson()
        root.getJSONObject("execution_diagnostics").remove("attempts")
        val invalid = invalidOf(root)
        assertEquals(DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID, invalid.code)
        assertEquals("attempts", invalid.fieldName)
    }

    private fun invalidOf(root: JSONObject): DeepSeekWebSearchEvidenceParseResult.Invalid {
        val result =
            DeepSeekWebSearchEvidenceParser.parse(
                DeepSeekWebSearchContract.TOOL_NAME,
                root.toString(),
            )
        assertNotNull(result)
        return result as? DeepSeekWebSearchEvidenceParseResult.Invalid
            ?: throw AssertionError("Expected Invalid evidence result: $result")
    }

    private fun item(): DeepSeekWebSearchResultItem =
        DeepSeekWebSearchResultItem(
            rank = 1,
            title = "Title",
            url = "https://example.com/a",
            snippet = "Snippet",
            summary = "Summary",
            content = "FULL PAGE CONTENT",
            siteName = "Example",
            siteIcon = "https://example.com/icon.png",
            date = "2026-06-01T00:00:00+00:00",
            authority = 3,
            rerankScore = 2.4,
        )

    private fun fullResult(): DeepSeekWebSearchResult =
        DeepSeekWebSearchResult(
            requestId = "dss_evidence",
            query = "DeepSeek 搜索",
            count = 10,
            needContent = true,
            results = listOf(item()),
            warnings = emptyList(),
            executionDiagnostics =
                DeepSeekWebSearchExecutionDiagnostics(
                    totalElapsedMs = 700L,
                    attempts = 2,
                    httpElapsedMs = 125L,
                    retryWaitMs = 500L,
                    submissionState = DeepSeekWebSearchSubmissionState.RESPONSE_STARTED,
                    providerRequestId = "req-123",
                ),
        )
}
