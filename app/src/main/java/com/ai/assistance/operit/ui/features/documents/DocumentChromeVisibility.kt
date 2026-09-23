package com.ai.assistance.operit.ui.features.documents

/**
 * 沉浸式顶底栏的显隐规则。
 *
 * 文本族走 NestedScrollConnection，办公画布走 detectTransformGestures 的 pan.y，
 * 两条来源喂同一个纯状态机，阈值与方向判定只有一份；否则同一个手势在不同格式下表现会不一致。
 */
internal data class DocumentChromeState(
    val visible: Boolean = true,
    /** 同方向累计位移。方向反转即清零，避免来回小幅抖动累加成一次误触发。 */
    val accumulated: Float = 0f,
)

/** 输入法、查找栏、抽屉与进行中的操作强制常显；小说回看仍由单击控制展开。 */
internal data class DocumentChromeLocks(
    val keyboard: Boolean = false,
    val drawer: Boolean = false,
    val find: Boolean = false,
    val busy: Boolean = false,
) {
    val locked: Boolean get() = keyboard || drawer || find || busy
}

internal fun DocumentChromeState.resolve(locks: DocumentChromeLocks): Boolean = locks.locked || visible

/**
 * @param delta 与 Compose 一致的符号：正值表示内容向下移动（用户回看前文），负值表示看后文。
 * @param atTop 已经在正文顶端。普通文档在此展开；小说保持当前显隐并清零累计。
 */
internal fun documentChromeAfterScroll(state: DocumentChromeState, delta: Float, atTop: Boolean, threshold: Float,
    revealOnReverse: Boolean = true): DocumentChromeState {
    require(threshold > 0f && threshold.isFinite()) { "chrome 显隐阈值必须为正" }
    if (!delta.isFinite()) return state
    if (delta == 0f) return state
    if (atTop) return if (revealOnReverse) DocumentChromeState(visible = true, accumulated = 0f)
        else state.copy(accumulated = 0f)
    val sameDirection = state.accumulated != 0f && (state.accumulated > 0f) == (delta > 0f)
    val accumulated = if (sameDirection) state.accumulated + delta else delta
    return when {
        accumulated <= -threshold -> DocumentChromeState(visible = false, accumulated = 0f)
        accumulated >= threshold -> DocumentChromeState(visible = if (revealOnReverse) true else state.visible, accumulated = 0f)
        else -> state.copy(accumulated = accumulated)
    }
}

/**
 * 单击切换只在预览与阅读态成立。编辑态的单击是定位光标，办公选区态的单击是设置选区端点；
 * 让它们同时唤起 chrome 会导致用户每定位一次就闪一次栏。
 */
internal fun documentChromeAfterTap(state: DocumentChromeState, togglesChrome: Boolean): DocumentChromeState =
    if (togglesChrome) DocumentChromeState(visible = !state.visible, accumulated = 0f) else state

internal fun documentChromeTogglesOnTap(mode: DocumentViewerMode, selectingText: Boolean): Boolean =
    mode != DocumentViewerMode.EDIT && !selectingText
