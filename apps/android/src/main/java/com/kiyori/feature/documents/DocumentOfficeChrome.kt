package com.kiyori.feature.documents

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.outlined.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Segment
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal val DocumentOfficeBlue = Color(0xFF2962FF)
internal val DocumentOfficePanel = Color(0xFFF4F5F7)

/** 自适应浅/深色的办公工作台配色表；浅色与 WPS 纸白/柔和灰对齐，深色避免高对比刺眼。 */
internal data class DocumentOfficePalette(
    val panel: Color,
    val card: Color,
    val ink: Color,
    val secondaryInk: Color,
    val disabled: Color,
    val divider: Color,
    val border: Color,
    val accent: Color,
    val accentSoft: Color,
    val selectedPill: Color,
    val aiAccent: Color,
    val badgeBg: Color,
)

@Composable
internal fun rememberDocumentOfficePalette(): DocumentOfficePalette {
    val scheme = MaterialTheme.colorScheme
    val dark = resolveKiyoriIsDarkSurface(scheme)
    val mist = kiyoriMistBackdropColors()
    return remember(dark, scheme.primary, mist) {
        if (dark) DocumentOfficePalette(
            panel = mist.backdropBottom,
            card = mist.chromeFallbackFill,
            ink = scheme.onSurface,
            secondaryInk = scheme.onSurfaceVariant,
            disabled = scheme.onSurface.copy(alpha = 0.36f),
            divider = mist.rowDivider,
            border = mist.chromeHairline,
            accent = scheme.primary,
            accentSoft = scheme.primaryContainer.copy(alpha = 0.55f),
            selectedPill = mist.sunkenFill,
            aiAccent = scheme.primary,
            badgeBg = mist.chromeFill,
        ) else DocumentOfficePalette(
            panel = mist.backdropBottom,
            card = mist.chromeFallbackFill,
            ink = scheme.onSurface,
            secondaryInk = scheme.onSurfaceVariant,
            disabled = scheme.onSurface.copy(alpha = 0.36f),
            divider = mist.rowDivider,
            border = mist.chromeHairline,
            accent = scheme.primary,
            accentSoft = scheme.primaryContainer.copy(alpha = 0.65f),
            selectedPill = mist.sunkenFill,
            aiAccent = scheme.primary,
            badgeBg = mist.chromeFill,
        )
    }
}

private val LocalOfficeBarLabels = staticCompositionLocalOf { true }
private val LocalOfficeBarTint = staticCompositionLocalOf { Color(0xFF20232A) }

private enum class OfficeSecondaryBar { NONE, FORMAT, PARAGRAPH, INSERT, TEXT_COLOR, HIGHLIGHT_COLOR, STYLES }

