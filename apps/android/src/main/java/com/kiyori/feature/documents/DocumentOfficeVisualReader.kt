package com.kiyori.feature.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChromeReaderMode
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.max

/** 本地目录、统计与原文摘录就是事实来源；AI 分析仅在用户明确发送后产生。 */
@Composable
internal fun DocumentOfficeVisualReader(
    documentName: String,
    sections: List<DocumentSection>,
    stats: DocumentOfficeStats?,
    outlineCount: Int,
    contentPadding: PaddingValues,
    onRead: (Int) -> Unit,
    onAi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberDocumentOfficePalette()
    val totalChars = stats?.nonSpaceCharacters ?: sections.sumOf { it.text.count { ch -> !ch.isWhitespace() } }
    val estimatedMinutes = max(1, (totalChars + 399) / 400)
    LazyColumn(
        modifier.background(palette.panel),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 14.dp,
            bottom = contentPadding.calculateBottomPadding() + 18.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Surface(color = palette.card, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(color = palette.accentSoft, shape = RoundedCornerShape(8.dp)) {
                            Text(
                                "可视化阅读 · Beta",
                                Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text("预计阅读 $estimatedMinutes 分钟", style = MaterialTheme.typography.labelSmall, color = palette.secondaryInk)
                    }
                    Text(
                        documentName.substringBeforeLast('.'),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = palette.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // 关键指标三格卡
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VisualStatChip("字数", "$totalChars", palette, Modifier.weight(1f))
                        VisualStatChip("章节/段", "${sections.size}", palette, Modifier.weight(1f))
                        VisualStatChip("标题数", "$outlineCount", palette, Modifier.weight(1f))
                    }
                    val lead = sections.firstOrNull { it.text.isNotBlank() }?.text?.trim()?.take(360).orEmpty()
                    if (lead.isNotEmpty()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.panel)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("原文开篇摘录", color = palette.accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text(lead, style = MaterialTheme.typography.bodyMedium, color = palette.ink, maxLines = 6, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { onRead(0) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Outlined.ChromeReaderMode, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("沉浸阅读")
                        }
                        OutlinedButton(
                            onClick = onAi,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("AI 结构解读")
                        }
                    }
                }
            }
        }
        itemsIndexed(sections) { index, section ->
            val charCount = section.text.count { !it.isWhitespace() }
            Surface(
                color = palette.card,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onRead(index) },
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(color = palette.accentSoft, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                "${index + 1}",
                                Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            section.title,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text("$charCount 字", style = MaterialTheme.typography.labelSmall, color = palette.secondaryInk)
                    }
                    Text(
                        section.text.trim().take(200),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryInk,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                        Text("进入本节沉浸阅读", color = palette.accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = palette.accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun VisualStatChip(label: String, value: String, palette: DocumentOfficePalette, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(palette.panel).padding(vertical = 8.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = palette.ink, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.secondaryInk, maxLines = 1)
    }
}
