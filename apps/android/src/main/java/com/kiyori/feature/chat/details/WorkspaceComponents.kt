package com.kiyori.feature.chat.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriScrollStateHandle
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

private val DETAILS_PROJECT_TONES =
    listOf(
        KiyoriSemanticTone.BLUE,
        KiyoriSemanticTone.PURPLE,
        KiyoriSemanticTone.CYAN,
        KiyoriSemanticTone.GREEN,
        KiyoriSemanticTone.ORANGE,
        KiyoriSemanticTone.PINK,
    )

internal fun detailsProjectTone(projectId: String): KiyoriSemanticTone {
    val index = (projectId.hashCode() and Int.MAX_VALUE) % DETAILS_PROJECT_TONES.size
    return DETAILS_PROJECT_TONES[index]
}

@Composable
internal fun workspaceTime(timestamp: Long): String =
    remember(timestamp, LocalConfiguration.current.locales) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp))
    }

@Composable
internal fun WorkspaceHeading(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        trailing?.invoke()
    }
}

/** 对齐 dsh-Go 晨雾玻璃分组卡：20dp 连续圆角 + 62%/5% 磨砂底 + 0.5dp 发丝边与顶缘高光 + 90ms 按压缩放。 */
@Composable
internal fun WorkspaceSectionCard(
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Unspecified,
    accentBorder: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val resolvedFill = if (containerColor == Color.Unspecified) mist.cardFill else containerColor
    val cornerRadius = 20.dp
    if (onClick != null) {
        val source = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick,
            interactionSource = source,
            modifier = modifier
                .fillMaxWidth()
                .kiyoriPressScale(source)
                .then(if (accentBorder) Modifier else Modifier.kiyoriGlassCardEdge(cornerRadius, mist)),
            shape = KiyoriUiShapes.groupCard,
            color = resolvedFill,
            border = if (accentBorder) BorderStroke(1.dp, colors.primary.copy(alpha = 0.5f)) else null,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    } else {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .then(if (accentBorder) Modifier else Modifier.kiyoriGlassCardEdge(cornerRadius, mist)),
            shape = KiyoriUiShapes.groupCard,
            color = resolvedFill,
            border = if (accentBorder) BorderStroke(1.dp, colors.primary.copy(alpha = 0.5f)) else null,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}

/** 概览与项目页的紧凑指标瓦片（下沉槽底 + tabular 等宽数字）。 */
@Composable
internal fun WorkspaceMetricTile(
    label: String,
    value: String,
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    modifier: Modifier = Modifier,
    subtext: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val toneColors = tone.resolveColors()
    val body: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = toneColors.icon,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.titleMedium),
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtext.isNullOrBlank()) {
                Text(
                    text = subtext,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (onClick != null) {
        val source = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick,
            interactionSource = source,
            modifier = modifier.kiyoriPressScale(source),
            shape = KiyoriUiShapes.control,
            color = mist.sunkenFill,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
        ) { body() }
    } else {
        Surface(
            modifier = modifier,
            shape = KiyoriUiShapes.control,
            color = mist.sunkenFill,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
        ) { body() }
    }
}

/** 折叠式卡片容器：替代零散 TextButton 折叠条，信息分组更清晰。 */
@Composable
internal fun WorkspaceDisclosureCard(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = colors.surface,
        border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClick = onToggle)
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (icon != null) {
                    KiyoriSemanticIconBadge(
                        imageVector = icon,
                        tone = tone,
                        contentDescription = null,
                        containerSize = 32.dp,
                        iconSize = 18.dp,
                        shape = KiyoriUiShapes.small,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                AuditExpansionIcon(expanded)
            }
            if (expanded) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = colors.outlineVariant.copy(alpha = 0.55f),
                )
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
            }
        }
    }
}

/** 一键复制图标按钮，复制后给出清晰的对勾反馈，随内容切换自动复位。 */
@Composable
internal fun WorkspaceCopyButton(
    textToCopy: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember(textToCopy) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    IconButton(
        onClick = {
            clipboard.setText(AnnotatedString(textToCopy))
            copied = true
        },
        modifier = modifier,
    ) {
        Icon(
            imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
            contentDescription = contentDescription,
            tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(19.dp),
        )
    }
}

