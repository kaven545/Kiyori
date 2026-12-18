package com.kiyori.runtime.tools.agent.session

import com.kiyori.platform.accessibility.AccessibilityObservation
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * 唯一标识一次手机自动化所绑定的物理/虚拟显示目标。
 * 主屏固定 displayId == 0；托管虚拟屏强制要求 displayId > 0 且绑定服务代次与句柄。
 */
sealed interface ScreenTarget {
    val displayId: Int
    val isHosted: Boolean

    data object Primary : ScreenTarget {
        override val displayId: Int = 0
        override val isHosted: Boolean = false
    }

    data class Hosted(
        val sessionHandle: String,
        val serverEpoch: Long,
        override val displayId: Int,
    ) : ScreenTarget {
        init {
            require(sessionHandle.isNotBlank()) { "Hosted sessionHandle must not be blank" }
            require(displayId > 0) { "Hosted virtual displayId must be > 0, got $displayId" }
        }

        override val isHosted: Boolean = true
    }
}

enum class AutomationSource(val wireValue: String, val displayLabel: String) {
    CHAT("chat", "聊天助手"),
    WORKFLOW("workflow", "工作流"),
    UNKNOWN("unknown", "未知来源");

    companion object {
        fun fromCaller(callerChatId: String?, workflowId: String? = null): AutomationSource = when {
            !callerChatId.isNullOrBlank() -> CHAT
            !workflowId.isNullOrBlank() -> WORKFLOW
            else -> UNKNOWN
        }
    }
}

data class OwnerIdentity(
    val ownerKey: String,
    val source: AutomationSource,
    val callerChatId: String?,
    val callerTurnId: String?,
    val legacyAgentId: String,
)

data class BoundWindow(
    val target: ScreenTarget,
    val displayId: Int,
    val windowId: Int,
    val taskId: Int?,
    val userId: Int?,
    val packageName: String,
    val activityName: String?,
    val geometryRevision: Long,
    val windowRevision: Long,
    val contentRevision: Long,
) {
    fun matchesIdentity(other: BoundWindow): Boolean =
        target == other.target &&
            displayId == other.displayId &&
            packageName == other.packageName &&
            (windowId <= 0 || other.windowId <= 0 || windowId == other.windowId) &&
            (taskId == null || other.taskId == null || taskId == other.taskId) &&
            geometryRevision == other.geometryRevision
}

data class UiCapabilities(
    val targetVerified: Boolean = false,
    val inspectTree: Boolean = false,
    val nodeClick: Boolean = false,
    val nodeSetText: Boolean = false,
    val nodeScroll: Boolean = false,
    val captureStill: Boolean = false,
    val touch: Boolean = false,
    val multiTouch: Boolean = false,
    val keys: Boolean = false,
    val localIme: Boolean = false,
    val moveTask: Boolean = false,
    val preview: Boolean = false,
    val interactivePreview: Boolean = false,
    val degradationReasons: Map<String, String> = emptyMap(),
) {
    val supportsNodeActions: Boolean
        get() = inspectTree && (nodeClick || nodeSetText || nodeScroll)

    fun allowedActionNames(
        hasVisualFrame: Boolean,
        isHostedDisplay: Boolean,
        isReadOnlyTask: Boolean = false,
    ): Set<String> = buildSet {
        add("Launch")
        add("Wait")
        add("Take_over")
        add("finish")
        if (keys) {
            add("Back")
            // 虚拟屏默认不暴露可能作用于主屏全局的 Home 键，除非后端显式声明支持本地隔离。
            if (!isHostedDisplay) {
                add("Home")
            }
        }
        if (inspectTree) {
            if (nodeClick) {
                add("ClickNode")
                if (!isReadOnlyTask) add("LongClickNode")
            }
            if (nodeSetText && !isReadOnlyTask) {
                add("SetNodeText")
            }
            if (nodeScroll) {
                add("ScrollNode")
            }
        }
        if (touch && hasVisualFrame) {
            add("Tap")
            if (!isReadOnlyTask) add("Long Press")
            add("Swipe")
        }
        if (!isReadOnlyTask && (nodeSetText || localIme || !isHostedDisplay)) {
            add("Type")
        }
    }
}

