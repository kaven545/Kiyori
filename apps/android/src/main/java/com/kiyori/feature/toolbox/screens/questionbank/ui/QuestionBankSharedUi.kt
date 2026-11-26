package com.kiyori.feature.toolbox.screens.questionbank.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankDatabase
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriStatusBarSurface
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.KiyoriTopBarIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 遵循 medical-web-server 的浅绿/浅金/浅蓝三段解析卡片视觉识别，同时显式指定深色正文确保日/夜间模式均达到高对比度。
 */
@Immutable
internal object QbSemanticPalette {
    val answerBg = Color(0xFFEAF7F1)
    val answerBorder = Color(0xFFB7E1CE)
    val answerTitle = Color(0xFF1A6B4D)
    val answerText = Color(0xFF132E24)

    val pointBg = Color(0xFFFDF5E4)
    val pointBorder = Color(0xFFEDD6A5)
    val pointTitle = Color(0xFF8B5A08)
    val pointText = Color(0xFF3A2707)

    val explainBg = Color(0xFFECF4FD)
    val explainBorder = Color(0xFFBBD6F5)
    val explainTitle = Color(0xFF1E5799)
    val explainText = Color(0xFF142A44)

    val correctGreen = Color(0xFF1E7E5B)
    val correctGreenBg = Color(0xFFE7F6EF)
    val wrongRed = Color(0xFFC93B3B)
    val wrongRedBg = Color(0xFFFDECEC)
    val highlightCoral = Color(0xFFD93829)

    val filterChipColors = listOf(
        Color(0xFFD94A38), // 红（全部 / 题干）
        Color(0xFF207A57), // 绿（答案）
        Color(0xFFC07A12), // 金（考点还原）
        Color(0xFF2563B0), // 蓝（标准解析）
    )
}

@Composable
internal fun QbTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        KiyoriStatusBarSurface()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                KiyoriTopBarIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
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
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

@Composable
internal fun QbSolutionSectionCard(
    title: String,
    backgroundColor: Color,
    borderColor: Color,
    titleColor: Color,
    bodyColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = titleColor,
            )
            content()
        }
    }
}

@Composable
internal fun QbMarkdownOrHighlightedText(
    text: String,
    textColor: Color,
    highlightTerms: List<String> = emptyList(),
    useMarkdown: Boolean = false,
) {
    if (useMarkdown && highlightTerms.isEmpty() && (text.contains("$") || text.contains("```") || text.contains("**") || text.contains("|"))) {
        MarkdownTextComposable(
            text = text,
            textColor = textColor,
            modifier = Modifier.fillMaxWidth(),
        )
    } else if (highlightTerms.isNotEmpty()) {
        Text(
            text = remember(text, highlightTerms) { buildHighlightedText(text, highlightTerms) },
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
        )
    } else {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
        )
    }
}

internal fun buildHighlightedText(source: String, terms: List<String>): AnnotatedString {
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
                    color = QbSemanticPalette.highlightCoral,
                    fontWeight = FontWeight.Bold,
                    background = QbSemanticPalette.highlightCoral.copy(alpha = 0.12f),
                ),
                start,
                i,
            )
        }
    }
}

@Composable
internal fun QbFilterChipBox(
    label: String,
    selected: Boolean,
    accentColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainerLow
        selected -> accentColor.copy(alpha = 0.14f)
        else -> MaterialTheme.colorScheme.surface
    }
    val border = when {
        !enabled -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        selected -> accentColor
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val textColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        selected -> accentColor
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        color = bg,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, border),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 36.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(KiyoriUiShapes.extraSmall)
                    .background(if (selected && enabled) accentColor else Color.Transparent)
                    .let { m ->
                        if (!selected || !enabled) {
                            m.background(Color.Transparent)
                        } else m
                    },
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.size(16.dp),
                    shape = KiyoriUiShapes.extraSmall,
                    color = if (selected && enabled) accentColor else Color.Transparent,
                    border = BorderStroke(1.2.dp, if (selected && enabled) accentColor else MaterialTheme.colorScheme.outline),
                ) {
                    if (selected && enabled) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun QbQuestionImagesRow(
    imageIds: List<String>,
    db: QuestionBankDatabase,
) {
    if (imageIds.isEmpty()) return
    var zoomedBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        imageIds.forEach { imgId ->
            val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = imgId) {
                value = withContext(Dispatchers.IO) {
                    db.getImageBytes(imgId)?.let { bytes ->
                        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
                    }
                }
            }
            bitmap?.let { img ->
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { zoomedBitmap = img },
                ) {
                    Image(
                        bitmap = img,
                        contentDescription = "题目配图",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).padding(6.dp),
                    )
                }
            }
        }
    }

    zoomedBitmap?.let { bmp ->
        KiyoriAlertDialog(
            onDismissRequest = { zoomedBitmap = null },
            title = { Text("题目原图预览") },
            text = {
                Image(
                    bitmap = bmp,
                    contentDescription = "题目原图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                )
            },
            confirmButton = {
                KiyoriDialogConfirmButton("关闭", onClick = { zoomedBitmap = null })
            },
        )
    }
}

@Composable
internal fun QbOptionRow(
    label: String,
    text: String,
    state: QbOptionVisualState,
    highlightTerms: List<String> = emptyList(),
    enabled: Boolean = true,
    onClick: () -> Unit = {},
) {
    val (bg, border, badgeBg, badgeText, bodyColor) = when (state) {
        QbOptionVisualState.CORRECT -> Quintuple(
            QbSemanticPalette.correctGreenBg,
            QbSemanticPalette.correctGreen,
            QbSemanticPalette.correctGreen,
            Color.White,
            QbSemanticPalette.answerText,
        )
        QbOptionVisualState.WRONG -> Quintuple(
            QbSemanticPalette.wrongRedBg,
            QbSemanticPalette.wrongRed,
            QbSemanticPalette.wrongRed,
            Color.White,
            Color(0xFF4A1313),
        )
        QbOptionVisualState.SELECTED -> Quintuple(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.onPrimary,
            MaterialTheme.colorScheme.onSurface,
        )
        QbOptionVisualState.NEUTRAL -> Quintuple(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.outlineVariant,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.onSurface,
        )
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        color = bg,
        border = BorderStroke(if (state == QbOptionVisualState.NEUTRAL) 1.dp else 1.5.dp, border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = badgeText,
                )
            }
            Box(Modifier.weight(1f)) {
                QbMarkdownOrHighlightedText(
                    text = text,
                    textColor = bodyColor,
                    highlightTerms = highlightTerms,
                )
            }
            if (state == QbOptionVisualState.CORRECT) {
                Box(
                    modifier = Modifier.size(22.dp).clip(CircleShape).background(QbSemanticPalette.correctGreen),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Check, contentDescription = "正确", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            } else if (state == QbOptionVisualState.WRONG) {
                Box(
                    modifier = Modifier.size(22.dp).clip(CircleShape).background(QbSemanticPalette.wrongRed),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "错误", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

internal enum class QbOptionVisualState { NEUTRAL, SELECTED, CORRECT, WRONG }

private data class Quintuple<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)

internal fun formatElapsedMmSs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%02d:%02d".format(mins, secs)
}