/** 两栏沿用同一阅读与滚动顺序，紧凑窗把次要信息放在当前行动下方。采用分组页画布增强层次感。 */
@Composable
internal fun WorkspaceOverview(
    main: @Composable ColumnScope.() -> Unit,
    related: @Composable ColumnScope.() -> Unit,
) {
    val surfaces = kiyoriSurfaceColors()
    Box(Modifier.fillMaxSize().background(surfaces.groupedPage)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 1080.dp).fillMaxWidth(),
        ) {
            val wide = maxWidth >= 840.dp
            val scroll = rememberScrollState()
            val body =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 36.dp)
            val spacing = Arrangement.spacedBy(14.dp)
            if (wide) {
                Row(body, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1.25f), verticalArrangement = spacing, content = main)
                    Column(Modifier.weight(1f), verticalArrangement = spacing, content = related)
                }
            } else {
                Column(body, verticalArrangement = spacing) {
                    main()
                    related()
                }
            }
            KiyoriScrollStateHandle(
                scrollState = scroll,
                modifier = Modifier.fillMaxSize().padding(vertical = 10.dp),
            )
        }
    }
}

@Composable
internal fun WorkspaceMeta(value: String, modifier: Modifier = Modifier) {
    Text(
        text = value,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun WorkspaceSearch(query: String, label: Int, limit: Int = 80, change: (String) -> Unit) {
    val prompt = stringResource(label)
    val focus = LocalFocusManager.current
    KiyoriSearchField(
        query,
        { if (it.length <= limit || it.length < query.length) change(it) },
        Modifier.fillMaxWidth().semantics { contentDescription = prompt },
        placeholder = prompt,
        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(20.dp)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        trailingIcon =
            if (query.isEmpty()) null
            else ({
                IconButton({ change("") }) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.clear_search))
                }
            }),
    )
}

/** 短标题等宽对齐，支持可选红/主色角标圆点。按实际字体量取最长项，窄窗和长译文自动切可滚动页签。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> WorkspaceTabs(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    badge: ((T) -> Boolean)? = null,
    compact: Boolean = false,
    showDivider: Boolean = true,
    select: (T) -> Unit,
) {
    val titles = options.map { label(it) }
    val index = options.indexOf(selected).coerceAtLeast(0)
    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val horizontalPadding = if (compact) 6.dp else 12.dp
    val textWidths =
        remember(titles, style, measurer, density) {
            with(density) {
                val normal = style.copy(fontWeight = FontWeight.Normal)
                titles.map { title ->
                    val width =
                        maxOf(
                            measurer.measure(title, style, maxLines = 1).size.width,
                            measurer.measure(title, normal, maxLines = 1).size.width,
                        )
                    width.toDp() + 4.dp
                }
            }
        }
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val tabs: @Composable () -> Unit = {
        options.forEachIndexed { i, option ->
            val hasDot = badge?.invoke(option) == true
            Tab(
                selected = i == index,
                onClick = {
                    if (i != index) {
                        focus.clearFocus()
                        select(option)
                    }
                },
                selectedContentColor = colors.primary,
                unselectedContentColor = colors.onSurfaceVariant,
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = horizontalPadding, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = titles[i],
                        modifier = Modifier.width(textWidths[i]),
                        textAlign = TextAlign.Center,
                        style = style,
                        fontWeight = if (i == index) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hasDot) {
                        Spacer(modifier = Modifier.width(3.dp))
                        Box(
                            modifier = Modifier.size(6.dp).clip(CircleShape).background(colors.primary),
                        )
                    }
                }
            }
        }
    }
    val dividerContent: @Composable () -> Unit = {
        if (showDivider) {
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minWidth = if (compact) 48.dp else 56.dp
        val extraWidth = if (compact) 8.dp else 12.dp
        val badgeAllowance = if (badge != null && options.any { badge(it) }) 10.dp else 0.dp
        val widestTab = (textWidths.max() + horizontalPadding * 2 + extraWidth + badgeAllowance).coerceAtLeast(minWidth)
        val forceScrollableForDenseFiveTabs =
            options.size >= 5 && (maxWidth < 360.dp || density.fontScale >= 1.25f)
        if (!forceScrollableForDenseFiveTabs && widestTab * options.size <= maxWidth) {
            PrimaryTabRow(
                selectedTabIndex = index,
                containerColor = Color.Transparent,
                divider = dividerContent,
                tabs = tabs,
            )
        } else {
            PrimaryScrollableTabRow(
                selectedTabIndex = index,
                edgePadding = if (compact) 6.dp else 8.dp,
                minTabWidth = if (compact) 56.dp else 64.dp,
                containerColor = Color.Transparent,
                divider = dividerContent,
                tabs = tabs,
            )
        }
    }
}

@Composable
internal fun <T> WorkspaceFilters(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    select: (T) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            val active = option == selected
            FilterChip(
                selected = active,
                onClick = { if (!active) select(option) },
                label = { Text(label(option)) },
                leadingIcon =
                    if (active) ({ Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) }) else null,
            )
        }
    }
}

/** 单行横向可滚动选择条（避免筛选标签折行挤压下方列表可视高度）。 */
@Composable
internal fun <T> WorkspaceHorizontalFilters(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    select: (T) -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val active = option == selected
            FilterChip(
                selected = active,
                onClick = { if (!active) select(option) },
                label = { Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon =
                    if (active) ({ Icon(Icons.Outlined.Check, null, Modifier.size(15.dp)) }) else null,
            )
        }
    }
}