data class ActionTicket(
    val runId: String,
    val ownerKey: String,
    val controlEpoch: Long,
    val requestId: String,
    val snapshotId: String,
    val boundWindow: BoundWindow?,
    val deadlineUptimeMs: Long,
    val observedAtUptimeMs: Long = 0L,
    val geometryRevision: Long = 1L,
    /** 仅透传服务端观察原样下发的派发页面键，禁止写入客户端重算的进度键。 */
    val sourcePageKey: String? = null,
    /** 仅用于前端波纹反馈与 Coordinator.currentPageKey 同域过滤（优先服务端键，缺失时退回客户端进度键）。 */
    val feedbackPageKey: String? = null,
)

enum class ReceiptStatus {
    ACCEPTED,
    EFFECT_OBSERVED,
    NO_EFFECT,
    REJECTED_BEFORE_SEND,
    REJECTED_BY_SYSTEM,
    OUTCOME_UNKNOWN,
    REVOKED,
}

data class ActionFeedbackGeometry(
    val id: Long,
    val isSwipe: Boolean,
    val isLongPress: Boolean,
    val x1: Int,
    val y1: Int,
    val x2: Int = x1,
    val y2: Int = y1,
    val displayWidth: Int,
    val displayHeight: Int,
    val runId: String = "",
    val requestId: String = "",
    val controlEpoch: Long = 0L,
    val sourcePageKey: String = "",
    val geometryRevision: Long = 1L,
    val createdAtUptimeMs: Long = 0L,
    val isNodeHighlight: Boolean = false,
    val boundsLeft: Int = 0,
    val boundsTop: Int = 0,
    val boundsRight: Int = 0,
    val boundsBottom: Int = 0,
)

data class ActionReceipt(
    val requestId: String,
    val status: ReceiptStatus,
    val dispatchedAtUptimeMs: Long? = null,
    val reasonCode: String? = null,
    val humanMessage: String,
    val refreshRequired: Boolean = false,
    val shouldFinish: Boolean = false,
    val effectSummary: String? = null,
    val feedbackGeometry: ActionFeedbackGeometry? = null,
    val targetKind: String = "",
    val boundDisplayId: Int? = null,
    val eventsSent: Int = 0,
    val firstFailureStage: String? = null,
    val emittedX: Int? = null,
    val emittedY: Int? = null,
    val executedOnAncestor: Boolean = false,
    val dispatchDurationMs: Long = 0L,
    val sourcePageKey: String? = null,
) {
    /** 系统已受理或已由新证据证实效果：可安全进入下一步观察（不单独证明业务已生效）。 */
    val isAcceptedForNextObserve: Boolean
        get() = status == ReceiptStatus.ACCEPTED || status == ReceiptStatus.EFFECT_OBSERVED

    /** 已有动作后的新证据确认达到本步预期效果。 */
    val isEffectConfirmed: Boolean
        get() = status == ReceiptStatus.EFFECT_OBSERVED

    /** 兼容既有接口语义：表示动作已被系统受理（或已确认效果），而非被拒绝/未知/撤销。 */
    val isSuccess: Boolean
        get() = isAcceptedForNextObserve
}

enum class LaunchVerificationStatus {
    READY,
    WRONG_TARGET,
    BLOCKED,
    TIMEOUT,
    ERROR,
}

data class LaunchVerificationResult(
    val status: LaunchVerificationStatus,
    val boundWindow: BoundWindow? = null,
    val resumedExisting: Boolean = false,
    val reasonCode: String? = null,
    val message: String,
) {
    val isReady: Boolean get() = status == LaunchVerificationStatus.READY
}

data class MoveTaskResult(
    val success: Boolean,
    val reasonCode: String? = null,
    val message: String,
    val targetDisplayId: Int = 0,
    val verifiedTaskId: Int? = null,
)

data class DrainResult(
    val revokedEpoch: Long,
    val hadInFlightAction: Boolean,
    val pointersCancelled: Boolean,
    val confirmed: Boolean = true,
)

enum class ClosePolicy {
    DETACH_PREVIEW_ONLY,
    KEEP_DISPLAY_IF_DRAFT,
    RELEASE_DISPLAY,
    FORCE_SHUTDOWN_ALL,
}

data class ReleaseResult(
    val cleanupState: CleanupState,
    val message: String,
)

