package com.kiyori.feature.settings.screens.appearance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriAppAccent
import com.kiyori.design.theme.KiyoriAppearancePreviewController
import com.kiyori.design.theme.KiyoriBackdropGradient
import com.kiyori.design.theme.KiyoriBackdropPattern
import com.kiyori.design.theme.KiyoriCornerStyle
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriGlowLayout
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriOklch
import com.kiyori.design.theme.KiyoriResolvedAppearance
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriThemePack
import com.kiyori.design.theme.KiyoriThemePackLibrary
import com.kiyori.design.theme.KiyoriThemePackValidationException
import com.kiyori.design.theme.KiyoriThemePackValidator
import com.kiyori.design.theme.KiyoriThemePaletteSpec
import com.kiyori.design.theme.KiyoriThemePreviewDraft
import com.kiyori.design.theme.KiyoriThemeShapeSpec
import com.kiyori.design.theme.KiyoriThemeSurfacePreset
import com.kiyori.design.theme.KiyoriThemeSurfaceSpec
import com.kiyori.design.theme.KiyoriThemeTypographySpec
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriAppearance
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriSheetHeader
import com.kiyori.ui.components.KiyoriSheetIconButton
import com.kiyori.ui.components.KiyoriSliderRow
import com.kiyori.ui.components.KiyoriStatusChip
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class StudioPreviewSurface(val label: String) {
    SETTINGS("设置"),
    CHAT("AI 对话"),
    FILES("文件列表"),
    READER("阅读"),
}

private enum class StudioSectionId(val title: String) {
    BASICS("基本信息"),
    PALETTE("色彩与光晕"),
    SURFACE("材质、底纹与渐变"),
    SHAPES_TYPE("圆角形态与排版"),
    JSON_CHECK("实时 JSON 与校验"),
}

/**
 * 主题工坊创作器（对齐 DSH Go `theme_studio_sheet.dart`）：
 * - 运行在 `KiyoriModalBottomDrawer` 中，带脏改动退出拦截确认，防止意外滑动或返回丢失创作进度；
 * - 顶部固定 **多界面实时微缩预览**（设置 / AI 对话 / 文件列表 / 阅读 + 浅色/深色切换），完全基于
 *   [resolveKiyoriAppearance] 真实解析草稿主题包；
 * - 底部显式动作栏：`实时预览`（推送到全局 [KiyoriAppearancePreviewController] 不写盘）、
 *   `保存并应用`（经 [KiyoriThemePackLibrary.saveCustomPack] 严格校验落盘）、`取消`。
 */
