package com.kiyori.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes

/** 功能语义统一，颜色使用主题解析后的图标色，动态色和深浅主题沿用唯一主题所有者。 */
internal enum class KiyoriActionRole(val tone: KiyoriSemanticTone) {
    NAVIGATE(KiyoriSemanticTone.BLUE),
    SELECT(KiyoriSemanticTone.BLUE),
    VIEW(KiyoriSemanticTone.PURPLE),
    ORGANIZE(KiyoriSemanticTone.ORANGE),
    /** 排序改变的是排列而不是范围；与筛选同色会让相邻的两个图标看起来是一组同义按钮。 */
    ARRANGE(KiyoriSemanticTone.CYAN),
    CONFIGURE(KiyoriSemanticTone.PURPLE),
    EXECUTE(KiyoriSemanticTone.GREEN),
    ERROR(KiyoriSemanticTone.PURPLE),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriToolbarAction(
    icon: ImageVector,
    label: String,
    role: KiyoriActionRole,
    enabled: Boolean = true,
    selected: Boolean = false,
    badge: Boolean = false,
    loading: Boolean = false,
    showSelectionBackground: Boolean = true,
    contentColor: Color? = null,
    iconSize: Dp = if (LocalKiyoriCompactTopBar.current) KiyoriTopBarGeometry.icon.dp else KiyoriSearchGeometry.icon.dp,
    onClick: () -> Unit,
) {
    // 全站通用顶栏图标配色（唯一真相）：
    // - 错误/危险用 error；选中/激活态亮主题色 primary；
    // - 常规态严格响应全局「顶栏图标色彩」偏好：默认由当前主题经 OKLCH 自动推导主题调和墨色（蓝雾下呈通透蓝灰）。
    val resolvedAppearance = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
    val tintMode = resolvedAppearance?.config?.topBarIconTintMode
        ?: com.kiyori.design.theme.KiyoriTopBarIconTintMode.THEME_TINTED
    val defaultInk = when (tintMode) {
        com.kiyori.design.theme.KiyoriTopBarIconTintMode.THEME_TINTED ->
            com.kiyori.design.theme.kiyoriTopBarIconPrimary()
        com.kiyori.design.theme.KiyoriTopBarIconTintMode.MONOCHROME ->
            MaterialTheme.colorScheme.onSurface
        com.kiyori.design.theme.KiyoriTopBarIconTintMode.SEMANTIC_COLOR ->
            kiyoriIconColors(icon, role.tone).icon
    }
    val ink = contentColor ?: when {
        role == KiyoriActionRole.ERROR -> MaterialTheme.colorScheme.error
        selected -> MaterialTheme.colorScheme.primary
        else -> defaultInk
    }
    val busyDescription = stringResource(R.string.processing)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled && !loading,
            modifier = Modifier.size(if (LocalKiyoriCompactTopBar.current) KiyoriTopBarGeometry.action.dp else 48.dp).clip(KiyoriUiShapes.control).semantics {
                this.selected = selected
                if (loading) stateDescription = busyDescription
            },
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = if (selected && showSelectionBackground) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                contentColor = ink,
                disabledContentColor = ink.copy(alpha = 0.38f),
            ),
        ) {
            BadgedBox(badge = { if (badge) Badge() }) {
                // 进行中的动作必须给出可见反馈：只禁用按钮会让人以为点击没有生效。
                if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = ink)
                else Icon(icon, contentDescription = label, modifier = Modifier.size(iconSize))
            }
        }
    }
}