enum class StopReason(val wireValue: String, val userMessage: String) {
    USER_STOPPED("user_stopped", "已停止，已经执行的操作不会撤销。"),
    USER_MOVED_TO_MAIN("moved_to_main", "已将应用移回主屏并交由你继续操作。"),
    USER_LEFT_CHAT("left_chat", "离开来源对话，已停止本次手机操作。"),
    TARGET_LOST("target_lost", "目标窗口已离开或虚拟屏已断开，已停止操作。"),
    PERMISSION_REVOKED("permission_revoked", "所需权限已变化或不可用，已停止操作。"),
    HOST_EXIT("host_exit", "应用退出，已停止并回收手机操作会话。"),
    BUDGET_EXHAUSTED("budget_exhausted", "已达到步数上限，仍未确认目标完成。"),
    COMPLETED("completed", "任务已结束。"),
}

// ── 五维正交状态机 ────────────────────────────────────────────────────────────

enum class TaskState(val displayLabel: String) {
    PREPARING("准备中"),
    OPENING("正在打开应用"),
    OBSERVING("正在观察页面"),
    PLANNING("正在规划下一步"),
    ACTING("正在执行操作"),
    VERIFYING("正在核验结果"),
    WAITING_USER("等待你确认"),
    STOPPING("正在停止"),
    ENDED("已结束"),
}

enum class ControlState(val displayLabel: String) {
    AI("AI 控制中"),
    REVOKING("正在暂停"),
    PAUSED("已暂停"),
    HUMAN("由你操作"),
    NONE("已释放"),
}

enum class DisplayState {
    NONE,
    CREATING,
    READY,
    LOST,
    RELEASING,
    RELEASED,
}

enum class PreviewState {
    NONE,
    INLINE,
    FLOATING,
    DOCKED,
    DETACHED,
    MASKED,
}

enum class OutcomeState(val wireValue: String, val displayLabel: String) {
    PENDING("pending", "进行中"),
    VERIFIED("verified", "已核验完成"),
    UNVERIFIED("unverified", "未确认完成"),
    CANCELLED("cancelled", "已停止"),
    FAILED("failed", "执行失败"),
}

enum class CleanupState(val wireValue: String) {
    NOT_NEEDED("not_needed"),
    PENDING("pending"),
    RELEASED("released"),
    FAILED("failed"),
}

data class AutomationStepSummary(
    val stepNumber: Int,
    val title: String,
    val action: String,
    val status: ReceiptStatus,
    val refreshRequired: Boolean,
    val message: String,
    val elapsedMs: Long,
    val timestampMs: Long = System.currentTimeMillis(),
    val reasonCode: String? = null,
    val failureStage: String? = null,
    val eventsSent: Int = 0,
)

data class AutomationSessionSnapshot(
    val runId: String,
    val stateRevision: Long,
    val controlEpoch: Long,
    val owner: OwnerIdentity,
    val intentSummary: String,
    val targetAppPackage: String?,
    val targetAppLabel: String?,
    val isHostedDisplay: Boolean,
    val displayId: Int?,
    val taskState: TaskState,
    val controlState: ControlState,
    val displayState: DisplayState,
    val previewState: PreviewState,
    val outcomeState: OutcomeState,
    val cleanupState: CleanupState,
    val capabilities: UiCapabilities,
    val executedSteps: Int,
    val maxSteps: Int,
    val currentStatusText: String,
    val lastVerifiedFact: String? = null,
    val reasonCode: String? = null,
    val waitingReason: String? = null,
    val supplementDraftOpen: Boolean = false,
    val resumeOnDraftCancel: Boolean = false,
    val lastSupplementNotice: String? = null,
    val activeFeedback: ActionFeedbackGeometry? = null,
    val currentPageKey: String = "",
    val currentGeometryRevision: Long = 1L,
    val executedActionCount: Int = 0,
    val observationChannel: String? = null,
    val confirmedKeys: String? = null,
    val steps: List<AutomationStepSummary> = emptyList(),
    val startedAtUptimeMs: Long = 0L,
    val finishedAtMs: Long? = null,
) {
    val isActive: Boolean
        get() = taskState != TaskState.ENDED && outcomeState == OutcomeState.PENDING
}

