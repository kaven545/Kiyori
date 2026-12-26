package com.kiyori.integration.reading

import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveKiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import io.legado.app.embedded.ReaderChrome
import kotlin.math.roundToInt

/** 进程内纯 UI 适配，不初始化宿主的数据库、偏好、网络或下载 owner。 */
internal object KiyoriReaderChrome : ReaderChrome {
    @Volatile
    internal var appearanceResolver: ((Boolean, io.legado.app.embedded.ReaderHostAppearance?) -> com.kiyori.design.theme.KiyoriResolvedAppearance)? = null

    @Composable override fun ProvideHostAppearance(
        darkTheme: Boolean,
        appearance: io.legado.app.embedded.ReaderHostAppearance?,
        content: @Composable () -> Unit,
    ) {
        val resolver = appearanceResolver
        val resolved = androidx.compose.runtime.remember(resolver, darkTheme, appearance) {
            resolver?.invoke(darkTheme, appearance)
        }
        if (resolved != null) {
            androidx.compose.runtime.CompositionLocalProvider(
                com.kiyori.design.theme.LocalKiyoriResolvedAppearance provides resolved,
                content = content,
            )
        } else {
            content()
        }
    }

    @Composable override fun ProvideLiquidGlassBackdrop(
        backdrop: com.kyant.backdrop.Backdrop?,
        content: @Composable () -> Unit,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            com.kiyori.design.theme.LocalLiquidGlassBackdrop provides backdrop,
            content = content,
        )
    }

    @Composable override fun SettingsIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
        com.kiyori.ui.components.KiyoriSettingsIconBadge(icon)
    }
    override fun styleLegacySheet(dialog: com.google.android.material.bottomsheet.BottomSheetDialog) {
        val sheet = dialog.findViewById<android.widget.FrameLayout>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        if (sheet.findViewWithTag<android.view.View>("kiyori-sheet-handle") != null) return
        val density = sheet.resources.displayMetrics.density
        val isDark = (sheet.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val mist = resolveKiyoriMistBackdropColors(isDark)
        val cornerPx = 28f * density
        val topCorners = floatArrayOf(cornerPx, cornerPx, cornerPx, cornerPx, 0f, 0f, 0f, 0f)
        val sheetFillArgb = mist.sheetFill.compositeOver(mist.sheetFallbackFill).toArgb()
        val hairlineStrokePx = (0.5f * density).roundToInt().coerceAtLeast(1)
        val hairlineLayer = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = topCorners
            setColor(android.graphics.Color.TRANSPARENT)
            setStroke(hairlineStrokePx, mist.sheetHairline.toArgb())
        }
        val fillLayer = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = topCorners
            setColor(sheetFillArgb)
        }
        sheet.background = LayerDrawable(arrayOf(fillLayer, hairlineLayer)).apply {
            // 仅保留顶部 0.5dp 发丝描边与顶角圆弧，左右与底部外扩隐藏。
            setLayerInset(1, -hairlineStrokePx, 0, -hairlineStrokePx, -hairlineStrokePx)
        }
        val height = (28 * density).toInt()
        sheet.setPadding(sheet.paddingLeft, sheet.paddingTop + height, sheet.paddingRight, sheet.paddingBottom)
        // 兼容原生书源窗口的 behavior 与脚本 API；仅增加与 Compose 相同的可访问拉柄。
        val handleColor = if (isDark) {
            androidx.compose.ui.graphics.Color.White.copy(alpha = 0.28f).toArgb()
        } else {
            androidx.compose.ui.graphics.Color(0xFF0B152D).copy(alpha = 0.22f).toArgb()
        }
        val handle = com.google.android.material.bottomsheet.BottomSheetDragHandleView(dialog.context).apply {
            tag = "kiyori-sheet-handle"
            minimumHeight = 0
            minimumWidth = 0
            scaleType = android.widget.ImageView.ScaleType.CENTER
            val drawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 2 * density
                setSize((36 * density).toInt(), (4 * density).toInt())
                setColor(handleColor)
            }
            setImageDrawable(drawable)
            translationY = -height.toFloat()
        }
        sheet.addView(handle, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            height, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL))
    }

    @Composable override fun NavigationBar(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
        KiyoriFloatingCapsuleBottomBar(
            modifier = modifier,
            content = content,
        )
    }

    @Composable override fun RowScope.NavigationItem(selected: Boolean, onClick: () -> Unit, label: String,
        modifier: Modifier, icon: @Composable () -> Unit) {
        KiyoriFloatingCapsuleBottomBarItem(
            contentDescription = label,
            onClick = onClick,
            modifier = modifier,
            label = label,
            selected = selected,
            role = Role.Tab,
            contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        ) { size ->
            Box(size, contentAlignment = Alignment.Center) { icon() }
        }
    }

    @Composable override fun Sheet(visible: Boolean, onDismiss: () -> Unit, gesturesEnabled: Boolean,
        content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit) {
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss, gesturesEnabled = gesturesEnabled, visible = visible, content = content)
    }
}
