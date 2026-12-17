package com.kiyori.runtime.tools.agent.session

/**
 * 手机自动化 2.0 统一日志与诊断白名单脱敏器。
 * 强制所有日志、任务摘要、审计事件与诊断导出只携带结构化白名单元数据，
 * 严禁写入屏幕正文、用户输入文本、密码、验证码、Cookie、令牌或原始异常堆栈载荷。
 */
data class SafeAutomationEvent(
    val runId: String,
    val stage: String,
    val screenKind: String,
    val backend: String,
    val step: Int = 0,
    val actionType: String = "none",
    val reasonCode: String? = null,
    val elapsedMs: Long = 0L,
    val outcome: String? = null,
    val failureStage: String? = null,
    val eventsSent: Int? = null,
) {
    fun toLogLine(): String = buildString {
        append("AI_SCREEN")
        append(" run=").append(runId.take(8))
        append(" stage=").append(sanitizeToken(stage))
        append(" screen=").append(sanitizeToken(screenKind))
        append(" backend=").append(sanitizeToken(backend))
        if (step > 0) append(" step=").append(step)
        if (actionType.isNotBlank() && actionType != "none") {
            append(" action=").append(sanitizeToken(actionType))
        }
        if (!reasonCode.isNullOrBlank()) {
            append(" reason=").append(sanitizeToken(reasonCode))
        }
        if (!failureStage.isNullOrBlank()) {
            append(" failureStage=").append(sanitizeToken(failureStage))
        }
        if (eventsSent != null) {
            append(" eventsSent=").append(eventsSent)
        }
        if (!outcome.isNullOrBlank()) {
            append(" outcome=").append(sanitizeToken(outcome))
        }
        if (elapsedMs > 0L) {
            append(" elapsedMs=").append(elapsedMs)
        }
    }

    companion object {
        private val TOKEN_SAFE_REGEX = Regex("""[^A-Za-z0-9_.:/-]""")
        private val SECRET_PATTERNS = listOf(
            Regex("""(?i)\b(bearer|token|password|passwd|pwd|secret|apikey|api_key|cookie|authorization|otp)\s*[:=：]?\s*\S+"""),
            Regex("""(验证码|密码|口令)\s*[:=：]?\s*\S+"""),
            Regex("""(?<!\d)1[3-9]\d{9}(?!\d)"""),
            Regex("""(?<!\d)\d{6}(?!\d)"""),
            Regex("""(?i)sk-[A-Za-z0-9_-]{12,}"""),
        )

        fun sanitizeToken(raw: String?): String =
            raw.orEmpty().trim().replace(TOKEN_SAFE_REGEX, "_").take(48).ifEmpty { "unknown" }

        /**
         * 面向任务日志列表与结果摘要的轻度脱敏文本：截断并遮蔽明显凭据/令牌/验证码模式。
         */
        fun redactSensitiveText(raw: String?, maxLength: Int = 240): String {
            val cleaned = raw.orEmpty().replace('\n', ' ').replace('\r', ' ').trim()
            if (cleaned.isEmpty()) return ""
            var result = cleaned
            for (pattern in SECRET_PATTERNS) {
                result = pattern.replace(result, "[REDACTED]")
            }
            return result.take(maxLength)
        }

        /**
         * 将任意异常压缩为稳定的脱敏诊断码，防止异常消息中携带敏感输入或系统私有路径。
         */
        fun classifyExceptionReason(error: Throwable): String {
            val name = error.javaClass.simpleName
            val msg = error.message.orEmpty().lowercase()
            return when {
                "security" in name.lowercase() || "permission" in msg -> "PERMISSION_DENIED"
                "deadobject" in name.lowercase() || "binder" in msg -> "BINDER_DISCONNECTED"
                "timeout" in name.lowercase() || "timed out" in msg -> "TIMEOUT"
                "cancel" in name.lowercase() -> "CANCELLED"
                "illegalargument" in name.lowercase() -> "INVALID_ARGUMENT"
                else -> "RUNTIME_${sanitizeToken(name).uppercase()}"
            }
        }
    }
}
