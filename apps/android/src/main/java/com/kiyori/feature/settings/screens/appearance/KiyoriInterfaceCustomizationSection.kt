package com.kiyori.feature.settings.screens.appearance

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import com.kiyori.design.theme.KiyoriDynamicMediaAccentPolicy
import com.kiyori.design.theme.KiyoriFeatureIconStyle
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriPressableMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTableTintMode
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressableScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.ui.components.settings.KiyoriSettingsSwitchRow
import kotlin.math.roundToInt

/**
 * 界面定制区块（对齐 DSH Go `interface_page.dart` + `tile_style_picker.dart`，全部绑定 Kiyori 真实能力）：
 * 1. 字体与排版（全局字体与缩放倍率）
 * 2. 功能图标样式 4 格实时预览选择器（柔彩底色 / 单色极简 / 线框描边 / 饱和胶囊）
 * 3. 布局与信息密度（紧凑信息密度 / 隐藏状态栏 / 显示帧率监测）
 * 4. 动画与触感（界面过渡动效 / 减弱动效与缩放 / 交互触感反馈）
 * 5. 表格与代码显示（DSH Go 3 档 TableTint + 58×38dp Canvas 2×3 实时微缩表格预览）
 * 6. 阅读与媒体全局显示（音乐封面氛围取色策略 + 对话样式与背景入口）
 */
