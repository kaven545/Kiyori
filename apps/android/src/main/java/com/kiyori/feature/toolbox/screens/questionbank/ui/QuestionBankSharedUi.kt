package com.kiyori.feature.toolbox.screens.questionbank.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankDatabase
import com.kiyori.feature.toolbox.screens.questionbank.QuestionConflictDetail
import com.kiyori.feature.toolbox.screens.questionbank.QuestionItem
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.SearchIndexStatus
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriGlassIconButton
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriTopBarActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

/**
 * 题库语义视觉配色，与 Kiyori Material 3 高度融合：
 * - 答案（翡翠绿）、考点还原（暖琥珀金）、标准解析（深邃蓝）采用两段式头/体卡片；
 * - 浅色与深色模式分别使用高对比度（>= 4.5:1）语义表面与前景色，避免夜间模式下出现刺眼浅色块或低对比度文字。
 */
@Immutable
internal object QbSemanticPalette {
    @Composable
    private fun isDark(): Boolean = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)

    // 答案卡片（翡翠绿）
    val answerHeaderBg: Color
        @Composable get() = if (isDark()) Color(0xFF163529) else Color(0xFFE7F6EF)
    val answerBodyBg: Color
        @Composable get() = if (isDark()) Color(0xFF10261E) else Color(0xFFF6FBF8)
    val answerBg: Color
        @Composable get() = if (isDark()) Color(0xFF142E24) else Color(0xFFEAF7F1)
    val answerBorder: Color
        @Composable get() = if (isDark()) Color(0xFF2B6B52) else Color(0xFFC2E5D5)
    val answerTitle: Color
        @Composable get() = if (isDark()) Color(0xFF7BE0B5) else Color(0xFF1A6B4D)
    val answerText: Color
        @Composable get() = if (isDark()) Color(0xFFDDF5EA) else Color(0xFF132E24)

    // 考点还原卡片（暖琥珀金）
    val pointHeaderBg: Color
        @Composable get() = if (isDark()) Color(0xFF3A2B12) else Color(0xFFFBF1DA)
    val pointBodyBg: Color
        @Composable get() = if (isDark()) Color(0xFF281E0E) else Color(0xFFFFFCF5)
    val pointBg: Color
        @Composable get() = if (isDark()) Color(0xFF332610) else Color(0xFFFDF5E4)
    val pointBorder: Color
        @Composable get() = if (isDark()) Color(0xFF6E5120) else Color(0xFFEED9AD)
    val pointTitle: Color
        @Composable get() = if (isDark()) Color(0xFFF7C96E) else Color(0xFF8B5A08)
    val pointText: Color
        @Composable get() = if (isDark()) Color(0xFFF6E7C8) else Color(0xFF3A2707)

    // 标准解析卡片（深邃蓝）
    val explainHeaderBg: Color
        @Composable get() = if (isDark()) Color(0xFF152C47) else Color(0xFFE7F1FD)
    val explainBodyBg: Color
        @Composable get() = if (isDark()) Color(0xFF0F2036) else Color(0xFFF7FAFF)
    val explainBg: Color
        @Composable get() = if (isDark()) Color(0xFF132740) else Color(0xFFECF4FD)
    val explainBorder: Color
        @Composable get() = if (isDark()) Color(0xFF2A5485) else Color(0xFFC2DAF6)
    val explainTitle: Color
        @Composable get() = if (isDark()) Color(0xFF8AC0FF) else Color(0xFF1E5799)
    val explainText: Color
        @Composable get() = if (isDark()) Color(0xFFDCEBFA) else Color(0xFF142A44)

    // 对错与强调色
    val correctGreen: Color
        @Composable get() = if (isDark()) Color(0xFF6FE0AE) else Color(0xFF1E7E5B)
    val correctGreenBg: Color
        @Composable get() = if (isDark()) Color(0xFF153327) else Color(0xFFEAF7F1)
    val correctGreenBorder: Color
        @Composable get() = if (isDark()) Color(0xFF2F7D5E) else Color(0xFF8DC8B5)

    val wrongRed: Color
        @Composable get() = if (isDark()) Color(0xFFFF8A80) else Color(0xFFD93829)
    val wrongRedBg: Color
        @Composable get() = if (isDark()) Color(0xFF3D191B) else Color(0xFFFDECEC)
    val wrongRedBorder: Color
        @Composable get() = if (isDark()) Color(0xFF8C393F) else Color(0xFFE39CA4)

    val highlightCoral: Color
        @Composable get() = if (isDark()) Color(0xFFFF8A80) else Color(0xFFD93829)
    val warmGold: Color
        @Composable get() = if (isDark()) Color(0xFFF5BE5B) else Color(0xFFC07A12)
    val deepBlue: Color
        @Composable get() = if (isDark()) Color(0xFF82BAFF) else Color(0xFF1E5799)
    val softIndigo: Color
        @Composable get() = if (isDark()) Color(0xFFA99EFF) else Color(0xFF6B5CE7)

    // 快捷入口柔色容器
    val shortcutWrongBg: Color
        @Composable get() = if (isDark()) Color(0xFF3B1B1D) else Color(0xFFFDE9E8)
    val shortcutWrongTint: Color
        @Composable get() = if (isDark()) Color(0xFFFF8A80) else Color(0xFFD94A43)
    val shortcutFavBg: Color
        @Composable get() = if (isDark()) Color(0xFF3A2A12) else Color(0xFFFFF3E0)
    val shortcutFavTint: Color
        @Composable get() = if (isDark()) Color(0xFFF5BE5B) else Color(0xFFC07A12)
    val shortcutNoteBg: Color
        @Composable get() = if (isDark()) Color(0xFF28224A) else Color(0xFFEDE9FF)
    val shortcutNoteTint: Color
        @Composable get() = if (isDark()) Color(0xFFA99EFF) else Color(0xFF6B5CE7)
    val shortcutHistoryBg: Color
        @Composable get() = if (isDark()) Color(0xFF153327) else Color(0xFFE7F6EF)
    val shortcutHistoryTint: Color
        @Composable get() = if (isDark()) Color(0xFF6FE0AE) else Color(0xFF1E7E5B)
    val shortcutBuildBg: Color
        @Composable get() = if (isDark()) Color(0xFF152C47) else Color(0xFFE7F1FD)
    val shortcutBuildTint: Color
        @Composable get() = if (isDark()) Color(0xFF82BAFF) else Color(0xFF1E5799)

    // 搜索设置四色序列（红、绿、金、蓝）
    val filterChipColors: List<Color>
        @Composable get() = if (isDark()) {
            listOf(
                Color(0xFFFF8A7A),
                Color(0xFF6FE0AE),
                Color(0xFFF5BE5B),
                Color(0xFF82BAFF),
            )
        } else {
            listOf(
                Color(0xFFD94A38),
                Color(0xFF1E7E5B),
                Color(0xFFC07A12),
                Color(0xFF2563B0),
            )
        }

    // 题型分组彩色圆点序列
    val typeDotColors: List<Color>
        @Composable get() = if (isDark()) {
            listOf(
                Color(0xFFFF8A80),
                Color(0xFF6FE0AE),
                Color(0xFFF5BE5B),
                Color(0xFF82BAFF),
                Color(0xFFB39DFF),
                Color(0xFF5CD6E6),
            )
        } else {
            listOf(
                Color(0xFFE85D52),
                Color(0xFF1E7E5B),
                Color(0xFFD48917),
                Color(0xFF2563B0),
                Color(0xFF7B61D9),
                Color(0xFF0E8A9B),
            )
        }
}

