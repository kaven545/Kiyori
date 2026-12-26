package com.kiyori.integration.reading

import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMistBackdropColors
import com.kiyori.design.theme.KiyoriResolvedAppearance
import com.kiyori.design.theme.ToolAppearanceBridge
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import io.legado.app.embedded.ReaderChrome
import io.legado.app.embedded.ReaderFrame
import io.legado.app.embedded.ReaderHostAppearance
import io.legado.app.embedded.ReaderMistTokens
import kotlin.math.roundToInt

internal fun readerHostAppearanceToGlobalConfig(
    darkTheme: Boolean,
    appearance: ReaderHostAppearance?,
) = readerHostAppearanceToSnapshot(darkTheme, appearance).toGlobalAppearanceConfig()

internal fun readerHostAppearanceToSnapshot(
    darkTheme: Boolean,
    appearance: ReaderHostAppearance?,
) =
    if (appearance != null) {
        ToolAppearanceBridge.createSnapshot(
            revision = appearance.revision,
            useSystemTheme = appearance.useSystemTheme,
            darkTheme = appearance.darkTheme,
            amoledPureBlack = appearance.amoledPureBlack,
            useCustomFont = appearance.useCustomFont,
            fontType = appearance.fontType,
            systemFontName = appearance.systemFontName,
            customFontPath = appearance.customFontPath,
            fontScale = appearance.fontScale,
            statusBarHidden = appearance.statusBarHidden,
            languageCode = appearance.languageCode,
            accentSource = appearance.accentSource,
            accentPresetId = appearance.accentPresetId,
            customAccentArgb = appearance.customAccentArgb,
            wallpaperAccentArgb = appearance.wallpaperAccentArgb,
            activeThemePackId = appearance.activeThemePackId,
            surfacePreset = appearance.surfacePreset,
            cornerScale = appearance.cornerScale,
            reduceTransparency = appearance.reduceTransparency,
            reduceMotion = appearance.reduceMotion,
            hapticsEnabled = appearance.hapticsEnabled,
            featureIconStyle = appearance.featureIconStyle,
            featureIconColorMode = appearance.featureIconColorMode,
            topBarIconTintMode = appearance.topBarIconTintMode,
            liquidGlassEnabled = appearance.liquidGlassEnabled,
            liquidGlassPresetId = appearance.liquidGlassPresetId,
            liquidGlassOpacityPercent = appearance.liquidGlassOpacityPercent,
            liquidGlassBlurDp = appearance.liquidGlassBlurDp,
            liquidGlassRefractionHeightDp = appearance.liquidGlassRefractionHeightDp,
            liquidGlassRefractionAmountDp = appearance.liquidGlassRefractionAmountDp,
            liquidGlassDepthEffect = appearance.liquidGlassDepthEffect,
            liquidGlassChromaticAberration = appearance.liquidGlassChromaticAberration,
            liquidGlassReduceInPowerSave = appearance.liquidGlassReduceInPowerSave,
            compactDensity = appearance.compactDensity,
            themePackFingerprint = appearance.themePackFingerprint,
            customFontFingerprint = appearance.customFontFingerprint,
        )
    } else {
        ToolAppearanceBridge.createDefaultSnapshot(darkTheme = darkTheme)
    }

internal fun mistBackdropColorsToReaderMistTokens(mist: KiyoriMistBackdropColors): ReaderMistTokens =
    ReaderMistTokens(
        backdropTop = mist.backdropTop,
        backdropBottom = mist.backdropBottom,
        backdropTopGlow = mist.glowPrimary,
        backdropBottomGlow = mist.glowSecondary,
        cardFill = mist.cardFill,
        cardHairline = mist.cardHairline,
        cardTopHighlight = mist.cardRim,
        chromeFill = mist.chromeFill,
        chromeHairline = mist.chromeHairline,
        sheetFill = mist.sheetFill,
        sheetHairline = mist.sheetHairline,
        sunkenFill = mist.sunkenFill,
        rowDivider = mist.rowDivider,
        sheetFallbackFill = mist.sheetFallbackFill,
    )