@Composable
internal fun KiyoriInterfaceCustomizationSection(
    config: KiyoriGlobalAppearanceConfig,
    fontScale: Float,
    statusBarHidden: Boolean,
    enableNavigationAnimation: Boolean,
    showFpsCounter: Boolean,
    showChatAppearanceLink: Boolean,
    onUpdateConfig: (next: KiyoriGlobalAppearanceConfig, recordUndo: Boolean, notice: String?) -> Unit,
    onStatusBarHiddenChange: (Boolean) -> Unit,
    onNavigationAnimationChange: (Boolean) -> Unit,
    onShowFpsCounterChange: (Boolean) -> Unit,
    onOpenGlobalFont: () -> Unit,
    onOpenChatAppearance: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val fontScalePercent = "${(fontScale * 100f).roundToInt()}%"

    Column(modifier = Modifier.fillMaxWidth()) {
        // ── 1. 字体与排版 ──────────────────────────────────────────────────────
        KiyoriSettingsSection(
            title = "字体与排版",
            footer = "字号缩放与自定义字体将同步至主界面、工具箱、文档阅读及扩展进程。",
        ) {
            KiyoriSettingsNavRow(
                title = "全局字体与字号缩放",
                subtitle = "选择系统字体、衬线/等宽或导入本地 TTF/OTF 字体并调节全局缩放",
                value = fontScalePercent,
                icon = Icons.Outlined.FormatSize,
                tinted = false,
                onClick = onOpenGlobalFont,
            )
        }

        // ── 2. 功能图标样式（4 格实时预览瓷砖） ────────────────────────────────
        KiyoriSettingsSection(
            title = "功能图标样式",
            footer = "统一设置中心、工具箱、抽屉与浏览器菜单的图标底托呈现风格，默认保留柔彩底。",
            modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.APPEARANCE_ICON_STYLE, cornerRadius = 20.dp),
        ) {
            KiyoriFeatureIconStylePicker(
                selectedStyle = config.featureIconStyle,
                colorMode = config.featureIconColorMode,
                onSelectStyle = { style ->
                    onUpdateConfig(
                        config.copy(featureIconStyle = style),
                        true,
                        null,
                    )
                },
            )
        }

        // ── 2.2 功能图标色彩策略（全站彩色图标统一着色规则） ─────────────────────
        KiyoriSettingsSection(
            title = "功能图标色彩",
            footer = "相同图标跨页面自动保持一致语义色；也可一键切换为主题同色系或主题单色，工具箱/文件首页/负一屏仍支持长按单改。",
        ) {
            KiyoriFeatureIconColorModePicker(
                selectedMode = config.featureIconColorMode,
                onSelectMode = { mode ->
                    onUpdateConfig(
                        config.copy(featureIconColorMode = mode),
                        true,
                        null,
                    )
                },
            )
        }

        // ── 2.5 顶栏图标色彩倾向（全站顶栏唯一着色策略） ─────────────────────────
        KiyoriSettingsSection(
            title = "顶栏图标色彩",
            footer = "默认按当前主题色相自动调和为低饱和墨色（如蓝雾下的通透蓝灰线框）；长按任意无文字顶栏图标可查看名称提示。",
        ) {
            KiyoriTopBarIconTintPicker(
                selectedMode = config.topBarIconTintMode,
                onSelectMode = { mode ->
                    onUpdateConfig(
                        config.copy(topBarIconTintMode = mode),
                        true,
                        null,
                    )
                },
            )
        }

        // ── 3. 布局与信息密度 ──────────────────────────────────────────────────
        KiyoriSettingsSection(
            title = "布局与信息密度",
            modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.APPEARANCE_COMPACT_DENSITY, cornerRadius = 20.dp),
        ) {
            KiyoriSettingsSwitchRow(
                title = "紧凑信息密度",
                description = "收紧列表行高与分组卡片间距，在单屏内展示更多条目",
                checked = config.compactDensity,
                onCheckedChange = { compact ->
                    onUpdateConfig(config.copy(compactDensity = compact), true, null)
                },
            )
            KiyoriSettingsRowDivider(hasLeadingIcon = false)
            KiyoriSettingsSwitchRow(
                title = "隐藏状态栏",
                description = "全屏沉浸展示内容区，向下轻滑屏幕顶部可临时呼出系统状态栏",
                checked = statusBarHidden,
                onCheckedChange = onStatusBarHiddenChange,
            )
            KiyoriSettingsRowDivider(hasLeadingIcon = false)
            KiyoriSettingsSwitchRow(
                title = "显示帧率监测",
                description = "在屏幕角落悬浮实时帧率计数，便于观察动画流畅度与渲染开销",
                checked = showFpsCounter,
                onCheckedChange = onShowFpsCounterChange,
            )
        }

        // ── 4. 动画与触感 ──────────────────────────────────────────────────────
        KiyoriSettingsSection(
            title = "动画与触感",
            footer = "开启「减弱动效与缩放」后，按压微缩放、弹窗位移动效与页面滑动将退化为克制淡变。",
            modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.APPEARANCE_HAPTICS, cornerRadius = 20.dp),
        ) {
            KiyoriSettingsSwitchRow(
                title = "界面过渡动效",
                description = "启用页面切换、导航转场与工具切换动画",
                checked = enableNavigationAnimation,
                onCheckedChange = onNavigationAnimationChange,
            )
            KiyoriSettingsRowDivider(hasLeadingIcon = false)
            KiyoriSettingsSwitchRow(
                title = "减弱动效与缩放",
                description = "禁用按压缩放与空间位移动效，与系统无障碍动画偏好叠加生效",
                checked = config.reduceMotion,
                onCheckedChange = { reduce ->
                    onUpdateConfig(config.copy(reduceMotion = reduce), true, null)
                },
            )
            KiyoriSettingsRowDivider(hasLeadingIcon = false)
            KiyoriSettingsSwitchRow(
                title = "交互触感反馈",
                description = "在切换开关、选中选项卡及触发关键操作时提供轻触震动反馈",
                checked = config.hapticsEnabled,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    }
                    onUpdateConfig(config.copy(hapticsEnabled = enabled), true, null)
                },
            )
        }

        // ── 5. 表格与代码显示（DSH Go 3 档 TableTint 实时微缩表格） ─────────────
        KiyoriSettingsSection(
            title = "表格与代码显示",
            footer = "缩略图与正文 Markdown 表格共用同一套配色，深浅模式下对比度自动适配。",
            modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.APPEARANCE_TABLE_TINT, cornerRadius = 20.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
                KiyoriTableTintMode.entries.forEachIndexed { index, mode ->
                    if (index > 0) {
                        KiyoriSettingsRowDivider(hasLeadingIcon = false)
                    }
                    TableTintOptionRow(
                        mode = mode,
                        selected = config.tableTintMode == mode,
                        onClick = {
                            onUpdateConfig(config.copy(tableTintMode = mode), true, null)
                        },
                    )
                }
            }
        }

        // ── 6. 阅读与媒体全局显示 ──────────────────────────────────────────────
        KiyoriSettingsSection(
            title = "阅读与媒体全局显示",
            footer = "控制音乐播放器与媒体页的专辑封面氛围着色策略，避免与全局外观冲突。",
        ) {
            Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
                KiyoriDynamicMediaAccentPolicy.entries.forEachIndexed { index, policy ->
                    if (index > 0) {
                        KiyoriSettingsRowDivider(hasLeadingIcon = false)
                    }
                    DynamicMediaAccentOptionRow(
                        policy = policy,
                        selected = config.dynamicMediaAccent == policy,
                        onClick = {
                            onUpdateConfig(config.copy(dynamicMediaAccent = policy), true, null)
                        },
                    )
                }
            }

            if (showChatAppearanceLink) {
                KiyoriSettingsRowDivider(hasLeadingIcon = false)
                KiyoriSettingsNavRow(
                    title = "对话样式与背景",
                    subtitle = "自定义 AI 对话气泡、背景图、透明顶栏与输入框外观",
                    icon = Icons.Outlined.Palette,
                    tinted = false,
                    onClick = onOpenChatAppearance,
                )
            }
        }
    }
}

