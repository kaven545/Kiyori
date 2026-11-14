@file:Suppress("unused")

package io.legado.app.utils

import android.content.res.ColorStateList
import androidx.annotation.ColorInt
import com.google.android.material.navigation.NavigationView

fun NavigationView.setItemIconColors(
    @ColorInt normalColor: Int,
    @ColorInt selectedColor: Int
) {
    val iconSl = ColorStateList(
        arrayOf(
            intArrayOf(-android.R.attr.state_checked),
            intArrayOf(android.R.attr.state_checked)
        ),
        intArrayOf(normalColor, selectedColor)
    )
    itemIconTintList = iconSl
}

fun NavigationView.setItemTextColors(
    @ColorInt normalColor: Int,
    @ColorInt selectedColor: Int
) {
    val textSl = ColorStateList(
        arrayOf(
            intArrayOf(-android.R.attr.state_checked),
            intArrayOf(android.R.attr.state_checked)
        ),
        intArrayOf(normalColor, selectedColor)
    )
    itemTextColor = textSl
}

fun NavigationView.disableScrollbar() {
    // 只操作公共 View 属性，不依赖 Material 内部 RecyclerView 的实现类型。
    getChildAt(0)?.isVerticalScrollBarEnabled = false
}

