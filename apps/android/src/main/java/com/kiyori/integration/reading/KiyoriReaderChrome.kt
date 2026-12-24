package com.kiyori.integration.reading

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriBottomBarItem
import com.kiyori.ui.components.KiyoriBottomBarRow
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import io.legado.app.embedded.ReaderChrome

/** 进程内纯 UI 适配，不初始化宿主的数据库、偏好、网络或下载 owner。 */
internal object KiyoriReaderChrome : ReaderChrome {
    @Composable override fun SettingsIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
        com.kiyori.ui.components.KiyoriSettingsIconBadge(icon)
    }
    override fun styleLegacySheet(dialog: com.google.android.material.bottomsheet.BottomSheetDialog) {
        val sheet = dialog.findViewById<android.widget.FrameLayout>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        if (sheet.findViewWithTag<android.view.View>("kiyori-sheet-handle") != null) return
        val density = sheet.resources.displayMetrics.density
        val cornerPx = 28f * density
        val sheetBg = com.google.android.material.color.MaterialColors.getColor(
            sheet,
            com.google.android.material.R.attr.colorSurfaceContainerLow,
            android.graphics.Color.WHITE,
        )
        sheet.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(cornerPx, cornerPx, cornerPx, cornerPx, 0f, 0f, 0f, 0f)
            setColor(sheetBg)
        }
        val height = (28 * density).toInt()
        sheet.setPadding(sheet.paddingLeft, sheet.paddingTop + height, sheet.paddingRight, sheet.paddingBottom)
        // 兼容原生书源窗口的 behavior 与脚本 API；仅增加与 Compose 相同的可访问拉柄。
        val handle = com.google.android.material.bottomsheet.BottomSheetDragHandleView(dialog.context).apply {
            tag = "kiyori-sheet-handle"
            minimumHeight = 0
            minimumWidth = 0
            scaleType = android.widget.ImageView.ScaleType.CENTER
            val drawable = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 2 * density
                setSize((36 * density).toInt(), (4 * density).toInt())
                setColor(com.google.android.material.color.MaterialColors.getColor(sheet, com.google.android.material.R.attr.colorOutlineVariant))
            }
            setImageDrawable(drawable)
            translationY = -height.toFloat()
        }
        sheet.addView(handle, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            height, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL))
    }

    @Composable override fun NavigationBar(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
        val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
        Surface(modifier, color = mist.chromeFill, tonalElevation = 0.dp) {
            Column(Modifier.fillMaxWidth()) {
                androidx.compose.material3.HorizontalDivider(
                    thickness = com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                    color = mist.chromeHairline,
                )
                KiyoriBottomBarRow(content = content)
            }
        }
    }

    @Composable override fun RowScope.NavigationItem(selected: Boolean, onClick: () -> Unit, label: String,
        modifier: Modifier, icon: @Composable () -> Unit) {
        KiyoriBottomBarItem(label, onClick, modifier, label = label, selected = selected, role = Role.Tab,
            contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) { size ->
            Box(size, contentAlignment = Alignment.Center) { icon() }
        }
    }

    @Composable override fun Sheet(visible: Boolean, onDismiss: () -> Unit, gesturesEnabled: Boolean,
        content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit) {
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss, gesturesEnabled = gesturesEnabled, visible = visible, content = content)
    }
}