internal fun Modifier.qbDashedBorder(
    color: Color,
    strokeWidth: Dp = 1.5.dp,
    cornerRadius: Dp = 8.dp,
    dashLength: Dp = 5.dp,
    gapLength: Dp = 3.dp,
): Modifier = drawBehind {
    val stroke = Stroke(
        width = strokeWidth.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashLength.toPx(), gapLength.toPx()), 0f),
    )
    drawRoundRect(
        color = color,
        cornerRadius = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx()),
        style = stroke,
    )
}

@Composable
internal fun QbTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val mist = kiyoriMistBackdropColors()
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (onBack != null) {
                KiyoriGlassIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                )
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    text = title,
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            KiyoriTopBarActions(content = actions)
        }
        HorizontalDivider(thickness = 0.5.dp, color = mist.cardHairline)
    }
}

/** 两段式柔和解析卡：顶部柔色标题栏 + 细分割线 + 清晰正文区。 */
@Composable
internal fun QbSolutionSectionCard(
    title: String,
    headerColor: Color,
    bodyColor: Color,
    borderColor: Color,
    titleColor: Color,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = bodyColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headerColor)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                )
                trailing?.invoke()
            }
            HorizontalDivider(thickness = 0.75.dp, color = borderColor.copy(alpha = 0.75f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun QbMarkdownOrHighlightedText(
    text: String,
    textColor: Color,
    highlightTerms: List<String> = emptyList(),
    useMarkdown: Boolean = false,
    fontMultiplier: Float = 1.0f,
    bold: Boolean = false,
    baseFontSizeSp: Float? = null,
) {
    val baseStyle = MaterialTheme.typography.bodyLarge
    val scaledStyle = remember(baseStyle, fontMultiplier, bold, baseFontSizeSp) {
        val baseSize = baseFontSizeSp ?: if (baseStyle.fontSize.value > 0f) baseStyle.fontSize.value else 16f
        val baseLine = if (baseFontSizeSp != null) baseFontSizeSp * 1.48f
        else if (baseStyle.lineHeight.value > 0f) baseStyle.lineHeight.value else 24f
        baseStyle.copy(
            fontSize = (baseSize * fontMultiplier).sp,
            lineHeight = (baseLine * fontMultiplier).sp,
            fontWeight = if (bold) FontWeight.Bold else baseStyle.fontWeight,
        )
    }

    if (useMarkdown && highlightTerms.isEmpty() && (text.contains("$") || text.contains("```") || text.contains("**") || text.contains("|"))) {
        MarkdownTextComposable(
            text = text,
            textColor = textColor,
            modifier = Modifier.fillMaxWidth(),
        )
    } else if (highlightTerms.isNotEmpty()) {
        val highlightColor = QbSemanticPalette.highlightCoral
        Text(
            text = remember(text, highlightTerms, highlightColor) {
                buildHighlightedText(text, highlightTerms, highlightColor)
            },
            style = scaledStyle,
            color = textColor,
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        Text(
            text = text,
            style = scaledStyle,
            color = textColor,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

internal fun buildHighlightedText(
    source: String,
    terms: List<String>,
    highlightColor: Color = Color(0xFFE05246),
): AnnotatedString {
    if (source.isEmpty() || terms.isEmpty()) return AnnotatedString(source)
    val lower = source.lowercase()
    val marks = BooleanArray(source.length)
    for (term in terms) {
        val needle = term.lowercase().trim()
        if (needle.isEmpty()) continue
        var start = 0
        while (start < lower.length) {
            val idx = lower.indexOf(needle, start)
            if (idx < 0) break
            for (i in idx until (idx + needle.length).coerceAtMost(marks.size)) {
                marks[i] = true
            }
            start = idx + needle.length
        }
    }
    return buildAnnotatedString {
        append(source)
        var i = 0
        while (i < marks.size) {
            if (!marks[i]) {
                i++
                continue
            }
            val start = i
            while (i < marks.size && marks[i]) i++
            addStyle(
                SpanStyle(
                    color = highlightColor,
                    fontWeight = FontWeight.Bold,
                    background = highlightColor.copy(alpha = 0.10f),
                ),
                start,
                i,
            )
        }
    }
}

internal fun formatIntWithCommas(value: Int): String =
    NumberFormat.getIntegerInstance(Locale.US).format(value)

/** 无 M3 默认末端圆点/缝隙的纤细进度条，保持与设计稿一致的干净视觉。 */
@Composable
internal fun QbLinearProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** 统一带左侧方形勾选框的圆角选项标签：不使用 M3 Surface(onClick) 避免 48dp 隐形热区外扩，保证精准紧凑的边框高度与行距。 */
@Composable
internal fun QbFilterChipBox(
    label: String,
    selected: Boolean,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val unselectedBg = MaterialTheme.colorScheme.surface
    val bg = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f)
        selected -> accentColor.copy(alpha = if (isDark) 0.22f else 0.10f)
        else -> unselectedBg
    }
    val border = when {
        !enabled -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        selected -> accentColor.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.78f)
    }
    val textColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        selected -> if (isDark) accentColor.copy(alpha = 0.95f) else accentColor
        else -> MaterialTheme.colorScheme.onSurface
    }
    val chipShape = KiyoriUiShapes.control
    Surface(
        modifier = modifier,
        shape = chipShape,
        color = bg,
        border = BorderStroke(if (selected) 1.dp else 0.75.dp, border),
    ) {
        Row(
            modifier = Modifier
                .clip(chipShape)
                .clickable(enabled = enabled, onClick = onClick)
                .semantics { this.semanticsSelected = selected && enabled }
                .heightIn(min = 48.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Surface(
                modifier = Modifier.size(16.dp),
                shape = KiyoriUiShapes.extraSmall,
                color = if (selected && enabled) accentColor else Color.Transparent,
                border = BorderStroke(
                    width = 1.15.dp,
                    color = if (selected && enabled) accentColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f),
                ),
            ) {
                if (selected && enabled) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 后台全文检索索引轻量非阻塞进度条（支持暂停、继续与取消）。 */
@Composable
internal fun QbSearchIndexProgressBanner(
    status: SearchIndexStatus,
    onResume: () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
) {
    if (status.engine != "fts4_building" && status.engine != "fts4_pending" && status.engine != "fts4_paused") return
    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        status.building -> "后台优化全文索引：${status.indexedCount} / ${status.totalQuestions}"
                        status.paused && status.indexedCount > 0 -> "全文索引已暂停：${status.indexedCount} / ${status.totalQuestions}"
                        status.paused -> "全文索引未构建（当前可直接使用关键词搜题）"
                        else -> "全文索引待续建：${status.indexedCount} / ${status.totalQuestions}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = if (status.building) onPause else onResume,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            when {
                                status.building -> "暂停"
                                status.indexedCount > 0 -> "继续"
                                else -> "构建"
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (status.building || status.indexedCount > 0) {
                        TextButton(
                            onClick = onCancel,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("取消", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (status.building || status.indexedCount > 0) {
                QbLinearProgressBar(
                    progress = status.progressFraction,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(KiyoriUiShapes.pill),
                )
            }
        }
    }
}

// 有界配图 LRU 缓存（按像素估算上限 16 MiB），避免滑题/搜题反复查 SQLite 与全尺寸重复解码导致 OOM。
private val qbQuestionImageCache =
    object : android.util.LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1024)
    }

private fun decodeBoundedQuestionImage(bytes: ByteArray, maxEdgePx: Int = 1440): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (bounds.outWidth / (sampleSize * 2) >= maxEdgePx || bounds.outHeight / (sampleSize * 2) >= maxEdgePx) {
        sampleSize *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
}

/** 题目配图预览 + 双指缩放/拖拽/双击复位大图查看器。 */
@Composable
internal fun QbQuestionImagesRow(
    imageIds: List<String>,
    db: QuestionBankDatabase,
) {
    if (imageIds.isEmpty()) return
    var zoomedBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        imageIds.forEach { imgId ->
            val cached = remember(imgId) { qbQuestionImageCache.get(imgId) }
            val bitmap by produceState<ImageBitmap?>(initialValue = cached, key1 = imgId) {
                if (value != null) return@produceState
                value = withContext(Dispatchers.IO) {
                    qbQuestionImageCache.get(imgId) ?: db.getImageBytes(imgId)?.let { bytes ->
                        runCatching { decodeBoundedQuestionImage(bytes) }.getOrNull()?.also { decoded ->
                            qbQuestionImageCache.put(imgId, decoded)
                        }
                    }
                }
            }
            bitmap?.let { img ->
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { zoomedBitmap = img },
                ) {
                    Image(
                        bitmap = img,
                        contentDescription = "题目配图（点击放大查看）",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .clip(KiyoriUiShapes.control)
                            .padding(6.dp),
                    )
                }
            }
        }
    }

    zoomedBitmap?.let { bmp ->
        var scale by remember(bmp) { mutableFloatStateOf(1f) }
        var offset by remember(bmp) { mutableStateOf(Offset.Zero) }
        KiyoriAlertDialog(
            onDismissRequest = { zoomedBitmap = null },
            title = {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("题目原图预览", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${(scale * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                            .clip(KiyoriUiShapes.control)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .pointerInput(bmp) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (scale > 1.05f) {
                                            scale = 1f
                                            offset = Offset.Zero
                                        } else {
                                            scale = 2.5f
                                        }
                                    },
                                )
                            }
                            .pointerInput(bmp) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                    scale = nextScale
                                    offset = if (nextScale <= 1.01f) Offset.Zero else offset + pan
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "可缩放题目原图",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                },
                        )
                    }
                    Text(
                        "支持双指缩放、拖拽平移，双击快速放大或复原",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            dismissButton = {
                if (scale > 1.05f) {
                    KiyoriDialogDismissButton("复原", onClick = {
                        scale = 1f
                        offset = Offset.Zero
                    })
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton("关闭", onClick = { zoomedBitmap = null })
            },
        )
    }
}

/** 选项卡片：刷题默认 spacious=true（大圆角大尺寸高辨识度，对照设计稿 2.jpg，方便手指做题）；搜题预览可传 spacious=false 保持紧凑。 */
@Composable
internal fun QbOptionRow(
    label: String,
    text: String,
    state: QbOptionVisualState,
    highlightTerms: List<String> = emptyList(),
    fontMultiplier: Float = 1.0f,
    enabled: Boolean = true,
    spacious: Boolean = true,
    onClick: () -> Unit = {},
) {
    val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val neutralBg = MaterialTheme.colorScheme.surface
    val draftBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val draftBorder = MaterialTheme.colorScheme.outline
    val draftBadgeBg = MaterialTheme.colorScheme.onSurfaceVariant

    val (bg, border, badgeBg, badgeBorder, badgeText, bodyColor) = when (state) {
        QbOptionVisualState.CORRECT -> OptionColors(
            bg = QbSemanticPalette.correctGreenBg,
            border = QbSemanticPalette.correctGreenBorder,
            badgeBg = QbSemanticPalette.correctGreen,
            badgeBorder = QbSemanticPalette.correctGreen,
            badgeText = Color.White,
            bodyColor = QbSemanticPalette.answerText,
        )
        QbOptionVisualState.WRONG -> OptionColors(
            bg = QbSemanticPalette.wrongRedBg,
            border = QbSemanticPalette.wrongRedBorder,
            badgeBg = QbSemanticPalette.wrongRed,
            badgeBorder = QbSemanticPalette.wrongRed,
            badgeText = Color.White,
            bodyColor = if (isDark) Color(0xFFFFDAD6) else Color(0xFF4A1313),
        )
        QbOptionVisualState.SELECTED -> OptionColors(
            bg = draftBg,
            border = draftBorder,
            badgeBg = draftBadgeBg,
            badgeBorder = draftBadgeBg,
            badgeText = Color.White,
            bodyColor = MaterialTheme.colorScheme.onSurface,
        )
        QbOptionVisualState.NEUTRAL -> OptionColors(
            bg = neutralBg,
            border = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.78f),
            badgeBg = MaterialTheme.colorScheme.surfaceContainerLow,
            badgeBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.9f),
            badgeText = MaterialTheme.colorScheme.onSurface,
            bodyColor = MaterialTheme.colorScheme.onSurface,
        )
    }

    val optionShape = if (spacious) KiyoriUiShapes.card else KiyoriUiShapes.control
    val minHeight = if (spacious) 56.dp else 48.dp
    val startPad = if (spacious) 13.dp else 10.dp
    val endPad = if (spacious) 12.dp else 10.dp
    val vPad = if (spacious) 13.dp else 9.dp
    val itemGap = if (spacious) 11.dp else 9.dp
    val badgeSize = if (spacious) 30.dp else 24.dp
    val badgeStyle = if (spacious) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium
    val bodyFontSp = if (spacious) 16.5f else 14.5f
    val microBadgeSize = if (spacious) 14.dp else 12.dp
    val microIconSize = if (spacious) 9.dp else 8.dp
    val displayText = remember(text) { text.trim() }

    Surface(
        shape = optionShape,
        color = bg,
        // 固定 1.dp 描边厚度且不经 Surface(onClick) 外扩热区，既杜绝状态切换亚像素位移又保持精准尺寸
        border = BorderStroke(1.dp, border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(optionShape)
                .clickable(enabled = enabled, onClick = onClick)
                .heightIn(min = minHeight)
                .padding(start = startPad, end = endPad, top = vPad, bottom = vPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap),
        ) {
            // 左侧固定宽度字母圆标，对错状态角标叠加在圆标右下角：既释放右侧全部文字宽度防过早换行，又保证状态切换零位移
            Box(modifier = Modifier.size(badgeSize)) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = CircleShape,
                    color = badgeBg,
                    border = BorderStroke(1.dp, badgeBorder),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = badgeStyle,
                            fontWeight = FontWeight.Bold,
                            color = badgeText,
                        )
                    }
                }
                if (state == QbOptionVisualState.CORRECT || state == QbOptionVisualState.WRONG) {
                    val isCorrect = state == QbOptionVisualState.CORRECT
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = 3.dp, y = 3.dp)
                            .size(microBadgeSize),
                        shape = CircleShape,
                        color = if (isCorrect) QbSemanticPalette.correctGreen else QbSemanticPalette.wrongRed,
                        border = BorderStroke(1.25.dp, bg),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isCorrect) Icons.Outlined.Check else Icons.Outlined.Close,
                                contentDescription = if (isCorrect) "正确" else "错误",
                                tint = Color.White,
                                modifier = Modifier.size(microIconSize),
                            )
                        }
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                QbMarkdownOrHighlightedText(
                    text = displayText,
                    textColor = bodyColor,
                    highlightTerms = highlightTerms,
                    fontMultiplier = fontMultiplier,
                    baseFontSizeSp = bodyFontSp,
                )
            }
        }
    }
}

