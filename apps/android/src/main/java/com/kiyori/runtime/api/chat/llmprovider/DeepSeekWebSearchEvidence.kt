package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal data class DeepSeekWebSearchEvidenceItem(
    val rank: Int,
    val title: String,
    val url: String,
    val snippet: String,
    val summary: String,
    val content: String,
    val siteName: String?,
    val siteIcon: String?,
    val date: String?,
    val authority: Int,
    val rerankScore: Double,
)

internal data class DeepSeekWebSearchEvidence(
    val requestId: String,
    val query: String,
    val count: Int,
    val needContent: Boolean,
    val results: List<DeepSeekWebSearchEvidenceItem>,
    val resultCount: Int,
    val warnings: List<String>,
    val executionDiagnostics: DeepSeekWebSearchExecutionDiagnostics,
)

internal sealed interface DeepSeekWebSearchEvidenceParseResult {
    data object NotApplicable : DeepSeekWebSearchEvidenceParseResult

    data class Parsed(
        val evidence: DeepSeekWebSearchEvidence,
    ) : DeepSeekWebSearchEvidenceParseResult

    data class Invalid(
        val code: DeepSeekWebSearchEvidenceInvalidCode,
        val sanitizedSummary: String,
        val schemaRevision: Int?,
        val hasRequestId: Boolean,
        val fieldName: String?,
    ) : DeepSeekWebSearchEvidenceParseResult
}

internal enum class DeepSeekWebSearchEvidenceInvalidCode(
    val sanitizedSummary: String,
) {
    INVALID_JSON("The DeepSeek Search result is not valid JSON."),
    ROOT_NOT_OBJECT("The DeepSeek Search result root is not an object."),
    REQUIRED_FIELD_INVALID("A required DeepSeek Search result field is missing or invalid."),
    SCHEMA_REVISION_MISMATCH("The DeepSeek Search result schema revision is not supported."),
    UNSUPPORTED_VALUE("The DeepSeek Search result contains an unsupported value."),
    RESULT_INVALID("A DeepSeek Search result item is invalid."),
    EVIDENCE_INCONSISTENT("The DeepSeek Search result fields are inconsistent."),
}

internal object DeepSeekWebSearchEvidenceParser {
    fun parse(
        toolName: String,
        resultJson: String,
    ): DeepSeekWebSearchEvidenceParseResult {
        if (toolName != DeepSeekWebSearchContract.TOOL_NAME) {
            return DeepSeekWebSearchEvidenceParseResult.NotApplicable
        }
        val rootValue =
            try {
                JSONTokener(resultJson.trim()).nextValue()
            } catch (_: Exception) {
                return invalid(DeepSeekWebSearchEvidenceInvalidCode.INVALID_JSON)
            }
        val root =
            rootValue as? JSONObject
                ?: return invalid(DeepSeekWebSearchEvidenceInvalidCode.ROOT_NOT_OBJECT)
        val schemaRevision = (root.opt("schema_version") as? Number)?.toInt()
        val hasRequestId =
            (root.opt("request_id") as? String)?.isNotBlank() == true
        return try {
            DeepSeekWebSearchEvidenceParseResult.Parsed(parseEvidence(root))
        } catch (error: EvidenceValidationException) {
            invalid(
                code = error.code,
                schemaRevision = schemaRevision,
                hasRequestId = hasRequestId,
                fieldName = error.fieldName,
            )
        } catch (_: Exception) {
            invalid(
                code = DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT,
                schemaRevision = schemaRevision,
                hasRequestId = hasRequestId,
            )
        }
    }