/** 进程内纯 UI 适配，不初始化宿主的数据库、偏好、网络或下载 owner。 */
internal object KiyoriReaderChrome : ReaderChrome {
    private data class LegacySheetPalette(
        val isDark: Boolean,
        val mist: KiyoriMistBackdropColors,
    )

    private val legacySheetLock = Any()
    private val legacySheetListeners = LinkedHashSet<(LegacySheetPalette) -> Unit>()

    @Volatile
    private var activeLegacyPalette: LegacySheetPalette? = null

    @Volatile
    internal var appearanceResolver: ((Boolean, ReaderHostAppearance?) -> KiyoriResolvedAppearance)? = null

    internal fun updateActiveLegacyPaletteForHost(isDark: Boolean, mist: KiyoriMistBackdropColors) {
        val next = LegacySheetPalette(isDark = isDark, mist = mist)
        val snapshotListeners = synchronized(legacySheetLock) {
            if (activeLegacyPalette == next) return
            activeLegacyPalette = next
            legacySheetListeners.toList()
        }
        snapshotListeners.forEach { listener ->
            runCatching { listener(next) }
        }
    }

    internal fun activeLegacySheetSubscriberCountForTest(): Int =
        synchronized(legacySheetLock) { legacySheetListeners.size }

    internal fun resetLegacySheetStateForTest() {
        synchronized(legacySheetLock) {
            activeLegacyPalette = null
            legacySheetListeners.clear()
        }
    }