@Composable
internal fun KiyoriThemeStudioSheet(
    initialPack: KiyoriThemePack?,
    editingExisting: Boolean,
    existingPublicIds: Set<String>,
    appliedConfig: KiyoriGlobalAppearanceConfig,
    packLibrary: KiyoriThemePackLibrary,
    onSavedAndApplied: (KiyoriThemePack) -> Unit,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    KiyoriSettingsTheme {
        KiyoriThemeStudioSheetContent(
            initialPack = initialPack,
            editingExisting = editingExisting,
            existingPublicIds = existingPublicIds,
            appliedConfig = appliedConfig,
            packLibrary = packLibrary,
            onSavedAndApplied = onSavedAndApplied,
            onDismiss = onDismiss,
            onMessage = onMessage,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KiyoriThemeStudioSheetContent(
    initialPack: KiyoriThemePack?,
    editingExisting: Boolean,
    existingPublicIds: Set<String>,
    appliedConfig: KiyoriGlobalAppearanceConfig,
    packLibrary: KiyoriThemePackLibrary,
    onSavedAndApplied: (KiyoriThemePack) -> Unit,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val initialSystemDark = resolveKiyoriIsDarkSurface(scheme)

    // 计算初始草稿字段
    val starterName = remember(initialPack, editingExisting) {
        when {
            initialPack == null -> "我的晨雾主题"
            editingExisting -> initialPack.displayName("zh")
            else -> "${initialPack.displayName("zh")} 定制版"
        }
    }
    val starterPublicId = remember(initialPack, editingExisting, existingPublicIds) {
        val base = when {
            initialPack == null -> "my-mist-theme"
            editingExisting -> KiyoriThemePack.publicThemeIdFor(initialPack.id)
            else -> "${KiyoriThemePack.publicThemeIdFor(initialPack.id)}-remix"
        }
        if (editingExisting || base !in existingPublicIds) {
            slugifyThemePackId(base)
        } else {
            var n = 2
            var candidate = slugifyThemePackId("$base-$n")
            while (candidate in existingPublicIds && n < 99) {
                n += 1
                candidate = slugifyThemePackId("$base-$n")
            }
            candidate
        }
    }

    var packName by remember { mutableStateOf(starterName) }
    var packId by remember { mutableStateOf(starterPublicId) }
    var idManuallyEdited by remember { mutableStateOf(editingExisting) }
    var packDesc by remember { mutableStateOf(initialPack?.description ?: "在主题工坊中自由定制的 Kiyori 主题包。") }

    val initialSeedColor = Color(initialPack?.palette?.seed ?: 0xFF256DB0.toInt())
    val initialDarkSeedColor = Color(
        initialPack?.palette?.seedDark ?: KiyoriAppAccent.derive(initialSeedColor).seedDark.toArgb(),
    )
    var lightHue by remember { mutableDoubleStateOf(KiyoriOklch.fromColor(initialSeedColor).h) }
    var darkHue by remember { mutableDoubleStateOf(KiyoriOklch.fromColor(initialDarkSeedColor).h) }
    var tintChroma by remember { mutableDoubleStateOf(initialPack?.palette?.tintChroma ?: 0.85) }
    var glowOpacity by remember { mutableDoubleStateOf(initialPack?.palette?.glowOpacity ?: 0.78) }

    var surfacePreset by remember { mutableStateOf(initialPack?.surfaces?.preset ?: KiyoriThemeSurfacePreset.GLASS) }
    var backdropPattern by remember { mutableStateOf(initialPack?.surfaces?.pattern ?: KiyoriBackdropPattern.NONE) }
    var patternOpacity by remember { mutableDoubleStateOf(initialPack?.surfaces?.patternOpacity ?: 0.06) }
    var backdropGradient by remember {
        mutableStateOf(initialPack?.surfaces?.backdropGradient ?: KiyoriBackdropGradient.VERTICAL)
    }
    var glowLayout by remember { mutableStateOf(initialPack?.surfaces?.glowLayout ?: KiyoriGlowLayout.CORNERS) }

    var cornerScale by remember { mutableDoubleStateOf(initialPack?.shapes?.cornerScale ?: 1.0) }
    var cornerStyle by remember { mutableStateOf(initialPack?.shapes?.cornerStyle ?: KiyoriCornerStyle.SQUIRCLE) }
    var uiFontRole by remember { mutableStateOf(initialPack?.typography?.uiFont ?: "system") }
    var readingFontRole by remember { mutableStateOf(initialPack?.typography?.readingFont ?: "system") }

    var previewDark by remember { mutableStateOf(initialSystemDark) }
    var previewSurface by remember { mutableStateOf(StudioPreviewSurface.CHAT) }
    var expandedSections by remember {
        mutableStateOf(setOf(StudioSectionId.BASICS, StudioSectionId.PALETTE))
    }
    var saving by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    // 构建实时草稿主题包（自动保留编辑对象的既有覆盖与非工坊字段）
    val draftPack = remember(
        packName, packId, packDesc, lightHue, darkHue, tintChroma, glowOpacity,
        surfacePreset, backdropPattern, patternOpacity, backdropGradient, glowLayout,
        cornerScale, cornerStyle, uiFontRole, readingFontRole, initialPack,
    ) {
        val lightSeed = KiyoriAppAccent.hueColor(lightHue)
        val darkSeed = KiyoriAppAccent.derive(KiyoriAppAccent.hueColor(darkHue)).seedDark
        val safeId = packId.trim()
        val safeName = packName.trim().ifEmpty { "未命名主题" }
        val basePalette = initialPack?.palette ?: KiyoriThemePaletteSpec()
        val baseSurfaces = initialPack?.surfaces ?: KiyoriThemeSurfaceSpec()
        val baseShapes = initialPack?.shapes ?: KiyoriThemeShapeSpec()
        val baseTypography = initialPack?.typography ?: KiyoriThemeTypographySpec()

        KiyoriThemePack(
            id = safeId,
            name = safeName,
            titleZh = safeName,
            titleEn = initialPack?.titleEn,
            description = packDesc.trim(),
            tags = listOf(surfacePresetLabel(surfacePreset), backdropPatternLabel(backdropPattern))
                .filter { it != "无底纹" }
                .distinct(),
            author = initialPack?.author,
            license = initialPack?.license ?: "MIT",
            builtIn = false,
            palette = basePalette.copy(
                seed = lightSeed.toArgb(),
                seedDark = darkSeed.toArgb(),
                tintHue = lightHue,
                tintChroma = tintChroma,
                glowOpacity = glowOpacity,
                // 若用户在工坊中调整色相，清理可能锁死主色的旧 light/dark primary 覆盖以免改色无效
                light = basePalette.light.withToken("primary", null),
                dark = basePalette.dark.withToken("primary", null),
            ),
            surfaces = baseSurfaces.copy(
                preset = surfacePreset,
                pattern = backdropPattern,
                patternOpacity = patternOpacity,
                backdropGradient = backdropGradient,
                glowLayout = glowLayout,
            ),
            typography = baseTypography.copy(
                uiFont = uiFontRole,
                readingFont = readingFontRole,
                headingFont = readingFontRole,
            ),
            shapes = baseShapes.copy(
                cornerScale = cornerScale,
                cornerStyle = cornerStyle,
            ),
            components = initialPack?.components ?: com.kiyori.design.theme.KiyoriThemeComponentSpec(),
            emptyState = initialPack?.emptyState ?: com.kiyori.design.theme.KiyoriThemeEmptyStateSpec(),
            folderPath = if (editingExisting) initialPack?.folderPath else null,
        )
    }

    val initialSnapshotJson = remember { draftPack.toPrettyJson() }
    val draftJson = remember(draftPack) { draftPack.toPrettyJson() }
    val isDirty = draftJson != initialSnapshotJson

    // 实时 Schema 1 严格校验结果
    val validationError: String? = remember(packName, packId, draftJson, editingExisting, existingPublicIds) {
        when {
            packName.trim().isEmpty() -> "请输入主题名称（1～120 字符）"
            !KiyoriThemePack.isValidThemeId(packId.trim()) ->
                "主题 ID 仅允许小写字母、数字与连字符（例如：forest-mist）"
            !editingExisting && packId.trim() in existingPublicIds ->
                "本地已存在同 ID 主题包「${packId.trim()}」，请更换 ID 或进入该主题编辑"
            else -> runCatching {
                KiyoriThemePackValidator.validateStandaloneJson(draftJson)
                null
            }.getOrElse { err ->
                (err as? KiyoriThemePackValidationException)
                    ?.let(::themePackValidationMessage)
                    ?: (err.message ?: "Schema 校验失败")
            }
        }
    }

    val previewAppearance = remember(draftPack, previewDark, appliedConfig) {
        resolveKiyoriAppearance(
            config = appliedConfig.copy(activeThemePackId = draftPack.id),
            isDark = previewDark,
            activePack = draftPack,
            isPreview = true,
        )
    }

    fun randomizeInspiration() {
        val h = Random.nextDouble(0.0, 360.0)
        lightHue = h
        darkHue = (h + Random.nextDouble(-14.0, 14.0) + 360.0) % 360.0
        tintChroma = Random.nextDouble(0.25, 1.15)
        glowOpacity = Random.nextDouble(0.25, 0.95)
        surfacePreset = KiyoriThemeSurfacePreset.entries.random()
        backdropPattern = KiyoriBackdropPattern.entries.random()
        backdropGradient = KiyoriBackdropGradient.entries.random()
        glowLayout = KiyoriGlowLayout.entries.random()
        cornerScale = ((Random.nextDouble(0.4, 1.4) * 10.0).roundToInt() / 10.0)
        cornerStyle = KiyoriCornerStyle.entries.random()
    }

    fun pushLivePreview(dismissDrawer: () -> Unit) {
        if (validationError != null) {
            onMessage(validationError)
            return
        }
        val localPreviewPack = draftPack.copy(
            id = KiyoriThemePack.userThemeIdFor(packId.trim()),
        )
        KiyoriAppearancePreviewController.startPreview(
            KiyoriThemePreviewDraft(
                config = appliedConfig.copy(activeThemePackId = localPreviewPack.id),
                previewPack = localPreviewPack,
                label = draftPack.displayName("zh"),
            ),
        )
        onMessage("已将「${draftPack.displayName("zh")}」推送至全局实时预览")
        dismissDrawer()
    }

    fun saveAndApply(dismissDrawer: () -> Unit) {
        if (saving) return
        if (validationError != null) {
            onMessage(validationError)
            return
        }
        scope.launch {
            saving = true
            try {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        packLibrary.saveCustomPack(
                            pack = draftPack,
                            replaceExisting = editingExisting,
                        )
                    }
                }
                result.onSuccess { saved ->
                    onSavedAndApplied(saved)
                    dismissDrawer()
                }.onFailure { err ->
                    val msg = (err as? KiyoriThemePackValidationException)
                        ?.let(::themePackValidationMessage)
                        ?: "保存失败：${err.message ?: "未知错误"}"
                    onMessage(msg)
                }
            } finally {
                saving = false
            }
        }
    }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.92f,
        gesturesEnabled = !isDirty && !saving,
        confirmDismiss = {
            if (saving) {
                false
            } else if (isDirty) {
                showDiscardConfirm = true
                false
            } else {
                true
            }
        },
    ) { dismissDrawer ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // 1. 顶部标题与灵感随机按钮
            KiyoriSheetHeader(
                title = if (editingExisting) "编辑主题包" else "主题工坊创作器",
                subtitle = if (validationError == null) {
                    "Schema 1 校验通过 · 可随时预览或导出分享"
                } else {
                    validationError
                },
                onClose = {
                    if (isDirty) {
                        showDiscardConfirm = true
                    } else {
                        dismissDrawer()
                    }
                },
                actions = {
                    KiyoriSheetIconButton(
                        icon = Icons.Outlined.Shuffle,
                        contentDescription = "随机灵感风格",
                        onClick = ::randomizeInspiration,
                    )
                },
            )

            // 2. 顶部固定多界面微缩实时预览区
            StudioLiveMultiSurfacePreviewDock(
                appearance = previewAppearance,
                selectedSurface = previewSurface,
                previewDark = previewDark,
                onSelectSurface = { previewSurface = it },
                onToggleDark = { previewDark = it },
            )

            HorizontalDivider(color = mist.chromeHairline, thickness = KiyoriSurfaceTokens.outlineWidth)

            // 3. 分组编辑表单主体
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 3.1 基本信息
                StudioCollapsibleGroupCard(
                    title = StudioSectionId.BASICS.title,
                    summary = "${packName.ifBlank { "未命名" }} · ${packId.ifBlank { "-" }}",
                    expanded = StudioSectionId.BASICS in expandedSections,
                    onToggle = {
                        expandedSections = expandedSections.toggle(StudioSectionId.BASICS)
                    },
                ) {
                    KiyoriOutlinedTextField(
                        value = packName,
                        onValueChange = { next ->
                            packName = next.take(120)
                            if (!idManuallyEdited) {
                                packId = slugifyThemePackId(next)
                            }
                        },
                        label = { Text("主题名称") },
                        placeholder = { Text("例如：青岚晨雾") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = packId,
                        onValueChange = { next ->
                            idManuallyEdited = true
                            packId = next.lowercase(Locale.ROOT).take(40)
                        },
                        enabled = !editingExisting,
                        label = { Text("主题唯一 ID（小写字母、数字、连字符）") },
                        placeholder = { Text("my-custom-theme") },
                        isError = !KiyoriThemePack.isValidThemeId(packId.trim()),
                        supportingText = {
                            Text(
                                if (editingExisting) {
                                    "编辑已有本地主题包时锁定 ID，确保引用关系稳定。"
                                } else {
                                    "将作为导出文件名与本地目录标识（user-${packId.trim()}）。"
                                },
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = packDesc,
                        onValueChange = { packDesc = it.take(512) },
                        label = { Text("主题描述") },
                        placeholder = { Text("简短描述色调、材质与阅读氛围") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // 3.2 色彩与光晕
                StudioCollapsibleGroupCard(
                    title = StudioSectionId.PALETTE.title,
                    summary = "浅色 ${lightHue.roundToInt()}° · 深色 ${darkHue.roundToInt()}°",
                    expanded = StudioSectionId.PALETTE in expandedSections,
                    onToggle = {
                        expandedSections = expandedSections.toggle(StudioSectionId.PALETTE)
                    },
                ) {
                    Text(
                        text = "浅色主色相（${lightHue.roundToInt()}° · ${
                            KiyoriThemePack.formatThemeHexColor(KiyoriAppAccent.hueColor(lightHue).toArgb())
                        }）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                    )
                    KiyoriOklchHueSlider(
                        hue = lightHue.toFloat(),
                        isDark = false,
                        onHueChange = { h, _ -> lightHue = h.toDouble() },
                    )

                    Text(
                        text = "深色主色相（${darkHue.roundToInt()}° · ${
                            KiyoriThemePack.formatThemeHexColor(
                                KiyoriAppAccent.derive(KiyoriAppAccent.hueColor(darkHue)).seedDark.toArgb(),
                            )
                        }）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                    )
                    KiyoriOklchHueSlider(
                        hue = darkHue.toFloat(),
                        isDark = true,
                        onHueChange = { h, _ -> darkHue = h.toDouble() },
                    )

                    KiyoriSliderRow(
                        title = "中性色染色强度",
                        description = "控制背景与灰色阶随主色相着色的程度（0.0 绝对中性灰 ～ 1.6 浓郁染色）",
                        value = tintChroma.toFloat(),
                        valueRange = 0f..1.6f,
                        valueLabel = String.format(Locale.US, "%.2f", tintChroma),
                        defaultValue = 0.85f,
                        onValueChange = { tintChroma = it.toDouble() },
                        onReset = { tintChroma = 0.85 },
                        compact = true,
                    )

                    KiyoriSliderRow(
                        title = "环境光晕透明度",
                        description = "调节大气背景双环境光晕的柔和程度（0% 关闭 ～ 100% 饱满）",
                        value = glowOpacity.toFloat(),
                        valueRange = 0f..1f,
                        valueLabel = "${(glowOpacity * 100).roundToInt()}%",
                        defaultValue = 0.78f,
                        onValueChange = { glowOpacity = it.toDouble() },
                        onReset = { glowOpacity = 0.78 },
                        compact = true,
                    )
                }

                // 3.3 材质、底纹与渐变
                StudioCollapsibleGroupCard(
                    title = StudioSectionId.SURFACE.title,
                    summary = "${surfacePresetLabel(surfacePreset)} · ${backdropPatternLabel(backdropPattern)}",
                    expanded = StudioSectionId.SURFACE in expandedSections,
                    onToggle = {
                        expandedSections = expandedSections.toggle(StudioSectionId.SURFACE)
                    },
                ) {
                    Text(
                        text = "表面材质",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        KiyoriThemeSurfacePreset.entries.forEach { preset ->
                            KiyoriCapsuleChip(
                                label = surfacePresetLabel(preset),
                                selected = surfacePreset == preset,
                                onClick = { surfacePreset = preset },
                                compact = true,
                            )
                        }
                    }

                    Text(
                        text = "程序化背景底纹",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        KiyoriBackdropPattern.entries.forEach { pat ->
                            KiyoriCapsuleChip(
                                label = backdropPatternLabel(pat),
                                selected = backdropPattern == pat,
                                onClick = { backdropPattern = pat },
                                compact = true,
                            )
                        }
                    }

                    if (backdropPattern != KiyoriBackdropPattern.NONE) {
                        KiyoriSliderRow(
                            title = "底纹不透明度",
                            value = patternOpacity.toFloat(),
                            valueRange = 0.01f..0.28f,
                            valueLabel = "${(patternOpacity * 100).roundToInt()}%",
                            defaultValue = 0.06f,
                            onValueChange = { patternOpacity = it.toDouble() },
                            onReset = { patternOpacity = 0.06 },
                            compact = true,
                        )
                    }

                    Text(
                        text = "背景渐变方向",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        KiyoriBackdropGradient.entries.forEach { grad ->
                            KiyoriCapsuleChip(
                                label = backdropGradientLabel(grad),
                                selected = backdropGradient == grad,
                                onClick = { backdropGradient = grad },
                                compact = true,
                            )
                        }
                    }

                    Text(
                        text = "环境光晕布局",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        KiyoriGlowLayout.entries.forEach { layout ->
                            KiyoriCapsuleChip(
                                label = glowLayoutLabel(layout),
                                selected = glowLayout == layout,
                                onClick = { glowLayout = layout },
                                compact = true,
                            )
                        }
                    }
                }

                // 3.4 圆角形态与排版角色
                StudioCollapsibleGroupCard(
                    title = StudioSectionId.SHAPES_TYPE.title,
                    summary = "${String.format(Locale.US, "%.1fx", cornerScale)} · ${cornerStyleLabel(cornerStyle)} · ${fontRoleLabel(uiFontRole)}",
                    expanded = StudioSectionId.SHAPES_TYPE in expandedSections,
                    onToggle = {
                        expandedSections = expandedSections.toggle(StudioSectionId.SHAPES_TYPE)
                    },
                ) {
                    KiyoriSliderRow(
                        title = "主题圆角倍率",
                        value = cornerScale.toFloat(),
                        valueRange = 0f..1.6f,
                        valueLabel = String.format(Locale.US, "%.2fx", cornerScale),
                        defaultValue = 1.0f,
                        onValueChange = { cornerScale = ((it * 20f).roundToInt() / 20.0) },
                        onReset = { cornerScale = 1.0 },
                        compact = true,
                    )

                    Text(
                        text = "拐角形态",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        KiyoriCornerStyle.entries.forEach { style ->
                            KiyoriCapsuleChip(
                                label = cornerStyleLabel(style),
                                selected = cornerStyle == style,
                                onClick = { cornerStyle = style },
                                compact = true,
                            )
                        }
                    }

                    val fontRoles = listOf("system", "serif", "mono")
                    Text(
                        text = "界面字体角色",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        fontRoles.forEach { role ->
                            KiyoriCapsuleChip(
                                label = fontRoleLabel(role),
                                selected = uiFontRole == role,
                                onClick = { uiFontRole = role },
                                compact = true,
                            )
                        }
                    }

                    Text(
                        text = "阅读与正文偏好字体",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        fontRoles.forEach { role ->
                            KiyoriCapsuleChip(
                                label = fontRoleLabel(role),
                                selected = readingFontRole == role,
                                onClick = { readingFontRole = role },
                                compact = true,
                            )
                        }
                    }
                }

                // 3.5 实时 Schema 1 JSON 预览与复制
                StudioCollapsibleGroupCard(
                    title = StudioSectionId.JSON_CHECK.title,
                    summary = if (validationError == null) "校验通过" else "存在校验问题",
                    expanded = StudioSectionId.JSON_CHECK in expandedSections,
                    onToggle = {
                        expandedSections = expandedSections.toggle(StudioSectionId.JSON_CHECK)
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        KiyoriStatusChip(
                            text = if (validationError == null) "Schema 1 校验通过" else "校验未通过",
                            tone = if (validationError == null) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.RED,
                            icon = if (validationError == null) Icons.Outlined.Check else Icons.Outlined.ErrorOutline,
                        )
                        TextButton(
                            onClick = {
                                context.copyPlainTextToClipboard("theme.json", draftJson)
                                onMessage("已复制 theme.json 到剪贴板")
                            },
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("复制 JSON")
                        }
                    }
                    if (validationError != null) {
                        Text(
                            text = validationError,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error,
                        )
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.control,
                        color = mist.sunkenFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            SelectionContainer {
                                Text(
                                    text = draftJson,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = scheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            // 4. 底部显式动作栏（取消 / 实时预览 / 保存并应用）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = mist.chromeFill.copy(alpha = 0.88f),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = mist.chromeHairline, thickness = KiyoriSurfaceTokens.outlineWidth)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                if (isDirty) showDiscardConfirm = true else dismissDrawer()
                            },
                            enabled = !saving,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("取消")
                        }
                        FilledTonalButton(
                            onClick = { pushLivePreview(dismissDrawer) },
                            enabled = !saving && validationError == null,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = scheme.secondaryContainer,
                                contentColor = scheme.onSecondaryContainer,
                            ),
                        ) {
                            Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("实时预览", maxLines = 1)
                        }
                        KiyoriPrimaryButton(
                            text = if (saving) "保存中…" else "保存并应用",
                            onClick = { saveAndApply(dismissDrawer) },
                            enabled = !saving && validationError == null,
                            icon = if (saving) null else Icons.Outlined.Check,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 未保存脏改动保护弹窗
        if (showDiscardConfirm) {
            KiyoriConfirmDialog(
                title = "放弃未保存的主题修改？",
                message = "您在主题工坊中的调整尚未保存。放弃后将恢复已应用的外观，不会写入任何更改。",
                confirmText = "放弃修改",
                dismissText = "继续编辑",
                destructive = true,
                onConfirm = {
                    showDiscardConfirm = false
                    KiyoriAppearancePreviewController.clearPreview()
                    onDismiss()
                },
                onDismiss = { showDiscardConfirm = false },
            )
        }
    }
}

/**
 * 工坊顶部固定多界面实时微缩预览区（设置 / AI 对话 / 文件列表 / 阅读 + 明暗即时切换）。
 */
@Composable
private fun StudioLiveMultiSurfacePreviewDock(
    appearance: KiyoriResolvedAppearance,
    selectedSurface: StudioPreviewSurface,
    previewDark: Boolean,
    onSelectSurface: (StudioPreviewSurface) -> Unit,
    onToggleDark: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 132×156dp 实时微缩页面画布
            Box(
                modifier = Modifier
                    .width(126.dp)
                    .height(146.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cornerPx = (14.dp.toPx() * appearance.config.cornerScale.coerceIn(0.15f, 1.4f))
                    val rect = Rect(Offset.Zero, size)
                    val path = Path().apply {
                        addRoundRect(RoundRect(rect, CornerRadius(cornerPx, cornerPx)))
                    }
                    clipPath(path) {
                        when (selectedSurface) {
                            StudioPreviewSurface.CHAT -> drawMiniPhoneScreen(rect, appearance)
                            StudioPreviewSurface.SETTINGS -> drawMiniSettingsPreview(rect, appearance)
                            StudioPreviewSurface.FILES -> drawMiniFilesPreview(rect, appearance)
                            StudioPreviewSurface.READER -> drawMiniReaderPreview(rect, appearance)
                        }
                    }
                    drawRoundRect(
                        color = appearance.colorScheme.outlineVariant.copy(alpha = 0.85f),
                        topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                        size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
            }

            // 右侧预览面与明暗切换控制
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "预览页面",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StudioPreviewSurface.entries.forEach { surface ->
                        KiyoriCapsuleChip(
                            label = surface.label,
                            selected = surface == selectedSurface,
                            onClick = { onSelectSurface(surface) },
                            compact = true,
                        )
                    }
                }

                KiyoriSegmentedPill(
                    segments = listOf(
                        false to "浅色",
                        true to "深色",
                    ),
                    selected = previewDark,
                    enabled = true,
                    onSelect = onToggleDark,
                )
            }
        }
    }
}

private fun DrawScope.drawMiniBackdropBase(
    bounds: Rect,
    appearance: KiyoriResolvedAppearance,
) {
    val mist = appearance.mistBackdropColors
    val ox = bounds.left
    val oy = bounds.top
    val w = bounds.width
    val h = bounds.height
    val bgBrush = when (appearance.backdropGradient) {
        KiyoriBackdropGradient.VERTICAL -> Brush.verticalGradient(listOf(mist.backdropTop, mist.backdropBottom), oy, oy + h)
        KiyoriBackdropGradient.HORIZONTAL -> Brush.horizontalGradient(listOf(mist.backdropTop, mist.backdropBottom), ox, ox + w)
        KiyoriBackdropGradient.DIAGONAL -> Brush.linearGradient(
            listOf(mist.backdropTop, mist.backdropBottom),
            Offset(ox, oy),
            Offset(ox + w, oy + h),
        )
        KiyoriBackdropGradient.RADIAL -> Brush.radialGradient(
            listOf(mist.backdropTop, mist.backdropBottom),
            Offset(ox + w * 0.5f, oy + h * 0.25f),
            max(w, h),
        )
    }
    drawRect(brush = bgBrush, topLeft = Offset(ox, oy), size = Size(w, h))
    if (mist.glowPrimary.alpha > 0.01f) {
        val c = Offset(ox + w * 0.88f, oy + h * 0.08f)
        drawCircle(
            brush = Brush.radialGradient(listOf(mist.glowPrimary, Color.Transparent), c, h * 0.65f),
            radius = h * 0.65f,
            center = c,
        )
    }
}

private fun DrawScope.drawMiniSettingsPreview(bounds: Rect, appearance: KiyoriResolvedAppearance) {
    drawMiniBackdropBase(bounds, appearance)
    val mist = appearance.mistBackdropColors
    val scheme = appearance.colorScheme
    val u = bounds.width / 100f
    val ox = bounds.left
    val oy = bounds.top
    val cardR = (8f * u * appearance.config.cornerScale.coerceIn(0.15f, 1.4f))

    // 标题条
    drawRoundRect(
        color = scheme.onSurface.copy(alpha = 0.72f),
        topLeft = Offset(ox + 10f * u, oy + 12f * u),
        size = Size(34f * u, 6f * u),
        cornerRadius = CornerRadius(3f * u, 3f * u),
    )
    // 分组卡 1
    drawRoundRect(
        color = mist.cardFallbackFill,
        topLeft = Offset(ox + 8f * u, oy + 26f * u),
        size = Size(84f * u, 34f * u),
        cornerRadius = CornerRadius(cardR, cardR),
    )
    drawRoundRect(
        color = mist.cardHairline,
        topLeft = Offset(ox + 8f * u, oy + 26f * u),
        size = Size(84f * u, 34f * u),
        cornerRadius = CornerRadius(cardR, cardR),
        style = Stroke(width = 0.8f),
    )
    // 行图标与开关
    drawCircle(scheme.primaryContainer, radius = 5f * u, center = Offset(ox + 18f * u, oy + 36f * u))
    drawRoundRect(scheme.onSurface.copy(alpha = 0.35f), Offset(ox + 28f * u, oy + 34f * u), Size(32f * u, 4f * u), CornerRadius(2f * u, 2f * u))
    drawRoundRect(scheme.primary, Offset(ox + 72f * u, oy + 32.5f * u), Size(14f * u, 7f * u), CornerRadius(3.5f * u, 3.5f * u))
    drawCircle(scheme.onPrimary, radius = 2.6f * u, center = Offset(ox + 82.5f * u, oy + 36f * u))

    drawLine(mist.rowDivider, Offset(ox + 14f * u, oy + 44f * u), Offset(ox + 86f * u, oy + 44f * u), strokeWidth = 0.7f)
    drawCircle(scheme.secondaryContainer, radius = 5f * u, center = Offset(ox + 18f * u, oy + 52f * u))
    drawRoundRect(scheme.onSurface.copy(alpha = 0.30f), Offset(ox + 28f * u, oy + 50f * u), Size(42f * u, 4f * u), CornerRadius(2f * u, 2f * u))

    // 分组卡 2
    drawRoundRect(
        color = mist.cardFallbackFill,
        topLeft = Offset(ox + 8f * u, oy + 68f * u),
        size = Size(84f * u, 36f * u),
        cornerRadius = CornerRadius(cardR, cardR),
    )
    drawRoundRect(
        color = mist.cardHairline,
        topLeft = Offset(ox + 8f * u, oy + 68f * u),
        size = Size(84f * u, 36f * u),
        cornerRadius = CornerRadius(cardR, cardR),
        style = Stroke(width = 0.8f),
    )
    drawRoundRect(scheme.primary.copy(alpha = 0.85f), Offset(ox + 16f * u, oy + 80f * u), Size(68f * u, 12f * u), CornerRadius(6f * u, 6f * u))
}

private fun DrawScope.drawMiniFilesPreview(bounds: Rect, appearance: KiyoriResolvedAppearance) {
    drawMiniBackdropBase(bounds, appearance)
    val mist = appearance.mistBackdropColors
    val scheme = appearance.colorScheme
    val u = bounds.width / 100f
    val ox = bounds.left
    val oy = bounds.top
    val cardR = (7f * u * appearance.config.cornerScale.coerceIn(0.15f, 1.4f))

    // 搜索胶囊
    drawRoundRect(
        color = mist.sunkenFill,
        topLeft = Offset(ox + 8f * u, oy + 10f * u),
        size = Size(84f * u, 11f * u),
        cornerRadius = CornerRadius(5.5f * u, 5.5f * u),
    )
    // 2×2 文件夹网格
    val positions = listOf(
        Offset(ox + 8f * u, oy + 28f * u),
        Offset(ox + 53f * u, oy + 28f * u),
        Offset(ox + 8f * u, oy + 62f * u),
        Offset(ox + 53f * u, oy + 62f * u),
    )
    positions.forEachIndexed { idx, pos ->
        drawRoundRect(mist.cardFallbackFill, pos, Size(39f * u, 28f * u), CornerRadius(cardR, cardR))
        drawRoundRect(mist.cardHairline, pos, Size(39f * u, 28f * u), CornerRadius(cardR, cardR), style = Stroke(0.8f))
        val accent = if (idx == 0) scheme.primary else scheme.primaryContainer
        drawRoundRect(accent, Offset(pos.x + 6f * u, pos.y + 6f * u), Size(12f * u, 9f * u), CornerRadius(2.5f * u, 2.5f * u))
        drawRoundRect(scheme.onSurface.copy(alpha = 0.28f), Offset(pos.x + 6f * u, pos.y + 19f * u), Size(24f * u, 3.5f * u), CornerRadius(2f * u, 2f * u))
    }
    // 底部状态条
    drawRoundRect(
        color = mist.chromeFallbackFill,
        topLeft = Offset(ox + 8f * u, oy + 96f * u),
        size = Size(84f * u, 12f * u),
        cornerRadius = CornerRadius(6f * u, 6f * u),
    )
}

private fun DrawScope.drawMiniReaderPreview(bounds: Rect, appearance: KiyoriResolvedAppearance) {
    drawMiniBackdropBase(bounds, appearance)
    val mist = appearance.mistBackdropColors
    val scheme = appearance.colorScheme
    val u = bounds.width / 100f
    val ox = bounds.left
    val oy = bounds.top

    // 章节标题 + 朱砂/主色短装饰线
    drawRoundRect(scheme.onSurface.copy(alpha = 0.72f), Offset(ox + 12f * u, oy + 14f * u), Size(48f * u, 5.5f * u), CornerRadius(2.5f * u, 2.5f * u))
    drawRoundRect(scheme.primary, Offset(ox + 12f * u, oy + 23f * u), Size(20f * u, 2.4f * u), CornerRadius(1.2f * u, 1.2f * u))

    // 正文排印行
    val textInk = scheme.onSurface.copy(alpha = 0.30f)
    val widths = listOf(76f, 70f, 74f, 52f, 76f, 68f, 60f)
    widths.forEachIndexed { idx, lineW ->
        val y = oy + (33f + idx * 8.5f) * u
        drawRoundRect(textInk, Offset(ox + 12f * u, y), Size(lineW * u, 3.6f * u), CornerRadius(1.8f * u, 1.8f * u))
    }

    // 阅读底栏进度条
    drawRoundRect(mist.chromeFallbackFill, Offset(ox + 8f * u, oy + 98f * u), Size(84f * u, 10f * u), CornerRadius(5f * u, 5f * u))
    drawRoundRect(scheme.primary.copy(alpha = 0.25f), Offset(ox + 16f * u, oy + 102f * u), Size(68f * u, 2.5f * u), CornerRadius(1.2f * u, 1.2f * u))
    drawRoundRect(scheme.primary, Offset(ox + 16f * u, oy + 102f * u), Size(38f * u, 2.5f * u), CornerRadius(1.2f * u, 1.2f * u))
}

@Composable
private fun StudioCollapsibleGroupCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()

    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        tier = KiyoriSurfaceTier.CARD,
        cornerRadius = 18.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "收起" else "展开",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                expandVertically(KiyoriMotion.collapseEffectsSpec(reducedMotion)),
            exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                shrinkVertically(KiyoriMotion.collapseEffectsSpec(reducedMotion)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                content()
            }
        }
    }
}

private fun <T> Set<T>.toggle(item: T): Set<T> =
    if (item in this) this - item else this + item
