package com.kiyori.design.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** 材质只消费当前主题的表面色；不创建独立色板或改写 AI 的个性化输入背景。 */
object KiyoriSurfaceTokens {
    val flatElevation = 0.dp
    val popupElevation = 3.dp
    val sheetElevation = 0.dp
    val outlineWidth = 0.5.dp
    const val modalScrimAlpha = 0.32f
    const val popupScrimAlpha = 0.16f
}

@Immutable
data class KiyoriSurfaceColors(
    val groupedPage: Color,
    val card: Color,
    val popup: Color,
    val sheet: Color,
    val outline: Color,
    val modalScrim: Color,
)

internal fun resolveKiyoriSurfaceColors(scheme: ColorScheme): KiyoriSurfaceColors =
    KiyoriSurfaceColors(
        // 分组页与内容画布分离。深色卡片仍应比画布亮，不能反用浅色的明暗层次。
        groupedPage = if (scheme.background.luminance() < 0.5f) scheme.background else scheme.surfaceContainer,
        card = scheme.surfaceContainerLow,
        popup = scheme.surfaceContainerHigh,
        // 拉柄与正文使用同一表面，避免正文单独使用 surface 时形成横向色带。
        sheet = scheme.surface,
        outline = scheme.outlineVariant,
        modalScrim = scheme.scrim.copy(alpha = KiyoriSurfaceTokens.modalScrimAlpha),
    )

@Composable
fun kiyoriSurfaceColors(): KiyoriSurfaceColors {
    val colors = resolveKiyoriSurfaceColors(MaterialTheme.colorScheme)
    return LocalKiyoriPopupContainerColor.current?.let { colors.copy(popup = it) } ?: colors
}

/** 对话宿主的所有嵌套弹窗共享画布色，不改写其他页面或用户的输入框配色。 */
val LocalKiyoriPopupContainerColor = compositionLocalOf<Color?> { null }