/** WPS 风格 Word 编辑悬浮底栏：实时字数浮标 + 动画二级工具浮条 + 主操作胶囊与独立 AI 按钮。 */
@Composable
internal fun DocumentOfficeEditBar(
    enabled: Boolean,
    onCommand: (String) -> Unit,
    onFit: () -> Unit,
    onTools: (DocumentOfficeToolTab) -> Unit,
    onKeyboard: () -> Unit,
    onAi: () -> Unit,
    onImage: () -> Unit,
    keyboardVisible: Boolean,
    onTypedCommand: (String, Map<String, DocumentOfficeArgument>) -> Unit,
    onAnnotation: () -> Unit,
    onDraw: () -> Unit,
    onSpeech: (String) -> Unit,
    onOcr: () -> Unit,
    onMindMap: () -> Unit,
    onTable: () -> Unit,
    onHyperlink: () -> Unit,
    onStats: () -> Unit,
    wordCountLabel: String?,
    mobileLayout: Boolean,
    layoutBusy: Boolean,
) {
    val palette = rememberDocumentOfficePalette()
    val reducedMotion = rememberKiyoriReducedMotion()
    var secondary by remember { mutableStateOf(OfficeSecondaryBar.NONE) }
    var activeTextColor by remember { mutableIntStateOf(0x25272B) }
    var activeHighlightColor by remember { mutableIntStateOf(0xFFF176) }
    val barHeight = if (keyboardVisible) 48.dp else 60.dp

    CompositionLocalProvider(LocalOfficeBarLabels provides !keyboardVisible, LocalOfficeBarTint provides palette.ink) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // WPS 编辑态左下角实时字数浮标（点击直达字数统计）
            if (wordCountLabel != null && secondary == OfficeSecondaryBar.NONE) {
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = palette.badgeBg,
                    border = BorderStroke(0.5.dp, palette.border),
                    modifier = Modifier.clip(KiyoriUiShapes.small).clickable(onClick = onStats),
                ) {
                    Text(
                        wordCountLabel,
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.secondaryInk,
                    )
                }
            }

            // 二级情景浮条（格式 / 段落 / 插入 / 颜色 / 标题样式）
            AnimatedVisibility(
                visible = secondary != OfficeSecondaryBar.NONE,
                enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                    expandVertically(KiyoriMotion.standardEffectsSpec(reducedMotion), expandFrom = Alignment.Bottom),
                exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                    shrinkVertically(KiyoriMotion.fastEffectsSpec(reducedMotion), shrinkTowards = Alignment.Bottom),
            ) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = palette.card,
                    shadowElevation = 6.dp,
                    border = BorderStroke(0.5.dp, palette.border),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        when (secondary) {
                            OfficeSecondaryBar.FORMAT -> {
                                SecondaryIconButton("标题样式", Icons.Outlined.Title, enabled, palette) { secondary = OfficeSecondaryBar.STYLES }
                                SecondaryIconButton("增大字号", Icons.Outlined.TextIncrease, enabled, palette) { onCommand(".uno:Grow") }
                                SecondaryIconButton("减小字号", Icons.Outlined.TextDecrease, enabled, palette) { onCommand(".uno:Shrink") }
                                SecondaryIconButton("加粗", Icons.Outlined.FormatBold, enabled, palette) { onCommand(".uno:Bold") }
                                SecondaryIconButton("斜体", Icons.Outlined.FormatItalic, enabled, palette) { onCommand(".uno:Italic") }
                                SecondaryIconButton("下划线", Icons.Outlined.FormatUnderlined, enabled, palette) { onCommand(".uno:Underline") }
                                // 高亮颜色按钮（带当前色条指示）
                                SecondaryColorTrigger(
                                    label = "高亮颜色",
                                    icon = Icons.Outlined.Highlight,
                                    indicatorColor = if (activeHighlightColor == -1) palette.secondaryInk else Color(0xFF000000L or activeHighlightColor.toLong()),
                                    enabled = enabled,
                                    palette = palette,
                                ) { secondary = OfficeSecondaryBar.HIGHLIGHT_COLOR }
                                // 文字颜色按钮（带当前色条指示）
                                SecondaryColorTrigger(
                                    label = "文字颜色",
                                    icon = Icons.Outlined.FormatColorText,
                                    indicatorColor = Color(0xFF000000L or activeTextColor.toLong()),
                                    enabled = enabled,
                                    palette = palette,
                                ) { secondary = OfficeSecondaryBar.TEXT_COLOR }
                                SecondaryIconButton("清除格式", Icons.Outlined.FormatClear, enabled, palette) { onCommand(".uno:ResetAttributes") }
                                SecondaryIconButton("更多格式", Icons.Outlined.MoreHoriz, true, palette) {
                                    secondary = OfficeSecondaryBar.NONE
                                    onTools(DocumentOfficeToolTab.START)
                                }
                            }
                            OfficeSecondaryBar.PARAGRAPH -> {
                                SecondaryIconButton("项目符号", Icons.AutoMirrored.Outlined.FormatListBulleted, enabled, palette) { onCommand(".uno:DefaultBullet") }
                                SecondaryIconButton("数字编号", Icons.Outlined.FormatListNumbered, enabled, palette) { onCommand(".uno:DefaultNumbering") }
                                SecondaryIconButton("增加缩进", Icons.AutoMirrored.Outlined.FormatIndentIncrease, enabled, palette) { onCommand(".uno:IncrementIndent") }
                                SecondaryIconButton("减少缩进", Icons.AutoMirrored.Outlined.FormatIndentDecrease, enabled, palette) { onCommand(".uno:DecrementIndent") }
                                VerticalDivider(Modifier.height(22.dp).padding(horizontal = 2.dp), color = palette.divider)
                                SecondaryIconButton("左对齐", Icons.Outlined.FormatAlignLeft, enabled, palette) { onCommand(".uno:LeftPara") }
                                SecondaryIconButton("居中对齐", Icons.Outlined.FormatAlignCenter, enabled, palette) { onCommand(".uno:CenterPara") }
                                SecondaryIconButton("右对齐", Icons.Outlined.FormatAlignRight, enabled, palette) { onCommand(".uno:RightPara") }
                                SecondaryIconButton("两端对齐", Icons.Outlined.FormatAlignJustify, enabled, palette) { onCommand(".uno:JustifyPara") }
                                SecondaryIconButton("更多段落", Icons.Outlined.MoreHoriz, true, palette) {
                                    secondary = OfficeSecondaryBar.NONE
                                    onTools(DocumentOfficeToolTab.START)
                                }
                            }
                            OfficeSecondaryBar.INSERT -> {
                                SecondaryChipAction("表格", Icons.Outlined.TableChart, enabled, palette) { secondary = OfficeSecondaryBar.NONE; onTable() }
                                SecondaryChipAction("批注", Icons.Outlined.Comment, enabled, palette) { secondary = OfficeSecondaryBar.NONE; onAnnotation() }
                                SecondaryChipAction("自由绘制", Icons.Outlined.Draw, enabled, palette) { secondary = OfficeSecondaryBar.NONE; onDraw() }
                                SecondaryChipAction("分页符", Icons.Outlined.InsertPageBreak, enabled, palette) { onCommand(".uno:InsertPagebreak") }
                                SecondaryChipAction("超链接", Icons.Outlined.Link, enabled, palette) { secondary = OfficeSecondaryBar.NONE; onHyperlink() }
                                SecondaryIconButton("更多插入", Icons.Outlined.MoreHoriz, true, palette) {
                                    secondary = OfficeSecondaryBar.NONE
                                    onTools(DocumentOfficeToolTab.INSERT)
                                }
                            }
                            OfficeSecondaryBar.TEXT_COLOR -> {
                                SecondaryIconButton("返回格式", Icons.Outlined.ChevronLeft, true, palette) { secondary = OfficeSecondaryBar.FORMAT }
                                DocumentOfficeTextColors.forEach { (rgb, label) ->
                                    val selected = activeTextColor == rgb
                                    Box(
                                        Modifier
                                            .padding(horizontal = 4.dp)
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF000000L or rgb.toLong()))
                                            .then(if (selected) Modifier.border(2.dp, palette.accent, CircleShape) else Modifier.border(0.8.dp, palette.border, CircleShape))
                                            .clickable(enabled = enabled) {
                                                activeTextColor = rgb
                                                onTypedCommand(".uno:Color", mapOf("Color" to DocumentOfficeArgument.IntegerNumber(rgb)))
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) Icon(Icons.Outlined.Check, label, Modifier.size(16.dp), tint = Color.White)
                                    }
                                }
                            }
                            OfficeSecondaryBar.HIGHLIGHT_COLOR -> {
                                SecondaryIconButton("返回格式", Icons.Outlined.ChevronLeft, true, palette) { secondary = OfficeSecondaryBar.FORMAT }
                                Box(
                                    Modifier
                                        .padding(horizontal = 4.dp)
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .border(if (activeHighlightColor == -1) 2.dp else 1.dp, if (activeHighlightColor == -1) palette.accent else palette.border, CircleShape)
                                        .clickable(enabled = enabled) {
                                            activeHighlightColor = -1
                                            onTypedCommand(".uno:CharBackColor", mapOf("CharBackColor" to DocumentOfficeArgument.IntegerNumber(-1)))
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Outlined.Block, "无高亮", Modifier.size(17.dp), tint = palette.secondaryInk)
                                }
                                DocumentOfficeHighlightColors.forEach { (rgb, label) ->
                                    val selected = activeHighlightColor == rgb
                                    Box(
                                        Modifier
                                            .padding(horizontal = 4.dp)
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF000000L or rgb.toLong()))
                                            .then(if (selected) Modifier.border(2.dp, palette.accent, CircleShape) else Modifier.border(0.8.dp, palette.border, CircleShape))
                                            .clickable(enabled = enabled) {
                                                activeHighlightColor = rgb
                                                onTypedCommand(".uno:CharBackColor", mapOf("CharBackColor" to DocumentOfficeArgument.IntegerNumber(rgb)))
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) Icon(Icons.Outlined.Check, label, Modifier.size(16.dp), tint = Color(0xFF20232A))
                                    }
                                }
                            }
                            OfficeSecondaryBar.STYLES -> {
                                SecondaryIconButton("返回格式", Icons.Outlined.ChevronLeft, true, palette) { secondary = OfficeSecondaryBar.FORMAT }
                                DocumentOfficeStyleItems.forEach { (label, style, _) ->
                                    TextButton(
                                        onClick = {
                                            onTypedCommand(
                                                ".uno:StyleApply",
                                                mapOf(
                                                    "Style" to DocumentOfficeArgument.Text(style),
                                                    "FamilyName" to DocumentOfficeArgument.Text("ParagraphStyles"),
                                                ),
                                            )
                                        },
                                        enabled = enabled,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            label,
                                            fontWeight = if (style.startsWith("Heading") || style == "Title") FontWeight.Bold else FontWeight.Normal,
                                            color = if (enabled) palette.ink else palette.disabled,
                                        )
                                    }
                                }
                            }
                            OfficeSecondaryBar.NONE -> Unit
                        }
                        Spacer(Modifier.width(2.dp))
                        SecondaryIconButton("收起工具条", Icons.Outlined.ExpandMore, true, palette) { secondary = OfficeSecondaryBar.NONE }
                    }
                }
            }

            // 主编辑悬浮胶囊 + 独立 AI 圆形按钮
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    Modifier.weight(1f),
                    shape = KiyoriUiShapes.pill,
                    color = palette.card,
                    shadowElevation = 6.dp,
                    border = BorderStroke(0.5.dp, palette.border),
                ) {
                    Row(Modifier.height(barHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val formatOpen = secondary in setOf(OfficeSecondaryBar.FORMAT, OfficeSecondaryBar.TEXT_COLOR, OfficeSecondaryBar.HIGHLIGHT_COLOR, OfficeSecondaryBar.STYLES)
                            val paraOpen = secondary == OfficeSecondaryBar.PARAGRAPH
                            val insertOpen = secondary == OfficeSecondaryBar.INSERT

                            Box(
                                Modifier
                                    .padding(vertical = 4.dp)
                                    .background(if (mobileLayout) palette.accentSoft else Color.Transparent, KiyoriUiShapes.pill)
                                    .semantics(mergeDescendants = true) {
                                        selected = mobileLayout
                                        stateDescription = if (layoutBusy) "正在等待原生版式确认" else if (mobileLayout) "手机流式布局" else "原始分页版式"
                                    },
                            ) {
                                CompositionLocalProvider(LocalOfficeBarTint provides if (mobileLayout) palette.accent else palette.ink) {
                                    OfficeBarAction(
                                        label = when {
                                            layoutBusy -> "切换中"
                                            mobileLayout -> "原版页"
                                            else -> "适应屏幕"
                                        },
                                        icon = if (mobileLayout) Icons.Outlined.Description else Icons.Outlined.FitScreen,
                                        enabled = enabled && !layoutBusy,
                                        onClick = onFit,
                                    )
                                }
                            }
                            EditBarSelectableSlot(active = formatOpen, palette = palette) {
                                OfficeBarAction("格式", Icons.Outlined.TextFormat, enabled) {
                                    secondary = if (formatOpen) OfficeSecondaryBar.NONE else OfficeSecondaryBar.FORMAT
                                }
                            }
                            EditBarSelectableSlot(active = paraOpen, palette = palette) {
                                OfficeBarAction("段落", Icons.Outlined.FormatAlignLeft, enabled) {
                                    secondary = if (paraOpen) OfficeSecondaryBar.NONE else OfficeSecondaryBar.PARAGRAPH
                                }
                            }
                            OfficeBarAction("图片", Icons.Outlined.Image, enabled, onImage)
                            EditBarSelectableSlot(active = insertOpen, palette = palette) {
                                OfficeBarAction("插入", Icons.Outlined.AddCircleOutline, enabled) {
                                    secondary = if (insertOpen) OfficeSecondaryBar.NONE else OfficeSecondaryBar.INSERT
                                }
                            }
                            if (!keyboardVisible) {
                                OfficeBarAction("语音输入", Icons.Outlined.Mic, enabled) { onSpeech("语音输入") }
                                OfficeBarAction("思维导图", Icons.Outlined.AccountTree, enabled, onMindMap)
                                OfficeBarAction("扫描文本", Icons.Outlined.DocumentScanner, enabled, onOcr)
                                OfficeBarAction("语音记事", Icons.Outlined.Notes, enabled) { onSpeech("语音记事（转文字）") }
                            }
                        }
                        VerticalDivider(Modifier.height(26.dp), color = palette.divider)
                        OfficeBarAction("工具", Icons.Outlined.GridView, true) { onTools(DocumentOfficeToolTab.START) }
                        OfficeBarAction(
                            if (keyboardVisible) "收起键盘" else "键盘",
                            if (keyboardVisible) Icons.Outlined.KeyboardHide else Icons.Outlined.Keyboard,
                            enabled,
                            onKeyboard,
                        )
                    }
                }
                Surface(
                    modifier = Modifier.size(barHeight),
                    shape = CircleShape,
                    color = palette.card,
                    shadowElevation = 6.dp,
                    border = BorderStroke(0.5.dp, palette.border),
                    onClick = onAi,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.AutoAwesome, "AI 助手", Modifier.size(23.dp), tint = palette.aiAccent)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditBarSelectableSlot(active: Boolean, palette: DocumentOfficePalette, content: @Composable () -> Unit) {
    Box(
        Modifier
            .padding(vertical = 4.dp)
            .background(if (active) palette.selectedPill else Color.Transparent, KiyoriUiShapes.pill),
    ) {
        CompositionLocalProvider(LocalOfficeBarTint provides if (active) palette.accent else palette.ink) {
            content()
        }
    }
}

