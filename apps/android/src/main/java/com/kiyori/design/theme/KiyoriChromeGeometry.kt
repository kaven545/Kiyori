package com.kiyori.design.theme



/** 全软件固定底栏：沿用软件/浏览器50dp高度，系统安全区不计入内容。 */
object KiyoriBottomBarGeometry {
    const val horizontalPadding = 16
    const val topPadding = 0
    const val bottomPadding = 6
    const val actionHeight = 44
    const val contentHeight = topPadding + actionHeight + bottomPadding
    const val icon = 26
    const val centerIcon = 25
    const val labeledIcon = 22
    const val labeledBadge = 26
    const val labeledBadgeIcon = 19
    const val labelSize = 11
    const val labelLineHeight = 13
    const val iconLabelGap = 1
    const val labeledVerticalPadding = 2
    const val floatingCapsuleHeight = 60
    const val floatingHorizontalMargin = 14
    const val floatingBottomMargin = 10
    const val floatingSafeTopPadding = 6
    const val floatingClearance = floatingCapsuleHeight + floatingBottomMargin + 10
}

/** 浏览器现有顶栏基准；系统安全区由各页面原有 owner 消费。 */
object KiyoriSearchGeometry {
    const val horizontalPadding = 8
    const val verticalPadding = KiyoriTopBarGeometry.verticalPadding
    const val gap = 6
    const val leadingAction = 48
    const val trailingAction = 48
    const val icon = KiyoriTopBarGeometry.icon
    const val fieldHeight = 48
    const val barHeight = trailingAction + verticalPadding * 2
}

/** 普通标题顶栏的动作保留48dp触控目标；视觉图案与搜索顶栏独立定义。 */
object KiyoriTopBarGeometry {
    const val action = 48
    const val verticalPadding = 4
    const val height = action + 2 * verticalPadding
    const val visual = 40
    const val icon = 22
    const val endPadding = 8
    // Material TopAppBar 自带 4dp 末端留白，动作容器只补足差额。
    const val materialEndPadding = endPadding - 4
}

/** AI 对话与文件管理器第二栏：36dp 内容，上下各 2dp；系统栏不计入内容高度。 */
const val KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP = 36
const val KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP = 2

/** 抽屉状态区之前的留白与标题内边距，由 AI 和文件位置抽屉共同消费。 */
const val KIYORI_DRAWER_HEADER_TOP_SPACING_DP = 12
const val KIYORI_DRAWER_HEADER_VERTICAL_PADDING_DP = 6
const val KIYORI_DRAWER_HEADER_HORIZONTAL_PADDING_DP = 20
