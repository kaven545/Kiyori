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

    // 紧凑竖屏 / 600dp 中等窗口 / 窄屏 IME：画布全宽 + 浏览器同款三态可拖拽底部抽屉 + 分组底栏
    // 抽屉覆盖在工作区上方，不把主画布压扁；保留 bottomPanelMaxHeightDp 作为抽屉初始半展开参考高度。
    val bottomBarH = 60f
    val drawerPartialFraction = if (panelExpanded) 0.85f else 0.54f
    val maxPanelH = (safeH * drawerPartialFraction).coerceIn(220f, (safeH - 80f).coerceAtLeast(220f))

    return EditorLayoutBudget(
        mode = EditorLayoutMode.COMPACT_PORTRAIT,
        leftRailWidthDp = 0f,
        rightPanelWidthDp = 0f,
        bottomPanelMaxHeightDp = maxPanelH,
        estimatedCanvasWidthDp = safeW,
        estimatedCanvasHeightDp = (safeH - bottomBarH).coerceAtLeast(200f),
        allowSideInspector = false,
    )
}

/**
 * 需要在主画布上直接手指交互的工具（裁剪框/四角透视、涂鸦笔刷、马赛克/虚化涂抹）：
 * 收起底部抽屉后仍保留工具模式，用户可在无遮挡全幅画布上操作，再一键重开参数抽屉或点击应用/完成。
 */
internal fun EditorToolCategory.isDirectCanvasTool(): Boolean = when (this) {
    EditorToolCategory.CROP,
    EditorToolCategory.DRAW,
    EditorToolCategory.MOSAIC,
    -> true
    else -> false
}

/**
 * 浏览器同款三态底部抽屉的按工具自适应半展开高度比例：
 * - 实时调色/滤镜/曲线/虚化/裁剪/涂鸦/马赛克/水印：0.50f，上半屏完整保留原色实时画布预览；
 * - 图层/拼图/尺寸/AI 超分/批量：0.62f，列表与表单控件更舒展，且均可直接上拉至全屏展开。
 */
internal fun resolveEditorToolDrawerPartialFraction(tool: EditorToolCategory): Float = when (tool) {
    EditorToolCategory.LAYERS,
    EditorToolCategory.COLLAGE,
    EditorToolCategory.RESIZE,
    EditorToolCategory.UPSCALE,
    EditorToolCategory.BATCH,
    -> 0.62f
    else -> 0.50f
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
    data object CloseToolDrawer : EditorBackDecision
    data object CloseActiveTool : EditorBackDecision
    data object ExitBatchToHub : EditorBackDecision
    /**
     * 文档存在未保存修改时由 UI 弹出“是否保存”确认对话框：
     * - [returnToHub] == true（从工具箱进入图片编辑首页选图）：保存或不保存后均返回图片编辑首页（而非退出到工具箱首页）；
     * - [returnToHub] == false（外部图库/系统 ACTION_EDIT 独立入口）：保存或不保存后返回外部调用方。
     */
    data class ConfirmLeaveDocument(val returnToHub: Boolean) : EditorBackDecision
    /**
     * 文档处于编辑态但自打开/上次保存或导出以来没有任何修改，直接退出而不弹出保存确认弹窗。
     */
    data class LeaveDocumentDirectly(val returnToHub: Boolean) : EditorBackDecision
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
    val hasDocumentModifications: Boolean = true,
    val activeTool: EditorToolCategory? = null,
    val toolDrawerOpen: Boolean = false,
    val isExternalEntry: Boolean = false,
)

/**
 * 统一返回裁决函数（系统返回手势、顶栏左上角返回键、路由 guard 共享）：
 * 1. 下拉菜单 / 子对话框 -> 仅关最上层
 * 2. 导出抽屉 -> 交给抽屉共享关闭协议
 * 3. 活动吸色 / 临时画布手势 -> 取消临时模式
 * 4. 进行中阻塞任务 -> 提示“取消任务 / 继续等待”
 * 5. 未应用工具草案 -> 弹出“应用并继续 / 放弃更改 / 继续编辑”明确决策
 * 6. 无文档批量模式 -> 返回图片编辑首页（保留队列）
 * 7. 有文档且工具抽屉处于展开状态 -> 先平滑收起抽屉（直接画布工具继续留作画布操作）
 * 8. 有文档且仍处于活动工具模式（无未应用草案）-> 退出当前工具回到文档画布
 * 9. 文档主工作区：无任何修改直接退出；存在修改时弹出“是否保存”确认弹窗
 * 10. 图片编辑首页 -> 返回工具箱首页 / 调用来源
 */
internal fun resolveEditorBackDecision(snapshot: EditorOverlaySnapshot): EditorBackDecision = when {
    snapshot.hasTopDialogOrMenu -> EditorBackDecision.DismissTopOverlay
    snapshot.exportSheetOpen -> EditorBackDecision.LetExportDrawerHandle
    snapshot.hasActiveEyedropper || snapshot.hasActiveCanvasGesture -> EditorBackDecision.CancelTemporaryCanvasMode
    snapshot.hasBlockingTask -> EditorBackDecision.PromptCancelRunningTask
    snapshot.hasUncommittedToolDraft -> EditorBackDecision.PromptUncommittedToolDraft(PendingDraftLeaveAction.CloseToolPanel)
    !snapshot.hasDocument && snapshot.activeTool == EditorToolCategory.BATCH -> EditorBackDecision.ExitBatchToHub
    snapshot.hasDocument && snapshot.toolDrawerOpen -> EditorBackDecision.CloseToolDrawer
    snapshot.activeTool != null && snapshot.hasDocument -> EditorBackDecision.CloseActiveTool
    snapshot.hasDocument && !snapshot.hasDocumentModifications ->
        EditorBackDecision.LeaveDocumentDirectly(returnToHub = !snapshot.isExternalEntry)
    snapshot.hasDocument -> EditorBackDecision.ConfirmLeaveDocument(returnToHub = !snapshot.isExternalEntry)
    else -> EditorBackDecision.ExitToCaller
}
