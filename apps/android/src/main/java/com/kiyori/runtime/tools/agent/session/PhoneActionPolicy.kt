package com.kiyori.runtime.tools.agent.session

import java.util.Locale

/**
 * 参数冲突校验、只读任务守卫、高风险敏感操作拦截与精确坐标空间变换策略。
 */
object PhoneActionPolicy {

    data class ResolvedTargetSpec(
        val agentId: String,
        val isHostedVirtual: Boolean,
        val explicitVirtualFlag: Boolean?,
    )

    sealed interface TargetResolution {
        data class Valid(val spec: ResolvedTargetSpec) : TargetResolution
        data class Conflict(val reasonCode: String, val message: String) : TargetResolution
    }

    private val READ_ONLY_INTENT_PATTERNS = listOf(
        Regex("""(不要|别|勿|请勿|切勿|不能|不可).{0,6}(修改|更改|改动|改变|保存|提交|发送|删除|开关|切换|设置)"""),
        Regex("""(只查看|只看|仅查看|仅读取|只读|查询一下|看看.{0,8}怎么|查一下)"""),
        Regex("""(?i)\b(read[- ]?only|do not (modify|change|edit|save|submit|send|toggle))\b"""),
        // Localized quick instructions must tighten the same policy as typed text.
        Regex("""(?i)\b(solo lectura|hanya baca|baca sahaja|apenas leitura|somente leitura|읽기 전용)\b"""),
    )

    private val SENSITIVE_FIELD_HINTS = listOf(
        "支付", "付款", "确认付款", "立即支付", "转账", "密码", "验证码", "刷脸", "指纹验证",
        "pay now", "confirm payment", "password", "passcode", "verification code", "otp", "captcha",
    )

    private val MUTATING_ACTIONS = setOf(
        "Type", "SetNodeText", "LongClickNode", "Long Press",
    )

    fun parseOptionalBoolean(raw: String?): Result<Boolean?> {
        if (raw == null) return Result.success(null)
        val normalized = raw.trim().lowercase(Locale.US)
        if (normalized.isEmpty()) return Result.success(null)
        return when (normalized) {
            "true", "1", "yes" -> Result.success(true)
            "false", "0", "no" -> Result.success(false)
            else -> Result.failure(
                IllegalArgumentException("TARGET_CONFLICT: virtual_screen 仅支持布尔值 true/false，收到: $raw"),
            )
        }
    }

    /**
     * 宿主侧二次参数冲突校验（与 NativeScreenControlPlugin 保持完全一致）：
     * - 显式 default + virtual_screen=true -> TARGET_CONFLICT
     * - 显式非 default + virtual_screen=false -> TARGET_CONFLICT
     * - 显式空白 agent_id -> TARGET_CONFLICT
     */
    fun resolveTargetSpec(
        requestedAgentId: String?,
        rawVirtualScreen: String?,
    ): TargetResolution {
        val virtualFlag = parseOptionalBoolean(rawVirtualScreen).getOrElse { err ->
            return TargetResolution.Conflict("TARGET_CONFLICT", err.message ?: "Invalid virtual_screen flag")
        }

        if (requestedAgentId != null && requestedAgentId.trim().isEmpty()) {
            return TargetResolution.Conflict(
                reasonCode = "TARGET_CONFLICT",
                message = "TARGET_CONFLICT: agent_id 不能为空白字符串，如需主屏请省略或传入 \"default\"。",
            )
        }

        val trimmedId = requestedAgentId?.trim()
        if (trimmedId == "default" && virtualFlag == true) {
            return TargetResolution.Conflict(
                reasonCode = "TARGET_CONFLICT",
                message = "TARGET_CONFLICT: 不能同时指定 agent_id=\"default\"（主屏）与 virtual_screen=true（虚拟屏）。",
            )
        }
        if (trimmedId != null && trimmedId != "default" && virtualFlag == false) {
            return TargetResolution.Conflict(
                reasonCode = "TARGET_CONFLICT",
                message = "TARGET_CONFLICT: 不能同时指定自定义虚拟屏 agent_id=\"$trimmedId\" 与 virtual_screen=false。",
            )
        }

        val resolvedId = when {
            trimmedId != null -> trimmedId
            virtualFlag == true -> "virtual_default"
            else -> "default"
        }
        return TargetResolution.Valid(
            ResolvedTargetSpec(
                agentId = resolvedId,
                isHostedVirtual = resolvedId != "default",
                explicitVirtualFlag = virtualFlag,
            ),
        )
    }

    fun isReadOnlyIntent(intent: String): Boolean {
        val text = intent.trim()
        if (text.isEmpty()) return false
        return READ_ONLY_INTENT_PATTERNS.any { it.containsMatchIn(text) }
    }

