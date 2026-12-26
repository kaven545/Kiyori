package com.kiyori.feature.browser

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.kiyoriModalDialogSurface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors

internal val WebSessionBrowserPopupItemHeight = 48.dp

@Composable
internal fun WebSessionBrowserDialogHeader(
    icon: ImageVector,
    tone: WebSessionBrowserMenuTone,
    title: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        WebSessionBrowserMenuIconBadge(
            imageVector = icon,
            tone = tone,
            contentDescription = null,
            containerSize = 34.dp,
            iconSize = 18.dp,
            shape = KiyoriUiShapes.control,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun WebSessionBrowserDialogSurface(
    icon: ImageVector,
    tone: WebSessionBrowserMenuTone,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
    // 语义色仅保留在左上角图标徽章，不再覆写全局 MaterialTheme.colorScheme，
    // 确保输入框焦点、单选圈与确认按钮始终跟随用户的全局主题色。
    Column(
        modifier = modifier.kiyoriModalDialogSurface(shape = KiyoriUiShapes.dialog),
    ) {
        WebSessionBrowserDialogHeader(
            icon = icon,
            tone = tone,
            title = title,
        )
        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
        // 标题先占位，再给正文剩余的有界高度；子页自己的 LazyColumn/滚动区负责溢出。
        // 不在公共宿主强加 verticalScroll，避免嵌套列表收到无限高度。
        Column(Modifier.weight(1f, fill = false)) { content() }
    }
}

@Composable
internal fun WebSessionBrowserPopupScrim(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = KiyoriSurfaceTokens.popupScrimAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissRequest,
                ),
    )
}

@Composable
internal fun WebSessionBrowserDropdownItem(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    KiyoriMenuItem(
        text = { Text(title, style = MaterialTheme.typography.bodyMedium) },
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = WebSessionBrowserPopupItemHeight),
    )
}

@Composable
internal fun WebSessionBrowserModalDialog(
    onDismissRequest: () -> Unit,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) = com.kiyori.ui.components.KiyoriModalDialog(onDismissRequest, contentAlignment, content)
