package com.kiyori.feature.settings.screens.appearance

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FilterTiltShift
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lens
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriLiquidGlassConfig
import com.kiyori.design.theme.KiyoriLiquidGlassPreset
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.isLiquidGlassSupported
import com.kiyori.design.theme.kiyoriFloatingLiquidGlass
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressableScale
import com.kiyori.design.theme.kiyoriTopBarIconPrimary
import com.kiyori.design.theme.rememberIsPowerSaveMode
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.ui.components.KiyoriActionTooltip
import com.kiyori.ui.components.KiyoriSwitch
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.roundToInt

/**
 * 专属「玻璃效果」实时光学调节页（对标液态玻璃精调面板）：
 * - 顶部彩色圆阵 + 悬浮真实液态玻璃 3 格胶囊与独立 `+` 圆钮，支持拖动查看 60fps 动态折射；
 * - 内置预设条（当前参数 / 晨雾柔霜 / 曜石黑金 / 极光冰晶 / 琥珀琉璃）；
 * - 透明度 / 模糊 / 折射高度 / 折射量 4 个精调滑块 + 景深 / 色散 2 个光效开关 + 省电模式降级保护。
 */
@Composable
internal fun KiyoriLiquidGlassSettingsPage(
    glassConfig: KiyoriLiquidGlassConfig,
    onUpdateGlass: (KiyoriLiquidGlassConfig) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val scheme = MaterialTheme.colorScheme
    val mistColors = kiyoriMistBackdropColors()
    val hostDark = resolveKiyoriIsDarkSurface(scheme)
    var previewDark by remember(hostDark) { mutableStateOf(hostDark) }
    val normalized = glassConfig.normalized()
    val supported = isLiquidGlassSupported()
    val powerSaveNow = rememberIsPowerSaveMode()

    val pageScrollState = rememberScrollState()
    val statusBarTop = androidx.compose.ui.platform.LocalDensity.current.run {
        WindowInsets.safeDrawing.getTop(this).toDp()
    }
    com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox(
        modifier = modifier.fillMaxSize(),
        glassConfig = normalized,
        content = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scheme.background)
                    .kiyoriMistBackdrop(mistColors)
                    .verticalScroll(pageScrollState)
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.height(statusBarTop + 62.dp))

                // ── 实时折射预览舞台 ──────────────────────────────────────────────
                LiquidGlassPreviewStage(
                    glassConfig = normalized.copy(enabled = true),
                    previewDark = previewDark,
                )

            if (!supported) {
                Text(
                    text = "当前系统低于 Android 13，实时透镜折射与色散将自动降级为柔和微霜玻璃。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            } else if (normalized.reduceInPowerSave && powerSaveNow) {
                Text(
                    text = "系统当前处于省电模式，已自动关闭实时模糊与折射，保留微霜质感。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            // ── 预设胶囊条 ───────────────────────────────────────────────────
            LiquidGlassPresetStrip(
                config = normalized,
                onSelectPreset = { preset -> onUpdateGlass(preset.applyTo(normalized)) },
            )

            // ── 4 个核心光学滑块卡片 ─────────────────────────────────────────
            LiquidGlassSliderCard(
                icon = Icons.Outlined.WaterDrop,
                title = "透明度",
                valueLabel = "${normalized.opacityPercent}%",
                value = normalized.opacityPercent.toFloat(),
                valueRange = 0f..70f,
                onValueChange = { raw ->
                    val next = raw.roundToInt().coerceIn(0, 70)
                    if (next != normalized.opacityPercent) {
                        onUpdateGlass(
                            normalized.copy(
                                presetId = KiyoriLiquidGlassConfig.PRESET_CUSTOM,
                                opacityPercent = next,
                            ),
                        )
                    }
                },
            )

            LiquidGlassSliderCard(
                icon = Icons.Outlined.BlurOn,
                title = "模糊",
                valueLabel = "${normalized.blurDp.roundToInt()}dp",
                value = normalized.blurDp,
                valueRange = 0f..24f,
                onValueChange = { raw ->
                    val next = raw.roundToInt().coerceIn(0, 24).toFloat()
                    if (next != normalized.blurDp) {
                        onUpdateGlass(
                            normalized.copy(
                                presetId = KiyoriLiquidGlassConfig.PRESET_CUSTOM,
                                blurDp = next,
                            ),
                        )
                    }
                },
            )

            LiquidGlassSliderCard(
                icon = Icons.Outlined.Lens,
                title = "折射高度",
                valueLabel = "${normalized.refractionHeightDp.roundToInt()}dp",
                value = normalized.refractionHeightDp,
                valueRange = 0f..32f,
                onValueChange = { raw ->
                    val next = raw.roundToInt().coerceIn(0, 32).toFloat()
                    if (next != normalized.refractionHeightDp) {
                        onUpdateGlass(
                            normalized.copy(
                                presetId = KiyoriLiquidGlassConfig.PRESET_CUSTOM,
                                refractionHeightDp = next,
                            ),
                        )
                    }
                },
            )

            LiquidGlassSliderCard(
                icon = Icons.Outlined.Waves,
                title = "折射量",
                valueLabel = "${normalized.refractionAmountDp.roundToInt()}dp",
                value = normalized.refractionAmountDp,
                valueRange = 0f..48f,
                onValueChange = { raw ->
                    val next = raw.roundToInt().coerceIn(0, 48).toFloat()
                    if (next != normalized.refractionAmountDp) {
                        onUpdateGlass(
                            normalized.copy(
                                presetId = KiyoriLiquidGlassConfig.PRESET_CUSTOM,
                                refractionAmountDp = next,
                            ),
                        )
                    }
                },
            )

            // ── 景深 / 色散 并排开关 ─────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiquidGlassToggleHalfCard(
                    icon = Icons.Outlined.FilterTiltShift,
                    title = "景深",
                    checked = normalized.depthEffect,
                    onCheckedChange = { checked ->
                        onUpdateGlass(
                            normalized.copy(
                                presetId = KiyoriLiquidGlassConfig.PRESET_CUSTOM,
                                depthEffect = checked,
                            ),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
                LiquidGlassToggleHalfCard(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "色散",
                    checked = normalized.chromaticAberration,
                    onCheckedChange = { checked ->
                        onUpdateGlass(
                            normalized.copy(
                                presetId = KiyoriLiquidGlassConfig.PRESET_CUSTOM,
                                chromaticAberration = checked,
                            ),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            // ── 省电模式降级保护 ─────────────────────────────────────────────
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = mistColors.cardFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = scheme.onSurfaceVariant,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "省电模式降低效果",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "系统开启省电模式时关闭实时模糊与折射，保留悬浮布局与微霜质感",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    KiyoriSwitch(
                        checked = normalized.reduceInPowerSave,
                        onCheckedChange = { checked ->
                            onUpdateGlass(normalized.copy(reduceInPowerSave = checked))
                        },
                        accentColor = scheme.primary,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            }
        },
        overlay = {
            val isDarkSurface = resolveKiyoriIsDarkSurface(scheme)
            val glassTint = if (isDarkSurface) mistColors.cardFallbackFill else Color.White
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassHeaderCircleButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    label = "返回",
                    glassConfig = normalized,
                    onClick = onBack,
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = if (normalized.enabled) {
                        Modifier.kiyoriFloatingLiquidGlass(
                            shape = CircleShape,
                            containerColor = glassTint,
                            glassConfig = normalized,
                            shadowElevation = 6.dp,
                            borderWidth = 0.75.dp,
                        )
                    } else {
                        Modifier
                            .clip(CircleShape)
                            .background(mistColors.cardFill)
                    },
                ) {
                    Text(
                        text = "玻璃效果",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                GlassHeaderCircleButton(
                    icon = if (previewDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    label = if (previewDark) "切换浅色预览" else "切换深色预览",
                    glassConfig = normalized,
                    onClick = { previewDark = !previewDark },
                )
                Spacer(Modifier.width(8.dp))
                GlassHeaderCircleButton(
                    icon = Icons.Outlined.Refresh,
                    label = "恢复默认玻璃参数",
                    glassConfig = normalized,
                    onClick = { onUpdateGlass(KiyoriLiquidGlassConfig(enabled = normalized.enabled)) },
                )
            }
        },
    )
}

@Composable
private fun GlassHeaderCircleButton(
    icon: ImageVector,
    label: String,
    glassConfig: KiyoriLiquidGlassConfig,
    onClick: () -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    val ink = kiyoriTopBarIconPrimary()
    val isDarkSurface = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    KiyoriActionTooltip(label) {
        if (glassConfig.enabled) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .kiyoriPressableScale(interaction)
                    .kiyoriFloatingLiquidGlass(
                        shape = CircleShape,
                        containerColor = if (isDarkSurface) mistColors.cardFallbackFill else Color.White,
                        glassConfig = glassConfig,
                        shadowElevation = 6.dp,
                        borderWidth = 0.75.dp,
                    )
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interaction,
                        indication = ripple(bounded = true),
                        role = Role.Button,
                        onClick = onClick,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp), tint = ink)
            }
        } else {
            Surface(
                modifier = Modifier
                    .size(42.dp)
                    .kiyoriPressableScale(interaction)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interaction,
                        indication = ripple(bounded = true),
                        role = Role.Button,
                        onClick = onClick,
                    ),
                shape = CircleShape,
                color = mistColors.cardFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
                tonalElevation = 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp), tint = ink)
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassPreviewStage(
    glassConfig: KiyoriLiquidGlassConfig,
    previewDark: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val stageBg = if (previewDark) Color(0xFF10131A) else Color(0xFFFAFBFD)
    val glassTint = if (previewDark) Color(0xFF1D2230) else Color.White
    val activeIconInk = if (previewDark) Color(0xFF7BB8FF) else scheme.primary
    val inactiveIconInk = if (previewDark) Color(0xFFE2E8F0) else Color(0xFF1E293B)
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }

    val circlePalette = remember {
        listOf(
            Color(0xFFE91E63) to Color.White,
            Color(0xFF63C5F8) to Color(0xFF0E1B2B),
            Color(0xFFFB8C00) to Color.White,
            Color(0xFFF44336) to Color.White,
            Color(0xFFFFD600) to Color(0xFF1F1B0A),
            Color(0xFF34B857) to Color.White,
            Color(0xFF1976D2) to Color.White,
        )
    }
    val previewBackdrop = if (isLiquidGlassSupported()) rememberLayerBackdrop() else null
    val presetLabel = KiyoriLiquidGlassConfig.labelForPreset(glassConfig.presetId)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(214.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(stageBg)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { _, dragAmount ->
                    dragOffsetPx = (dragOffsetPx + dragAmount).coerceIn(-120f, 120f)
                }
            },
    ) {
        // 背景高饱和彩色圆阵（兄弟级采样源，支持左右拖动实时观察透镜折射变形）
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (previewBackdrop != null) Modifier.layerBackdrop(previewBackdrop) else Modifier)
                .background(stageBg)
                .graphicsLayer { translationX = dragOffsetPx }
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            repeat(3) { rowIdx ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    circlePalette.forEachIndexed { colIdx, (bg, fg) ->
                        val shifted = circlePalette[(colIdx + rowIdx) % circlePalette.size]
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(shifted.first),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "12",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = shifted.second,
                            )
                        }
                    }
                }
            }
        }

        // 兄弟级悬浮液态玻璃胶囊底栏 + 独立 `+` 玻璃圆钮
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides previewBackdrop) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .kiyoriFloatingLiquidGlass(
                            shape = CircleShape,
                            containerColor = glassTint,
                            glassConfig = glassConfig,
                            shadowElevation = 14.dp,
                            borderWidth = 1.dp,
                            backdropOverride = previewBackdrop,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 64.dp, height = 42.dp)
                                .clip(CircleShape)
                                .background(activeIconInk.copy(alpha = if (previewDark) 0.24f else 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Home, null, Modifier.size(22.dp), tint = activeIconInk)
                        }
                        Box(Modifier.size(width = 56.dp, height = 42.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Hub, null, Modifier.size(22.dp), tint = inactiveIconInk)
                        }
                        Box(Modifier.size(width = 56.dp, height = 42.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.PersonOutline, null, Modifier.size(22.dp), tint = inactiveIconInk)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .kiyoriFloatingLiquidGlass(
                            shape = CircleShape,
                            containerColor = glassTint,
                            glassConfig = glassConfig,
                            shadowElevation = 14.dp,
                            borderWidth = 1.dp,
                            backdropOverride = previewBackdrop,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(24.dp), tint = activeIconInk)
                }
            }

            // 左下角实时参数状态徽章
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp),
                shape = CircleShape,
                color = (if (previewDark) Color(0xFF141820) else Color.White).copy(alpha = 0.84f),
                tonalElevation = 0.dp,
            ) {
                Text(
                    text = "当前参数 · $presetLabel · 左右拖动预览",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (previewDark) Color(0xFFE2E8F0) else Color(0xFF1E293B),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun LiquidGlassPresetStrip(
    config: KiyoriLiquidGlassConfig,
    onSelectPreset: (KiyoriLiquidGlassPreset) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val mistColors = kiyoriMistBackdropColors()
    val isCustom = config.presetId == KiyoriLiquidGlassConfig.PRESET_CUSTOM ||
        KiyoriLiquidGlassConfig.presetById(config.presetId) == null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = if (isCustom) scheme.primaryContainer else mistColors.cardFill,
            border = BorderStroke(
                width = if (isCustom) 1.2.dp else KiyoriSurfaceTokens.outlineWidth,
                color = if (isCustom) scheme.primary.copy(alpha = 0.45f) else mistColors.cardHairline,
            ),
            tonalElevation = 0.dp,
        ) {
            Text(
                text = "当前参数",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isCustom) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isCustom) scheme.onPrimaryContainer else scheme.onSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        KiyoriLiquidGlassConfig.presets.forEach { preset ->
            val selected = !isCustom && config.presetId == preset.id
            val interaction = remember { MutableInteractionSource() }
            Surface(
                modifier = Modifier
                    .kiyoriPressableScale(interaction)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interaction,
                        indication = ripple(bounded = true),
                        role = Role.RadioButton,
                        onClick = { onSelectPreset(preset) },
                    ),
                shape = CircleShape,
                color = if (selected) scheme.primaryContainer else mistColors.cardFill,
                border = BorderStroke(
                    width = if (selected) 1.2.dp else KiyoriSurfaceTokens.outlineWidth,
                    color = if (selected) scheme.primary.copy(alpha = 0.45f) else mistColors.cardHairline,
                ),
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(preset.swatchColor),
                    )
                    Text(
                        text = preset.labelZh,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassSliderCard(
    icon: ImageVector,
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = mistColors.cardFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = scheme.onSurface)
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = valueLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                )
            }
            Spacer(Modifier.height(4.dp))
            Slider(
                value = value.coerceIn(valueRange.start, valueRange.endInclusive),
                onValueChange = onValueChange,
                valueRange = valueRange,
                colors = SliderDefaults.colors(
                    thumbColor = scheme.primary,
                    activeTrackColor = scheme.primary,
                    inactiveTrackColor = scheme.primary.copy(alpha = 0.16f),
                ),
            )
        }
    }
}

@Composable
private fun LiquidGlassToggleHalfCard(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = mistColors.cardFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = scheme.onSurface)
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            KiyoriSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                accentColor = scheme.primary,
            )
        }
    }
}