private data class OptionColors(
    val bg: Color,
    val border: Color,
    val badgeBg: Color,
    val badgeBorder: Color,
    val badgeText: Color,
    val bodyColor: Color,
)

internal enum class QbOptionVisualState { NEUTRAL, SELECTED, CORRECT, WRONG }

/** 单题全生命周期编辑弹窗（支持修改题型、共用题干、题干、A–J 选项、答案、考点、解析、附本地图片与删除）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QbQuestionEditorDialog(
    question: QuestionItem?,
    collectionIdForNew: String? = null,
    workspace: QuestionBankWorkspace,
    onDismiss: () -> Unit,
    onDeleted: (() -> Unit)? = null,
) {
    val isEdit = question != null
    var rawType by remember(question?.occurrenceId) {
        mutableStateOf(question?.rawType?.ifBlank { question.typeLabel } ?: "单选题")
    }
    var sharedCaseStem by remember(question?.occurrenceId) {
        mutableStateOf(question?.groups?.firstOrNull()?.sharedStem.orEmpty())
    }
    var stem by remember(question?.occurrenceId) {
        mutableStateOf(question?.groups?.firstOrNull()?.subStem?.takeIf { it.isNotBlank() } ?: question?.stem.orEmpty())
    }
    val optionTexts = remember(question?.occurrenceId) {
        mutableStateListOf<String>().apply {
            val existing = question?.options?.map { it.text }.orEmpty()
            if (existing.isNotEmpty()) addAll(existing) else addAll(listOf("", "", "", ""))
        }
    }
    var answer by remember(question?.occurrenceId) { mutableStateOf(question?.answer.orEmpty()) }
    var point by remember(question?.occurrenceId) { mutableStateOf(question?.point.orEmpty()) }
    var explanation by remember(question?.occurrenceId) { mutableStateOf(question?.explanation.orEmpty()) }
    var sourceCode by remember(question?.occurrenceId) { mutableStateOf(question?.sourceCode.orEmpty()) }
    val imageIds = remember(question?.occurrenceId) {
        mutableStateListOf<String>().apply { question?.imageIds?.let(::addAll) }
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            workspace.storeImageFromUri(uri) { newId ->
                if (newId !in imageIds) imageIds.add(newId)
            }
        }
    }

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (isEdit) "编辑题目" else "向题集追加新题")
                if (isEdit) {
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除此题", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("题型", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("单选题", "多选题", "判断题", "填空题", "简答题", "A1型题", "A2型题", "A3/A4型题", "B型题", "X型题").forEach { t ->
                        val active = rawType == t
                        Surface(
                            onClick = { rawType = t },
                            shape = KiyoriUiShapes.small,
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(t, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (rawType.contains("A3") || rawType.contains("A4") || sharedCaseStem.isNotBlank()) {
                    KiyoriOutlinedTextField(
                        value = sharedCaseStem,
                        onValueChange = { sharedCaseStem = it },
                        label = { Text("共用病例题干（可选）") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                KiyoriOutlinedTextField(
                    value = stem,
                    onValueChange = { stem = it },
                    label = { Text("题干 *") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                KiyoriOutlinedTextField(
                    value = sourceCode,
                    onValueChange = { sourceCode = it },
                    label = { Text("原题编号（可选，如 2026A1）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (rawType !in setOf("填空题", "简答题", "判断题")) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("选项 (A–J)", style = MaterialTheme.typography.labelMedium)
                        Row {
                            if (optionTexts.size < 10) TextButton(onClick = { optionTexts.add("") }) { Text("+ 选项") }
                            if (optionTexts.size > 2) TextButton(onClick = { optionTexts.removeAt(optionTexts.lastIndex) }) { Text("- 删末项") }
                        }
                    }
                    optionTexts.forEachIndexed { idx, value ->
                        val label = ('A'.code + idx).toChar().toString()
                        KiyoriOutlinedTextField(
                            value = value,
                            onValueChange = { optionTexts[idx] = it },
                            label = { Text("选项 $label") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                KiyoriOutlinedTextField(
                    value = answer,
                    onValueChange = { answer = it },
                    label = { Text("标准答案") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                KiyoriOutlinedTextField(
                    value = point,
                    onValueChange = { point = it },
                    label = { Text("考点还原（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                KiyoriOutlinedTextField(
                    value = explanation,
                    onValueChange = { explanation = it },
                    label = { Text("标准解析（可选，支持 Markdown/LaTeX）") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("题图附件 (${imageIds.size})", style = MaterialTheme.typography.labelMedium)
                    OutlinedButton(onClick = { pickImage.launch("image/*") }, shape = KiyoriUiShapes.control) {
                        Icon(Icons.Outlined.AddPhotoAlternate, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加图片")
                    }
                }
                if (imageIds.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        imageIds.forEachIndexed { idx, imgId ->
                            Surface(
                                shape = KiyoriUiShapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text("图${idx + 1} (${imgId.take(6)})", style = MaterialTheme.typography.labelSmall)
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "移除图片",
                                        modifier = Modifier.size(14.dp).clickable { imageIds.removeAt(idx) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = { KiyoriDialogDismissButton("取消", onClick = onDismiss) },
        confirmButton = {
            KiyoriDialogConfirmButton(
                text = if (isEdit) "保存修改" else "添加题目",
                enabled = stem.isNotBlank(),
                onClick = {
                    val finalStem = if (sharedCaseStem.isNotBlank()) {
                        "共用题干: ${sharedCaseStem.trim()} 问题: ${stem.trim()}"
                    } else stem.trim()
                    val opts = if (rawType in setOf("填空题", "简答题", "判断题")) emptyList()
                    else optionTexts.map { it.trim() }.filter { it.isNotEmpty() }
                    if (question != null) {
                        workspace.updateSingleQuestion(
                            occurrenceId = question.occurrenceId,
                            rawType = rawType,
                            stem = finalStem,
                            options = opts,
                            answer = answer.trim(),
                            point = point.trim(),
                            explanation = explanation.trim(),
                            sourceCode = sourceCode.trim(),
                            imageIds = imageIds.toList(),
                            onDone = onDismiss,
                        )
                    } else if (!collectionIdForNew.isNullOrBlank()) {
                        workspace.addManualQuestionToCollection(
                            collectionId = collectionIdForNew,
                            question = com.kiyori.feature.toolbox.screens.questionbank.RawQuestionInput(
                                rawType = rawType,
                                stem = finalStem,
                                options = opts,
                                answer = answer.trim(),
                                point = point.trim(),
                                explanation = explanation.trim(),
                                sourceCode = sourceCode.trim(),
                                imageIds = imageIds.toList(),
                            ),
                        )
                        onDismiss()
                    }
                },
            )
        },
    )

    if (showDeleteConfirm && question != null) {
        KiyoriConfirmDialog(
            title = "删除这道题目？",
            message = "将从当前题集中移除此原题记录。如其他题集未引用同一规范题，也会同步从全文索引清除。",
            confirmText = "确认删除",
            destructive = true,
            onConfirm = {
                showDeleteConfirm = false
                workspace.deleteSingleQuestion(question.occurrenceId) {
                    onDismiss()
                    onDeleted?.invoke()
                }
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

/** 多来源内容版本与答案冲突对比查看器。 */
@Composable
internal fun QbQuestionVersionsDialog(
    detail: QuestionConflictDetail,
    onDismiss: () -> Unit,
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    imageVector = if (detail.hasAnswerConflict) Icons.Outlined.WarningAmber else Icons.AutoMirrored.Outlined.CompareArrows,
                    contentDescription = null,
                    tint = if (detail.hasAnswerConflict) QbSemanticPalette.warmGold else MaterialTheme.colorScheme.primary,
                )
                Text("多来源版本差异 (${detail.versions.size})")
            }
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (detail.hasAnswerConflict) {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = QbSemanticPalette.pointBg,
                        border = BorderStroke(1.dp, QbSemanticPalette.pointBorder),
                    ) {
                        Text(
                            text = "检测到不同来源文件存在答案或解析差异（冲突记录 ${detail.conflictCount} 条），题库忠实保留全部来源版本供对照甄别。",
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = QbSemanticPalette.pointText,
                        )
                    }
                }
                detail.versions.forEachIndexed { idx, v ->
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            if (v.isCanonical) 1.25.dp else 0.75.dp,
                            if (v.isCanonical) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "版本 ${idx + 1}${if (v.isCanonical) " · 规范首选" else ""}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (v.isCanonical) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                                Surface(
                                    shape = KiyoriUiShapes.extraSmall,
                                    color = QbSemanticPalette.answerBg,
                                ) {
                                    Text(
                                        text = "答案：${v.answer.ifBlank { "无" }}",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = QbSemanticPalette.answerTitle,
                                    )
                                }
                            }
                            if (v.sources.isNotEmpty()) {
                                Text(
                                    text = "来源：" + v.sources.take(3).joinToString("；") { "${it.displayPath} 第${it.collectionPosition}题" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (v.point.isNotBlank()) {
                                Text("考点：${v.point}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (v.explanation.isNotBlank()) {
                                Text("解析：${v.explanation}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { KiyoriDialogConfirmButton("关闭", onClick = onDismiss) },
    )
}

internal fun formatElapsedMmSs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%02d:%02d".format(mins, secs)
}