    /**
     * 基于初始目标与有序用户补充修订计算当前生效的只读约束：
     * - 初始任务为只读，或后续任意修订明确要求“先不要修改/只查看”，立即收紧为只读模式；
     * - 若最新修订明确解除只读限制且不包含禁止修改语义，仅在初始目标本身非只读时允许恢复写入。
     */
    fun resolveEffectiveReadOnly(baseGoal: String, revisions: List<String>): Boolean {
        val baseReadOnly = isReadOnlyIntent(baseGoal)
        if (revisions.isEmpty()) return baseReadOnly
        var readOnly = baseReadOnly
        for (rev in revisions) {
            if (isReadOnlyIntent(rev)) {
                readOnly = true
            }
        }
        return readOnly
    }

    /**
     * 检查单步动作是否违反只读约束或命中敏感高风险控件。
     * 返回 null 表示放行；否则返回必须停止/转交用户的明确原因。
     */
    fun evaluateActionRisk(
        action: TypedUiAction,
        isReadOnlyTask: Boolean,
        targetNodeDescription: String? = null,
    ): Pair<String, String>? {
        if (isReadOnlyTask) {
            if (action.actionName in MUTATING_ACTIONS) {
                return "READ_ONLY_BLOCKED" to "当前任务为只读查看模式，已拦截写入或修改类动作（${action.actionName}）。"
            }
            val descLower = targetNodeDescription.orEmpty().lowercase(Locale.US)
            val isClickOrTap = action is TypedUiAction.ClickNode || action is TypedUiAction.Tap
            if (isClickOrTap &&
                (descLower.contains("switch") || descLower.contains("checkbox") ||
                    descLower.contains("checkable=true") || descLower.contains("删除") || descLower.contains("清空"))
            ) {
                return "READ_ONLY_SWITCH_BLOCKED" to "当前任务禁止修改设置，已拦截对开关或修改控件的点击。"
            }
        }

        val descLower = targetNodeDescription.orEmpty().lowercase(Locale.US)
        if (descLower.isNotEmpty() && action !is TypedUiAction.Wait && action !is TypedUiAction.TakeOver) {
            if (descLower.contains("[password]") || descLower.contains("password=true")) {
                return "SENSITIVE_PASSWORD_NODE" to "检测到密码输入区域，请由你亲自在设备上完成操作。"
            }
            val isInteractiveClick = action is TypedUiAction.ClickNode ||
                action is TypedUiAction.LongClickNode ||
                action is TypedUiAction.Tap ||
                action is TypedUiAction.LongPress
            if (isInteractiveClick &&
                SENSITIVE_FIELD_HINTS.any { hint -> descLower.contains(hint) }
            ) {
                return "SENSITIVE_CONFIRMATION_REQUIRED" to "检测到敏感确认或支付/安全操作，请由你亲自确认。"
            }
        }

        return null
    }

    /**
     * 宿主预览内容矩形 P -> 远端显示 D 的精确坐标变换（端点 W-1 / H-1 约定）。
     * 落在 contentRect 之外（窗口栏、圆角留白或黑边）的点直接拒绝并返回 null，绝不夹逼到边缘。
     */
    fun mapPreviewPointToDisplay(
        previewX: Float,
        previewY: Float,
        contentLeft: Float,
        contentTop: Float,
        contentWidth: Float,
        contentHeight: Float,
        displayWidth: Int,
        displayHeight: Int,
    ): Pair<Float, Float>? {
        if (contentWidth <= 0f || contentHeight <= 0f || displayWidth <= 1 || displayHeight <= 1) return null
        if (!previewX.isFinite() || !previewY.isFinite()) return null
        val localX = previewX - contentLeft
        val localY = previewY - contentTop
        if (localX < 0f || localX > contentWidth || localY < 0f || localY > contentHeight) {
            return null
        }
        val normX = (localX / contentWidth).coerceIn(0f, 1f)
        val normY = (localY / contentHeight).coerceIn(0f, 1f)
        val dx = (normX * (displayWidth - 1)).coerceIn(0f, (displayWidth - 1).toFloat())
        val dy = (normY * (displayHeight - 1)).coerceIn(0f, (displayHeight - 1).toFloat())
        return dx to dy
    }

    /**
     * 远端显示 D -> 宿主预览内容矩形 P 的严格可逆变换（与 [mapPreviewPointToDisplay] 共享 W-1 / H-1 端点约定）。
     */
    fun mapDisplayPointToPreview(
        displayX: Float,
        displayY: Float,
        contentLeft: Float,
        contentTop: Float,
        contentWidth: Float,
        contentHeight: Float,
        displayWidth: Int,
        displayHeight: Int,
    ): Pair<Float, Float>? {
        if (contentWidth <= 0f || contentHeight <= 0f || displayWidth <= 1 || displayHeight <= 1) return null
        if (!displayX.isFinite() || !displayY.isFinite()) return null
        val normX = (displayX / (displayWidth - 1).toFloat()).coerceIn(0f, 1f)
        val normY = (displayY / (displayHeight - 1).toFloat()).coerceIn(0f, 1f)
        val px = contentLeft + normX * contentWidth
        val py = contentTop + normY * contentHeight
        return px to py
    }
}