@Composable
internal fun WorkspaceProblem(message: String, retryLabel: Int = R.string.refresh, retry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = KiyoriUiShapes.card,
        color = colors.errorContainer,
        contentColor = colors.onErrorContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.padding(top = 2.dp).size(20.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
            TextButton(
                onClick = retry,
                modifier = Modifier.align(Alignment.End),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onErrorContainer),
            ) {
                Text(stringResource(retryLabel))
            }
        }
    }
}

@Composable
internal fun WorkspaceGlyph(
    icon: ImageVector,
    emphasis: Boolean = false,
    tone: KiyoriSemanticTone? = null,
) {
    if (tone != null) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = tone,
            contentDescription = null,
            containerSize = 40.dp,
            iconSize = 20.dp,
            shape = KiyoriUiShapes.control,
        )
    } else {
        val colors = MaterialTheme.colorScheme
        Surface(
            shape = KiyoriUiShapes.control,
            color = if (emphasis) colors.primaryContainer else colors.surfaceContainerHigh,
            contentColor = if (emphasis) colors.onPrimaryContainer else colors.onSurfaceVariant,
        ) {
            Icon(icon, null, Modifier.padding(10.dp).size(20.dp))
        }
    }
}

/** 现代圆角展开卡片：折叠时整卡可点，展开后仅标题行触发折叠，正文与内部控件交互互不冲突。 */
@Composable
internal fun WorkspaceExpandableRow(
    expanded: Boolean,
    toggle: () -> Unit,
    header: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val click = Modifier.clickable(role = Role.Button, onClick = toggle)
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
        shape = KiyoriUiShapes.card,
        color = colors.surface,
        border =
            BorderStroke(
                width = if (expanded) 1.dp else 0.5.dp,
                color = if (expanded) colors.primary.copy(alpha = 0.35f) else colors.outlineVariant.copy(alpha = 0.65f),
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(if (expanded) Modifier else click)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().then(if (expanded) click else Modifier).heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                header()
                AuditExpansionIcon(expanded)
            }
            content()
        }
    }
}

/** 现代化圆角列表项卡片，支持语义图标徽标与右侧操作槽。 */
@Composable
internal fun WorkspaceRow(
    title: String,
    icon: ImageVector,
    updated: Long?,
    onClick: (() -> Unit)?,
    emphasis: Boolean = false,
    tone: KiyoriSemanticTone? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cardModifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkspaceGlyph(icon, emphasis = emphasis, tone = tone)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                content()
                if (updated != null) {
                    Text(
                        text = workspaceTime(updated),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else if (onClick != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = cardModifier,
            shape = KiyoriUiShapes.card,
            color = colors.surface,
            border =
                BorderStroke(
                    width = if (emphasis) 1.dp else 0.5.dp,
                    color = if (emphasis) colors.primary.copy(alpha = 0.35f) else colors.outlineVariant.copy(alpha = 0.65f),
                ),
            content = rowContent,
        )
    } else {
        Surface(
            modifier = cardModifier,
            shape = KiyoriUiShapes.card,
            color = colors.surface,
            border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.65f)),
            content = rowContent,
        )
    }
}

@Composable
internal fun ResetResults(reset: () -> Unit) {
    KiyoriStateMessage(
        title = stringResource(R.string.library_no_results),
        icon = Icons.Outlined.Search,
        action = { TextButton(onClick = reset) { Text(stringResource(R.string.agent_see_all)) } },
    )
}

@Composable
internal fun DiscardWorkspaceChanges(discard: () -> Unit, stay: () -> Unit) {
    KiyoriConfirmDialog(
        title = stringResource(R.string.pkg_env_discard_title),
        message = stringResource(R.string.agent_discard_hint),
        destructive = true,
        confirmText = stringResource(R.string.pkg_env_discard),
        onConfirm = discard,
        onDismiss = stay,
    )
}
