package com.kiyori.design.theme

/** 浏览器现有顶栏基准；系统安全区由各页面原有 owner 消费。 */
object KiyoriSearchGeometry {
    const val horizontalPadding = 8
    const val verticalPadding = 8
    const val gap = 6
    const val leadingAction = 40
    const val trailingAction = 48
    const val icon = 21
    const val fieldHeight = 42
    const val barHeight = trailingAction + verticalPadding * 2
}

/** AI 对话与文件管理器第二栏：36dp 内容，上下各 2dp；系统栏不计入内容高度。 */
const val KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP = 36
const val KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP = 2

/** 抽屉状态区之前的留白与标题内边距，由 AI 和文件位置抽屉共同消费。 */
const val KIYORI_DRAWER_HEADER_TOP_SPACING_DP = 24
const val KIYORI_DRAWER_HEADER_VERTICAL_PADDING_DP = 6
const val KIYORI_DRAWER_HEADER_HORIZONTAL_PADDING_DP = 20
