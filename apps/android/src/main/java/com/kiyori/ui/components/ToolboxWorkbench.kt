package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.KiyoriLayoutTokens

/**
 * 简单参数工具的公共正文。滚动区域覆盖整个窗口，内容限制阅读宽度；键盘、安全区与
 * Scaffold padding 仍由宿主消费，避免重复 inset。长日志、表格、画布不使用此容器。
 */
@Composable
internal fun ToolboxForm(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.foundation.layout.Box(
        modifier = modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()),
        contentAlignment = androidx.compose.ui.Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = KiyoriLayoutTokens.formMaxWidth).fillMaxWidth()
                .padding(KiyoriLayoutTokens.pagePadding),
            verticalArrangement = Arrangement.spacedBy(KiyoriLayoutTokens.sectionGap),
            content = content,
        )
    }
}

/** 工具与语音表单共用轻描边卡片，颜色始终来自当前 Material 主题。 */
@Composable
internal fun ToolboxSection(title: String? = null, icon: ImageVector? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(KiyoriLayoutTokens.sectionPadding), verticalArrangement = Arrangement.spacedBy(KiyoriLayoutTokens.sectionGap)) {
            if (title != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                icon?.let { Icon(it, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) }
                Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            }
            content()
        }
    }
}

/** 原始结果完整保留；分块测量防止超长输出超过 Compose 单个布局的尺寸上限。 */
@Composable
internal fun ToolboxTextOutput(text: String, modifier: Modifier = Modifier) {
    val chunks = remember(text) { toolboxOutputChunks(text) }
    SelectionContainer(modifier.fillMaxWidth().heightIn(max = 280.dp)) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(chunks) { chunk ->
                Text(chunk, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}
