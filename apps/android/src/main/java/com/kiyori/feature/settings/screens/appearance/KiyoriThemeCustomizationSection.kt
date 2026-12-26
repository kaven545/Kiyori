package com.kiyori.feature.settings.screens.appearance

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import com.kiyori.design.theme.KiyoriAccentSource
import com.kiyori.design.theme.KiyoriAppAccent
import com.kiyori.design.theme.KiyoriBackdropGradient
import com.kiyori.design.theme.KiyoriBackdropPattern
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriGlowLayout
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriOklch
import com.kiyori.design.theme.KiyoriPressableMotion
import com.kiyori.design.theme.KiyoriResolvedAppearance
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriThemePack
import com.kiyori.design.theme.KiyoriThemeSurfacePreset
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressableScale
import com.kiyori.design.theme.kiyoriWcagContrastRatio
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriAppearance
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriSliderRow
import com.kiyori.ui.components.KiyoriStatusChip
import com.kiyori.ui.components.KiyoriSwitch
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.kiyori.ui.components.settings.KiyoriSettingsSwitchRow
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
private data class CuratedHueSuggestion(
    val hue: Double,
    val chroma: Double,
    val label: String,
)

private val CURATED_HUE_SUGGESTIONS: List<CuratedHueSuggestion> = listOf(
    CuratedHueSuggestion(22.0, 0.10, "珊瑚"),
    CuratedHueSuggestion(355.0, 0.10, "绯红"),
    CuratedHueSuggestion(52.0, 0.075, "赭石"),
    CuratedHueSuggestion(135.0, 0.075, "苔绿"),
    CuratedHueSuggestion(215.0, 0.09, "湖蓝"),
    CuratedHueSuggestion(282.0, 0.12, "靛青"),
)

