package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject

/**
 * Bounded projection of a DeepSeek Search tool result for the follow-up main-model request.
 *
 * The full ToolResult, including page `content`, remains available to the chat UI renderer.
 * The follow-up model receives only the retrieval evidence fields needed to answer.
 */
internal object DeepSeekWebSearchMainModelProjection {
    fun project(
        toolName: String,
        serializedResult: String,
    ): String? =
        when (
            val parsed =
                DeepSeekWebSearchEvidenceParser.parse(
                    toolName = toolName,
                    resultJson = serializedResult,
                )
        ) {
            DeepSeekWebSearchEvidenceParseResult.NotApplicable -> null
            is DeepSeekWebSearchEvidenceParseResult.Parsed ->
                DeepSeekWebSearchToolResultMarkupCodec.encodeSerializedJson(
                    buildParsedProjection(parsed.evidence).toString(),
                )
            is DeepSeekWebSearchEvidenceParseResult.Invalid ->
                DeepSeekWebSearchToolResultMarkupCodec.encodeSerializedJson(
                    buildInvalidProjection(parsed).toString(),
                )
        }

    private fun buildParsedProjection(
        evidence: DeepSeekWebSearchEvidence,
    ): JSONObject =
        JSONObject()
            .put("success", true)
            .put("schema_version", DeepSeekWebSearchContract.RESPONSE_SCHEMA_REVISION)
            .put("projection", "main_model")
            .put("request_id", evidence.requestId)
            .put("provider", "deepseek")
            .put("backend", "tools_search")
            .put("query", evidence.query)
            .put("count", evidence.count)
            .put("need_content", evidence.needContent)
            .put(
                "results",
                JSONArray().apply {
                    evidence.results.forEach { item ->
                        put(
                            JSONObject()
                                .put("rank", item.rank)
                                .put("title", item.title)
                                .put("url", item.url)
                                .put("snippet", item.snippet)
                                .put("summary", item.summary)
                                .put("site_name", item.siteName ?: JSONObject.NULL)
                                .put("date", item.date ?: JSONObject.NULL)
                                .put("authority", item.authority)
                                .put("rerank_score", item.rerankScore),
                        )
                    }
                },
            )
            .put("result_count", evidence.resultCount)
            .put("warnings", JSONArray(evidence.warnings))

    private fun buildInvalidProjection(
        invalid: DeepSeekWebSearchEvidenceParseResult.Invalid,
    ): JSONObject =
        JSONObject()
            .put("success", false)
            .put("projection", "main_model")
            .put("schema_version", invalid.schemaRevision ?: JSONObject.NULL)
            .put(
                "error",
                JSONObject()
                    .put("code", "DEEPSEEK_SEARCH_RESULT_INVALID")
                    .put("reason", invalid.code.name)
                    .put("message", invalid.sanitizedSummary)
                    .put("field", invalid.fieldName ?: JSONObject.NULL),
            )
}