    private fun parseEvidence(root: JSONObject): DeepSeekWebSearchEvidence {
        validate(
            condition = root.requireBoolean("success"),
            code = DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT,
            fieldName = "success",
        )
        validate(
            condition =
                root.requireIntegralInt("schema_version") ==
                    DeepSeekWebSearchContract.RESPONSE_SCHEMA_REVISION,
            code = DeepSeekWebSearchEvidenceInvalidCode.SCHEMA_REVISION_MISMATCH,
            fieldName = "schema_version",
        )
        validate(
            condition = root.requireString("provider") == "deepseek",
            code = DeepSeekWebSearchEvidenceInvalidCode.UNSUPPORTED_VALUE,
            fieldName = "provider",
        )
        validate(
            condition = root.requireString("backend") == "tools_search",
            code = DeepSeekWebSearchEvidenceInvalidCode.UNSUPPORTED_VALUE,
            fieldName = "backend",
        )
        val requestId = root.requireNonBlankString("request_id")
        val query = root.requireString("query")
        val count = root.requireIntegralInt("count")
        validate(
            condition = count in DeepSeekWebSearchContract.MIN_COUNT..DeepSeekWebSearchContract.MAX_COUNT,
            code = DeepSeekWebSearchEvidenceInvalidCode.UNSUPPORTED_VALUE,
            fieldName = "count",
        )
        val needContent = root.requireBoolean("need_content")

        val parsedResults =
            try {
                DeepSeekWebSearchResponseParser.parseResults(root)
            } catch (error: DeepSeekWebSearchException) {
                val field = error.field
                val code =
                    if (field == "results") {
                        DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID
                    } else {
                        DeepSeekWebSearchEvidenceInvalidCode.RESULT_INVALID
                    }
                throw EvidenceValidationException(code = code, fieldName = field)
            }
        val resultObjects = root.requireArray("results")
        val results = ArrayList<DeepSeekWebSearchEvidenceItem>(parsedResults.size)
        parsedResults.forEachIndexed { index, item ->
            val resultObject = resultObjects.opt(index) as? JSONObject
                ?: throw EvidenceValidationException(
                    code = DeepSeekWebSearchEvidenceInvalidCode.RESULT_INVALID,
                    fieldName = "results[$index]",
                )
            val rank = resultObject.requireIntegralInt("rank")
            validate(
                condition = rank == index + 1,
                code = DeepSeekWebSearchEvidenceInvalidCode.RESULT_INVALID,
                fieldName = "results[$index].rank",
            )
            results +=
                DeepSeekWebSearchEvidenceItem(
                    rank = rank,
                    title = item.title,
                    url = item.url,
                    snippet = item.snippet,
                    summary = item.summary,
                    content = item.content,
                    siteName = item.siteName,
                    siteIcon = item.siteIcon,
                    date = item.date,
                    authority = item.authority,
                    rerankScore = item.rerankScore,
                )
        }
        val resultCount = root.requireIntegralInt("result_count")
        validate(
            condition = resultCount == results.size,
            code = DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT,
            fieldName = "result_count",
        )
        val warningsArray = root.requireArray("warnings")
        val warnings =
            buildList {
                for (index in 0 until warningsArray.length()) {
                    val warning = warningsArray.opt(index) as? String
                        ?: throw EvidenceValidationException(
                            code = DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT,
                            fieldName = "warnings[$index]",
                        )
                    add(warning)
                }
            }
        val executionDiagnostics =
            parseExecutionDiagnostics(root.requireObject("execution_diagnostics"))
        return DeepSeekWebSearchEvidence(
            requestId = requestId,
            query = query,
            count = count,
            needContent = needContent,
            results = results,
            resultCount = resultCount,
            warnings = warnings,
            executionDiagnostics = executionDiagnostics,
        )
    }

