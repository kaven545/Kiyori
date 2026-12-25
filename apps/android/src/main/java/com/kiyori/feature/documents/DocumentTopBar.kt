package com.kiyori.feature.documents

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.app.ai.shell.KiyoriFileSearchTopBar
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriTopBarIconPrimary
import com.kiyori.feature.browser.chrome.WebSessionBrowserWindowCountIcon
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow

/** 与全站紧凑工作区顶栏统一：40dp 悬浮圆钮返回 + 右侧等高悬浮动作胶囊（排法 1）+ 黑白中性色（方案 3）。 */
@Composable
internal fun DocumentTopBar(
    title: String,
    onBack: () -> Unit,
    backEnabled: Boolean = true,
    subtitle: String? = null,
    inheritTheme: Boolean = false,
    windowInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
    containerColorOverride: androidx.compose.ui.graphics.Color? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val bar: @Composable () -> Unit = {
        val resolvedContainerColor = containerColorOverride
            ?: if (inheritTheme) MaterialTheme.colorScheme.surface else Color.Transparent
        com.kiyori.ui.components.KiyoriCompactTopBar(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            backEnabled = backEnabled,
            containerColor = resolvedContainerColor,
            showBottomHairline = containerColorOverride != null || inheritTheme,
            windowInsets = windowInsets,
            actions = actions,
        )
    }
    if (inheritTheme) bar() else KiyoriBrowserTheme(content = bar)
}

@Composable
internal fun DocumentLibraryTopBar(count: Int, onBack: () -> Unit, onSearch: () -> Unit,
    onWindows: () -> Unit, backEnabled: Boolean) {
    KiyoriBrowserTheme {
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        ) {
            KiyoriFileSearchTopBar(onBack, "返回", backEnabled,
                trailingAction = { DocumentOpenedButton(count, onWindows) }) {
                Row(Modifier.clickable(role = Role.Button, onClick = onSearch).heightIn(min = KiyoriSearchGeometry.fieldHeight.dp).padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("搜索文档", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentOpenedButton(count: Int, onClick: () -> Unit) {
    val mist = kiyoriMistBackdropColors()
    val ink = kiyoriTopBarIconPrimary()
    val source = remember { MutableInteractionSource() }
    val desc = "已打开，${count} 份文档"
    com.kiyori.ui.components.KiyoriActionTooltip(desc) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .kiyoriPressScale(source)
                .clip(CircleShape)
                .clickable(
                    interactionSource = source,
                    indication = ripple(bounded = true),
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics { contentDescription = desc },
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .size(40.dp)
                    .shadow(
                        elevation = 2.dp,
                        shape = CircleShape,
                        ambientColor = mist.chromeShadow,
                        spotColor = mist.chromeShadow,
                    ),
                shape = CircleShape,
                color = mist.chromeFill,
                contentColor = ink,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    WebSessionBrowserWindowCountIcon(
                        count = count,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
