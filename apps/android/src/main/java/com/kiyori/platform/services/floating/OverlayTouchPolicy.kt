package com.kiyori.platform.services.floating

import android.content.Context
import android.hardware.input.InputManager
import android.os.Build
import android.view.WindowManager

/** 非交互指示层不能仅依靠透明Canvas穿透触摸；Android 12按窗口alpha判断遮挡。 */
internal fun nonBlockingIndicatorAlpha(context: Context): Float =
    if (Build.VERSION.SDK_INT >= 31) {
        checkNotNull(context.getSystemService(InputManager::class.java)).maximumObscuringOpacityForTouch / 2f
    } else 1f

internal fun applyIndicatorTouchPolicy(context: Context, params: WindowManager.LayoutParams) {
    params.alpha = nonBlockingIndicatorAlpha(context)
}
