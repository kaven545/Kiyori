package com.kiyori.feature.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
internal fun DocumentOfficeReadModeDrawer(visual: Boolean, immersive: Boolean, onVisual: () -> Unit,
    onImmersive: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(DocumentOfficePanel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("阅读模式", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭阅读模式") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            OfficeReadModeCard("可视化阅读 · Beta", "结构化章节与正文", visual, Modifier.weight(1f), onVisual)
            OfficeReadModeCard("沉浸式阅读", "按手机宽度连续阅读", immersive, Modifier.weight(1f), onImmersive)
        }
    }
}

@Composable
private fun OfficeReadModeCard(title: String, subtitle: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Column(Modifier.fillMaxWidth().height(160.dp).background(Color.White, RoundedCornerShape(12.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) DocumentOfficeBlue else Color(0xFFE0E3E8), RoundedCornerShape(12.dp))
            .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(.55f).height(8.dp).background(Color(0xFFADB5C3)))
            repeat(7) { i -> Box(Modifier.fillMaxWidth(if (i % 3 == 2) .7f else 1f).height(4.dp).background(Color(0xFFD9DDE5))) }
            if (selected) Icon(Icons.Outlined.CheckCircle, "已选择", Modifier.align(Alignment.End).size(22.dp), tint = DocumentOfficeBlue)
        }
        Text(title, style = MaterialTheme.typography.labelLarge, color = if (selected) DocumentOfficeBlue else Color(0xFF25272B))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFF777B84))
    }
}