data class AutomationSummary(
    val runId: String,
    val status: String,
    val screen: String,
    val effect: String,
    val lastVerifiedFact: String?,
    val reasonCode: String?,
    val nextAction: String?,
    val cleanup: String,
    val targetApp: String?,
    val stepsExecuted: Int,
    val maxSteps: Int,
    val roundsUsed: Int = stepsExecuted,
    val confirmedKeys: String? = null,
    val channel: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("runId", runId)
        put("status", status)
        put("screen", screen)
        put("effect", effect)
        if (!lastVerifiedFact.isNullOrBlank()) put("lastVerifiedFact", lastVerifiedFact)
        if (!reasonCode.isNullOrBlank()) put("reasonCode", reasonCode)
        if (!nextAction.isNullOrBlank()) put("nextAction", nextAction)
        put("cleanup", cleanup)
        if (!targetApp.isNullOrBlank()) put("targetApp", targetApp)
        put("stepsExecuted", stepsExecuted)
        put("roundsUsed", roundsUsed)
        if (confirmedKeys != null) put("confirmedKeys", confirmedKeys)
        if (channel != null) put("channel", channel)
        put("maxSteps", maxSteps)
    }

    fun toCompactPromptText(intentSummary: String, conclusion: String): String = buildString {
        appendLine("手机自动化执行结果：")
        appendLine("任务：$intentSummary")
        appendLine("屏幕：$screen · 步数：$roundsUsed/$maxSteps · 已执行动作：$stepsExecuted · 状态：$status")
        if (channel != null) appendLine("观察通道：$channel")
        if (confirmedKeys != null) appendLine("已确认按键：$confirmedKeys")
        if (!targetApp.isNullOrBlank()) appendLine("目标应用：$targetApp")
        appendLine("结论：$conclusion")
        if (!lastVerifiedFact.isNullOrBlank()) appendLine("可见依据：$lastVerifiedFact")
        if (!reasonCode.isNullOrBlank()) appendLine("原因码：$reasonCode")
        if (!nextAction.isNullOrBlank()) appendLine("建议下一步：$nextAction")
        appendLine("清理状态：$cleanup")
    }.trim()
}

// ── 观察与类型化动作契约 ──────────────────────────────────────────────────────

data class FrameCoordinateSpace(
    val displayWidth: Int,
    val displayHeight: Int,
    val cropLeft: Int = 0,
    val cropTop: Int = 0,
    val cropRight: Int = displayWidth,
    val cropBottom: Int = displayHeight,
    val frameWidth: Int = displayWidth,
    val frameHeight: Int = displayHeight,
    val rotation: Int = 0,
    val geometryRevision: Long = 1L,
) {
    val cropWidth: Int get() = (cropRight - cropLeft).coerceAtLeast(1)
    val cropHeight: Int get() = (cropBottom - cropTop).coerceAtLeast(1)

    /**
     * 规范化整数 [0..1000] 到目标屏 D 空间的单次精确变换：
     * (0,0) -> (cropLeft, cropTop)，(1000,1000) -> (cropRight - 1, cropBottom - 1)。
     */
    fun mapNormalizedToDisplay(u: Int, v: Int): Pair<Int, Int>? {
        if (u !in 0..1000 || v !in 0..1000) return null
        if (displayWidth <= 0 || displayHeight <= 0) return null
        val x = (cropLeft + ((u.toLong() * (cropWidth - 1) + 500L) / 1000L).toInt())
            .coerceIn(0, displayWidth - 1)
        val y = (cropTop + ((v.toLong() * (cropHeight - 1) + 500L) / 1000L).toInt())
            .coerceIn(0, displayHeight - 1)
        return x to y
    }
}

data class ObservationRequest(
    val includeScreenshot: Boolean = true,
    val includeTree: Boolean = true,
    val waitForSettling: Boolean = true,
    val expectedGeometryRevision: Long? = null,
)

