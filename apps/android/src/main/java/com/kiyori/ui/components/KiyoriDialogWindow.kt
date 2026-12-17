package com.kiyori.ui.components

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/** 仅用于自己绘制遮罩的 Dialog：清除系统 dim 与默认窗口淡入淡出动画，防止唤起与回退时页面闪烁。 */
@Composable
internal fun KiyoriDialogOwnsScrim() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        window?.let {
            it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            it.setDimAmount(0f)
            it.setWindowAnimations(0)
        }
    }
}