    private fun parseExecutionDiagnostics(raw: JSONObject): DeepSeekWebSearchExecutionDiagnostics {
        val totalElapsedMs = raw.requireNonNegativeIntegralLong("total_elapsed_ms", "execution_diagnostics")
        val attempts = raw.requireNonNegativeIntegralInt("attempts", "execution_diagnostics")
        val httpElapsedMs =
            if (!raw.has("http_elapsed_ms") || raw.isNull("http_elapsed_ms")) {
                null
            } else {
                raw.requireNonNegativeIntegralLong("http_elapsed_ms", "execution_diagnostics")
            }
        val retryWaitMs = raw.requireNonNegativeIntegralLong("retry_wait_ms", "execution_diagnostics")
        val submissionStateRaw = raw.requireString("submission_state", "execution_diagnostics")
        val submissionState =
            DeepSeekWebSearchSubmissionState.entries.firstOrNull { state ->
                state.wireValue == submissionStateRaw
            } ?: throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.UNSUPPORTED_VALUE,
                fieldName = "execution_diagnostics.submission_state",
            )
        val providerRequestId =
            if (!raw.has("provider_request_id") || raw.isNull("provider_request_id")) {
                null
            } else {
                raw.opt("provider_request_id") as? String
                    ?: throw EvidenceValidationException(
                        code = DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT,
                        fieldName = "execution_diagnostics.provider_request_id",
                    )
            }
        return DeepSeekWebSearchExecutionDiagnostics(
            totalElapsedMs = totalElapsedMs,
            attempts = attempts,
            httpElapsedMs = httpElapsedMs,
            retryWaitMs = retryWaitMs,
            submissionState = submissionState,
            providerRequestId = providerRequestId,
        )
    }

    private fun JSONObject.requireString(key: String): String =
        opt(key) as? String
            ?: throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID,
                fieldName = key,
            )

    private fun JSONObject.requireNonBlankString(key: String): String {
        val value = requireString(key)
        if (value.isBlank()) {
            throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID,
                fieldName = key,
            )
        }
        return value
    }

    private fun JSONObject.requireBoolean(key: String): Boolean =
        opt(key) as? Boolean
            ?: throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID,
                fieldName = key,
            )

    private fun JSONObject.requireIntegralInt(key: String): Int {
        val value = opt(key) as? Number
            ?: throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID,
                fieldName = key,
            )
        val doubleValue = value.toDouble()
        if (!doubleValue.isFinite() || doubleValue != Math.rint(doubleValue) ||
            doubleValue < Int.MIN_VALUE.toDouble() || doubleValue > Int.MAX_VALUE.toDouble()
        ) {
            throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID,
                fieldName = key,
            )
        }
        return doubleValue.toInt()
    }

    private fun JSONObject.requireArray(key: String): JSONArray =
        opt(key) as? JSONArray
            ?: throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID,
                fieldName = key,
            )

    private fun JSONObject.requireObject(key: String): JSONObject =
        opt(key) as? JSONObject
            ?: throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID,
                fieldName = key,
            )

    private fun JSONObject.requireNonNegativeIntegralInt(key: String, prefix: String): Int {
        val value = requireIntegralInt(key)
        if (value < 0) {
            throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT,
                fieldName = "$prefix.$key",
            )
        }
        return value
    }

    private fun JSONObject.requireNonNegativeIntegralLong(key: String, prefix: String): Long {
        val value = opt(key) as? Number
            ?: throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID,
                fieldName = "$prefix.$key",
            )
        val doubleValue = value.toDouble()
        if (!doubleValue.isFinite() || doubleValue != Math.rint(doubleValue) || doubleValue < 0.0) {
            throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.EVIDENCE_INCONSISTENT,
                fieldName = "$prefix.$key",
            )
        }
        return doubleValue.toLong()
    }

    private fun JSONObject.requireString(key: String, prefix: String): String =
        opt(key) as? String
            ?: throw EvidenceValidationException(
                code = DeepSeekWebSearchEvidenceInvalidCode.REQUIRED_FIELD_INVALID,
                fieldName = "$prefix.$key",
            )

    private fun validate(
        condition: Boolean,
        code: DeepSeekWebSearchEvidenceInvalidCode,
        fieldName: String,
    ) {
        if (!condition) {
            throw EvidenceValidationException(code = code, fieldName = fieldName)
        }
    }

    private fun invalid(
        code: DeepSeekWebSearchEvidenceInvalidCode,
        schemaRevision: Int? = null,
        hasRequestId: Boolean = false,
        fieldName: String? = null,
    ): DeepSeekWebSearchEvidenceParseResult.Invalid =
        DeepSeekWebSearchEvidenceParseResult.Invalid(
            code = code,
            sanitizedSummary = code.sanitizedSummary,
            schemaRevision = schemaRevision,
            hasRequestId = hasRequestId,
            fieldName = fieldName,
        )

    private class EvidenceValidationException(
        val code: DeepSeekWebSearchEvidenceInvalidCode,
        val fieldName: String?,
    ) : Exception()
}
