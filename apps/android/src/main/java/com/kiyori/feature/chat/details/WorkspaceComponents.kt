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
    Box(Modifier.fillMaxSize()) {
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

/** 宽度不足时按最长标题扩展整条胶囊，并随页面切换保持选中项可见。 */
@Composable
internal fun <T> WorkspaceTabs(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    badge: ((T) -> Boolean)? = null,
    select: (T) -> Unit,
) {
    if (options.isEmpty()) return
    val segments = options.map { it to label(it) }
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    val measurer = rememberTextMeasurer()
    fun labelWidth(style: androidx.compose.ui.text.TextStyle) = with(density) {
        val bold = style.copy(fontWeight = FontWeight.SemiBold)
        segments.maxOf { measurer.measure(it.second, bold, maxLines = 1).size.width }.toDp()
    }
    val motionReduced = com.kiyori.design.theme.rememberKiyoriReducedMotion()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = (maxWidth - 6.dp) / options.size
        val compact = labelWidth(MaterialTheme.typography.labelLarge) + 12.dp > available
        val minimum = if (compact) labelWidth(MaterialTheme.typography.labelMedium) + 8.dp else 48.dp
        val slot = maxOf(available, minimum, 48.dp)
        val viewport = maxWidth
        val scroll = rememberScrollState()
        val overflow = slot > available
        val index = options.indexOf(selected).coerceAtLeast(0)
        androidx.compose.runtime.LaunchedEffect(index, slot, viewport, density) {
            val target = with(density) { (slot * (index + 0.5f) + 3.dp - viewport / 2).roundToPx() }.coerceAtLeast(0)
            if (motionReduced) scroll.scrollTo(target) else scroll.animateScrollTo(target)
        }
        Box(if (overflow) Modifier.horizontalScroll(scroll) else Modifier.fillMaxWidth()) {
            com.kiyori.ui.components.KiyoriSegmentedPill(
                segments = segments, selected = selected, enabled = true, badge = badge, dragEnabled = !overflow,
                glass = true, compactLabels = compact,
                modifier = Modifier.width(slot * options.size + 6.dp),
                onSelect = { focus.clearFocus(); select(it) },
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
            com.kiyori.ui.components.KiyoriCapsuleChip(
                label = label(option),
                selected = active,
                onClick = { if (!active) select(option) },
                icon = if (active) Icons.Outlined.Check else null,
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
