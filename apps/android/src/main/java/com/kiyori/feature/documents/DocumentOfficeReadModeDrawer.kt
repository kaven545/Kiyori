package com.kiyori.feature.documents

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** WPS 风格阅读模式选择抽屉：可视化阅读（结构导览）与沉浸式阅读（按屏宽重排）。 */
@Composable
internal fun DocumentOfficeReadModeDrawer(
    visual: Boolean,
    immersive: Boolean,
    onVisual: () -> Unit,
    onImmersive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = rememberDocumentOfficePalette()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DocumentOfficeDrawerHeader(
            title = "阅读模式",
            subtitle = "选择最适合当前屏幕的 Word 阅读体验",
            icon = Icons.Outlined.AutoStories,
            palette = palette,
            onDismiss = onDismiss,
        )
        HorizontalDivider(color = palette.divider)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(palette.panel)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OfficeReadModeCard(
                    title = "可视化阅读",
                    subtitle = "结构卡片与导读",
                    badge = "Beta",
                    icon = Icons.Outlined.AutoStories,
                    selected = visual,
                    isVisualPreview = true,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = onVisual,
                )
                OfficeReadModeCard(
                    title = "沉浸式阅读",
                    subtitle = "手机全宽流畅重排",
                    badge = null,
                    icon = Icons.Outlined.FitScreen,
                    selected = immersive,
                    isVisualPreview = false,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = onImmersive,
                )
            }
            Surface(shape = RoundedCornerShape(14.dp), color = palette.card, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("模式说明", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = palette.ink)
                    Text("• 可视化阅读：自动提炼章节卡片、字数摘要与预估阅读时长，适合快速浏览长文档结构。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryInk)
                    Text("• 沉浸式阅读：按手机屏宽重排连续正文，支持独立纸色、字号与行距调节，不修改原文档排版。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryInk)
                }
            }
        }
    }
}

@Composable
private fun OfficeReadModeCard(
    title: String,
    subtitle: String,
    badge: String?,
    icon: ImageVector,
    selected: Boolean,
    isVisualPreview: Boolean,
    palette: DocumentOfficePalette,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) palette.accent else palette.border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = palette.card,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.panel),
            ) {
                Canvas(Modifier.fillMaxSize().padding(14.dp)) {
                    val w = size.width
                    val h = size.height
                    val linePrimary = palette.secondaryInk.copy(alpha = 0.35f)
                    val lineLight = palette.secondaryInk.copy(alpha = 0.2f)
                    val accentFill = palette.accent.copy(alpha = 0.22f)
                    val accentStroke = palette.accent.copy(alpha = 0.75f)
                    if (isVisualPreview) {
                        // 结构卡片 + 环形摘要 + 下方双信息块示意图
                        drawRoundRect(palette.card, Offset(0f, 0f), Size(w, h * 0.44f), CornerRadius(14f, 14f))
                        drawCircle(accentStroke, radius = h * 0.11f, center = Offset(w * 0.2f, h * 0.22f), style = Stroke(width = 7f))
                        drawRoundRect(linePrimary, Offset(w * 0.42f, h * 0.13f), Size(w * 0.46f, 8f), CornerRadius(4f, 4f))
                        drawRoundRect(lineLight, Offset(w * 0.42f, h * 0.27f), Size(w * 0.34f, 7f), CornerRadius(4f, 4f))
                        drawRoundRect(palette.card, Offset(0f, h * 0.54f), Size(w * 0.45f, h * 0.46f), CornerRadius(14f, 14f))
                        drawRoundRect(accentFill, Offset(w * 0.08f, h * 0.64f), Size(w * 0.29f, h * 0.16f), CornerRadius(6f, 6f))
                        drawRoundRect(lineLight, Offset(w * 0.08f, h * 0.86f), Size(w * 0.24f, 6f), CornerRadius(3f, 3f))
                        drawRoundRect(palette.card, Offset(w * 0.52f, h * 0.54f), Size(w * 0.48f, h * 0.46f), CornerRadius(14f, 14f))
                        drawRoundRect(accentFill, Offset(w * 0.6f, h * 0.66f), Size(w * 0.32f, h * 0.24f), CornerRadius(8f, 8f))
                    } else {
                        // 沉浸式全宽纸张 + 双向适宽箭头示意图
                        drawRoundRect(palette.card, Offset(w * 0.04f, 0f), Size(w * 0.92f, h), CornerRadius(14f, 14f))
                        drawRoundRect(linePrimary, Offset(w * 0.14f, h * 0.12f), Size(w * 0.44f, 9f), CornerRadius(4f, 4f))
                        listOf(0.28f, 0.40f, 0.52f, 0.64f).forEachIndexed { i, yf ->
                            val frac = if (i == 3) 0.52f else 0.72f
                            drawRoundRect(lineLight, Offset(w * 0.14f, h * yf), Size(w * frac, 7f), CornerRadius(3f, 3f))
                        }
                        val arrowY = h * 0.84f
                        drawLine(accentStroke, Offset(w * 0.12f, arrowY), Offset(w * 0.88f, arrowY), strokeWidth = 6f, cap = StrokeCap.Round)
                        drawLine(accentStroke, Offset(w * 0.12f, arrowY), Offset(w * 0.22f, arrowY - 11f), strokeWidth = 6f, cap = StrokeCap.Round)
                        drawLine(accentStroke, Offset(w * 0.12f, arrowY), Offset(w * 0.22f, arrowY + 11f), strokeWidth = 6f, cap = StrokeCap.Round)
                        drawLine(accentStroke, Offset(w * 0.88f, arrowY), Offset(w * 0.78f, arrowY - 11f), strokeWidth = 6f, cap = StrokeCap.Round)
                        drawLine(accentStroke, Offset(w * 0.88f, arrowY), Offset(w * 0.78f, arrowY + 11f), strokeWidth = 6f, cap = StrokeCap.Round)
                    }
                }
                if (badge != null) {
                    Surface(
                        color = palette.card,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    ) {
                        Text(badge, Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = palette.secondaryInk)
                    }
                }
                if (selected) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        "已选择",
                        Modifier.align(Alignment.BottomEnd).padding(8.dp).size(22.dp),
                        tint = palette.accent,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, null, Modifier.size(18.dp), tint = if (selected) palette.accent else palette.ink)
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) palette.accent else palette.ink,
                )
            }
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = palette.secondaryInk)
        }
    }
}
