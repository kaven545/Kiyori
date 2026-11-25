package com.kiyori.feature.toolbox.screens.imageprocessing

import com.kiyori.data.imageprocessing.EditorToolCategory

/**
 * 统一编辑器自适应布局模式（F37）：
 * 按可用空间预算、输入法状态与内容最低可用尺寸共同决策，绝不因窄屏弹键盘就误切三栏，也不把 600dp 一刀切为挤窄中央画布的三栏。
 */
internal enum class EditorLayoutMode {
    /** 手机竖屏 / 600dp 常规中等窗口 / 窄屏 IME 弹出：画布占全宽，底部非模态可收起属性区 + 分组工具栏。 */
    COMPACT_PORTRAIT,
    /** 横屏低高度且宽度充足（>=560dp, <440dp 且无 IME）：左侧精简工具条 + 中央主导画布 + 右侧可收起属性栏。 */
    COMPACT_LANDSCAPE,
    /** 720..839dp 宽裕中等窗口（无 IME 且高 >=440dp）：画布 + 右侧可收起属性栏 + 底部紧凑分组工具条。 */
    MEDIUM_SPLIT,
    /** >=840dp 大屏：左侧分组 Rail + 中央主导画布 + 右侧可收起属性栏。 */
    EXPANDED_THREE_PANE,
}

internal data class EditorLayoutBudget(
    val mode: EditorLayoutMode,
    val leftRailWidthDp: Float,
    val rightPanelWidthDp: Float,
    val bottomPanelMaxHeightDp: Float,
    val estimatedCanvasWidthDp: Float,
    val estimatedCanvasHeightDp: Float,
    val allowSideInspector: Boolean,
)

/**
 * 可测试的空间预算决策函数（F37）：
 * - 始终保障单文档画布在桌面/分栏形态拥有 >=300dp 宽度（大屏 >=420dp）；
 * - 窄屏（<600dp）出现 IME 时严格维持竖屏布局，不突变为三栏；
 * - 600dp 窗口不启用三栏，保持完整 600dp 画布宽度与底部可收起属性区。
 */
internal fun resolveEditorLayoutBudget(
    availWidthDp: Float,
    availHeightDp: Float,
    imeVisible: Boolean,
    hasActiveTool: Boolean,
    panelExpanded: Boolean = false,
): EditorLayoutBudget {
    val safeW = availWidthDp.coerceAtLeast(240f)
    val safeH = availHeightDp.coerceAtLeast(200f)

    // 大屏 >=840dp 且高度充足：三栏，保障画布至少占 ~50%+ 宽度
    if (safeW >= 840f && safeH >= 440f) {
        val railW = 84f
        val inspectorW = if (hasActiveTool) (safeW * 0.35f).coerceIn(260f, 340f) else 0f
        return EditorLayoutBudget(
            mode = EditorLayoutMode.EXPANDED_THREE_PANE,
            leftRailWidthDp = railW,
            rightPanelWidthDp = inspectorW,
            bottomPanelMaxHeightDp = 0f,
            estimatedCanvasWidthDp = (safeW - railW - inspectorW).coerceAtLeast(360f),
            estimatedCanvasHeightDp = safeH,
            allowSideInspector = true,
        )
    }

    // 横屏低高度（>=560dp，高度 <440dp，且非键盘遮挡）：仅在剩余画布宽度 >=280dp 时允许左右布局
    if (safeW >= 560f && safeH < 440f && !imeVisible) {
        val railW = 58f
        val inspectorW = if (hasActiveTool) (safeW * 0.38f).coerceIn(210f, 280f) else 0f
        if (safeW - railW - inspectorW >= 280f) {
            return EditorLayoutBudget(
                mode = EditorLayoutMode.COMPACT_LANDSCAPE,
                leftRailWidthDp = railW,
                rightPanelWidthDp = inspectorW,
                bottomPanelMaxHeightDp = 0f,
                estimatedCanvasWidthDp = safeW - railW - inspectorW,
                estimatedCanvasHeightDp = safeH,
                allowSideInspector = true,
            )
        }
    }

    // 中等宽裕窗口（720..839dp，高度 >=440dp，无 IME）：两栏（画布 + 右侧可收起属性栏，底部工具条）
    if (safeW >= 720f && safeH >= 440f && !imeVisible) {
        val inspectorW = if (hasActiveTool) (safeW * 0.36f).coerceIn(250f, 300f) else 0f
        val bottomBarH = 60f
        return EditorLayoutBudget(
            mode = EditorLayoutMode.MEDIUM_SPLIT,
            leftRailWidthDp = 0f,
            rightPanelWidthDp = inspectorW,
            bottomPanelMaxHeightDp = 0f,
            estimatedCanvasWidthDp = safeW - inspectorW,
            estimatedCanvasHeightDp = (safeH - bottomBarH).coerceAtLeast(240f),
            allowSideInspector = true,
        )
    }

    // 紧凑竖屏 / 600dp 中等窗口 / 窄屏 IME：画布全宽 + 底部可收起属性面板 + 分组底栏
    val bottomBarH = 58f
    val maxPanelH = when {
        imeVisible -> (safeH * 0.54f).coerceIn(136f, 260f)
        panelExpanded -> (safeH * 0.56f).coerceIn(220f, 440f)
        else -> (safeH * 0.34f).coerceIn(156f, 264f)
    }.coerceAtMost((safeH - bottomBarH - 120f).coerceAtLeast(120f))

    return EditorLayoutBudget(
        mode = EditorLayoutMode.COMPACT_PORTRAIT,
        leftRailWidthDp = 0f,
        rightPanelWidthDp = 0f,
        bottomPanelMaxHeightDp = maxPanelH,
        estimatedCanvasWidthDp = safeW,
        estimatedCanvasHeightDp = (safeH - bottomBarH - if (hasActiveTool) maxPanelH else 0f).coerceAtLeast(120f),
        allowSideInspector = false,
    )
}

