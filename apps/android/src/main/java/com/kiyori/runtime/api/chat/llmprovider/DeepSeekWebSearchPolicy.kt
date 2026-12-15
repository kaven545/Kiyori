package com.kiyori.runtime.api.chat.llmprovider

internal object DeepSeekWebSearchPolicy {
    fun validateBinding(binding: DeepSeekWebSearchBinding) {
        if (binding.toolPkgId != DeepSeekWebSearchContract.TOOLPKG_ID) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CALLER_NOT_AUTHORIZED,
                message = "DeepSeek Search binding belongs to an unexpected ToolPkg.",
            )
        }
        validateCredential(binding.apiKey)
        validateDefaultCount(binding.defaultCount)
        validateTimeoutSeconds(binding.timeoutSeconds)
    }

    fun validateCredential(apiKey: String) {
        requireNonBlank(apiKey, DeepSeekWebSearchErrorCode.API_KEY_MISSING, "DeepSeek Search API key is missing.")
        if (apiKey.any { character -> character == '\r' || character == '\n' }) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.API_KEY_INVALID,
                message = "DeepSeek Search API key is invalid.",
            )
        }
    }

    fun validateDefaultCount(count: Int) {
        if (count !in DeepSeekWebSearchContract.MIN_COUNT..DeepSeekWebSearchContract.MAX_COUNT) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CONFIG_SOURCE_INVALID,
                message =
                    "DeepSeek Search default count must be between " +
                        "${DeepSeekWebSearchContract.MIN_COUNT} and " +
                        "${DeepSeekWebSearchContract.MAX_COUNT}.",
            )
        }
    }

    fun validateTimeoutSeconds(timeoutSeconds: Int) {
        if (timeoutSeconds !in DeepSeekWebSearchContract.MIN_TIMEOUT_SECONDS..DeepSeekWebSearchContract.MAX_TIMEOUT_SECONDS) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CONFIG_SOURCE_INVALID,
                message =
                    "DeepSeek Search timeout must be between " +
                        "${DeepSeekWebSearchContract.MIN_TIMEOUT_SECONDS} and " +
                        "${DeepSeekWebSearchContract.MAX_TIMEOUT_SECONDS} seconds.",
            )
        }
    }

    fun normalizeQuery(rawQuery: String): String {
        val query = rawQuery.trim()
        val codePoints = query.codePointCount(0, query.length)
        if (codePoints == 0) {
            throw deepSeekWebSearchInvalidArgument(
                field = "query",
                reason = DeepSeekWebSearchArgumentReason.MISSING,
                message = "DeepSeek Search query is required.",
            )
        }
        if (codePoints > DeepSeekWebSearchContract.MAX_QUERY_CODE_POINTS) {
            throw deepSeekWebSearchInvalidArgument(
                field = "query",
                reason = DeepSeekWebSearchArgumentReason.TOO_LARGE,
                message =
                    "DeepSeek Search query must contain at most " +
                        "${DeepSeekWebSearchContract.MAX_QUERY_CODE_POINTS} Unicode characters.",
            )
        }
        return query
    }

    fun normalizeOriQuestion(rawQuestion: String?): String? {
        if (rawQuestion == null) return null
        val question = rawQuestion.trim()
        val codePoints = question.codePointCount(0, question.length)
        if (codePoints == 0) {
            throw deepSeekWebSearchInvalidArgument(
                field = "ori_question",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message = "DeepSeek Search ori_question must not be blank.",
            )
        }
        if (codePoints > DeepSeekWebSearchContract.MAX_ORIGINAL_QUESTION_CODE_POINTS) {
            throw deepSeekWebSearchInvalidArgument(
                field = "ori_question",
                reason = DeepSeekWebSearchArgumentReason.TOO_LARGE,
                message =
                    "DeepSeek Search ori_question must contain at most " +
                        "${DeepSeekWebSearchContract.MAX_ORIGINAL_QUESTION_CODE_POINTS} Unicode characters.",
            )
        }
        return question
    }

    fun validateRequestCount(count: Int) {
        if (count !in DeepSeekWebSearchContract.MIN_COUNT..DeepSeekWebSearchContract.MAX_COUNT) {
            throw deepSeekWebSearchInvalidArgument(
                field = "count",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message =
                    "DeepSeek Search count must be between " +
                        "${DeepSeekWebSearchContract.MIN_COUNT} and " +
                        "${DeepSeekWebSearchContract.MAX_COUNT}.",
            )
        }
    }

    fun validateEffectiveRequest(request: DeepSeekWebSearchEffectiveRequest) {
        if (request.query != normalizeQuery(request.query)) {
            throw deepSeekWebSearchInvalidArgument(
                field = "query",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message = "DeepSeek Search query must be normalized before dispatch.",
            )
        }
        validateRequestCount(request.count)
        if (request.oriQuestion != null && request.oriQuestion != normalizeOriQuestion(request.oriQuestion)) {
            throw deepSeekWebSearchInvalidArgument(
                field = "ori_question",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message = "DeepSeek Search ori_question must be normalized before dispatch.",
            )
        }
    }

    fun compileEffectiveRequest(
        binding: DeepSeekWebSearchBinding,
        request: DeepSeekWebSearchRequest,
    ): DeepSeekWebSearchEffectiveRequest {
        validateBinding(binding)
        val effective =
            DeepSeekWebSearchEffectiveRequest(
                requestId = request.requestId,
                query = normalizeQuery(request.query),
                count = request.count ?: binding.defaultCount,
                needContent = request.needContent ?: binding.needContent,
                oriQuestion = normalizeOriQuestion(request.oriQuestion),
            )
        validateEffectiveRequest(effective)
        return effective
    }

    private fun requireNonBlank(
        value: String,
        code: DeepSeekWebSearchErrorCode,
        message: String,
    ) {
        if (value.isBlank()) {
            throw DeepSeekWebSearchException(code = code, message = message)
        }
    }
}
