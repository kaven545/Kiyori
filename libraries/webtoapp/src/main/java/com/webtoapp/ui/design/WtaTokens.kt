package com.webtoapp.ui.design

import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Stable
enum class WtaCapabilityLevel {
    Common,
    Advanced,
    Lab
}

@Stable
enum class WtaStatusTone {
    Info,
    Success,
    Warning,
    Error
}

@Stable
enum class WtaRowTone {
    Normal,
    Danger
}

@Stable
enum class WtaSectionHeaderStyle {
    Prominent,
    Quiet,
    Hidden
}

@Stable
enum class WtaButtonVariant {
    Primary,
    Tonal,
    Outlined,
    Text,
    Destructive
}

@Stable
enum class WtaButtonSize {
    Small,
    Medium,
    Large
}

/** 与 Kiyori 4dp 节奏体系对齐的间距令牌。 */
object WtaSpacing {
    val Tiny: Dp = 4.dp
    val Small: Dp = 8.dp
    val Medium: Dp = 12.dp
    val Large: Dp = 16.dp
    val ExtraLarge: Dp = 24.dp

    val ScreenHorizontal: Dp = 16.dp
    val ScreenVertical: Dp = 16.dp
    val SectionGap: Dp = 16.dp
    val CardGap: Dp = 12.dp
    val RowHorizontal: Dp = 16.dp
    val RowVertical: Dp = 12.dp
    val ContentGap: Dp = 8.dp
    val IconTextGap: Dp = 12.dp
}

/** 与 KiyoriUiShapes（4/8/12/16/28dp）严格对齐的圆角阶梯。 */
object WtaRadius {
    val Pill: Dp = 999.dp
    val Card: Dp = 16.dp
    val Button: Dp = 12.dp
    val Control: Dp = 12.dp
    val IconPlate: Dp = 12.dp
    val Chip: Dp = 8.dp
    val Badge: Dp = 4.dp
    val Dialog: Dp = 28.dp
}

object WtaSize {
    val Icon: Dp = 22.dp
    val IconSmall: Dp = 16.dp
    val IconLarge: Dp = 24.dp
    val IconPlate: Dp = 40.dp
    val IconPlateLarge: Dp = 48.dp
    val RowMinHeight: Dp = 54.dp
    val RowTrailingMaxWidth: Dp = 148.dp
    val BannerActionMaxWidth: Dp = 132.dp
    val TouchTarget: Dp = 48.dp
    val ButtonHeightSmall: Dp = 40.dp
    val ButtonHeightMedium: Dp = 48.dp
    val ButtonHeightLarge: Dp = 52.dp
    val TextFieldHeight: Dp = 56.dp
    val AvatarSmall: Dp = 32.dp
    val AvatarMedium: Dp = 40.dp
    val AvatarLarge: Dp = 52.dp
}

object WtaElevation {
    val Level0: Dp = 0.dp
    val Level1: Dp = 0.dp
    val Level2: Dp = 2.dp
    val Level3: Dp = 4.dp
    val Level4: Dp = 8.dp
}

object WtaAlpha {
    const val Disabled = 0.38f
    const val Divider = 0.5f
    const val MutedContainer = 0.12f
    const val PressedContainer = 0.12f
    const val Subtle = 0.14f
    const val Medium = 0.32f
    const val Strong = 0.64f
}
