package com.kiyori.feature.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** 本地目录与原文摘录就是事实来源；AI 分析仅在用户明确发送后产生。 */
@Composable
internal fun DocumentOfficeVisualReader(sections: List<DocumentSection>, contentPadding: PaddingValues,
    onRead: (Int) -> Unit, onAi: () -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(modifier.background(DocumentOfficePanel), contentPadding = PaddingValues(
        start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 16.dp,
        bottom = contentPadding.calculateBottomPadding() + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Surface(color = Color.White, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("可视化阅读", style = MaterialTheme.typography.titleLarge)
                    Text("${sections.size} 个正文段落 / 章节 · 点击卡片进入连续阅读", style = MaterialTheme.typography.bodySmall)
                    Text("原文导读摘录", color = DocumentOfficeBlue, style = MaterialTheme.typography.labelLarge)
                    Text(sections.firstOrNull { it.text.isNotBlank() }?.text?.take(420).orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onAi) { Text("用 AI 分析要点与章节关系") }
                }
            }
        }
        itemsIndexed(sections) { index, section ->
            Surface(color = Color.White, shape = RoundedCornerShape(16.dp), modifier = Modifier.clickable { onRead(index) }) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${index + 1}. ${section.title}", style = MaterialTheme.typography.titleSmall)
                    Text(section.text.take(180), style = MaterialTheme.typography.bodyMedium, color = Color(0xFF676C76))
                    Text("阅读本节 →", color = DocumentOfficeBlue, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