@Composable
private fun SecondaryIconButton(label: String, icon: ImageVector, enabled: Boolean, palette: DocumentOfficePalette, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(20.dp), tint = if (enabled) palette.ink else palette.disabled)
    }
}

@Composable
private fun SecondaryColorTrigger(label: String, icon: ImageVector, indicatorColor: Color, enabled: Boolean, palette: DocumentOfficePalette, onClick: () -> Unit) {
    Row(
        Modifier
            .height(40.dp)
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, label, Modifier.size(18.dp), tint = if (enabled) palette.ink else palette.disabled)
            Box(Modifier.width(16.dp).height(2.5.dp).background(if (enabled) indicatorColor else palette.disabled, KiyoriUiShapes.extraSmall))
        }
        Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(14.dp), tint = if (enabled) palette.secondaryInk else palette.disabled)
    }
}

@Composable
private fun SecondaryChipAction(label: String, icon: ImageVector, enabled: Boolean, palette: DocumentOfficePalette, onClick: () -> Unit) {
    Row(
        Modifier
            .height(38.dp)
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (enabled) palette.ink else palette.disabled)
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (enabled) palette.ink else palette.disabled, maxLines = 1)
    }
}

@Composable
internal fun OfficeBarAction(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = rememberDocumentOfficePalette()
    val labels = LocalOfficeBarLabels.current
    val tint = if (enabled) LocalOfficeBarTint.current else palette.disabled
    Column(
        Modifier
            .widthIn(min = if (labels) 50.dp else 42.dp)
            .heightIn(min = if (labels) 52.dp else 42.dp)
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, label, Modifier.size(21.dp), tint = tint)
        if (labels) Text(label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

internal enum class DocumentOfficeToolTab(val label: String) {
    PAPER("论文工具"), START("开始"), INSERT("插入"), VIEW("查看"), REVIEW("审阅"), DRAW("画笔")
}

/**
 * 浏览器同款文档抽屉顶栏（统一对齐 WebSessionDrawerHeader 风格：
 * surface 背景无缝衔接抽屉手柄 + 圆角图标徽章 + 标题/副标题 + 右侧操作按钮）。
 */
@Composable
internal fun DocumentOfficeDrawerHeader(
    title: String,
    icon: ImageVector,
    palette: DocumentOfficePalette,
    subtitle: String? = null,
    badgeColor: Color = palette.accentSoft,
    badgeIconTint: Color = palette.accent,
    actions: @Composable RowScope.() -> Unit = {},
    onDismiss: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 18.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(KiyoriUiShapes.control)
                .background(badgeColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(18.dp), tint = badgeIconTint)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
        IconButton(onClick = onDismiss) {
            Icon(Icons.Outlined.Close, "关闭$title", tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/**
 * WPS 风格六标签底部工具面板（对齐浏览器历史/下载抽屉同款全高结构：
 * 顶部 surface 固定标题与可滑标签栏 + 下方 HorizontalPager 占满剩余全部视口高度，
 * 上拉至全屏时底部绝不留白，并支持左右手势切换六大工具页）。
 */
@Composable
internal fun DocumentOfficeToolsDrawer(
    workspace: DocumentWorkspace,
    document: WorkspaceDocument,
    mode: DocumentViewerMode,
    navigation: DocumentCanvasNavigationSnapshot,
    initialTab: DocumentOfficeToolTab = DocumentOfficeToolTab.START,
    volumeTurn: Boolean = false,
    onToggleVolumeTurn: (Boolean) -> Unit = {},
    onStats: () -> Unit,
    onOutline: (Int) -> Unit,
    onPageJump: () -> Unit,
    onPrint: () -> Unit,
    onExport: () -> Unit,
    onEnterEdit: () -> Unit,
    onEnterRead: () -> Unit,
    onEnterImmersiveRead: () -> Unit,
    onKeyboard: () -> Unit,
    onImage: () -> Unit,
    onExportInk: () -> Unit,
    onAnnotation: () -> Unit,
    onHyperlink: () -> Unit,
    onAi: (String) -> Unit,
    onNarrate: () -> Unit,
    onFind: () -> Unit,
    onSpeech: (String) -> Unit,
    onOcr: () -> Unit,
    onTable: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = rememberDocumentOfficePalette()
    val tabs = remember { DocumentOfficeToolTab.entries.toList() }
    val pagerState = rememberPagerState(initialPage = tabs.indexOf(initialTab).coerceAtLeast(0), pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    LaunchedEffect(initialTab) {
        val target = tabs.indexOf(initialTab).coerceAtLeast(0)
        if (pagerState.currentPage != target) pagerState.scrollToPage(target)
    }
    var lastTextColor by remember { mutableIntStateOf(0x25272B) }
    var lastHighlightColor by remember { mutableIntStateOf(-1) }
    var fieldPending by remember(document.id) { mutableStateOf(false) }
    val fieldPanelActive = remember(document.id) { java.util.concurrent.atomic.AtomicBoolean(true) }
    DisposableEffect(fieldPanelActive) { onDispose { fieldPanelActive.set(false) } }
    val editable = document.kind == DocumentKind.DOCX && mode == DocumentViewerMode.EDIT && !workspace.busy && navigation.facts.ready

    fun insertField(command: String, keyboard: Boolean = false) {
        if (fieldPending || workspace.operationInProgress) return
        val generation = workspace.officeEngine?.state?.value?.generation ?: return
        fieldPending = true
        val admitted = workspace.executeOfficeCommand(command) { failure ->
            fieldPending = false
            if (fieldPanelActive.get() && failure == null && workspace.document?.id == document.id && workspace.officeEngine?.state?.value?.generation == generation) {
                onDismiss()
                if (keyboard) onKeyboard()
            }
        }
        if (!admitted) fieldPending = false
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DocumentOfficeDrawerHeader(
            title = if (document.kind == DocumentKind.DOCX) "Word 工具" else "文档工具",
            subtitle = if (navigation.facts.ready && navigation.facts.count > 0) {
                "第 ${navigation.facts.index + 1} / ${navigation.facts.count} 页 · ${navigation.zoomPercent}%"
            } else null,
            icon = Icons.Outlined.GridView,
            palette = palette,
            actions = {
                if (document.kind == DocumentKind.DOCX) {
                    IconButton(onClick = { onDismiss(); onKeyboard() }, enabled = editable) {
                        Icon(Icons.Outlined.Keyboard, "键盘", tint = if (editable) MaterialTheme.colorScheme.onSurface else palette.disabled)
                    }
                }
            },
            onDismiss = onDismiss,
        )
        val reducedMotion = rememberKiyoriReducedMotion()
        // 顶部 6 标签横向切换条（与浏览器下载页同款贴顶吸盘结构）
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            tabs.forEachIndexed { idx, item ->
                val selected = pagerState.currentPage == idx
                Column(
                    Modifier
                        .clip(KiyoriUiShapes.control)
                        .clickable {
                            scope.launch {
                                if (reducedMotion) pagerState.scrollToPage(idx)
                                else pagerState.animateScrollToPage(idx, animationSpec = KiyoriMotion.standardEffectsSpec(false))
                            }
                        }
                        .padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        item.label,
                        Modifier.padding(top = 8.dp, bottom = 7.dp),
                        color = if (selected) palette.accent else palette.secondaryInk,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Box(
                        Modifier
                            .width(24.dp)
                            .height(3.dp)
                            .background(if (selected) palette.accent else Color.Transparent, KiyoriUiShapes.extraSmall),
                    )
                }
            }
        }
        HorizontalDivider(color = palette.divider)

        // 主内容区占满剩余全部抽屉视口，上拉到顶绝无底部空白区域，且支持左右滑切标签
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth().background(palette.panel),
        ) { pageIdx ->
            val tab = tabs[pageIdx]
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            if (document.kind == DocumentKind.DOCX && mode != DocumentViewerMode.EDIT &&
                tab in setOf(DocumentOfficeToolTab.START, DocumentOfficeToolTab.INSERT, DocumentOfficeToolTab.REVIEW)
            ) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = palette.accentSoft,
                    modifier = Modifier.fillMaxWidth().clip(KiyoriUiShapes.control).clickable { onDismiss(); onEnterEdit() },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp), tint = palette.accent)
                        Text("当前为只读预览态，点击进入编辑模式以修改正文", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = palette.accent)
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = palette.accent)
                    }
                }
            }

            when (tab) {
                DocumentOfficeToolTab.PAPER -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OfficeHeroTile("字数统计", Icons.Outlined.Analytics, true, palette, Modifier.weight(1f)) { onDismiss(); onStats() }
                        OfficeHeroTile("文档大纲", Icons.AutoMirrored.Outlined.Segment, true, palette, Modifier.weight(1f)) { onOutline(0) }
                        OfficeHeroTile("打印预览", Icons.Outlined.Print, !workspace.busy, palette, Modifier.weight(1f)) { onDismiss(); onPrint() }
                        OfficeHeroTile("导出副本", Icons.Outlined.SaveAs, !workspace.busy, palette, Modifier.weight(1f)) { onDismiss(); onExport() }
                    }
                    OfficeSectionLabel("AI 论文辅助（需人工确认发送）", palette)
                    OfficeListCard(palette) {
                        val paperItems = listOf(
                            Triple("格式体检", "核查标题层级、术语与引用一致性", "检查本文的论文格式、标题层级、术语和引用一致性。区分能够从正文核验的问题和需要版式现场核验的项目。"),
                            Triple("目录核查", "检测章节断层、重复与缺失", "核查本文的章节层次与目录结构，标明断层、重复和缺失，不猜测未给出的内容。"),
                            Triple("摘要与关键词", "基于原文生成准确中英文摘要", "根据本文生成准确摘要、关键词与核心结论，标注依据，不添加原文没有的结论。"),
                            Triple("学术润色建议", "保留原意与术语，逐条给出润色理由", "给出本文的表达润色与重复表述修改建议，保留原意、事实、引文和术语，并逐项列出理由。"),
                            Triple("参考文献核对", "统计文中引用与参考文献对应关系", "统计本文中可见的引用与参考文献，核对引用对应关系。缺少参考文献正文时明确指出。"),
                        )
                        paperItems.forEachIndexed { index, (label, subtitle, instruction) ->
                            OfficeListRow(label, Icons.Outlined.AutoAwesome, subtitle = subtitle, palette = palette) { onAi(instruction) }
                            if (index < paperItems.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        }
                    }
                }

                DocumentOfficeToolTab.START -> {
                    DocumentOfficeCharacterTools(
                        enabled = editable,
                        lastTextColor = lastTextColor,
                        lastHighlightColor = lastHighlightColor,
                        onTextColorSelected = { lastTextColor = it },
                        onHighlightColorSelected = { lastHighlightColor = it },
                    ) { name, arguments -> workspace.executeOfficeCommand(name, arguments) }

                    // 段落卡片：对齐 + 缩进 + 行距（真实图标！）
                    OfficeSectionLabel("段落", palette)
                    Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                listOf(
                                    Triple("左对齐", Icons.Outlined.FormatAlignLeft, ".uno:LeftPara"),
                                    Triple("居中", Icons.Outlined.FormatAlignCenter, ".uno:CenterPara"),
                                    Triple("右对齐", Icons.Outlined.FormatAlignRight, ".uno:RightPara"),
                                    Triple("两端对齐", Icons.Outlined.FormatAlignJustify, ".uno:JustifyPara"),
                                    Triple("减少缩进", Icons.AutoMirrored.Outlined.FormatIndentDecrease, ".uno:DecrementIndent"),
                                    Triple("增加缩进", Icons.AutoMirrored.Outlined.FormatIndentIncrease, ".uno:IncrementIndent"),
                                ).forEach { (label, icon, command) ->
                                    Box(
                                        Modifier
                                            .size(44.dp)
                                            .clip(KiyoriUiShapes.control)
                                            .clickable(enabled = editable) { workspace.executeOfficeCommand(command) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(icon, label, Modifier.size(21.dp), tint = if (editable) palette.ink else palette.disabled)
                                    }
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = palette.divider)
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Outlined.FormatLineSpacing, null, Modifier.size(20.dp), tint = if (editable) palette.ink else palette.disabled)
                                Text("行距", color = if (editable) palette.ink else palette.disabled, style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.weight(1f))
                                listOf("单倍" to ".uno:SpacePara1", "1.5 倍" to ".uno:SpacePara15", "双倍" to ".uno:SpacePara2").forEach { (label, cmd) ->
                                    Surface(
                                        shape = KiyoriUiShapes.control,
                                        color = palette.panel,
                                        modifier = Modifier.clip(KiyoriUiShapes.control).clickable(enabled = editable) { workspace.executeOfficeCommand(cmd) },
                                    ) {
                                        Text(
                                            label,
                                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (editable) palette.ink else palette.disabled,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 项目编号卡片
                    OfficeSectionLabel("项目编号", palette)
                    Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                        Row(
                            Modifier.fillMaxWidth().padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            listOf(
                                Triple("项目符号", Icons.AutoMirrored.Outlined.FormatListBulleted, ".uno:DefaultBullet"),
                                Triple("数字编号", Icons.Outlined.FormatListNumbered, ".uno:DefaultNumbering"),
                            ).forEach { (label, icon, cmd) ->
                                Surface(
                                    Modifier.weight(1f).clip(KiyoriUiShapes.control).clickable(enabled = editable) { workspace.executeOfficeCommand(cmd) },
                                    shape = KiyoriUiShapes.control,
                                    color = palette.panel,
                                ) {
                                    Row(
                                        Modifier.padding(vertical = 11.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(icon, null, Modifier.size(19.dp), tint = if (editable) palette.ink else palette.disabled)
                                        Spacer(Modifier.width(6.dp))
                                        Text(label, style = MaterialTheme.typography.labelLarge, color = if (editable) palette.ink else palette.disabled)
                                    }
                                }
                            }
                        }
                    }
                }

                DocumentOfficeToolTab.INSERT -> {
                    val fieldEnabled = editable && !fieldPending && !workspace.operationInProgress
                    // WPS 插入页顶部 4 格主入口
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OfficeHeroTile("图片", Icons.Outlined.Image, editable, palette, Modifier.weight(1f), onClick = onImage)
                        OfficeHeroTile("表格", Icons.Outlined.TableChart, editable, palette, Modifier.weight(1f), onClick = onTable)
                        OfficeHeroTile("分页符", Icons.Outlined.InsertPageBreak, editable, palette, Modifier.weight(1f)) { workspace.executeOfficeCommand(".uno:InsertPagebreak") }
                        OfficeHeroTile("批注", Icons.Outlined.Comment, editable, palette, Modifier.weight(1f), onClick = onAnnotation)
                    }

                    OfficeListCard(palette) {
                        OfficeListRow("扫描文本", Icons.Outlined.DocumentScanner, subtitle = "提取图片文字插入文档", enabled = editable, palette = palette, onClick = onOcr)
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("语音输入", Icons.Outlined.Mic, subtitle = "系统语音转文字后审阅插入", enabled = editable, palette = palette) { onSpeech("语音输入") }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("AI 思维导图", Icons.Outlined.AccountTree, subtitle = "生成结构提纲与 Mermaid 脑图", palette = palette) {
                            onAi("根据本文生成有原文依据的分层提纲与 Mermaid 脑图，不添加未提供的信息。")
                        }
                    }

                    OfficeListCard(palette) {
                        OfficeListRow("换行符", Icons.Outlined.KeyboardReturn, subtitle = "段内软换行（不产生新段落）", enabled = fieldEnabled, palette = palette) { insertField(".uno:InsertLinebreak") }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("分栏符", Icons.Outlined.ViewColumn, subtitle = "多栏排版切换至下一栏", enabled = fieldEnabled, palette = palette) { insertField(".uno:InsertColumnBreak") }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        val pageFieldEnabled = fieldEnabled && !workspace.officeFlowLayout && !workspace.officeLayoutBusy
                        val pageHint = if (workspace.officeFlowLayout) "需先恢复原始版式" else "插入当前光标处，随分页更新"
                        OfficeListRow("当前页码", Icons.Outlined.FormatListNumbered, subtitle = pageHint, enabled = pageFieldEnabled, palette = palette) { insertField(".uno:InsertPageNumberField") }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("总页数", Icons.Outlined.Numbers, subtitle = pageHint, enabled = pageFieldEnabled, palette = palette) { insertField(".uno:InsertPageCountField") }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("脚注", Icons.Outlined.FormatQuote, subtitle = "插入后可直接输入注释正文", enabled = fieldEnabled, palette = palette) { insertField(".uno:InsertFootnote", keyboard = true) }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("尾注", Icons.Outlined.Notes, subtitle = "在文档末尾添加注释条目", enabled = fieldEnabled, palette = palette) { insertField(".uno:InsertEndnote", keyboard = true) }
                    }

                    OfficeListCard(palette) {
                        OfficeListRow("超链接", Icons.Outlined.Link, subtitle = "在光标处插入 HTTP(S) 链接", enabled = editable, palette = palette, onClick = onHyperlink)
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("固定日期", Icons.Outlined.Today, subtitle = "插入原生固定日期字段", enabled = fieldEnabled, palette = palette) { insertField(".uno:InsertDateField") }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("固定时间", Icons.Outlined.Schedule, subtitle = "插入原生固定时间字段", enabled = fieldEnabled, palette = palette) { insertField(".uno:InsertTimeField") }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("添加阅读书签", Icons.Outlined.BookmarkAdd, subtitle = "记录当前阅读进度", palette = palette) { workspace.addBookmark(); onDismiss() }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("查看书签", Icons.Outlined.Bookmarks, subtitle = "管理已保存书签", palette = palette) { onOutline(1) }
                    }
                }

                DocumentOfficeToolTab.VIEW -> {
                    // WPS 查看页顶部 4 格主入口
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OfficeHeroTile("查找", Icons.Outlined.Search, document.kind != DocumentKind.PDF, palette, Modifier.weight(1f), onClick = onFind)
                        if (document.kind == DocumentKind.DOCX) {
                            OfficeHeroTile(
                                label = if (workspace.officeFlowLayout) "原始版式" else "手机流式",
                                icon = Icons.Outlined.FitScreen,
                                enabled = (workspace.officeFlowLayout || navigation.facts.ready) && !workspace.officeLayoutBusy && !workspace.busy,
                                palette = palette,
                                modifier = Modifier.weight(1f),
                                active = workspace.officeFlowLayout,
                            ) { workspace.requestOfficeMobileLayout(!workspace.officeFlowLayout) }
                        } else {
                            OfficeHeroTile("适应屏幕", Icons.Outlined.FitScreen, navigation.facts.ready, palette, Modifier.weight(1f)) {
                                navigation.invoke(DocumentNavigationAction.FIT)
                            }
                        }
                        OfficeHeroTile(
                            label = "护眼模式",
                            icon = Icons.Outlined.Visibility,
                            enabled = true,
                            palette = palette,
                            modifier = Modifier.weight(1f),
                            active = navigation.eyeCareFilter,
                        ) { navigation.toggleEyeCareFilter() }
                        OfficeHeroTile("文档目录", Icons.AutoMirrored.Outlined.Segment, true, palette, Modifier.weight(1f)) { onOutline(0) }
                    }

                    // 阅读进度滑块卡（多页时显示）
                    if (document.kind != DocumentKind.XLSX && navigation.facts.ready && navigation.facts.count > 1) {
                        val total = navigation.facts.count
                        var sliderPage by remember(navigation.facts.index, total) { mutableFloatStateOf(navigation.facts.index.toFloat()) }
                        OfficeSectionLabel("阅读进度", palette)
                        Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "第 ${sliderPage.roundToInt() + 1} / $total 页",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accent,
                                        modifier = Modifier.clip(KiyoriUiShapes.small).clickable(onClick = onPageJump).padding(vertical = 2.dp),
                                    )
                                    Spacer(Modifier.weight(1f))
                                    val percent = ((sliderPage / (total - 1).coerceAtLeast(1)) * 100f).roundToInt()
                                    Text("$percent%", style = MaterialTheme.typography.labelMedium, color = palette.secondaryInk)
                                }
                                Slider(
                                    value = sliderPage,
                                    onValueChange = { sliderPage = it },
                                    onValueChangeFinished = { navigation.jumpToPage(sliderPage.roundToInt()) },
                                    valueRange = 0f..(total - 1).toFloat(),
                                    colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent),
                                )
                            }
                        }
                    }

                    // 视图缩放调节卡
                    if (navigation.facts.ready) {
                        OfficeSectionLabel("视图缩放", palette)
                        Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("缩放比例", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = palette.ink)
                                    FilledTonalIconButton(
                                        onClick = { navigation.invoke(DocumentNavigationAction.ZOOM_OUT) },
                                        modifier = Modifier.size(34.dp),
                                    ) { Icon(Icons.Outlined.Remove, "缩小", Modifier.size(18.dp)) }
                                    Text(
                                        "${navigation.zoomPercent}%",
                                        Modifier.widthIn(min = 56.dp),
                                        textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.ink,
                                    )
                                    FilledTonalIconButton(
                                        onClick = { navigation.invoke(DocumentNavigationAction.ZOOM_IN) },
                                        modifier = Modifier.size(34.dp),
                                    ) { Icon(Icons.Outlined.Add, "放大", Modifier.size(18.dp)) }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("适宽" to 1.0, "125%" to 1.25, "150%" to 1.5, "200%" to 2.0).forEach { (label, ratio) ->
                                        val active = abs(navigation.zoomPercent - (ratio * 100).roundToInt()) <= 4
                                        Surface(
                                            shape = KiyoriUiShapes.control,
                                            color = if (active) palette.accentSoft else palette.panel,
                                            modifier = Modifier.weight(1f).clip(KiyoriUiShapes.control).clickable { navigation.setZoomRatio(ratio) },
                                        ) {
                                            Text(
                                                label,
                                                Modifier.padding(vertical = 8.dp),
                                                textAlign = TextAlign.Center,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                color = if (active) palette.accent else palette.ink,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 阅读背景 / 护眼滤镜色板（WPS 经典 5 色圆点）
                    OfficeSectionLabel("阅读背景滤镜", palette)
                    Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DocumentCanvasTint.entries.forEach { tint ->
                                val active = navigation.canvasTint == tint
                                Column(
                                    Modifier.clip(KiyoriUiShapes.control).clickable { navigation.setCanvasTint(tint) }.padding(4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(Color(tint.swatchArgb))
                                            .border(if (active) 2.2.dp else 1.dp, if (active) palette.accent else palette.border, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        when {
                                            tint == DocumentCanvasTint.NONE -> Icon(Icons.Outlined.Block, tint.label, Modifier.size(18.dp), tint = palette.secondaryInk)
                                            active -> Icon(Icons.Outlined.Check, tint.label, Modifier.size(17.dp), tint = if (tint == DocumentCanvasTint.NIGHT) Color.White else palette.accent)
                                        }
                                    }
                                    Text(
                                        tint.label.take(4),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) palette.accent else palette.secondaryInk,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    // 阅读模式与偏好开关
                    OfficeSectionLabel("阅读设置与导航", palette)
                    OfficeListCard(palette) {
                        if (document.kind == DocumentKind.DOCX) {
                            OfficeListRow("可视化阅读 · Beta", Icons.Outlined.AutoStories, subtitle = "结构化章节卡片与原文导读", palette = palette) {
                                onDismiss(); onEnterRead()
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                            OfficeListRow("沉浸式阅读", Icons.Outlined.ChromeReaderMode, subtitle = "手机全宽连续排版阅读", palette = palette) {
                                onDismiss(); onEnterImmersiveRead()
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                            OfficeToolSwitch("音量键翻页", volumeTurn, palette, onToggleVolumeTurn)
                            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        } else if (document.kind.office) {
                            OfficeListRow(
                                if (document.kind == DocumentKind.PPTX) "开始全屏放映" else "表格移动数据视图",
                                Icons.Outlined.ChromeReaderMode,
                                palette = palette,
                            ) { onDismiss(); onEnterRead() }
                            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        }
                        OfficeToolSwitch("屏幕常亮", workspace.editorPreferences.keepScreenOn, palette) {
                            workspace.updateEditorPreferences(workspace.editorPreferences.copy(keepScreenOn = it))
                        }
                        if (document.kind == DocumentKind.XLSX) {
                            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                            OfficeToolSwitch("显示行列标题", navigation.showHeaders, palette) { navigation.toggleHeaders() }
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("跳转到指定页", Icons.Outlined.MyLocation, enabled = navigation.facts.ready && navigation.facts.count > 1, palette = palette) {
                            onDismiss(); onPageJump()
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("书签", Icons.Outlined.Bookmarks, palette = palette) { onOutline(1) }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("目录", Icons.AutoMirrored.Outlined.Segment, palette = palette) { onOutline(0) }
                    }
                }

                DocumentOfficeToolTab.REVIEW -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OfficeHeroTile("繁简转换", Icons.Outlined.Translate, true, palette, Modifier.weight(1f)) {
                            onAi("将所选正文转换为简体中文，保留数字、专有名词、引用和结构；同时说明不确定的词语。")
                        }
                        OfficeHeroTile("全文翻译", Icons.Outlined.Language, true, palette, Modifier.weight(1f)) {
                            onAi("将所选正文翻译为英文，保留标题、段落和引用，说明专业术语的译法。")
                        }
                        OfficeHeroTile("字数统计", Icons.Outlined.Analytics, true, palette, Modifier.weight(1f)) { onDismiss(); onStats() }
                        OfficeHeroTile("AI 朗读", Icons.Outlined.RecordVoiceOver, true, palette, Modifier.weight(1f)) { onDismiss(); onNarrate() }
                    }
                    OfficeListCard(palette) {
                        OfficeListRow("文档校对", Icons.Outlined.Spellcheck, subtitle = "AI 检查错别字、语法与标点（不直接覆盖原文）", palette = palette) {
                            onAi("校对本文的错别字、语法、标点和前后不一致处，逐项给出原文、建议和理由，不直接覆盖正文。")
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.divider)
                        OfficeListRow("插入批注", Icons.Outlined.Comment, subtitle = "在原生光标处添加文字批注", enabled = editable, palette = palette, onClick = onAnnotation)
                    }
                    OfficeSectionLabel("文本选区与精确定位", palette)
                    Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    Triple("全选", Icons.Outlined.SelectAll, editable),
                                    Triple("定位光标", Icons.Outlined.GpsFixed, navigation.canSelectText),
                                    Triple("选区起点", Icons.Outlined.FirstPage, navigation.canSelectText),
                                    Triple("选区终点", Icons.Outlined.LastPage, navigation.canSelectText),
                                ).forEachIndexed { idx, (label, icon, itemEnabled) ->
                                    val selected = when (idx) {
                                        1 -> navigation.selectionEdge == DocumentOfficeSelectionEdge.RESET
                                        2 -> navigation.selectionEdge == DocumentOfficeSelectionEdge.START
                                        3 -> navigation.selectionEdge == DocumentOfficeSelectionEdge.END
                                        else -> false
                                    }
                                    Surface(
                                        shape = KiyoriUiShapes.control,
                                        color = if (selected) palette.accentSoft else palette.panel,
                                        modifier = Modifier.weight(1f).clip(KiyoriUiShapes.control).clickable(enabled = itemEnabled) {
                                            when (idx) {
                                                0 -> workspace.executeOfficeCommand(".uno:SelectAll")
                                                1 -> { navigation.selectTextMode(DocumentOfficeSelectionEdge.RESET); onDismiss() }
                                                2 -> { navigation.selectTextMode(DocumentOfficeSelectionEdge.START); onDismiss() }
                                                3 -> { navigation.selectTextMode(DocumentOfficeSelectionEdge.END); onDismiss() }
                                            }
                                        },
                                    ) {
                                        Column(Modifier.padding(vertical = 10.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(icon, null, Modifier.size(19.dp), tint = if (!itemEnabled) palette.disabled else if (selected) palette.accent else palette.ink)
                                            Text(label, style = MaterialTheme.typography.labelSmall, color = if (!itemEnabled) palette.disabled else if (selected) palette.accent else palette.ink, maxLines = 1)
                                        }
                                    }
                                }
                            }
                            if (navigation.selectionEdge != null) {
                                TextButton(onClick = { navigation.selectTextMode(null) }) { Text("退出选区模式，恢复浏览翻页") }
                            } else {
                                Text("编辑态中也可直接拖动蓝色水滴选区柄快速框选文字。", style = MaterialTheme.typography.labelSmall, color = palette.secondaryInk)
                            }
                        }
                    }
                }

                DocumentOfficeToolTab.DRAW -> {
                    if (document.kind == DocumentKind.XLSX) {
                        Text("表格使用连续单元格网格。页坐标画笔适用于 Word、演示和 PDF 页面。", color = palette.secondaryInk, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        val prefs = workspace.inkPreferences
                        Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                            Column(Modifier.padding(horizontal = 14.dp)) {
                                OfficeToolSwitch("启用画笔", prefs.enabled, palette) {
                                    workspace.updateInkPreferences(prefs.copy(enabled = it))
                                    if (it && workspace.inkPreferences.enabled) onDismiss()
                                }
                                HorizontalDivider(color = palette.divider)
                                OfficeToolSwitch("使用手指书写", prefs.finger, palette) {
                                    workspace.updateInkPreferences(prefs.copy(finger = it))
                                }
                            }
                        }
                        // 三段画笔类型选择（钢笔 / 荧光笔 / 橡皮擦）
                        Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    Triple("钢笔", Icons.Outlined.Edit, DocumentInkTool.PEN),
                                    Triple("荧光笔", Icons.Outlined.Highlight, DocumentInkTool.HIGHLIGHTER),
                                    Triple("橡皮擦", Icons.Outlined.AutoFixNormal, DocumentInkTool.ERASER),
                                ).forEach { (label, icon, tool) ->
                                    val active = prefs.tool == tool
                                    Surface(
                                        Modifier
                                            .weight(1f)
                                            .clip(KiyoriUiShapes.control)
                                            .clickable {
                                                workspace.updateInkPreferences(prefs.copy(tool = tool, enabled = true))
                                                if (workspace.inkPreferences.enabled) onDismiss()
                                            },
                                        shape = KiyoriUiShapes.control,
                                        color = if (active) palette.accentSoft else palette.panel,
                                    ) {
                                        Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(icon, label, Modifier.size(22.dp), tint = if (active) palette.accent else palette.ink)
                                            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) palette.accent else palette.ink)
                                        }
                                    }
                                }
                            }
                        }
                        // 6 色画笔色板
                        Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                listOf(0xFF25272B, 0xFF2962FF, 0xFFE94747, 0xFF39A76B, 0xFFFFC928, 0xFF8E24AA).forEach { color ->
                                    val active = prefs.color == color.toInt()
                                    Box(
                                        Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(Color(color))
                                            .then(if (active) Modifier.border(2.2.dp, palette.accent, CircleShape) else Modifier)
                                            .clickable { workspace.updateInkPreferences(prefs.copy(color = color.toInt())) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (active) Icon(Icons.Outlined.Check, "已选颜色", tint = Color.White, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        // 4 档视觉笔宽预设 + 细调滑块 + 撤销/重做/清除
                        Surface(shape = KiyoriUiShapes.card, color = palette.card) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(0.0025f to 1.5.dp, 0.0055f to 3.dp, 0.010f to 5.dp, 0.016f to 7.dp).forEach { (preset, heightDp) ->
                                        val active = abs(prefs.width - preset) < 0.0018f
                                        Box(
                                            Modifier
                                                .weight(1f)
                                                .height(38.dp)
                                                .clip(KiyoriUiShapes.control)
                                                .background(if (active) palette.accentSoft else palette.panel)
                                                .clickable { workspace.updateInkPreferences(prefs.copy(width = preset)) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth(0.55f)
                                                    .height(heightDp)
                                                    .background(if (active) palette.accent else palette.ink, KiyoriUiShapes.extraSmall),
                                            )
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("笔宽 ${(prefs.width * 600).toInt()} · 共 ${workspace.inkState.strokes.size} 笔", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = palette.secondaryInk)
                                    IconButton(onClick = workspace::undoInk, modifier = Modifier.size(34.dp)) { Icon(Icons.AutoMirrored.Outlined.Undo, "撤销笔迹", Modifier.size(19.dp), tint = palette.ink) }
                                    IconButton(onClick = workspace::redoInk, modifier = Modifier.size(34.dp)) { Icon(Icons.AutoMirrored.Outlined.Redo, "重做笔迹", Modifier.size(19.dp), tint = palette.ink) }
                                    IconButton(onClick = workspace::clearInk, modifier = Modifier.size(34.dp)) { Icon(Icons.Outlined.DeleteOutline, "清除批注", Modifier.size(19.dp), tint = MaterialTheme.colorScheme.error) }
                                }
                                Slider(
                                    value = prefs.width,
                                    onValueChange = { workspace.updateInkPreferences(prefs.copy(width = it)) },
                                    valueRange = .001f..0.02f,
                                    colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent),
                                )
                            }
                        }
                        Button(
                            onClick = onExportInk,
                            enabled = workspace.inkState.strokes.isNotEmpty() && !workspace.busy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.Outlined.PictureAsPdf, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("导出带批注 PDF（页面图像）")
                        }
                        if (workspace.inkSaveFailed) TextButton(onClick = workspace::persistDocumentInk) { Text("重试保存批注") }
                        Text(
                            "批注自动保存在原始快照的页坐标中。为避免版式变化错位，有批注时需先导出或清除，再编辑正文或切换手机流式。",
                            color = palette.secondaryInk,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun OfficeSectionLabel(title: String, palette: DocumentOfficePalette) {
    Text(title, Modifier.padding(start = 6.dp), color = palette.secondaryInk, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun OfficeHeroTile(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    palette: DocumentOfficePalette,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier.clip(KiyoriUiShapes.control).clickable(enabled = enabled, onClick = onClick),
        shape = KiyoriUiShapes.control,
        color = if (active) palette.accentSoft else palette.card,
    ) {
        Column(
            Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                icon,
                null,
                Modifier.size(22.dp),
                tint = when {
                    !enabled -> palette.disabled
                    active -> palette.accent
                    else -> palette.ink
                },
            )
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                color = when {
                    !enabled -> palette.disabled
                    active -> palette.accent
                    else -> palette.ink
                },
            )
        }
    }
}

@Composable
private fun OfficeListCard(palette: DocumentOfficePalette, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = KiyoriUiShapes.card, color = palette.card) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun OfficeListRow(
    label: String,
    icon: ImageVector,
    subtitle: String? = null,
    enabled: Boolean = true,
    palette: DocumentOfficePalette,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (enabled) palette.ink else palette.disabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = if (enabled) palette.ink else palette.disabled)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = if (enabled) palette.secondaryInk else palette.disabled, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = if (enabled) palette.secondaryInk else palette.disabled)
    }
}

@Composable
private fun OfficeToolSwitch(label: String, checked: Boolean, palette: DocumentOfficePalette, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable { onChecked(!checked) }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = palette.ink, style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChecked, colors = SwitchDefaults.colors(checkedTrackColor = palette.accent))
    }
}
