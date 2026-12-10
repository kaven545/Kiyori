package com.webtoapp.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 取消上游自定义左边缘侧滑的向内缩放（`scaleX/scaleY`）与双动画冲突：
 * 所有系统手势返回、物理返回键与顶栏返回按钮均统一经由 Compose `NavHost` 的水平滑动退场完成，
 * 保证全应用逐级回退动画完全一致且不出现向内收起或双弹栈白屏。
 */
@Composable
fun WtaSwipeBackContainer(
    onBack: () -> Unit,
    enabled: Boolean = true,
    edgeWidthDp: Int = 24,
    dismissThresholdFraction: Float = 0.35f,
    velocityThreshold: Float = 1200f,
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        content()
    }
}

/** 保留供单元测试引用的边界判定函数签名。 */
internal fun swipeBackClaimsDown(downX: Float, edgeWidthPx: Float, dismissed: Boolean): Boolean =
    !dismissed && downX <= edgeWidthPx