    @Composable override fun ProvideFrame(
        dark: Boolean,
        appearance: ReaderHostAppearance?,
        content: @Composable (ReaderFrame?) -> Unit,
    ) {
        val snapshot = remember(dark, appearance) {
            readerHostAppearanceToSnapshot(dark, appearance)
        }
        ToolAppearanceBridge.ProvideFrame(
            snapshot = snapshot,
            dark = dark,
            allowInherited = appearance == null,
            onActivePalette = ::updateActiveLegacyPaletteForHost,
            onFailed = { code, retry ->
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = if (dark) Color(0xFF121212) else Color(0xFFF6F7FC),
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = code,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (dark) Color.White else Color(0xFF1E232E),
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = retry) {
                            Text("重试")
                        }
                    }
                }
            },
            onLoading = { previous ->
                if (previous != null) {
                    Box(Modifier.fillMaxSize()) {
                        previous()
                        Surface(
                            modifier = Modifier.fillMaxSize().clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            ),
                            color = (if (dark) Color(0xFF121212) else Color(0xFFF6F7FC)).copy(alpha = 0.72f),
                        ) {}
                    }
                } else {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = if (dark) Color(0xFF121212) else Color(0xFFF6F7FC),
                    ) {}
                }
            },
        ) { frame, realtime ->
            val resolved = frame.resolved
            val readerFrame = remember(frame, realtime) {
                ReaderFrame(
                    colors = resolved.colorScheme,
                    shapes = resolved.shapes,
                    typography = frame.typography,
                    mist = mistBackdropColorsToReaderMistTokens(resolved.mistBackdropColors),
                    realtime = realtime,
                )
            }
            content(readerFrame)
        }
    }

    @Composable override fun ProvideHostAppearance(
        darkTheme: Boolean,
        appearance: ReaderHostAppearance?,
        content: @Composable () -> Unit,
    ) {
        val resolver = appearanceResolver
        val resolved = remember(resolver, darkTheme, appearance) {
            resolver?.invoke(darkTheme, appearance)
        }
        if (resolved != null) {
            SideEffect {
                updateActiveLegacyPaletteForHost(darkTheme, resolved.mistBackdropColors)
            }
            ToolAppearanceBridge.ProvideResolvedAppearance(resolved = resolved, content = content)
        } else {
            content()
        }
    }

    @Composable override fun ProvideLiquidGlassBackdrop(
        backdrop: com.kyant.backdrop.Backdrop?,
        content: @Composable () -> Unit,
    ) {
        ToolAppearanceBridge.ProvideBackdrop(backdrop = backdrop, content = content)
    }

    @Composable override fun SettingsIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
        com.kiyori.ui.components.KiyoriSettingsIconBadge(icon)
    }

    override fun styleLegacySheet(dialog: com.google.android.material.bottomsheet.BottomSheetDialog) {
        val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        val density = sheet.resources.displayMetrics.density
        val palette = resolveLegacySheetPalette(sheet)
        val existingHandle = sheet.findViewWithTag<View>("kiyori-sheet-handle") as? ImageView
        val handle = if (existingHandle != null) {
            existingHandle
        } else {
            val height = (28 * density).toInt()
            sheet.setPadding(sheet.paddingLeft, sheet.paddingTop + height, sheet.paddingRight, sheet.paddingBottom)
            // 兼容原生书源窗口的 behavior 与脚本 API；仅增加与 Compose 相同的可访问拉柄。
            val created = com.google.android.material.bottomsheet.BottomSheetDragHandleView(dialog.context).apply {
                tag = "kiyori-sheet-handle"
                minimumHeight = 0
                minimumWidth = 0
                scaleType = ImageView.ScaleType.CENTER
                translationY = -height.toFloat()
            }
            sheet.addView(
                created,
                FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    height,
                    android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL,
                ),
            )
            created
        }

        applyLegacySheetColors(sheet, handle, density, palette)
        attachLegacySheetObserver(sheet, handle, density)
    }

    private fun resolveLegacySheetPalette(sheet: View): LegacySheetPalette {
        activeLegacyPalette?.let { return it }
        ToolAppearanceBridge.currentReadyMist()?.let { (dark, mist) ->
            return LegacySheetPalette(isDark = dark, mist = mist)
        }
        val isDark = (sheet.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return LegacySheetPalette(isDark = isDark, mist = ToolAppearanceBridge.resolveDefaultMist(isDark))
    }

    private fun applyLegacySheetColors(
        sheet: FrameLayout,
        handle: ImageView,
        density: Float,
        palette: LegacySheetPalette,
    ) {
        val cornerPx = 28f * density
        val topCorners = floatArrayOf(cornerPx, cornerPx, cornerPx, cornerPx, 0f, 0f, 0f, 0f)
        val sheetFillArgb = palette.mist.sheetFill.compositeOver(palette.mist.sheetFallbackFill).toArgb()
        val hairlineStrokePx = (0.5f * density).roundToInt().coerceAtLeast(1)
        val hairlineLayer = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = topCorners
            setColor(android.graphics.Color.TRANSPARENT)
            setStroke(hairlineStrokePx, palette.mist.sheetHairline.toArgb())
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
        val handleColor = if (palette.isDark) {
            Color.White.copy(alpha = 0.28f).toArgb()
        } else {
            Color(0xFF0B152D).copy(alpha = 0.22f).toArgb()
        }
        handle.setImageDrawable(
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 2 * density
                setSize((36 * density).toInt(), (4 * density).toInt())
                setColor(handleColor)
            },
        )
    }

    private fun attachLegacySheetObserver(
        sheet: FrameLayout,
        handle: ImageView,
        density: Float,
    ) {
        val tagKey = com.google.android.material.R.id.design_bottom_sheet
        if (sheet.getTag(tagKey) != null) return
        val weakSheet = java.lang.ref.WeakReference(sheet)
        val weakHandle = java.lang.ref.WeakReference(handle)
        val listener: (LegacySheetPalette) -> Unit = { next ->
            val s = weakSheet.get()
            val h = weakHandle.get()
            if (s != null && h != null && s.isAttachedToWindow) {
                s.post {
                    if (s.isAttachedToWindow) {
                        applyLegacySheetColors(s, h, density, next)
                    }
                }
            }
        }
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                synchronized(legacySheetLock) { legacySheetListeners.add(listener) }
                activeLegacyPalette?.let(listener)
            }

            override fun onViewDetachedFromWindow(v: View) {
                synchronized(legacySheetLock) { legacySheetListeners.remove(listener) }
            }
        }
        sheet.setTag(tagKey, attachListener)
        sheet.addOnAttachStateChangeListener(attachListener)
        if (sheet.isAttachedToWindow) {
            synchronized(legacySheetLock) { legacySheetListeners.add(listener) }
        }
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