// ── 4 格功能图标样式选择器（对齐 DSH Go TileStylePicker） ────────────────────

@Composable
private fun KiyoriTopBarIconTintPicker(
    selectedMode: com.kiyori.design.theme.KiyoriTopBarIconTintMode,
    onSelectMode: (com.kiyori.design.theme.KiyoriTopBarIconTintMode) -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
    val options = listOf(
        Triple(com.kiyori.design.theme.KiyoriTopBarIconTintMode.THEME_TINTED, "主题调和", "随主题自动推导"),
        Triple(com.kiyori.design.theme.KiyoriTopBarIconTintMode.MONOCHROME, "经典黑白", "纯净中性对比"),
        Triple(com.kiyori.design.theme.KiyoriTopBarIconTintMode.SEMANTIC_COLOR, "语义彩色", "按功能角色区分"),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        options.forEach { (mode, title, subtitle) ->
            val selected = mode == selectedMode
            val sampleTints = when (mode) {
                com.kiyori.design.theme.KiyoriTopBarIconTintMode.THEME_TINTED -> {
                    val primaryInk = resolved?.let {
                        com.kiyori.design.theme.resolveKiyoriTopBarIconInks(
                            isDark = it.isDark,
                            accent = it.accent,
                            colorScheme = scheme,
                            mode = com.kiyori.design.theme.KiyoriTopBarIconTintMode.THEME_TINTED,
                        ).first
                    } ?: com.kiyori.design.theme.kiyoriTopBarIconPrimary()
                    listOf(primaryInk, primaryInk, primaryInk)
                }
                com.kiyori.design.theme.KiyoriTopBarIconTintMode.MONOCHROME ->
                    listOf(scheme.onSurface, scheme.onSurface, scheme.onSurface)
                com.kiyori.design.theme.KiyoriTopBarIconTintMode.SEMANTIC_COLOR -> listOf(
                    KiyoriSemanticTone.BLUE.resolveColors().icon,
                    KiyoriSemanticTone.ORANGE.resolveColors().icon,
                    KiyoriSemanticTone.PURPLE.resolveColors().icon,
                )
            }
            val interaction = remember { MutableInteractionSource() }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .kiyoriPressableScale(interaction)
                    .clip(KiyoriUiShapes.card)
                    .selectable(
                        selected = selected,
                        interactionSource = interaction,
                        indication = ripple(bounded = true),
                        role = Role.RadioButton,
                        onClick = { onSelectMode(mode) },
                    ),
                shape = KiyoriUiShapes.card,
                color = if (selected) scheme.primary.copy(alpha = 0.11f) else mistColors.sunkenFill,
                border = BorderStroke(
                    width = if (selected) 1.5.dp else KiyoriSurfaceTokens.outlineWidth,
                    color = if (selected) scheme.primary else mistColors.cardHairline,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Language, null, Modifier.size(16.dp), tint = sampleTints[0])
                        Icon(Icons.Outlined.Folder, null, Modifier.size(16.dp), tint = sampleTints[1])
                        Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp), tint = sampleTints[2])
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) scheme.primary else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun KiyoriFeatureIconColorModePicker(
    selectedMode: com.kiyori.design.theme.KiyoriFeatureIconColorMode,
    onSelectMode: (com.kiyori.design.theme.KiyoriFeatureIconColorMode) -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
    val isDark = resolved?.isDark ?: resolveKiyoriIsDarkSurface(scheme)
    val baseSwatches = listOf(
        com.kiyori.design.theme.resolveKiyoriIconColors(com.kiyori.design.theme.KiyoriIconRole.BROWSER, isDark),
        com.kiyori.design.theme.resolveKiyoriIconColors(com.kiyori.design.theme.KiyoriIconRole.AUDIO, isDark),
        com.kiyori.design.theme.resolveKiyoriIconColors(com.kiyori.design.theme.KiyoriIconRole.READING, isDark),
    )
    val options = listOf(
        Triple(com.kiyori.design.theme.KiyoriFeatureIconColorMode.SEMANTIC_MULTI, "语义多色", "跨页一致身份色"),
        Triple(com.kiyori.design.theme.KiyoriFeatureIconColorMode.THEME_HARMONY, "主题同色系", "随主题色相展开"),
        Triple(com.kiyori.design.theme.KiyoriFeatureIconColorMode.THEME_MONO, "主题单色", "全站克制统一"),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        options.forEach { (mode, title, subtitle) ->
            val selected = mode == selectedMode
            val resolvedSwatches = baseSwatches.map { base ->
                com.kiyori.design.theme.resolveKiyoriFeatureIconColors(
                    base = base,
                    colorMode = mode,
                    isDark = isDark,
                    accent = resolved?.accent,
                    surfaceTint = mistColors.cardFill,
                )
            }
            val interaction = remember { MutableInteractionSource() }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .kiyoriPressableScale(interaction)
                    .clip(KiyoriUiShapes.card)
                    .selectable(
                        selected = selected,
                        interactionSource = interaction,
                        indication = ripple(bounded = true),
                        role = Role.RadioButton,
                        onClick = { onSelectMode(mode) },
                    ),
                shape = KiyoriUiShapes.card,
                color = if (selected) scheme.primary.copy(alpha = 0.11f) else mistColors.sunkenFill,
                border = BorderStroke(
                    width = if (selected) 1.5.dp else KiyoriSurfaceTokens.outlineWidth,
                    color = if (selected) scheme.primary else mistColors.cardHairline,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val previewIcons = listOf(
                            Icons.Outlined.Language,
                            Icons.Outlined.MusicNote,
                            Icons.Outlined.Folder,
                        )
                        previewIcons.forEachIndexed { idx, icon ->
                            val swatch = resolvedSwatches[idx]
                            Surface(
                                modifier = Modifier.size(20.dp),
                                shape = RoundedCornerShape(6.dp),
                                color = swatch.container,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(icon, null, Modifier.size(12.dp), tint = swatch.icon)
                                }
                            }
                        }
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) scheme.primary else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun KiyoriFeatureIconStylePicker(
    selectedStyle: KiyoriFeatureIconStyle,
    colorMode: com.kiyori.design.theme.KiyoriFeatureIconColorMode,
    onSelectStyle: (KiyoriFeatureIconStyle) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        KiyoriFeatureIconStyle.entries.forEach { style ->
            FeatureIconStyleTile(
                style = style,
                colorMode = colorMode,
                selected = style == selectedStyle,
                onClick = { onSelectStyle(style) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun FeatureIconStyleTile(
    style: KiyoriFeatureIconStyle,
    colorMode: com.kiyori.design.theme.KiyoriFeatureIconColorMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val borderColor by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = if (isDark) 0.55f else 0.72f),
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "featureIconBorder",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.onSurfaceVariant,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "featureIconLabel",
    )
    val label = featureIconStyleLabel(style)

    val sampleIcons: List<Pair<ImageVector, KiyoriSemanticTone>> = remember {
        listOf(
            Icons.Outlined.Terminal to KiyoriSemanticTone.BLUE,
            Icons.Outlined.AutoAwesome to KiyoriSemanticTone.PURPLE,
            Icons.Outlined.Folder to KiyoriSemanticTone.ORANGE,
            Icons.Outlined.MusicNote to KiyoriSemanticTone.GREEN,
        )
    }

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
                this.contentDescription = "功能图标样式 $label"
                this.stateDescription = if (selected) "已选中" else "未选中"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = KiyoriUiShapes.card,
            color = if (isDark) Color.White.copy(alpha = 0.05f) else scheme.onSurface.copy(alpha = 0.04f),
            border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniStyledIconCell(sampleIcons[0].first, sampleIcons[0].second, style, colorMode)
                    MiniStyledIconCell(sampleIcons[1].first, sampleIcons[1].second, style, colorMode)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniStyledIconCell(sampleIcons[2].first, sampleIcons[2].second, style, colorMode)
                    MiniStyledIconCell(sampleIcons[3].first, sampleIcons[3].second, style, colorMode)
                }
            }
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

@Composable
private fun MiniStyledIconCell(
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    style: KiyoriFeatureIconStyle,
    colorMode: com.kiyori.design.theme.KiyoriFeatureIconColorMode,
) {
    val scheme = MaterialTheme.colorScheme
    val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
    val isDark = resolved?.isDark ?: resolveKiyoriIsDarkSurface(scheme)
    val rawColors = com.kiyori.ui.components.kiyoriIconColors(icon, tone)
    val toneColors = com.kiyori.design.theme.resolveKiyoriFeatureIconColors(
        base = rawColors,
        colorMode = colorMode,
        isDark = isDark,
        accent = resolved?.accent,
        surfaceTint = kiyoriMistBackdropColors().cardFill,
    )
    val containerColor = when (style) {
        KiyoriFeatureIconStyle.SOFT_TINTED -> toneColors.container
        KiyoriFeatureIconStyle.MONOCHROME -> scheme.surfaceContainerHighest.copy(alpha = 0.85f)
        KiyoriFeatureIconStyle.OUTLINED -> Color.Transparent
        KiyoriFeatureIconStyle.VIBRANT_SOLID -> toneColors.icon
    }
    val iconTint = when (style) {
        KiyoriFeatureIconStyle.SOFT_TINTED -> toneColors.icon
        KiyoriFeatureIconStyle.MONOCHROME -> com.kiyori.design.theme.kiyoriTopBarIconPrimary()
        KiyoriFeatureIconStyle.OUTLINED -> toneColors.icon
        KiyoriFeatureIconStyle.VIBRANT_SOLID -> Color.White
    }
    val border = when (style) {
        KiyoriFeatureIconStyle.OUTLINED -> BorderStroke(1.dp, toneColors.icon.copy(alpha = 0.65f))
        else -> null
    }
    val shape = when (style) {
        KiyoriFeatureIconStyle.VIBRANT_SOLID -> KiyoriUiShapes.pill
        else -> RoundedCornerShape(7.dp)
    }

    Surface(
        modifier = Modifier.size(22.dp),
        shape = shape,
        color = containerColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

// ── DSH Go 3 档 TableTint 单选行与 58×38dp Canvas 2×3 微缩表格 ───────────────

@Composable
private fun TableTintOptionRow(
    mode: KiyoriTableTintMode,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = LocalKiyoriSettingsColors.current
    val title = tableTintModeLabel(mode)
    val subtitle = when (mode) {
        KiyoriTableTintMode.FOLLOW -> "表头柔和着色、数据行保持通透，贴合当前主题材质"
        KiyoriTableTintMode.FILL -> "表头与隔行均填充浅色底纹，宽表横向扫读更易对齐"
        KiyoriTableTintMode.NONE -> "仅保留细腻表格线框，去除全部底色填充，极简清爽"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(if (selected) scheme.primary.copy(alpha = 0.06f) else Color.Transparent)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics {
                stateDescription = if (selected) "已选中" else "未选中"
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) colors.accent else colors.primaryText,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }

        TableTintMiniPreview(
            mode = mode,
            selected = selected,
        )

        Icon(
            imageVector = if (selected) Icons.Outlined.RadioButtonChecked else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) scheme.primary else colors.mutedIcon,
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * 58×38dp Canvas 2 列 × 3 行实时微缩表格示意图（精确移植自 DSH Go `_TableTintPreview`）。
 */
@Composable
private fun TableTintMiniPreview(
    mode: KiyoriTableTintMode,
    selected: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val headerFill: Color? = when (mode) {
        KiyoriTableTintMode.NONE -> null
        KiyoriTableTintMode.FOLLOW, KiyoriTableTintMode.FILL ->
            scheme.primaryContainer.copy(alpha = 0.55f)
    }
    val stripeFill: Color? = when (mode) {
        KiyoriTableTintMode.FILL -> scheme.onSurface.copy(alpha = 0.06f)
        KiyoriTableTintMode.FOLLOW, KiyoriTableTintMode.NONE -> null
    }
    val gridColor = scheme.outlineVariant
    val borderColor = if (selected) scheme.primary else scheme.outlineVariant
    val borderWidthDp = if (selected) 1.5.dp else 0.9.dp

    Canvas(modifier = Modifier.size(width = 58.dp, height = 38.dp)) {
        val cornerPx = 5.dp.toPx()
        val rect = Rect(Offset.Zero, size)
        val outlinePath = Path().apply {
            addRoundRect(RoundRect(rect, CornerRadius(cornerPx, cornerPx)))
        }
        val rowH = size.height / 3f

        clipPath(outlinePath) {
            drawRect(color = mist.cardFallbackFill)
            if (headerFill != null) {
                drawRect(
                    color = headerFill,
                    topLeft = Offset.Zero,
                    size = Size(size.width, rowH),
                )
            }
            if (stripeFill != null) {
                drawRect(
                    color = stripeFill,
                    topLeft = Offset(0f, rowH * 2f),
                    size = Size(size.width, rowH),
                )
            }
            val gridStroke = 0.75.dp.toPx()
            // 中间竖线
            drawLine(
                color = gridColor,
                start = Offset(size.width / 2f, 0f),
                end = Offset(size.width / 2f, size.height),
                strokeWidth = gridStroke,
            )
            // 两条横线
            drawLine(
                color = gridColor,
                start = Offset(0f, rowH),
                end = Offset(size.width, rowH),
                strokeWidth = gridStroke,
            )
            drawLine(
                color = gridColor,
                start = Offset(0f, rowH * 2f),
                end = Offset(size.width, rowH * 2f),
                strokeWidth = gridStroke,
            )
        }

        val strokePx = borderWidthDp.toPx()
        val half = strokePx / 2f
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(half, half),
            size = Size(size.width - strokePx, size.height - strokePx),
            cornerRadius = CornerRadius(cornerPx - half, cornerPx - half),
            style = Stroke(width = strokePx),
        )
    }
}

// ── 音乐封面氛围取色策略单选行 ───────────────────────────────────────────────

@Composable
private fun DynamicMediaAccentOptionRow(
    policy: KiyoriDynamicMediaAccentPolicy,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = LocalKiyoriSettingsColors.current
    val title = dynamicMediaAccentLabel(policy)
    val subtitle = when (policy) {
        KiyoriDynamicMediaAccentPolicy.FOLLOW_GLOBAL -> "音乐播放器与媒体页严格遵循全局配色与主题包"
        KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT -> "仅在播放页背景叠加克制的专辑封面氛围微光"
        KiyoriDynamicMediaAccentPolicy.OFF -> "完全禁用专辑封面取色，保持绝对统一的界面色阶"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .background(if (selected) scheme.primary.copy(alpha = 0.06f) else Color.Transparent)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics {
                stateDescription = if (selected) "已选中" else "未选中"
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) colors.accent else colors.primaryText,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }

        Icon(
            imageVector = if (selected) Icons.Outlined.RadioButtonChecked else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) scheme.primary else colors.mutedIcon,
            modifier = Modifier.size(22.dp),
        )
    }
}
