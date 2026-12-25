package com.kiyori.feature.browser.chrome

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriDraggableBottomDrawer
import com.kiyori.ui.components.resolveKiyoriBottomDrawerContentViewportHeight

@Composable
internal fun WebSessionBrowserBottomDrawer(
    isVisible: Boolean,
    layout: WebSessionBrowserChromeLayout,
    onDismissRequest: () -> Unit,
    onHidden: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    KiyoriDraggableBottomDrawer(
        isVisible = isVisible,
        partialVisibleFraction = layout.drawerPartialFraction,
        onDismissRequest = onDismissRequest,
        onHidden = onHidden,
        maxWidth = if (layout.shouldConstrainDrawerWidth()) layout.drawerMaxWidthDp.dp else null,
        modifier = modifier,
    ) {
        val widthModifier =
            if (layout.shouldConstrainDrawerWidth()) {
                Modifier.widthIn(max = layout.drawerMaxWidthDp.dp)
            } else {
                Modifier
            }
        // 宽屏/平板居中并按 drawerMaxWidthDp 收束内容列宽，同时保留横屏刘海安全区避让。
        Column(
            modifier =
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .then(widthModifier)
                    .fillMaxWidth()
                    .weight(1f)
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
                    ),
            content = content,
        )
    }
}

internal fun resolveWebSessionBrowserDrawerContentViewportHeight(
    drawerHeightDp: Float,
    offsetFraction: Float,
): Float {
    return resolveKiyoriBottomDrawerContentViewportHeight(
        drawerHeightDp = drawerHeightDp,
        offsetFraction = offsetFraction,
    )
}
