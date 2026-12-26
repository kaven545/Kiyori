package com.kiyori.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.kiyori.design.theme.KiyoriLiquidGlassConfig
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass

/**
 * 仅用于自己绘制遮罩的 Dialog：
 * - 清除系统 dim 与默认窗口淡入淡出动画，防止唤起与回退时页面闪烁；
 * - Android 12+ 且启用实时液态玻璃时，可选开启克制的窗口背景模糊柔化暗幕。
 */
@Composable
internal fun KiyoriDialogOwnsScrim(
    enableBlurBehind: Boolean = false,
) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val appearance = LocalKiyoriResolvedAppearance.current
    val glassConfig = appearance?.config?.liquidGlass ?: KiyoriLiquidGlassConfig()
    val shouldBlur = enableBlurBehind && rememberShouldRenderRealtimeLiquidGlass(glassConfig)
    val blurRadiusPx = with(LocalDensity.current) { 10.dp.roundToPx() }
    SideEffect {
        window?.let { w ->
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0f)
            w.setWindowAnimations(0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    val attrs = w.attributes
                    if (shouldBlur) {
                        w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        if (attrs.blurBehindRadius != blurRadiusPx) {
                            attrs.blurBehindRadius = blurRadiusPx
                            w.attributes = attrs
                        }
                    } else if (attrs.blurBehindRadius != 0) {
                        w.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        attrs.blurBehindRadius = 0
                        w.attributes = attrs
                    }
                }
            }
        }
    }
}
