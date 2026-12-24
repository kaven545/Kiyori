package io.legado.app.ui.book.read.sheet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FormatLineSpacing
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import coil3.compose.AsyncImage
import io.legado.app.R
import io.legado.app.constant.PageAnim
import io.legado.app.data.repository.ReadPreferences
import io.legado.app.domain.model.settings.ReadStyleItem
import io.legado.app.help.config.ReadStyleResolver
import io.legado.app.model.ReadBook
import io.legado.app.ui.book.read.ConfigUpdate
import io.legado.app.ui.book.read.ReadBookIntent
import io.legado.app.ui.book.read.ReadBookMenuRoute
import io.legado.app.ui.book.read.ReadBookSheet
import io.legado.app.ui.book.read.ReadBookStyleConfig
import io.legado.app.ui.book.read.ReadSheetConfigUiState
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.fadingEdge
import io.legado.app.ui.widget.components.AppSlider
import io.legado.app.ui.widget.components.ValueStepper
import io.legado.app.ui.widget.components.card.NormalCard
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem
import io.legado.app.ui.widget.components.settingItem.LocalSliderDragState
import io.legado.app.ui.widget.components.text.AppText

// ========== Page 0: Global & Theme ==========

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GlobalThemePage(
    onToggleDayNight: () -> Unit,
    eyeProtectionEnabled: Boolean,
    onOpenBgTextConfig: (Int) -> Unit,
    onOpenTypographyConfig: () -> Unit,
    onOpenPaddingConfig: () -> Unit,
    onShareLayoutChange: (Boolean) -> Unit,
    onStyleSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onIntent: (ReadBookIntent) -> Unit,
    styleConfig: ReadBookStyleConfig = ReadBookStyleConfig(),
    sheetConfig: ReadSheetConfigUiState? = null,
    preferences: ReadPreferences = ReadPreferences(),
    onOpenFontSelect: () -> Unit = {
        onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.FontSelect))
    },
) {
    val textSize = styleConfig.textSize
    val pageAnim = styleConfig.pageAnim
    val pageAnimSpeed = styleConfig.pageAnimSpeed
    val styleSelect = styleConfig.styleSelect
    val shareLayout = styleConfig.shareLayout
    val isNightTheme = LegadoTheme.isDark
    val configList = styleConfig.styleItems
    val dragState = LocalSliderDragState.current

    val embeddedKiyori = io.legado.app.embedded.LocalReaderDesign.current != null
    val cardColor = if (embeddedKiyori) {
        LegadoTheme.colorScheme.surfaceContainer
    } else {
        LegadoTheme.colorScheme.surfaceContainerLow
    }
    val cardBorder = if (embeddedKiyori) {
        BorderStroke(0.5.dp, LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    } else {
        null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. 快捷状态条：嵌入 Kiyori 时主题明暗由「设置 - 界面定制」统一接管，仅保留阅读专属快捷项。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!embeddedKiyori) {
                QuickModeChip(
                    icon = if (isNightTheme) Icons.Default.DarkMode else Icons.Default.LightMode,
                    label = if (isNightTheme) "夜间" else "日间",
                    selected = isNightTheme,
                    onClick = onToggleDayNight,
                    modifier = Modifier.weight(1f),
                )
            }
            QuickModeChip(
                icon = Icons.Default.Visibility,
                label = "护眼",
                selected = eyeProtectionEnabled,
                onClick = { onIntent(ReadBookIntent.ToggleEyeProtection) },
                onLongClick = { onIntent(ReadBookIntent.ShowSheet(ReadBookSheet.EyeProtection)) },
                modifier = Modifier.weight(1f),
            )
            QuickModeChip(
                icon = Icons.Default.GridView,
                label = "共用布局",
                selected = shareLayout,
                onClick = {
                    val next = !shareLayout
                    onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.ShareLayout(next)))
                    onShareLayoutChange(next)
                },
                modifier = Modifier.weight(1f),
            )
            QuickModeChip(
                icon = Icons.Default.SpaceBar,
                label = "边距",
                selected = false,
                onClick = onOpenPaddingConfig,
                modifier = Modifier.weight(1f),
            )
        }

        // 2. 字号与快捷排版一体化卡片
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = cardColor,
            border = cardBorder,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppText(
                        text = stringResource(R.string.text_size),
                        style = LegadoTheme.typography.titleSmallEmphasized,
                        modifier = Modifier.weight(1f),
                    )
                    ValueStepper(
                        value = textSize.toFloat(),
                        displayValue = textSize.toFloat(),
                        valueRange = 5f..50f,
                        onValueChange = { value ->
                            onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.TextSize(value.toInt())))
                        },
                        valueFormat = { "${it.toInt()}sp" },
                    )
                }

                AppSlider(
                    value = textSize.toFloat().coerceIn(5f, 50f),
                    onValueChange = { value ->
                        dragState?.startDragging()
                        onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.TextSize(value.toInt())))
                    },
                    onValueChangeFinished = {
                        dragState?.stopDragging()
                    },
                    valueRange = 5f..50f,
                    steps = 44,
                    modifier = Modifier.fillMaxWidth(),
                    accessibilityLabel = stringResource(R.string.text_size),
                    accessibilityValue = "${textSize}sp",
                )

                // 高频行距快捷调节 + 字体/排版直达胶囊
                if (sheetConfig != null) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppIcon(
                            imageVector = Icons.Default.FormatLineSpacing,
                            contentDescription = null,
                            tint = LegadoTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        AppText(
                            text = stringResource(R.string.line_size),
                            style = LegadoTheme.typography.labelLarge,
                            color = LegadoTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        ValueStepper(
                            value = sheetConfig.lineSpacing.toFloat(),
                            displayValue = sheetConfig.lineSpacing.toFloat(),
                            valueRange = 0f..20f,
                            valueFormat = { "%.1f".format((it - 10f) / 10f) },
                            onValueChange = { value ->
                                onIntent(
                                    ReadBookIntent.UpdateConfig(
                                        ConfigUpdate.LineSpacing(value.toInt())
                                    )
                                )
                            },
                        )
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickActionPill(
                        icon = Icons.Default.TextFields,
                        label = stringResource(R.string.select_font),
                        onClick = onOpenFontSelect,
                        modifier = Modifier.weight(1f),
                    )
                    QuickActionPill(
                        icon = Icons.Default.Tune,
                        label = "详细排版",
                        onClick = onOpenTypographyConfig,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 3. 阅读主题与背景卡片
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = cardColor,
            border = cardBorder,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        AppText(
                            text = stringResource(R.string.text_bg_style),
                            style = LegadoTheme.typography.titleSmallEmphasized,
                        )
                        AppText(
                            text = stringResource(R.string.long_click_to_custom),
                            style = LegadoTheme.typography.labelSmall,
                            color = LegadoTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        onClick = {
                            onIntent(ReadBookIntent.OpenReadMenuRoute(ReadBookMenuRoute.ThemeList))
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = LegadoTheme.colorScheme.surfaceContainerHigh,
                        contentColor = LegadoTheme.colorScheme.primary,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            AppText(
                                text = "全部主题",
                                style = LegadoTheme.typography.labelMediumEmphasized,
                                color = LegadoTheme.colorScheme.primary,
                            )
                            AppIcon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = stringResource(R.string.theme_list_title),
                                tint = LegadoTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                val styleListState = rememberLazyListState()
                LaunchedEffect(styleSelect) {
                    styleListState.animateScrollToItem(maxOf(0, styleSelect - 1))
                }
                var previousSize by remember { mutableStateOf(configList.size) }
                LaunchedEffect(configList.size) {
                    if (configList.size > previousSize) {
                        styleListState.animateScrollToItem(configList.size)
                    }
                    previousSize = configList.size
                }

                LazyRow(
                    state = styleListState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .fadingEdge(styleListState),
                ) {
                    itemsIndexed(configList) { index, config ->
                        StyleCard(
                            config = config,
                            isSelected = styleSelect == index,
                            isNightTheme = isNightTheme,
                            modifier = Modifier
                                .width(54.dp)
                                .height(58.dp),
                            imageContentScale = ContentScale.FillBounds,
                            onClick = {
                                onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.StyleSelect(index)))
                                onStyleSelect(index)
                            },
                            onLongClick = {
                                onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.StyleSelect(index)))
                                onStyleSelect(index)
                                onOpenBgTextConfig(index)
                            },
                        )
                    }
                    item {
                        Surface(
                            onClick = { onIntent(ReadBookIntent.AddReadStyleConfig) },
                            modifier = Modifier
                                .width(54.dp)
                                .height(58.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = LegadoTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                0.5.dp,
                                LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            ),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                AppIcon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "新建主题",
                                    tint = LegadoTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                                AppText(
                                    text = "新建",
                                    style = LegadoTheme.typography.labelSmall,
                                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. 翻页动画与速度双栏一体化卡片（彻底消除无字图标盲盒）
        val pageAnimOptions = listOf(
            R.string.page_anim_cover to PageAnim.coverPageAnim,
            R.string.page_anim_slide to PageAnim.slidePageAnim,
            R.string.page_anim_simulation to PageAnim.simulationPageAnim,
            R.string.page_anim_ios_curl to PageAnim.iosCurlPageAnim,
            R.string.page_anim_google_curl to PageAnim.googleCurlPageAnim,
            R.string.page_anim_parallax to PageAnim.parallaxPageAnim,
            R.string.page_anim_scroll to PageAnim.scrollPageAnim,
            R.string.page_anim_fade to PageAnim.fadePageAnim,
            R.string.page_anim_none to PageAnim.noAnim,
        )
        var showPageAnimMenu by remember { mutableStateOf(false) }
        val pageAnimEntries = pageAnimOptions.map { stringResource(it.first) to it.second }
        val currentPageAnimDisplay = pageAnimEntries.firstOrNull { it.second == pageAnim }?.first ?: ""

        val pageAnimSpeedOptions = listOf(
            R.string.page_anim_speed_fastest,
            R.string.page_anim_speed_fast,
            R.string.page_anim_speed_moderate,
            R.string.page_anim_speed_elegant,
        )
        var showPageAnimSpeedMenu by remember { mutableStateOf(false) }
        val pageAnimSpeedEntries = pageAnimSpeedOptions.map { stringResource(it) }
        val currentSpeedDisplay = pageAnimSpeedEntries.getOrElse(pageAnimSpeed) { "" }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = cardColor,
            border = cardBorder,
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1.15f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showPageAnimMenu = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            AppText(
                                text = stringResource(R.string.page_anim),
                                style = LegadoTheme.typography.labelSmall,
                                color = LegadoTheme.colorScheme.onSurfaceVariant,
                            )
                            AppText(
                                text = currentPageAnimDisplay,
                                style = LegadoTheme.typography.titleSmallEmphasized,
                                color = LegadoTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        AppIcon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = LegadoTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    RoundDropdownMenu(
                        expanded = showPageAnimMenu,
                        onDismissRequest = { showPageAnimMenu = false },
                    ) { dismiss ->
                        pageAnimEntries.forEach { (display, value) ->
                            RoundDropdownMenuItem(
                                text = display,
                                isSelected = pageAnim == value,
                                onClick = {
                                    ReadBook.book?.setPageAnim(-1)
                                    onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.PageAnim(value)))
                                    dismiss()
                                },
                            )
                        }
                    }
                }

                VerticalDivider(
                    modifier = Modifier
                        .height(30.dp)
                        .fillMaxHeight(),
                    thickness = 0.5.dp,
                    color = LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                )

                Box(modifier = Modifier.weight(0.85f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showPageAnimSpeedMenu = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppIcon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = null,
                            tint = LegadoTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            AppText(
                                text = stringResource(R.string.page_anim_speed),
                                style = LegadoTheme.typography.labelSmall,
                                color = LegadoTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            AppText(
                                text = currentSpeedDisplay,
                                style = LegadoTheme.typography.titleSmallEmphasized,
                                color = LegadoTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        AppIcon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = LegadoTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    RoundDropdownMenu(
                        expanded = showPageAnimSpeedMenu,
                        onDismissRequest = { showPageAnimSpeedMenu = false },
                    ) { dismiss ->
                        pageAnimSpeedEntries.forEachIndexed { index, display ->
                            RoundDropdownMenuItem(
                                text = display,
                                onClick = {
                                    onIntent(
                                        ReadBookIntent.UpdateConfig(ConfigUpdate.PageAnimSpeed(index))
                                    )
                                    dismiss()
                                },
                                isSelected = index == pageAnimSpeed,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickModeChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val containerColor = if (selected) {
        LegadoTheme.colorScheme.primaryContainer
    } else {
        LegadoTheme.colorScheme.surfaceContainer
    }
    val contentColor = if (selected) {
        LegadoTheme.colorScheme.onPrimaryContainer
    } else {
        LegadoTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (selected) {
        LegadoTheme.colorScheme.primary.copy(alpha = 0.35f)
    } else {
        LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }

    Box(
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(shape)
            .background(containerColor, shape)
            .border(0.5.dp, borderColor, shape)
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 6.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(15.dp),
            )
            AppText(
                text = label,
                style = LegadoTheme.typography.labelSmallEmphasized,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 36.dp),
        shape = RoundedCornerShape(10.dp),
        color = LegadoTheme.colorScheme.surfaceContainerHigh,
        contentColor = LegadoTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(
                imageVector = icon,
                contentDescription = label,
                tint = LegadoTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            AppText(
                text = label,
                style = LegadoTheme.typography.labelMediumEmphasized,
                color = LegadoTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AppIcon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = LegadoTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

// ========== Shared Components ==========

@Composable
fun StyleCard(
    config: ReadStyleItem,
    isSelected: Boolean,
    isNightTheme: Boolean,
    modifier: Modifier = Modifier
        .width(44.dp)
        .height(56.dp),
    imageContentScale: ContentScale = ContentScale.Crop,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val mode = ReadStyleResolver.currentMode(isNightTheme)
    val bgType = when (mode) {
        ReadStyleResolver.ReadStyleMode.Day -> config.bgType
        ReadStyleResolver.ReadStyleMode.Night -> config.bgTypeNight
        ReadStyleResolver.ReadStyleMode.EInk -> config.bgTypeEInk
    }
    val bgValue = when (mode) {
        ReadStyleResolver.ReadStyleMode.Day -> config.bgValue
        ReadStyleResolver.ReadStyleMode.Night -> config.bgValueNight
        ReadStyleResolver.ReadStyleMode.EInk -> config.bgValueEInk
    }
    val bgColor = if (bgType == 0) {
        try {
            Color(bgValue.toColorInt())
        } catch (_: Exception) {
            LegadoTheme.colorScheme.surface
        }
    } else {
        LegadoTheme.colorScheme.surface
    }
    val textColor = Color(
        when (mode) {
            ReadStyleResolver.ReadStyleMode.Day -> config.textColor
            ReadStyleResolver.ReadStyleMode.Night -> config.textColorNight
            ReadStyleResolver.ReadStyleMode.EInk -> config.textColorEInk
        }
    )
    val name = config.name.ifBlank { stringResource(R.string.text_bg_style) }
    val bgPath = ReadStyleResolver.backgroundPath(bgType, bgValue)

    NormalCard(
        modifier = modifier,
        cornerRadius = 10.dp,
        containerColor = bgColor,
        border = if (isSelected) {
            BorderStroke(1.5.dp, LegadoTheme.colorScheme.primary)
        } else {
            BorderStroke(0.5.dp, LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        },
        forcedBorderColor = if (isSelected) LegadoTheme.colorScheme.primary else null,
        forcedBorderWidthExtra = if (isSelected) 1.dp else 0.dp,
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (bgPath != null) {
                AsyncImage(
                    model = bgPath,
                    contentDescription = null,
                    contentScale = imageContentScale,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            AppText(
                text = name,
                style = LegadoTheme.typography.labelSmall,
                color = textColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 6.dp),
            )
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(14.dp)
                        .background(color = LegadoTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(10.dp),
                        tint = LegadoTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}