internal enum class ThemeModeChoice(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

private data class WallpaperColorState(
    val loading: Boolean = true,
    val extractedArgb: Int? = null,
    val reason: String? = null,
)

/**
 * 主题定制区块（DSH Go `appearance_page.dart` 深度移植）：
 * 1. 明暗模式三卡实时微缩手机预览（跟随系统左浅右深 / 浅色 / 深色）
 * 2. 强调色板（6 套 OKLCH 预设 + 第 7 槽自定义色环 + OKLCH 色相滑轨与 6 枚推荐色 + 壁纸动态取色）
 * 3. 表面材质 5 态选择器 + 减少透明效果 + 全局圆角倍率滑块 + 恢复默认外观
 */
@Composable
internal fun KiyoriThemeCustomizationSection(
    config: KiyoriGlobalAppearanceConfig,
    activePack: KiyoriThemePack?,
    isDark: Boolean,
    onUpdateConfig: (next: KiyoriGlobalAppearanceConfig, recordUndo: Boolean, notice: String?) -> Unit,
    onOpenLiquidGlassSettings: () -> Unit = {},
    onRequestResetDefault: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberKiyoriReducedMotion()

    var wallpaperState by remember { mutableStateOf(WallpaperColorState(loading = true)) }

    suspend fun refreshWallpaperColor() {
        wallpaperState = wallpaperState.copy(loading = true)
        wallpaperState = withContext(Dispatchers.IO) {
            extractSystemWallpaperAccent(context)
        }
    }

    LaunchedEffect(context) {
        refreshWallpaperColor()
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // ── 1. 明暗外观三卡手机微缩预览 ──────────────────────────────────────
        KiyoriSettingsSection(
            title = "明暗外观",
            footer = "小样实时同步当前配色与主题包；切换即全应用生效并自动通知隔离阅读与扩展进程。",
        ) {
            KiyoriThemeModePicker(
                config = config,
                activePack = activePack,
                onSelectMode = { choice ->
                    val next = when (choice) {
                        ThemeModeChoice.SYSTEM -> config.copy(useSystemTheme = true)
                        ThemeModeChoice.LIGHT -> config.copy(useSystemTheme = false, darkTheme = false)
                        ThemeModeChoice.DARK -> config.copy(useSystemTheme = false, darkTheme = true)
                    }
                    onUpdateConfig(next, true, null)
                },
            )
        }

        // ── 2. OKLCH 配色、自定义色相滑轨与壁纸取色 ─────────────────────────
        KiyoriSettingsSection(
            title = "全局配色",
            footer = "所有预设、自定义色相与壁纸取色均通过 OKLCH 感知均匀推导与 WCAG 对比度守卫。",
        ) {
            if (activePack != null) {
                Box(modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 2.dp)) {
                    KiyoriInlineNotice(
                        title = "主题包「${activePack.displayName("zh")}」正在接管配色",
                        message = "点选下方任意色板或壁纸取色时，将切换回标准配色体系并立即呈现新色调。",
                        icon = Icons.Outlined.Palette,
                        tone = KiyoriSemanticTone.PURPLE,
                    )
                }
            }

            KiyoriPalettePicker(
                config = config,
                hasActivePack = activePack != null,
                isDark = isDark,
                onSelectPreset = { preset ->
                    val notice = if (activePack != null) "已切换为「${preset.labelZh}」标准配色" else null
                    onUpdateConfig(
                        config.copy(
                            accentSource = KiyoriAccentSource.PRESET,
                            accentPresetId = preset.id,
                            activeThemePackId = null,
                        ),
                        true,
                        notice,
                    )
                },
                onSelectCustom = {
                    val notice = if (activePack != null) "已切换为自定义 OKLCH 配色" else null
                    onUpdateConfig(
                        config.copy(
                            accentSource = KiyoriAccentSource.CUSTOM,
                            activeThemePackId = null,
                        ),
                        true,
                        notice,
                    )
                },
            )

            AnimatedVisibility(
                visible = activePack == null && config.accentSource == KiyoriAccentSource.CUSTOM,
                enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                    expandVertically(KiyoriMotion.standardEffectsSpec(reducedMotion)),
                exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                    shrinkVertically(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            ) {
                KiyoriCustomAccentPanel(
                    customArgb = config.customAccentArgb,
                    isDark = isDark,
                    onPickArgb = { argb, recordUndo ->
                        onUpdateConfig(
                            config.copy(
                                accentSource = KiyoriAccentSource.CUSTOM,
                                customAccentArgb = argb,
                                activeThemePackId = null,
                            ),
                            recordUndo,
                            null,
                        )
                    },
                )
            }

            KiyoriSettingsRowDivider(hasLeadingIcon = false)

            KiyoriWallpaperAccentRow(
                state = wallpaperState,
                isWallpaperActive = activePack == null && config.accentSource == KiyoriAccentSource.WALLPAPER,
                isDark = isDark,
                storedWallpaperArgb = config.wallpaperAccentArgb,
                onToggleWallpaper = { enabled ->
                    if (enabled) {
                        val pickedArgb = wallpaperState.extractedArgb ?: config.wallpaperAccentArgb
                        if (pickedArgb != null) {
                            onUpdateConfig(
                                config.copy(
                                    accentSource = KiyoriAccentSource.WALLPAPER,
                                    wallpaperAccentArgb = pickedArgb,
                                    activeThemePackId = null,
                                ),
                                true,
                                "已启用系统壁纸动态取色",
                            )
                        }
                    } else {
                        onUpdateConfig(
                            config.copy(accentSource = KiyoriAccentSource.PRESET),
                            true,
                            "已关闭壁纸取色，切回预设配色",
                        )
                    }
                },
                onRefresh = {
                    scope.launch {
                        refreshWallpaperColor()
                        val latest = wallpaperState.extractedArgb
                        if (latest != null && activePack == null && config.accentSource == KiyoriAccentSource.WALLPAPER) {
                            onUpdateConfig(
                                config.copy(wallpaperAccentArgb = latest),
                                false,
                                "已重新提取当前壁纸主色",
                            )
                        }
                    }
                },
            )
        }

        // ── 3. 表面材质、透明度与全局圆角倍率 ───────────────────────────────
        KiyoriSettingsSection(
            title = "表面材质与圆角",
            footer = "表面材质控制全应用卡片、顶底栏与抽屉的玻璃通透度与描边层次；恢复默认仅重置外观，不影响语言与用户数据。",
        ) {
            KiyoriSurfacePresetSelector(
                selectedPreset = activePack?.surfaces?.preset ?: config.surfacePreset,
                overriddenByPack = activePack != null,
                isDark = isDark,
                onSelectPreset = { preset ->
                    val notice = if (activePack != null) {
                        "已切换至「${surfacePresetLabel(preset)}」材质（退出当前主题包）"
                    } else {
                        null
                    }
                    onUpdateConfig(
                        config.copy(
                            surfacePreset = preset,
                            activeThemePackId = null,
                        ),
                        true,
                        notice,
                    )
                },
            )

            KiyoriSettingsRowDivider(hasLeadingIcon = false)

            KiyoriSettingsSwitchRow(
                title = "AMOLED 纯黑",
                description = "在深色模式下使用纯黑背景（#000000），降低 OLED 功耗并增强对比度",
                checked = config.amoledPureBlack,
                onCheckedChange = { pureBlack ->
                    onUpdateConfig(config.copy(amoledPureBlack = pureBlack), true, null)
                },
            )

            KiyoriSettingsRowDivider(hasLeadingIcon = false)

            KiyoriSettingsSwitchRow(
                title = "液态玻璃",
                description = "底栏胶囊、悬浮圆钮与顶栏悬浮胶囊使用真实液态玻璃材质",
                checked = config.liquidGlass.enabled,
                onCheckedChange = { enabled ->
                    onUpdateConfig(
                        config.copy(liquidGlass = config.liquidGlass.copy(enabled = enabled)),
                        true,
                        null,
                    )
                },
            )

            KiyoriSettingsRowDivider(hasLeadingIcon = false)

            KiyoriSettingsNavRow(
                title = "玻璃效果",
                subtitle = "透明度、模糊与折射",
                value = if (config.liquidGlass.enabled) {
                    com.kiyori.design.theme.KiyoriLiquidGlassConfig.labelForPreset(config.liquidGlass.presetId)
                } else {
                    "已关闭"
                },
                tinted = false,
                onClick = onOpenLiquidGlassSettings,
            )

            KiyoriSettingsRowDivider(hasLeadingIcon = false)

            KiyoriSettingsSwitchRow(
                title = "减少透明效果",
                description = "提高卡片、顶栏与弹层的不透明度并关闭模糊叠加，增强文字清晰度并节省电量",
                checked = config.reduceTransparency,
                onCheckedChange = { reduced ->
                    onUpdateConfig(config.copy(reduceTransparency = reduced), true, null)
                },
            )

            KiyoriSettingsRowDivider(hasLeadingIcon = false)

            // 全局圆角倍率滑块（拖动实时预览，松手写入偏好）
            var draftCornerScale by remember(config.cornerScale) {
                mutableFloatStateOf(config.cornerScale.coerceIn(0f, 1.6f))
            }
            KiyoriSliderRow(
                title = "全局圆角倍率",
                description = if (activePack != null) {
                    "拖动可脱离主题包圆角并自定义全局连续圆角比例（0.0x 锐利直角 ～ 1.6x 柔和圆润）"
                } else {
                    "统一缩放卡片、输入框、胶囊与对话框的圆角比例（0.0x ～ 1.6x）"
                },
                value = draftCornerScale,
                valueRange = 0f..1.6f,
                valueLabel = String.format(Locale.US, "%.2fx", draftCornerScale),
                defaultValue = 1.0f,
                onValueChange = { nextVal ->
                    val quantized = (nextVal * 20f).roundToInt() / 20f
                    draftCornerScale = quantized
                },
                onValueChangeFinished = { finalVal ->
                    val quantized = (finalVal * 20f).roundToInt() / 20f
                    draftCornerScale = quantized
                    onUpdateConfig(
                        config.copy(
                            cornerScale = quantized,
                            activeThemePackId = if (activePack != null) null else config.activeThemePackId,
                        ),
                        true,
                        null,
                    )
                },
                onReset = {
                    draftCornerScale = 1.0f
                    onUpdateConfig(config.copy(cornerScale = 1.0f), true, null)
                },
            )

            KiyoriSettingsRowDivider(hasLeadingIcon = false)

            KiyoriSettingsNavRow(
                title = "恢复默认外观",
                subtitle = "仅重置主题、配色、材质与圆角为晨雾玻璃，不清除语言、账号或本地数据",
                icon = Icons.Outlined.RestartAlt,
                tinted = false,
                danger = true,
                chevron = false,
                onClick = onRequestResetDefault,
            )
        }
    }
}

// ── 明暗外观三卡手机微缩预览 ─────────────────────────────────────────────────

@Composable
internal fun KiyoriThemeModePicker(
    config: KiyoriGlobalAppearanceConfig,
    activePack: KiyoriThemePack?,
    onSelectMode: (ThemeModeChoice) -> Unit,
) {
    val lightResolved = remember(config, activePack) {
        resolveKiyoriAppearance(config = config, isDark = false, activePack = activePack)
    }
    val darkResolved = remember(config, activePack) {
        resolveKiyoriAppearance(config = config, isDark = true, activePack = activePack)
    }
    val selectedChoice = when {
        config.useSystemTheme -> ThemeModeChoice.SYSTEM
        config.darkTheme -> ThemeModeChoice.DARK
        else -> ThemeModeChoice.LIGHT
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ThemeModeChoice.entries.forEach { choice ->
            val isSelected = choice == selectedChoice
            ThemeModePhoneTile(
                label = choice.label,
                selected = isSelected,
                lightAppearance = if (choice == ThemeModeChoice.DARK) null else lightResolved,
                darkAppearance = if (choice == ThemeModeChoice.LIGHT) null else darkResolved,
                onClick = { onSelectMode(choice) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ThemeModePhoneTile(
    label: String,
    selected: Boolean,
    lightAppearance: KiyoriResolvedAppearance?,
    darkAppearance: KiyoriResolvedAppearance?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val ringAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "themeModeRingAlpha",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.onSurfaceVariant,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "themeModeLabelColor",
    )

    Column(
        modifier = modifier
            .kiyoriPressableScale(
                interactionSource = interaction,
                inScrollable = true,
                pressedScale = KiyoriPressableMotion.PRESS_SCALE,
            )
            .clip(KiyoriUiShapes.card)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                this.selected = selected
                this.contentDescription = label
                this.stateDescription = if (selected) "已选中" else "未选中"
            }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 外圈 2dp 主色环 + 3dp 留白间隙，精确还原 DSH Go _ModeTile 视觉比例
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.80f),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val ringWidthPx = 2.dp.toPx()
                val gapPx = 3.dp.toPx()
                val insetPx = ringWidthPx + gapPx
                val innerCornerPx = 12.dp.toPx()
                val outerCornerPx = innerCornerPx + insetPx

                // 选中态外环
                if (ringAlpha > 0.01f) {
                    val half = ringWidthPx / 2f
                    drawRoundRect(
                        color = scheme.primary.copy(alpha = ringAlpha),
                        topLeft = Offset(half, half),
                        size = Size(size.width - ringWidthPx, size.height - ringWidthPx),
                        cornerRadius = CornerRadius(outerCornerPx - half, outerCornerPx - half),
                        style = Stroke(width = ringWidthPx),
                    )
                }

                // 手机屏幕裁切区域
                val phoneRect = Rect(
                    left = insetPx,
                    top = insetPx,
                    right = size.width - insetPx,
                    bottom = size.height - insetPx,
                )
                val phonePath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = phoneRect,
                            cornerRadius = CornerRadius(innerCornerPx, innerCornerPx),
                        ),
                    )
                }

                clipPath(phonePath) {
                    if (lightAppearance != null && darkAppearance != null) {
                        val midX = phoneRect.left + phoneRect.width * 0.5f
                        clipRect(
                            left = phoneRect.left,
                            top = phoneRect.top,
                            right = midX,
                            bottom = phoneRect.bottom,
                        ) {
                            drawMiniPhoneScreen(phoneRect, lightAppearance)
                        }
                        clipRect(
                            left = midX,
                            top = phoneRect.top,
                            right = phoneRect.right,
                            bottom = phoneRect.bottom,
                        ) {
                            drawMiniPhoneScreen(phoneRect, darkAppearance)
                        }
                        // 左右分界发丝线
                        drawLine(
                            color = scheme.outlineVariant.copy(alpha = 0.7f),
                            start = Offset(midX, phoneRect.top),
                            end = Offset(midX, phoneRect.bottom),
                            strokeWidth = 0.75.dp.toPx(),
                        )
                    } else if (lightAppearance != null) {
                        drawMiniPhoneScreen(phoneRect, lightAppearance)
                    } else if (darkAppearance != null) {
                        drawMiniPhoneScreen(phoneRect, darkAppearance)
                    }
                }

                // 卡片外缘 0.5dp 发丝描边
                drawRoundRect(
                    color = scheme.outlineVariant.copy(alpha = 0.75f),
                    topLeft = Offset(phoneRect.left, phoneRect.top),
                    size = Size(phoneRect.width, phoneRect.height),
                    cornerRadius = CornerRadius(innerCornerPx, innerCornerPx),
                    style = Stroke(width = 0.7.dp.toPx()),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 在指定矩形内绘制 DSH Go 同款微缩手机界面：
 * 大气渐变 + 双环境光晕 + 微妙底纹 + 悬浮顶栏胶囊 + 右侧用户气泡 + 三行回复条 + 底部输入条与主色发送键。
 */
internal fun DrawScope.drawMiniPhoneScreen(
    bounds: Rect,
    appearance: KiyoriResolvedAppearance,
) {
    val mist = appearance.mistBackdropColors
    val scheme = appearance.colorScheme
    val w = bounds.width
    val h = bounds.height
    if (w <= 1f || h <= 1f) return
    val ox = bounds.left
    val oy = bounds.top

    // 1. 大气背景渐变
    val bgBrush = when (appearance.backdropGradient) {
        KiyoriBackdropGradient.VERTICAL -> Brush.verticalGradient(
            colors = listOf(mist.backdropTop, mist.backdropBottom),
            startY = oy,
            endY = oy + h,
        )
        KiyoriBackdropGradient.HORIZONTAL -> Brush.horizontalGradient(
            colors = listOf(mist.backdropTop, mist.backdropBottom),
            startX = ox,
            endX = ox + w,
        )
        KiyoriBackdropGradient.DIAGONAL -> Brush.linearGradient(
            colors = listOf(mist.backdropTop, mist.backdropBottom),
            start = Offset(ox, oy),
            end = Offset(ox + w, oy + h),
        )
        KiyoriBackdropGradient.RADIAL -> Brush.radialGradient(
            colors = listOf(mist.backdropTop, mist.backdropBottom),
            center = Offset(ox + w * 0.5f, oy + h * 0.25f),
            radius = max(w, h),
        )
    }
    drawRect(brush = bgBrush, topLeft = Offset(ox, oy), size = Size(w, h))

    // 2. 双环境光晕
    val (pCenter, sCenter) = when (appearance.glowLayout) {
        KiyoriGlowLayout.CORNERS ->
            Offset(ox + w * 0.92f, oy + h * 0.05f) to Offset(ox + w * 0.06f, oy + h * 0.94f)
        KiyoriGlowLayout.TOP ->
            Offset(ox + w * 0.50f, oy + h * 0.05f) to Offset(ox + w * 0.20f, oy + h * 0.24f)
        KiyoriGlowLayout.BOTTOM ->
            Offset(ox + w * 0.50f, oy + h * 0.95f) to Offset(ox + w * 0.80f, oy + h * 0.78f)
        KiyoriGlowLayout.CENTER ->
            Offset(ox + w * 0.50f, oy + h * 0.42f) to Offset(ox + w * 0.50f, oy + h * 0.62f)
    }
    if (mist.glowPrimary.alpha > 0.01f) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mist.glowPrimary, Color.Transparent),
                center = pCenter,
                radius = h * 0.68f,
            ),
            radius = h * 0.68f,
            center = pCenter,
        )
    }
    if (mist.glowSecondary.alpha > 0.01f) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mist.glowSecondary, Color.Transparent),
                center = sCenter,
                radius = h * 0.60f,
            ),
            radius = h * 0.60f,
            center = sCenter,
        )
    }

    // 3. 轻底纹示意
    if (appearance.backdropPattern != KiyoriBackdropPattern.NONE && appearance.backdropPatternOpacity > 0.005f) {
        val patternColor = appearance.backdropPatternInk.copy(
            alpha = (appearance.backdropPatternOpacity * 1.5f).coerceIn(0.03f, 0.22f),
        )
        val step = (w * 0.14f).coerceAtLeast(6f)
        when (appearance.backdropPattern) {
            KiyoriBackdropPattern.DOTS, KiyoriBackdropPattern.GRAIN -> {
                var py = oy + step * 0.6f
                while (py < oy + h) {
                    var px = ox + step * 0.6f
                    while (px < ox + w) {
                        drawCircle(patternColor, radius = 0.9f, center = Offset(px, py))
                        px += step
                    }
                    py += step
                }
            }
            KiyoriBackdropPattern.GRID -> {
                var px = ox + step
                while (px < ox + w) {
                    drawLine(patternColor, Offset(px, oy), Offset(px, oy + h), strokeWidth = 0.6f)
                    px += step
                }
                var py = oy + step
                while (py < oy + h) {
                    drawLine(patternColor, Offset(ox, py), Offset(ox + w, py), strokeWidth = 0.6f)
                    py += step
                }
            }
            KiyoriBackdropPattern.LINES, KiyoriBackdropPattern.WAVES -> {
                var py = oy + step
                while (py < oy + h) {
                    drawLine(patternColor, Offset(ox, py), Offset(ox + w, py), strokeWidth = 0.6f)
                    py += step
                }
            }
            KiyoriBackdropPattern.DIAGONAL -> {
                var start = -h
                while (start < w + h) {
                    drawLine(patternColor, Offset(ox + start, oy), Offset(ox + start + h, oy + h), strokeWidth = 0.6f)
                    start += step
                }
            }
            KiyoriBackdropPattern.CROSS -> {
                val arm = 2.2f
                var py = oy + step * 0.7f
                while (py < oy + h) {
                    var px = ox + step * 0.7f
                    while (px < ox + w) {
                        drawLine(patternColor, Offset(px - arm, py), Offset(px + arm, py), strokeWidth = 0.6f)
                        drawLine(patternColor, Offset(px, py - arm), Offset(px, py + arm), strokeWidth = 0.6f)
                        px += step
                    }
                    py += step
                }
            }
            KiyoriBackdropPattern.NONE -> Unit
        }
    }

    val unit = w / 100f
    val chromeFill = mist.chromeFallbackFill
    val chromeEdge = mist.chromeHairline
    val edgeStroke = Stroke(width = max(0.6f, 0.5.dp.toPx()))

    // 4. 顶栏悬浮胶囊
    val headerW = 46f * unit
    val headerH = 9f * unit
    val headerTopLeft = Offset(ox + (w - headerW) / 2f, oy + 9f * unit)
    drawRoundRect(
        color = chromeFill,
        topLeft = headerTopLeft,
        size = Size(headerW, headerH),
        cornerRadius = CornerRadius(headerH / 2f, headerH / 2f),
    )
    drawRoundRect(
        color = chromeEdge,
        topLeft = headerTopLeft,
        size = Size(headerW, headerH),
        cornerRadius = CornerRadius(headerH / 2f, headerH / 2f),
        style = edgeStroke,
    )

    val ink = scheme.onSurface.copy(alpha = if (appearance.isDark) 0.28f else 0.20f)
    val bubbleFill = if (appearance.isDark) appearance.accent.bubbleDark else appearance.accent.bubble

    // 5. 右侧用户气泡 + 内部文字条
    val bubbleW = 46f * unit
    val bubbleH = 15f * unit
    val bubbleR = (6f * unit * appearance.config.cornerScale.coerceIn(0.25f, 1.4f))
    val bubbleLeft = ox + w - 10f * unit - bubbleW
    val bubbleTop = oy + 28f * unit
    drawRoundRect(
        color = bubbleFill,
        topLeft = Offset(bubbleLeft, bubbleTop),
        size = Size(bubbleW, bubbleH),
        cornerRadius = CornerRadius(bubbleR, bubbleR),
    )
    drawRoundRect(
        color = ink,
        topLeft = Offset(bubbleLeft + 7f * unit, bubbleTop + 5.5f * unit),
        size = Size(30f * unit, 4f * unit),
        cornerRadius = CornerRadius(2f * unit, 2f * unit),
    )

    // 6. 左侧助手回复条
    val barH = 4.4f * unit
    val barR = CornerRadius(barH / 2f, barH / 2f)
    drawRoundRect(ink, Offset(ox + 10f * unit, oy + 52f * unit), Size(66f * unit, barH), barR)
    drawRoundRect(ink, Offset(ox + 10f * unit, oy + 61f * unit), Size(76f * unit, barH), barR)
    drawRoundRect(ink, Offset(ox + 10f * unit, oy + 70f * unit), Size(48f * unit, barH), barR)

    // 7. 底部输入条与主色发送圆钮
    val compH = 15f * unit
    val compLeft = ox + 8f * unit
    val compTop = oy + h - 8f * unit - compH
    val compW = w - 16f * unit
    drawRoundRect(
        color = chromeFill,
        topLeft = Offset(compLeft, compTop),
        size = Size(compW, compH),
        cornerRadius = CornerRadius(compH / 2f, compH / 2f),
    )
    drawRoundRect(
        color = chromeEdge,
        topLeft = Offset(compLeft, compTop),
        size = Size(compW, compH),
        cornerRadius = CornerRadius(compH / 2f, compH / 2f),
        style = edgeStroke,
    )
    val sendRadius = (compH / 2f - 2.6f * unit).coerceAtLeast(2.5f)
    drawCircle(
        color = scheme.primary,
        radius = sendRadius,
        center = Offset(compLeft + compW - compH / 2f, compTop + compH / 2f),
    )
}

