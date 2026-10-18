package com.kiyori.runtime.api.chat.llmprovider

import com.kiyori.platform.ai.KiyoriResponsesCore

/**
 * Background Responses 在取得 response ID 前后具有不同的重试安全边界。
 *
 * 提交阶段只有 429 能明确说明本次请求被限流拒绝；408、409 与 5xx 都可能发生在服务端已接受
 * 请求之后，自动重新 POST 会创建第二次长推理。取得 response ID 后，重试始终是同一 response
 * 的 GET，因此瞬时错误可以安全重试。
 */
internal object OpenAIResponsesHttpFailurePolicy {
    enum class SubmissionAction {
        RETRY_EXPLICIT_REJECTION,
        FAIL,
        SUBMISSION_UNKNOWN,
    }

    enum class ResumeAction {
        RETRY_SAME_RESPONSE,
        FAIL,
        EXPIRE,
    }

    fun classifySubmission(statusCode: Int): SubmissionAction =
        when (KiyoriResponsesCore.classifyHttpFailure(statusCode, resume = false)) {
            0 -> SubmissionAction.FAIL
            1 -> SubmissionAction.RETRY_EXPLICIT_REJECTION
            2 -> SubmissionAction.SUBMISSION_UNKNOWN
            else -> error("RESPONSES_JNI_HTTP_POLICY_INVALID")
        }

    fun classifyResume(statusCode: Int): ResumeAction =
        when (KiyoriResponsesCore.classifyHttpFailure(statusCode, resume = true)) {
            0 -> ResumeAction.FAIL
            1 -> ResumeAction.RETRY_SAME_RESPONSE
            2 -> ResumeAction.EXPIRE
            else -> error("RESPONSES_JNI_HTTP_POLICY_INVALID")
        }
}
