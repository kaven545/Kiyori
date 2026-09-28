package com.ai.assistance.operit.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.resolveKiyoriIconColors

/** 浏览器菜单同款胶囊、图标和身份色；左抽屉按收起、关闭、设置排列。 */
@Composable
internal fun KiyoriDrawerFooter(
    enabled: Boolean,
    closeLabel: String,
    onCollapse: () -> Unit,
    onClose: () -> Unit,
    onSettings: () -> Unit,
) {
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically) {
        DrawerFooterAction(R.drawable.ic_kiyori_tool_collapse, stringResource(R.string.collapse_verb),
            KiyoriIconRole.NEUTRAL, enabled, onCollapse, rotation = 90f)
        DrawerFooterAction(R.drawable.ic_kiyori_tool_power, closeLabel,
            KiyoriIconRole.EXIT, enabled, onClose)
        DrawerFooterAction(R.drawable.ic_kiyori_tool_settings, stringResource(R.string.settings),
            KiyoriIconRole.SETTINGS, enabled, onSettings)
    }
}

@Composable
private fun DrawerFooterAction(
    icon: Int,
    label: String,
    role: KiyoriIconRole,
    enabled: Boolean,
    onClick: () -> Unit,
    rotation: Float = 0f,
) {
    val colors = resolveKiyoriIconColors(role, MaterialTheme.colorScheme.background.luminance() < 0.5f)
    // 胶囊保持浏览器的 46×36 dp 外观，实际点击区域至少 48×48 dp，且关闭动画期间不再触发动作。
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Surface(shape = CircleShape, color = colors.container, modifier = Modifier.size(46.dp, 36.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), contentDescription = label,
                    modifier = Modifier.size(22.dp).rotate(rotation),
                    tint = colors.icon.copy(alpha = if (enabled) 1f else 0.38f))
            }
        }
    }
}
