package com.kiyori.feature.documents

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Segment
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog

/**
 * 三个抽屉的内容。职责严格分开：顶栏三横管**文件**，底栏工具管**当前格式的内容呈现**，
 * 底栏页面（仅阅读态）管**阅读版式**。同一个动作不在两个抽屉里各实现一次，只共用同一个回调。
 */
@Composable
internal fun DocumentFileActionsDrawer(workspace: DocumentWorkspace, document: WorkspaceDocument,
    usage: DocumentOfficeExportUsage?, onWindows: () -> Unit,
    onAction: (DocumentFileAction) -> Unit, onBlocked: (String) -> Unit) {
    val source = remember(document.source, document.environment) { documentSourceKind(document.source, document.environment) }
    val state = when {
        document.saveUnknown -> "保存结果待确认"
        document.dirty -> "未保存修改"
        else -> "无未保存修改"
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        ListItem(headlineContent = { Text(document.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Text("${document.kind.label} · ${documentByteLabel(document.snapshot.length())} · ${source.label} · $state")
            },
            leadingContent = { Icon(documentFileActionIcon(DocumentFileAction.INFO), null) })
        usage?.let {
            ListItem(headlineContent = { Text("私有输出 ${it.count} / ${it.countLimit} · ${it.megabytes} MiB") },
                supportingContent = { Text("达到上限只会阻止新的导出，不会阻止打开文档") },
                leadingContent = { Icon(Icons.Outlined.Inventory2, null) })
        }
        HorizontalDivider()
        DocumentDrawerAction("已打开 ${workspace.openedDocuments.size} 份文档", Icons.Outlined.Layers, null, onWindows)
        documentFileActionOrder.forEach { action ->
            val blocked = documentFileActionBlock(action, source, document.kind, workspace.busy || workspace.operationInProgress)
            DocumentDrawerAction(action.label, documentFileActionIcon(action), blocked) {
                blocked?.let(onBlocked) ?: onAction(action)
            }
        }
        Text("「打开方式」交给外部应用的是副本，不是原文件。", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 底栏「工具」：内容呈现相关，随格式与状态变化。 */
@Composable
internal fun DocumentToolsDrawer(workspace: DocumentWorkspace, document: WorkspaceDocument, mode: DocumentViewerMode,
    officeSelection: DocumentOfficeSelectionEdge?, canSelectOfficeText: Boolean,
    onOfficeSelection: (DocumentOfficeSelectionEdge?) -> Unit,
    onGoToLine: () -> Unit, onOfficeExports: () -> Unit, onOpenOffice: (() -> Unit)?, onSettings: () -> Unit,
    onPdfText: () -> Unit, onDismiss: () -> Unit) {
    val preferences = workspace.editorPreferences
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        Text("工具", Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
        when {
            document.kind.office -> {
                if (canSelectOfficeText) {
                    DocumentDrawerAction("浏览页面" + if (officeSelection == null) "（当前）" else "", Icons.Outlined.PanTool, null) {
                        onOfficeSelection(null); onDismiss()
                    }
                    DocumentOfficeSelectionEdge.entries.forEach { edge ->
                        val label = when (edge) {
                            DocumentOfficeSelectionEdge.RESET -> "定位光标"
                            DocumentOfficeSelectionEdge.START -> "选区起点"
                            DocumentOfficeSelectionEdge.END -> "选区终点"
                        }
                        DocumentDrawerAction(label + if (officeSelection == edge) "（当前）" else "", Icons.Outlined.TextFields, null) {
                            onOfficeSelection(edge); onDismiss()
                        }
                    }
                    Text("选择端点后点击正文定位；拖动页面前请切回浏览页面。", Modifier.padding(horizontal = 20.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
                DocumentDrawerAction("管理私有办公副本", Icons.Outlined.Inventory2, null) { onDismiss(); onOfficeExports() }
                DocumentDrawerAction("办公处理与转换", Icons.Outlined.AutoFixHigh,
                    if (onOpenOffice == null) "未找到办公控制台入口" else null) { onDismiss(); onOpenOffice?.invoke() }
                Text("缩放与页面跳转在正文下方的控件中；办公画布的查找尚未接入。\n字体由随包字体和系统字体提供；缺少原字体时，分页与换行可能不同。",
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            document.kind == DocumentKind.PDF -> {
                DocumentDrawerAction("提取文字供 AI 使用", Icons.AutoMirrored.Outlined.TextSnippet, null) { onDismiss(); onPdfText() }
                Text("PDF 只提供页面渲染，没有可搜索的文字层。", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            mode == DocumentViewerMode.EDIT -> {
                DocumentDrawerToggle("显示行号", preferences.lineNumbers) { workspace.updateEditorPreferences(preferences.copy(lineNumbers = it)) }
                DocumentDrawerToggle("快捷符号栏", preferences.symbolBar) { workspace.updateEditorPreferences(preferences.copy(symbolBar = it)) }
                DocumentDrawerToggle("自动换行", workspace.softWrap) { workspace.setReadingPreferences(wrap = it) }
                DocumentDrawerStepper("编辑字号", "${preferences.fontSize} sp",
                    onLess = { workspace.updateEditorPreferences(preferences.copy(fontSize = preferences.fontSize - 1)) },
                    onMore = { workspace.updateEditorPreferences(preferences.copy(fontSize = preferences.fontSize + 1)) })
                DocumentDrawerAction("跳转到行", Icons.Outlined.MyLocation, null) { onDismiss(); onGoToLine() }
            }
            else -> {
                DocumentDrawerToggle("显示行号", preferences.lineNumbers) { workspace.updateEditorPreferences(preferences.copy(lineNumbers = it)) }
                DocumentDrawerToggle("自动换行", workspace.softWrap) { workspace.setReadingPreferences(wrap = it) }
                DocumentDrawerStepper("原文字号", "${preferences.fontSize} sp",
                    onLess = { workspace.updateEditorPreferences(preferences.copy(fontSize = preferences.fontSize - 1)) },
                    onMore = { workspace.updateEditorPreferences(preferences.copy(fontSize = preferences.fontSize + 1)) })
            }
        }
        HorizontalDivider()
        DocumentDrawerAction("添加阅读书签", Icons.Outlined.BookmarkAdd, null) { workspace.addBookmark(); onDismiss() }
        DocumentDrawerAction("工作台设置", Icons.Outlined.Settings, null) { onDismiss(); onSettings() }
    }
}

/**
 * 底栏「页面」：只在阅读态出现。第一项固定是退出阅读——阅读态的五格里没有模式开关，
 * 除了分级返回键之外，这里是唯一可见的回退入口。
 */
@Composable
internal fun DocumentReadingLayoutDrawer(workspace: DocumentWorkspace, onExitReading: () -> Unit,
    onOutline: () -> Unit, onDismiss: () -> Unit) {
    val preferences = workspace.editorPreferences
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        Text("页面", Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
        DocumentDrawerAction("退出阅读模式，回到原文", Icons.AutoMirrored.Outlined.MenuBook, null) { onDismiss(); onExitReading() }
        HorizontalDivider()
        DocumentDrawerStepper("正文字号", "${workspace.fontSize.toInt()} sp",
            onLess = { workspace.setReadingPreferences(size = workspace.fontSize - 1f) },
            onMore = { workspace.setReadingPreferences(size = workspace.fontSize + 1f) })
        DocumentDrawerStepper("行距", documentSpacingLabel(preferences.lineSpacing),
            onLess = { workspace.updateEditorPreferences(preferences.copy(lineSpacing = preferences.lineSpacing - .1f)) },
            onMore = { workspace.updateEditorPreferences(preferences.copy(lineSpacing = preferences.lineSpacing + .1f)) })
        if (workspace.document?.kind in setOf(DocumentKind.TEXT, DocumentKind.EPUB)) {
        DocumentDrawerStepper("段间距", "${preferences.paragraphSpacing} dp",
            onLess = { workspace.updateEditorPreferences(preferences.copy(paragraphSpacing = preferences.paragraphSpacing - 2)) },
            onMore = { workspace.updateEditorPreferences(preferences.copy(paragraphSpacing = preferences.paragraphSpacing + 2)) })
        DocumentDrawerStepper("首行缩进", "${preferences.paragraphIndent} 字",
            onLess = { workspace.updateEditorPreferences(preferences.copy(paragraphIndent = preferences.paragraphIndent - 1)) },
            onMore = { workspace.updateEditorPreferences(preferences.copy(paragraphIndent = preferences.paragraphIndent + 1)) })
        DocumentDrawerStepper("字间距", "${preferences.letterSpacing} sp",
            onLess = { workspace.updateEditorPreferences(preferences.copy(letterSpacing = preferences.letterSpacing - .25f)) },
            onMore = { workspace.updateEditorPreferences(preferences.copy(letterSpacing = preferences.letterSpacing + .25f)) })
        DocumentDrawerToggle("衬线字体", preferences.serif) { workspace.updateEditorPreferences(preferences.copy(serif = it)) }
        DocumentDrawerToggle("加粗正文", preferences.bold) { workspace.updateEditorPreferences(preferences.copy(bold = it)) }
        DocumentDrawerToggle("两端对齐", preferences.justify) { workspace.updateEditorPreferences(preferences.copy(justify = it)) }
        }
        DocumentDrawerStepper("正文宽度", "${preferences.readingWidth} dp",
            onLess = { workspace.updateEditorPreferences(preferences.copy(readingWidth = preferences.readingWidth - 40)) },
            onMore = { workspace.updateEditorPreferences(preferences.copy(readingWidth = preferences.readingWidth + 40)) })
        DocumentDrawerStepper("页边距", "${preferences.readingMargin} dp",
            onLess = { workspace.updateEditorPreferences(preferences.copy(readingMargin = preferences.readingMargin - DOCUMENT_READING_MARGIN_STEP)) },
            onMore = { workspace.updateEditorPreferences(preferences.copy(readingMargin = preferences.readingMargin + DOCUMENT_READING_MARGIN_STEP)) })
        DocumentPaperThemeRow(preferences.paper) { workspace.updateEditorPreferences(preferences.copy(paper = it)) }
        DocumentDrawerToggle("屏幕常亮", preferences.keepScreenOn) { workspace.updateEditorPreferences(preferences.copy(keepScreenOn = it)) }
        DocumentDrawerAction("恢复默认排版", Icons.Outlined.RestartAlt, null) {
            workspace.setReadingPreferences(size = 18f)
            workspace.updateEditorPreferences(preferences.copy(lineSpacing = 1.65f, readingWidth = 720,
                readingMargin = 24, paragraphSpacing = 8, paragraphIndent = 2, letterSpacing = 0f,
                serif = false, bold = false, justify = true, paper = DocumentPaperTheme.SYSTEM))
        }
        HorizontalDivider()
        DocumentDrawerAction("目录与书签", Icons.AutoMirrored.Outlined.Segment, null) { onDismiss(); onOutline() }
        DocumentDrawerAction("添加阅读书签", Icons.Outlined.BookmarkAdd, null) { workspace.addBookmark(); onDismiss() }
        Text("纸色只作用于阅读画布，不改变工作台其余页面的配色。", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 纸色选择。跟随系统在深色下解析为夜间；选项本身显示各自的纸色，不靠文字描述颜色。 */
@Composable
private fun DocumentPaperThemeRow(selected: DocumentPaperTheme, onSelect: (DocumentPaperTheme) -> Unit) {
    val systemDark = isSystemInDarkTheme()
    ListItem(headlineContent = { Text("纸色") },
        supportingContent = {
            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DocumentPaperTheme.entries.forEach { theme ->
                    val colors = documentPaperColors(documentPaperThemeFor(theme, systemDark))
                    FilterChip(selected == theme, { onSelect(theme) }, label = { Text(theme.label) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = Color(colors.background),
                            labelColor = Color(colors.text), selectedContainerColor = Color(colors.background),
                            selectedLabelColor = Color(colors.text)))
                }
            }
        })
}

@Composable
internal fun DocumentInformationDialog(document: WorkspaceDocument, onDismiss: () -> Unit) {
    val source = documentSourceKind(document.source, document.environment)
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("文件信息") }, text = {
        SelectionContainer {
            Text("${document.name}\n\n${document.kind.label} · ${source.label}\n${documentByteLabel(document.snapshot.length())}" +
                "\n\n${document.source}\n\n${document.content.notice ?: "文本修改采用另存副本。"}",
                Modifier.verticalScroll(rememberScrollState()))
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
private fun DocumentDrawerAction(label: String, icon: ImageVector, blocked: String?, onClick: () -> Unit) {
    ListItem(headlineContent = { Text(label) },
        supportingContent = blocked?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
        leadingContent = { Icon(icon, null) },
        colors = if (blocked == null) ListItemDefaults.colors()
            else ListItemDefaults.colors(headlineColor = MaterialTheme.colorScheme.onSurfaceVariant,
                leadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant),
        modifier = Modifier.clickableRow(onClick))
}

@Composable
private fun DocumentDrawerToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(headlineContent = { Text(label) }, trailingContent = { Switch(checked, onChange) },
        modifier = Modifier.clickableRow { onChange(!checked) })
}

@Composable
private fun DocumentDrawerStepper(label: String, value: String, onLess: () -> Unit, onMore: () -> Unit) {
    ListItem(headlineContent = { Text(label) }, trailingContent = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DocumentIconButton("减小$label", Icons.Outlined.Remove, onClick = onLess)
            Text(value, style = MaterialTheme.typography.labelLarge)
            DocumentIconButton("增大$label", Icons.Outlined.Add, onClick = onMore)
        }
    })
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.then(
    Modifier.heightIn(min = 48.dp)).clickable(onClick = onClick)

private fun documentFileActionIcon(action: DocumentFileAction): ImageVector = when (action) {
    DocumentFileAction.SAVE_COPY -> Icons.Outlined.SaveAs
    DocumentFileAction.FIND -> Icons.Outlined.FindReplace
    DocumentFileAction.SHARE -> Icons.Outlined.Share
    DocumentFileAction.INFO -> Icons.Outlined.Description
    DocumentFileAction.OPEN_WITH -> Icons.AutoMirrored.Outlined.OpenInNew
    DocumentFileAction.RENAME -> Icons.Outlined.DriveFileRenameOutline
    DocumentFileAction.MOVE -> Icons.AutoMirrored.Outlined.DriveFileMove
    DocumentFileAction.COPY -> Icons.Outlined.ContentCopy
    DocumentFileAction.PRINT -> Icons.Outlined.Print
    DocumentFileAction.CLOSE -> Icons.Outlined.Close
}

internal fun documentByteLabel(bytes: Long): String = when {
    bytes >= 1024L * 1024 -> "${bytes / (1024 * 1024)} MiB"
    bytes >= 1024 -> "${bytes / 1024} KiB"
    else -> "$bytes 字节"
}

private fun documentSpacingLabel(value: Float) =
    "${java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString()} 倍"
