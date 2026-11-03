package com.kiyori.feature.toolbox.screens.imagegeneration

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/** 工作台局部色板，避免蓝色创作界面改变应用其余页面的主题。深色模式保留宿主语义色。 */
@Composable
internal fun LocalImageTheme(content: @Composable () -> Unit) {
    val host = MaterialTheme.colorScheme
    val colors = if (host.surface.luminance() < 0.5f) host else host.copy(
        primary = Color(0xFF075CFF), onPrimary = Color.White,
        primaryContainer = Color(0xFFD9E6FF), onPrimaryContainer = Color(0xFF0048D6),
        secondaryContainer = Color(0xFFE5EDFF), onSecondaryContainer = Color(0xFF164EA9),
        surface = Color(0xFFF7F8FE), onSurface = Color(0xFF101523),
        onSurfaceVariant = Color(0xFF515B70), surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFAFBFF), surfaceContainer = Color(0xFFF0F3FC),
        surfaceContainerHigh = Color(0xFFEAF0FD), outline = Color(0xFFCAD5EC), outlineVariant = Color(0xFFE1E7F5))
    MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography,
        shapes = Shapes(extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp)),
        content = content)
}

@Composable
internal fun LocalImageBackdrop(tab: LocalImageTab, content: @Composable BoxScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(colors.secondaryContainer.copy(alpha = 0.55f),
        colors.surface, colors.surfaceContainerLow))).drawBehind {
        if (tab == LocalImageTab.SETTINGS) {
            // 装饰限定在顶部，不参与布局或触摸，深色也使用当前主题的语义色。
            val w = size.width; val h = 145.dp.toPx()
            val ribbon = Path().apply {
                moveTo(w * 0.14f, h * 0.70f)
                cubicTo(w * 0.56f, h * 1.09f, w * 0.65f, -h * 0.05f, w * 1.10f, h * 0.18f)
                lineTo(w * 1.10f, h * 0.46f)
                cubicTo(w * 0.69f, h * 0.17f, w * 0.74f, h * 1.23f, w * 0.14f, h * 0.70f)
                close()
            }
            drawPath(ribbon, Brush.linearGradient(listOf(colors.primary.copy(alpha = 0.02f), colors.primary.copy(alpha = 0.20f),
                colors.primaryContainer.copy(alpha = 0.4f)), Offset(w * 0.2f, h), Offset(w, 0f)))
        }
    }, content = content)
}

@Composable
internal fun LocalImageHeader(tab: LocalImageTab, onBack: () -> Unit, onHistory: () -> Unit, onSettings: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 12.dp).heightIn(min = 64.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
        Text("图片生成 · ${tab.label}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        if (tab == LocalImageTab.GENERATE) {
            FilledTonalIconButton(onClick = onHistory) { Icon(Icons.Outlined.FolderOpen, "作品历史", Modifier.size(22.dp)) }
            Spacer(Modifier.width(6.dp))
            FilledTonalIconButton(onClick = onSettings) { Icon(Icons.Outlined.Tune, "图片生成设置", Modifier.size(22.dp)) }
        } else actions?.invoke(this)
    }
}

@Composable
internal fun LocalImageBadge(icon: ImageVector, modifier: Modifier = Modifier) {
    Box(modifier.size(36.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun LocalImageParameterTile(title: String, summary: String, icon: ImageVector, expanded: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier.semantics { stateDescription = if (expanded) "已展开" else "已收起" }, colors = CardDefaults.cardColors(containerColor =
        if (expanded) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            LocalImageBadge(icon, Modifier.size(30.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