data class ObservationBundle(
    val snapshotId: String,
    val target: ScreenTarget,
    val boundWindow: BoundWindow?,
    val coordinateSpace: FrameCoordinateSpace,
    val imageLink: String?,
    val accessibilityObservation: AccessibilityObservation?,
    val nodeSummary: String?,
    val capturedAtUptimeMs: Long,
    val truncatedNodeCount: Int = 0,
    val isSensitiveOrSecure: Boolean = false,
    val diagnostic: String = "",
    val pageKey: String = "",
    val evidenceQuality: String = "LIVE",
    val screenshotCapturedAtUptimeMs: Long = capturedAtUptimeMs,
    val treeCapturedAtUptimeMs: Long = capturedAtUptimeMs,
    val treeFrameSkewMs: Long = 0L,
    val windowFromCache: Boolean = false,
    val boundsSettled: Boolean = true,
    /** 纯像素感知内容指纹（由下采样亮度网格计算，独立于随机图片 UUID），用于无语义树页面防循环与真实视觉变化判定。 */
    val frameContentDigest: String = "",
) {
    val hasVisualFrame: Boolean
        get() = !imageLink.isNullOrBlank() &&
            coordinateSpace.displayWidth > 0 &&
            coordinateSpace.displayHeight > 0

    val hasNodeTree: Boolean
        get() = accessibilityObservation != null || !nodeSummary.isNullOrBlank()

    val reliableTree: Boolean
        get() = hasNodeTree && evidenceQuality == "LIVE" && !windowFromCache && boundsSettled &&
            !isSensitiveOrSecure && truncatedNodeCount == 0

    val observationChannel: String
        get() {
            val scope = when {
                target == ScreenTarget.Primary -> "PRIMARY"
                evidenceQuality == "COMPAT_VISUAL" -> "COMPAT"
                else -> "HOSTED"
            }
            val evidence = when {
                isSensitiveOrSecure || !hasNodeTree && !hasVisualFrame -> "UNAVAILABLE"
                reliableTree && hasVisualFrame -> "SEMANTIC"
                reliableTree -> "TREE"
                hasNodeTree -> "PARTIAL"
                else -> "VISUAL"
            }
            return "${scope}_$evidence"
        }
}

enum class TextEditMode(val wireValue: String) {
    REPLACE("replace"),
    INSERT("insert"),
    CLEAR("clear"),
}

sealed interface TypedUiAction {
    val actionName: String

    data class Launch(val app: String, val launchMode: String) : TypedUiAction {
        override val actionName: String = "Launch"
    }

    data class ClickNode(val nodeId: String) : TypedUiAction {
        override val actionName: String = "ClickNode"
    }

    data class LongClickNode(val nodeId: String) : TypedUiAction {
        override val actionName: String = "LongClickNode"
    }

    data class SetNodeText(
        val nodeId: String,
        val text: String,
        val mode: TextEditMode = TextEditMode.REPLACE,
    ) : TypedUiAction {
        override val actionName: String = "SetNodeText"
    }

    data class ScrollNode(val nodeId: String, val forward: Boolean) : TypedUiAction {
        override val actionName: String = "ScrollNode"
    }

    data class Tap(val x: Int, val y: Int) : TypedUiAction {
        override val actionName: String = "Tap"
    }

    data class LongPress(val x: Int, val y: Int, val durationMs: Long = 800L) : TypedUiAction {
        override val actionName: String = "Long Press"
    }

    data class Swipe(
        val startX: Int,
        val startY: Int,
        val endX: Int,
        val endY: Int,
        val durationMs: Long = 320L,
    ) : TypedUiAction {
        override val actionName: String = "Swipe"
    }

    data class Type(val text: String, val mode: TextEditMode = TextEditMode.REPLACE) : TypedUiAction {
        override val actionName: String = "Type"
    }

    data object Back : TypedUiAction {
        override val actionName: String = "Back"
    }

    data object Home : TypedUiAction {
        override val actionName: String = "Home"
    }

    data class Wait(val durationMs: Long) : TypedUiAction {
        override val actionName: String = "Wait"
    }

    data class TakeOver(val reason: String) : TypedUiAction {
        override val actionName: String = "Take_over"
    }
}

/**
 * 单次运行绑定的执行会话接口。
 * 屏蔽底层无障碍服务与 Shower Binder 差异；严禁跨会话复用或静默切换目标屏幕。
 */
interface PhoneExecutionSession {
    val runId: String
    val owner: OwnerIdentity
    val target: ScreenTarget
    val capabilities: StateFlow<UiCapabilities>

    suspend fun verifyOrLaunchTarget(
        targetApp: String?,
        launchMode: com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode,
        timeoutMs: Long = 6_000L,
    ): LaunchVerificationResult

    suspend fun observe(request: ObservationRequest = ObservationRequest()): ObservationBundle

    suspend fun perform(ticket: ActionTicket, action: TypedUiAction): ActionReceipt

    /** 当动作返回 OUTCOME_UNKNOWN 时，对同会话按原 requestId 执行有界只读回执查询。 */
    suspend fun queryReceipt(requestId: String): ActionReceipt? = null

    suspend fun isWindowContinuous(boundWindow: BoundWindow?): Boolean

    suspend fun revoke(controlEpoch: Long, reason: StopReason): DrainResult

    suspend fun moveTaskToMain(boundWindow: BoundWindow?): MoveTaskResult

    suspend fun release(policy: ClosePolicy): ReleaseResult
}