// ── 6 套 OKLCH 预设 + 第 7 槽自定义色环 ──────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KiyoriPalettePicker(
    config: KiyoriGlobalAppearanceConfig,
    hasActivePack: Boolean,
    isDark: Boolean,
    onSelectPreset: (KiyoriAppAccent) -> Unit,
    onSelectCustom: () -> Unit,
) {
    val customAccent = remember(config.customAccentArgb) {
        KiyoriAppAccent.derive(Color(config.customAccentArgb))
    }
    val wheelColors = remember(isDark) { buildGuardedHueWheelColors(isDark) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        val compactFlow = maxWidth < 360.dp
        if (compactFlow) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriAppAccent.presets.forEach { preset ->
                    val chosen = !hasActivePack &&
                        config.accentSource == KiyoriAccentSource.PRESET &&
                        config.accentPresetId == preset.id
                    AccentSwatchItem(
                        label = preset.labelZh,
                        color = preset.seedFor(isDark),
                        selected = chosen,
                        wheelColors = null,
                        onClick = { onSelectPreset(preset) },
                        modifier = Modifier.width(50.dp),
                    )
                }
                AccentSwatchItem(
                    label = "自定义",
                    color = customAccent.seedFor(isDark),
                    selected = !hasActivePack && config.accentSource == KiyoriAccentSource.CUSTOM,
                    wheelColors = wheelColors,
                    onClick = onSelectCustom,
                    modifier = Modifier.width(50.dp),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                KiyoriAppAccent.presets.forEach { preset ->
                    val chosen = !hasActivePack &&
                        config.accentSource == KiyoriAccentSource.PRESET &&
                        config.accentPresetId == preset.id
                    AccentSwatchItem(
                        label = preset.labelZh,
                        color = preset.seedFor(isDark),
                        selected = chosen,
                        wheelColors = null,
                        onClick = { onSelectPreset(preset) },
                        modifier = Modifier.weight(1f),
                    )
                }
                AccentSwatchItem(
                    label = "自定义",
                    color = customAccent.seedFor(isDark),
                    selected = !hasActivePack && config.accentSource == KiyoriAccentSource.CUSTOM,
                    wheelColors = wheelColors,
                    onClick = onSelectCustom,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AccentSwatchItem(
    label: String,
    color: Color,
    selected: Boolean,
    wheelColors: List<Color>?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val ringAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "swatchRingAlpha",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.onSurfaceVariant,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "swatchLabelColor",
    )
    val holeColor = mist.cardFallbackFill
    val edgeColor = scheme.onSurface.copy(alpha = 0.10f)

    Column(
        modifier = modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 48.dp)
            .kiyoriPressableScale(interaction, inScrollable = true)
            .clip(KiyoriUiShapes.small)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                this.selected = selected
                this.contentDescription = "配色 $label"
                this.stateDescription = if (selected) "已选中" else "未选中"
            }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(modifier = Modifier.size(40.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val discRadius = 15.dp.toPx()
            val ringGap = 2.5.dp.toPx()
            val ringWidth = 2.dp.toPx()

            if (ringAlpha > 0.01f) {
                drawCircle(
                    color = color.copy(alpha = ringAlpha),
                    radius = discRadius + ringGap + ringWidth / 2f,
                    center = center,
                    style = Stroke(width = ringWidth),
                )
            }

            if (wheelColors == null) {
                drawCircle(color = color, radius = discRadius, center = center)
            } else {
                drawCircle(
                    brush = Brush.sweepGradient(colors = wheelColors, center = center),
                    radius = discRadius,
                    center = center,
                )
                drawCircle(color = holeColor, radius = discRadius * 0.62f, center = center)
                drawCircle(color = color, radius = discRadius * 0.44f, center = center)
            }

            drawCircle(
                color = edgeColor,
                radius = discRadius - 0.3.dp.toPx(),
                center = center,
                style = Stroke(width = 0.6.dp.toPx()),
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

// ── 自定义 OKLCH 色相面板与可复用 OKLCH 色相滑轨 ─────────────────────────────

@Composable
private fun KiyoriCustomAccentPanel(
    customArgb: Int,
    isDark: Boolean,
    onPickArgb: (argb: Int, recordUndo: Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val derived = remember(customArgb) { KiyoriAppAccent.derive(Color(customArgb)) }
    val activeSeed = derived.seedFor(isDark)
    val initialHue = remember(customArgb) { KiyoriOklch.fromColor(Color(customArgb)).h.toFloat() }
    val contrastOnSeed = remember(activeSeed, derived, isDark) {
        val fg = if (isDark) derived.onSeedDark else derived.onSeed
        kiyoriWcagContrastRatio(fg, activeSeed)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 2.dp, end = 16.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 色号与对比度实时指示
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(activeSeed),
                )
                Text(
                    text = "${KiyoriThemePack.formatThemeHexColor(activeSeed.toArgb())} · ${initialHue.roundToInt()}°",
                    style = KiyoriTextStyles.mono(MaterialTheme.typography.labelMedium),
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
            }
            KiyoriStatusChip(
                text = String.format(Locale.US, "WCAG %.1f:1", contrastOnSeed),
                tone = if (contrastOnSeed >= 4.5f) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.ORANGE,
            )
        }

        // 感知均匀 OKLCH 0..360° 交互式色相滑轨
        KiyoriOklchHueSlider(
            hue = initialHue,
            isDark = isDark,
            onHueChange = { nextHue, isFinal ->
                val color = KiyoriAppAccent.hueColor(nextHue.toDouble())
                onPickArgb(color.toArgb(), isFinal)
            },
        )

        // 6 枚 WCAG 守卫推荐色胶囊
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CURATED_HUE_SUGGESTIONS.forEach { item ->
                val rawColor = remember(item) { KiyoriAppAccent.hueColor(item.hue, chroma = item.chroma) }
                val rawArgb = rawColor.toArgb()
                val guarded = remember(rawArgb, isDark) {
                    KiyoriAppAccent.derive(rawColor).seedFor(isDark)
                }
                val isSelected = customArgb == rawArgb
                CuratedHueChip(
                    label = item.label,
                    color = guarded,
                    selected = isSelected,
                    onClick = { onPickArgb(rawArgb, true) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * 感知均匀的 OKLCH 0..360° 连续色相滑轨（被配色面板与主题工坊共用）。
 * 轨道逐 15° 采样 WCAG 守卫后的真实主题色，拖拽时 80ms 节流即时响应，松手精确落定。
 */
@Composable
internal fun KiyoriOklchHueSlider(
    hue: Float,
    isDark: Boolean,
    onHueChange: (hue: Float, isFinal: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val trackColors = remember(isDark) { buildGuardedHueWheelColors(isDark) }
    var draggingHue by remember { mutableStateOf<Float?>(null) }
    var lastDispatchMs by remember { mutableLongStateOf(0L) }

    val displayHue = (draggingHue ?: hue).let { h ->
        val mod = h % 360f
        if (mod < 0f) mod + 360f else mod
    }
    val currentGuarded = remember(displayHue, isDark) {
        KiyoriAppAccent.derive(KiyoriAppAccent.hueColor(displayHue.toDouble())).seedFor(isDark)
    }
    val knobRimColor = if (isDark) scheme.onSurface else Color.White

    fun resolveHueFromX(x: Float, widthPx: Float, padPx: Float): Float {
        val usable = (widthPx - 2f * padPx).coerceAtLeast(1f)
        return (((x - padPx) / usable).coerceIn(0f, 1f)) * 360f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .semantics {
                contentDescription = "OKLCH 色相滑轨"
                stateDescription = "${displayHue.roundToInt()}度"
            }
            .pointerInput(isDark) {
                val padPx = 14.dp.toPx()
                detectTapGestures { offset ->
                    val next = resolveHueFromX(offset.x, size.width.toFloat(), padPx)
                    draggingHue = null
                    onHueChange(next, true)
                }
            }
            .pointerInput(isDark) {
                val padPx = 14.dp.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val next = resolveHueFromX(offset.x, size.width.toFloat(), padPx)
                        draggingHue = next
                        lastDispatchMs = System.currentTimeMillis()
                        onHueChange(next, false)
                    },
                    onDragCancel = {
                        draggingHue = null
                    },
                    onDragEnd = {
                        val finalVal = draggingHue
                        draggingHue = null
                        if (finalVal != null) {
                            onHueChange(finalVal, true)
                        }
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val next = resolveHueFromX(change.position.x, size.width.toFloat(), padPx)
                        draggingHue = next
                        val now = System.currentTimeMillis()
                        if (now - lastDispatchMs >= 80L) {
                            lastDispatchMs = now
                            onHueChange(next, false)
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
        ) {
            val knobRadius = 13.dp.toPx()
            val trackHeight = 12.dp.toPx()
            val pad = knobRadius
            val trackLeft = pad - trackHeight / 2f
            val trackWidth = (size.width - 2f * pad + trackHeight).coerceAtLeast(trackHeight)
            val trackTop = (size.height - trackHeight) / 2f

            // OKLCH 守卫渐变轨道
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = trackColors,
                    startX = trackLeft,
                    endX = trackLeft + trackWidth,
                ),
                topLeft = Offset(trackLeft, trackTop),
                size = Size(trackWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
            )
            // 轨道轻描边
            drawRoundRect(
                color = scheme.onSurface.copy(alpha = 0.08f),
                topLeft = Offset(trackLeft, trackTop),
                size = Size(trackWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
                style = Stroke(width = 0.6.dp.toPx()),
            )

            // 拖拽圆钮
            val fraction = (displayHue / 360f).coerceIn(0f, 1f)
            val cx = pad + fraction * (size.width - 2f * pad)
            val cy = size.height / 2f
            // 轻阴影
            drawCircle(
                color = Color.Black.copy(alpha = if (isDark) 0.40f else 0.16f),
                radius = knobRadius + 1.dp.toPx(),
                center = Offset(cx, cy + 1.2.dp.toPx()),
            )
            // 外环
            drawCircle(
                color = knobRimColor,
                radius = knobRadius,
                center = Offset(cx, cy),
            )
            // 内芯（当前守卫后强调色）
            drawCircle(
                color = currentGuarded,
                radius = knobRadius - 3.5.dp.toPx(),
                center = Offset(cx, cy),
            )
        }
    }
}

@Composable
private fun CuratedHueChip(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val ringAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "curatedHueRing",
    )

    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .kiyoriPressableScale(interaction, inScrollable = true)
            .clip(KiyoriUiShapes.small)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                this.selected = selected
                this.contentDescription = "推荐色 $label"
            }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(modifier = Modifier.size(30.dp)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = 10.dp.toPx()
            if (ringAlpha > 0.01f) {
                drawCircle(
                    color = color.copy(alpha = ringAlpha),
                    radius = r + 3.dp.toPx(),
                    center = c,
                    style = Stroke(width = 1.8.dp.toPx()),
                )
            }
            drawCircle(color = color, radius = r, center = c)
            drawCircle(
                color = scheme.onSurface.copy(alpha = 0.09f),
                radius = r - 0.3.dp.toPx(),
                center = c,
                style = Stroke(width = 0.5.dp.toPx()),
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) scheme.primary else scheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 生成 0..360° 步进 15° 的 WCAG 守卫色环颜色序列。 */
internal fun buildGuardedHueWheelColors(isDark: Boolean): List<Color> =
    (0..360 step 15).map { deg ->
        val raw = KiyoriAppAccent.hueColor((deg % 360).toDouble())
        KiyoriAppAccent.derive(raw).seedFor(isDark)
    }

// ── 系统壁纸动态取色行 ───────────────────────────────────────────────────────

@Composable
private fun KiyoriWallpaperAccentRow(
    state: WallpaperColorState,
    isWallpaperActive: Boolean,
    isDark: Boolean,
    storedWallpaperArgb: Int?,
    onToggleWallpaper: (Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val scheme = MaterialTheme.colorScheme
    val effectiveArgb = state.extractedArgb ?: storedWallpaperArgb
    val guardedSeed = remember(effectiveArgb, isDark) {
        effectiveArgb?.let { KiyoriAppAccent.derive(Color(it)).seedFor(isDark) }
    }
    val canEnable = effectiveArgb != null && !state.loading

    val subtitle = when {
        state.loading -> "正在读取当前系统壁纸主色调…"
        effectiveArgb != null && guardedSeed != null -> {
            val hex = KiyoriThemePack.formatThemeHexColor(guardedSeed.toArgb())
            "提取主色 $hex，自动推导深浅中性色阶与对比度"
        }
        else -> state.reason ?: "当前系统壁纸未提供可提取色彩或受权限限制"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    color = guardedSeed?.copy(alpha = 0.16f) ?: scheme.surfaceContainerHighest,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (guardedSeed != null) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(guardedSeed),
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Wallpaper,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "跟随壁纸取色",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }

        IconButton(
            onClick = onRefresh,
            enabled = !state.loading,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = "重新读取壁纸颜色",
                tint = colors.secondaryText,
                modifier = Modifier.size(18.dp),
            )
        }

        KiyoriSwitch(
            checked = isWallpaperActive && canEnable,
            onCheckedChange = if (canEnable) onToggleWallpaper else null,
            enabled = canEnable,
            accentColor = guardedSeed ?: colors.accent,
        )
    }
}

/**
 * 在后台线程安全读取 Android 8.1+ / Android 12+ 系统壁纸主色；
 * 权限受限或动态壁纸无色彩回调时如实返回不可用原因，绝不伪造颜色。
 */
private fun extractSystemWallpaperAccent(context: Context): WallpaperColorState {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
        return WallpaperColorState(
            loading = false,
            extractedArgb = null,
            reason = "需要 Android 8.1 及以上系统才能读取壁纸主色",
        )
    }
    return try {
        val manager = WallpaperManager.getInstance(context.applicationContext)
        val wpColors = manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        val primary = wpColors?.primaryColor?.toArgb() ?: wpColors?.secondaryColor?.toArgb()
        if (primary != null) {
            WallpaperColorState(loading = false, extractedArgb = primary)
        } else {
            WallpaperColorState(
                loading = false,
                extractedArgb = null,
                reason = "当前动态壁纸或系统服务未提供主色调，请切换静态壁纸后重试",
            )
        }
    } catch (_: SecurityException) {
        WallpaperColorState(
            loading = false,
            extractedArgb = null,
            reason = "系统安全策略限制了壁纸取色访问，可改用上方自定义色相",
        )
    } catch (_: Throwable) {
        WallpaperColorState(
            loading = false,
            extractedArgb = null,
            reason = "当前设备暂不支持壁纸取色",
        )
    }
}

// ── 5 态表面材质选择器 ───────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KiyoriSurfacePresetSelector(
    selectedPreset: KiyoriThemeSurfacePreset,
    overriddenByPack: Boolean,
    isDark: Boolean,
    onSelectPreset: (KiyoriThemeSurfacePreset) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "表面材质风格",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
            )
            if (overriddenByPack) {
                KiyoriStatusChip(
                    text = "主题包设定",
                    tone = KiyoriSemanticTone.PURPLE,
                )
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KiyoriThemeSurfacePreset.entries.forEach { preset ->
                SurfacePresetVisualChip(
                    preset = preset,
                    selected = preset == selectedPreset,
                    isDark = isDark,
                    onClick = { onSelectPreset(preset) },
                )
            }
        }
    }
}

@Composable
private fun SurfacePresetVisualChip(
    preset: KiyoriThemeSurfacePreset,
    selected: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val borderColor by animateColorAsState(
        targetValue = if (selected) scheme.primary else mist.cardHairline,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "surfaceChipBorder",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer.copy(alpha = 0.55f) else mist.sunkenFill,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "surfaceChipBg",
    )

    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .kiyoriPressableScale(interaction, inScrollable = true)
            .clip(KiyoriUiShapes.control)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                this.selected = selected
                this.contentDescription = "${surfacePresetLabel(preset)} ${surfacePresetShortCode(preset)}"
            },
        shape = KiyoriUiShapes.control,
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else KiyoriSurfaceTokens.outlineWidth, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 26×20dp 迷你材质质感示意
            Canvas(modifier = Modifier.size(width = 26.dp, height = 20.dp)) {
                val r = 5.dp.toPx()
                val cr = CornerRadius(r, r)
                when (preset) {
                    KiyoriThemeSurfacePreset.GLASS -> {
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                colors = listOf(mist.backdropTop, mist.glowPrimary.copy(alpha = 0.45f)),
                            ),
                            cornerRadius = cr,
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (isDark) 0.14f else 0.62f),
                            topLeft = Offset(3.dp.toPx(), 3.dp.toPx()),
                            size = Size(size.width - 6.dp.toPx(), size.height - 6.dp.toPx()),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (isDark) 0.35f else 0.90f),
                            cornerRadius = cr,
                            style = Stroke(width = 0.9.dp.toPx()),
                        )
                    }
                    KiyoriThemeSurfacePreset.PAPER -> {
                        drawRoundRect(
                            color = if (isDark) Color(0xFF28241F) else Color(0xFFF6F1E6),
                            cornerRadius = cr,
                        )
                        drawRoundRect(
                            color = (if (isDark) Color(0xFFD8CEBE) else Color(0xFF9C8F7A)).copy(alpha = 0.45f),
                            cornerRadius = cr,
                            style = Stroke(width = 0.9.dp.toPx()),
                        )
                    }
                    KiyoriThemeSurfacePreset.FLAT -> {
                        drawRoundRect(
                            color = scheme.surfaceContainerHigh,
                            cornerRadius = cr,
                        )
                    }
                    KiyoriThemeSurfacePreset.OUTLINED -> {
                        drawRoundRect(
                            color = Color.Transparent,
                            cornerRadius = cr,
                        )
                        drawRoundRect(
                            color = if (selected) scheme.primary else scheme.outline,
                            cornerRadius = cr,
                            style = Stroke(width = 1.2.dp.toPx()),
                        )
                    }
                    KiyoriThemeSurfacePreset.ELEVATED -> {
                        drawRoundRect(
                            color = Color.Black.copy(alpha = if (isDark) 0.45f else 0.15f),
                            topLeft = Offset(1.dp.toPx(), 2.dp.toPx()),
                            size = Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()),
                            cornerRadius = cr,
                        )
                        drawRoundRect(
                            color = if (isDark) scheme.surfaceContainerHighest else Color.White,
                            topLeft = Offset(0f, 0f),
                            size = Size(size.width - 1.dp.toPx(), size.height - 2.dp.toPx()),
                            cornerRadius = cr,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = surfacePresetLabel(preset),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) scheme.primary else scheme.onSurface,
                )
                Text(
                    text = surfacePresetShortCode(preset),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}
