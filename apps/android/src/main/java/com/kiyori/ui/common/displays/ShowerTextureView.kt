package com.kiyori.ui.common.displays

import android.content.Context
import android.util.AttributeSet
import com.ai.assistance.showerclient.ui.ShowerTextureView as CoreShowerTextureView

/**
 * 虚拟屏悬浮小窗使用的 TextureView 视频流渲染视图。
 */
class ShowerTextureView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : CoreShowerTextureView(context, attrs)
