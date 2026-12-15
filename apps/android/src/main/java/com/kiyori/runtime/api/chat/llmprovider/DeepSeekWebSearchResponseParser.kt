package com.kiyori.runtime.api.chat.llmprovider

import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

internal object DeepSeekWebSearchResponseParser {
    fun parse(
        responseJson: JSONObject,
        request: DeepSeekWebSearchEffectiveRequest,
    ): List<DeepSeekWebSearchResultItem> = parseResults(responseJson)

    fun parseResults(responseJson: JSONObject): List<DeepSeekWebSearchResultItem> {
        if (!responseJson.has("results") || responseJson.isNull("results")) {
            throw schemaFailure("results", "DeepSeek Search response is missing results.")
        }
        val results = responseJson.opt("results") as? JSONArray
            ?: throw schemaFailure("results", "DeepSeek Search response results must be an array.")
        val parsed = ArrayList<DeepSeekWebSearchResultItem>(results.length())
        for (index in 0 until results.length()) {
            val item = results.opt(index) as? JSONObject
                ?: throw schemaFailure("results[$index]", "DeepSeek Search result must be an object.")
            parsed += parseItem(item, index)
        }
        return parsed
    }

    private fun parseItem(item: JSONObject, index: Int): DeepSeekWebSearchResultItem {
        val prefix = "results[$index]"
        val title = requireString(item, "title", "$prefix.title")
        val url = requireHttpUrl(item, "url", "$prefix.url")
        val snippet = requireString(item, "snippet", "$prefix.snippet")
        val summary = requireString(item, "summary", "$prefix.summary")
        val content = requireString(item, "content", "$prefix.content")
        val siteName = nullableString(item, "site_name", "$prefix.site_name")
        val siteIcon = nullableString(item, "site_icon", "$prefix.site_icon")
        val date = nullableString(item, "date", "$prefix.date")
        val authority = requireIntegralInt(item, "authority", "$prefix.authority")
        if (authority !in -1..4) {
            throw schemaFailure("$prefix.authority", "DeepSeek Search result authority is out of range.")
        }
        val rerankScore = requireNumber(item, "rerank_score", "$prefix.rerank_score")
        if (!rerankScore.isFinite() || rerankScore < 0.0 || rerankScore > 3.0) {
            throw schemaFailure("$prefix.rerank_score", "DeepSeek Search result rerank_score is out of range.")
        }
        return DeepSeekWebSearchResultItem(
            rank = index + 1,
            title = title,
            url = url,
            snippet = snippet,
            summary = summary,
            content = content,
            siteName = siteName,
            siteIcon = siteIcon,
            date = date,
            authority = authority,
            rerankScore = rerankScore,
        )
    }

    private fun requireString(item: JSONObject, key: String, field: String): String {
        if (!item.has(key) || item.isNull(key)) {
            throw schemaFailure(field, "DeepSeek Search result field $key is missing.")
        }
        return item.opt(key) as? String
            ?: throw schemaFailure(field, "DeepSeek Search result field $key must be a string.")
    }

    private fun nullableString(item: JSONObject, key: String, field: String): String? {
        if (!item.has(key) || item.isNull(key)) return null
        return item.opt(key) as? String
            ?: throw schemaFailure(field, "DeepSeek Search result field $key must be a string or null.")
    }

    private fun requireHttpUrl(item: JSONObject, key: String, field: String): String {
        val value = requireString(item, key, field)
        val uri =
            try {
                URI(value)
            } catch (_: Exception) {
                throw schemaFailure(field, "DeepSeek Search result field $key must be a valid HTTP(S) URL.")
            }
        val scheme = uri.scheme?.lowercase()
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            throw schemaFailure(field, "DeepSeek Search result field $key must be a valid HTTP(S) URL.")
        }
        return value
    }

    private fun requireNumber(item: JSONObject, key: String, field: String): Double {
        if (!item.has(key) || item.isNull(key)) {
            throw schemaFailure(field, "DeepSeek Search result field $key is missing.")
        }
        return (item.opt(key) as? Number)?.toDouble()
            ?: throw schemaFailure(field, "DeepSeek Search result field $key must be a number.")
    }

    private fun requireIntegralInt(item: JSONObject, key: String, field: String): Int {
        if (!item.has(key) || item.isNull(key)) {
            throw schemaFailure(field, "DeepSeek Search result field $key is missing.")
        }
        val value = item.opt(key) as? Number
            ?: throw schemaFailure(field, "DeepSeek Search result field $key must be an integer.")
        val doubleValue = value.toDouble()
        if (!doubleValue.isFinite() || doubleValue != Math.rint(doubleValue) ||
            doubleValue < Int.MIN_VALUE.toDouble() || doubleValue > Int.MAX_VALUE.toDouble()
        ) {
            throw schemaFailure(field, "DeepSeek Search result field $key must be an integer.")
        }
        return doubleValue.toInt()
    }

    fun schemaFailure(field: String, message: String): DeepSeekWebSearchException =
        DeepSeekWebSearchException(
            code = DeepSeekWebSearchErrorCode.RESPONSE_SCHEMA_INVALID,
            message = message,
            field = field,
            submissionState = DeepSeekWebSearchSubmissionState.RESPONSE_STARTED.wireValue,
        )
}