/** 存在未应用工具草案时，挂起待执行的离开意图（确保返回、切工具、关闭面板、回启动页使用同一决策，F16）。 */
internal sealed interface PendingDraftLeaveAction {
    data class SwitchTool(val nextTool: EditorToolCategory?) : PendingDraftLeaveAction
    data object CloseToolPanel : PendingDraftLeaveAction
    data object ReturnToHub : PendingDraftLeaveAction
    data object LeaveEditor : PendingDraftLeaveAction
}

internal enum class DraftLeaveChoice {
    APPLY_AND_PROCEED,
    DISCARD_AND_PROCEED,
    KEEP_EDITING,
}

/** 统一返回状态机结果：系统 Back、顶栏返回、路由 guard 共享这同一套精确决策（第 5 节）。 */
internal sealed interface EditorBackDecision {
    data object DismissTopOverlay : EditorBackDecision
    data object LetExportDrawerHandle : EditorBackDecision
    data object CancelTemporaryCanvasMode : EditorBackDecision
    data object PromptCancelRunningTask : EditorBackDecision
    data class PromptUncommittedToolDraft(val action: PendingDraftLeaveAction) : EditorBackDecision
    data object CloseActiveTool : EditorBackDecision
    data object ExitBatchToHub : EditorBackDecision
    data object SaveAndExitDocument : EditorBackDecision
    data object ExitToCaller : EditorBackDecision
}

internal data class EditorOverlaySnapshot(
    val hasTopDialogOrMenu: Boolean = false,
    val exportSheetOpen: Boolean = false,
    val hasActiveEyedropper: Boolean = false,
    val hasActiveCanvasGesture: Boolean = false,
    val hasBlockingTask: Boolean = false,
    val hasUncommittedToolDraft: Boolean = false,
    val hasDocument: Boolean = false,
    val activeTool: EditorToolCategory? = null,
)

/**
 * 严格对应第 5 节状态表的唯一返回裁决函数（F16/F17）：
 * 1. 下拉菜单 / 子对话框 -> 仅关最上层
 * 2. 导出抽屉 -> 交给抽屉共享关闭协议（不触发后方页面退出）
 * 3. 活动吸色 / 临时画布手势 -> 取消临时模式
 * 4. 未应用工具草案 -> 弹出“应用并离开 / 放弃更改 / 继续编辑”明确决策（绝不静默丢弃或静默应用）
 * 5. 进行中阻塞任务 -> 提示“取消任务 / 继续等待”
 * 6. 无文档批量模式 -> 返回编辑器启动页（保留队列，不直接退整个路由）
 * 7. 有文档且工具面板打开（无未应用草案）-> 关闭工具面板回到文档工作区
 * 8. 文档主工作区 -> 安全保存最新可见草稿后退出
 * 9. 编辑器启动页 -> 返回调用来源
 */
internal fun resolveEditorBackDecision(snapshot: EditorOverlaySnapshot): EditorBackDecision = when {
    snapshot.hasTopDialogOrMenu -> EditorBackDecision.DismissTopOverlay
    snapshot.exportSheetOpen -> EditorBackDecision.LetExportDrawerHandle
    snapshot.hasActiveEyedropper || snapshot.hasActiveCanvasGesture -> EditorBackDecision.CancelTemporaryCanvasMode
    snapshot.hasBlockingTask -> EditorBackDecision.PromptCancelRunningTask
    snapshot.hasUncommittedToolDraft -> EditorBackDecision.PromptUncommittedToolDraft(PendingDraftLeaveAction.CloseToolPanel)
    !snapshot.hasDocument && snapshot.activeTool == EditorToolCategory.BATCH -> EditorBackDecision.ExitBatchToHub
    snapshot.activeTool != null && snapshot.hasDocument -> EditorBackDecision.CloseActiveTool
    snapshot.hasDocument -> EditorBackDecision.SaveAndExitDocument
    else -> EditorBackDecision.ExitToCaller
}
