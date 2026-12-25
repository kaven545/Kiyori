package com.kiyori.feature.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlin.math.roundToInt

internal fun documentFormatAccentColor(kind: DocumentKind, fallback: Color): Color = when (kind) {
    DocumentKind.DOCX -> Color(0xFF2B579A)
    DocumentKind.XLSX -> Color(0xFF217346)
    DocumentKind.PPTX -> Color(0xFFD24726)
    DocumentKind.PDF -> Color(0xFFD93025)
    DocumentKind.EPUB -> Color(0xFF6750A4)
    else -> fallback
}

internal fun documentFormatShortCode(kind: DocumentKind): String = when (kind) {
    DocumentKind.DOCX -> "W"
    DocumentKind.XLSX -> "X"
    DocumentKind.PPTX -> "P"
    DocumentKind.PDF -> "PDF"
    DocumentKind.EPUB -> "E"
    DocumentKind.MARKDOWN -> "MD"
    DocumentKind.CODE -> "</>"
    DocumentKind.TEXT -> "TXT"
}

/**
 * WPS 风格文件操作抽屉（顶栏三横菜单）：
 * 文档身份卡 + 4 格高频主操作（另存/查找/分享/打印）+ 分组文件与输出操作。
 */
@Composable
internal fun DocumentFileActionsDrawer(
    workspace: DocumentWorkspace,
    document: WorkspaceDocument,
    usage: DocumentOfficeExportUsage?,
    onWindows: () -> Unit,
    onAction: (DocumentFileAction) -> Unit,
    onBlocked: (String) -> Unit,
    pageCount: Int = 0,
    onDismiss: () -> Unit,
    onPdf: () -> Unit,
    onImage: () -> Unit,
    onOutputs: () -> Unit,
    onAi: (String) -> Unit,
    onTools: () -> Unit,
) {
    val palette = rememberDocumentOfficePalette()
    val source = remember(document.source, document.environment) { documentSourceKind(document.source, document.environment) }
    val busy = workspace.busy || workspace.operationInProgress
    val accent = documentFormatAccentColor(document.kind, MaterialTheme.colorScheme.primary)
    LaunchedEffect(document.id) { if (document.kind.office) workspace.prepareOfficeIndex() }
    val stateLabel = when {
        document.saveUnknown -> "保存结果待确认"
        document.dirty -> "未保存修改"
        else -> "原文件安全"
    }
    val pageSuffix = when {
        document.kind == DocumentKind.XLSX && pageCount > 0 -> " · $pageCount 张工作表"
        pageCount > 0 -> " · 共 $pageCount 页"
        else -> ""
    }

    val wordText = when {
        workspace.officeIndex != null -> "${workspace.officeIndex!!.stats.nonSpaceCharacters}${if (workspace.officeIndex!!.truncated) "+" else ""}"
        document.kind.office && workspace.officeIndexLoading -> "统计中…"
        document.kind.office -> "待统计"
        else -> document.text.count { !it.isWhitespace() }.toString()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DocumentOfficeDrawerHeader(
            title = document.name,
            subtitle = "字数：$wordText · ${documentByteLabel(document.snapshot.length())}$pageSuffix",
            icon = documentFileActionIcon(DocumentFileAction.INFO),
            palette = palette,
            badgeColor = accent,
            badgeIconTint = Color.White,
            onDismiss = onDismiss,
        )
        HorizontalDivider(color = palette.divider)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(palette.panel)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── 文档身份状态条 ──
            Surface(
                color = palette.card,
                shape = KiyoriUiShapes.card,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(KiyoriUiShapes.small)
                            .background(accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            documentFormatShortCode(document.kind),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        "${source.label} · $stateLabel" + (usage?.let { " · 私有输出 ${it.count}/${it.countLimit}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryInk,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

        // ── 4 格高频主操作（WPS 经典快捷图标格） ──
        val quickActions = listOf(
            DocumentFileAction.SAVE_COPY,
            DocumentFileAction.FIND,
            DocumentFileAction.SHARE,
            DocumentFileAction.PRINT,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            quickActions.forEach { action ->
                val blocked = documentFileActionBlock(action, source, document.kind, busy)
                DocumentDrawerGridTile(
                    label = if (action == DocumentFileAction.SAVE_COPY && document.kind.office) "另存副本" else action.label,
                    icon = documentFileActionIcon(action),
                    accent = if (action == DocumentFileAction.SAVE_COPY) accent else palette.accent,
                    enabled = blocked == null,
                    containerColor = palette.card,
                    labelColor = palette.ink,
                    modifier = Modifier.weight(1f),
                ) {
                    blocked?.let(onBlocked) ?: onAction(action)
                }
            }
        }

        // ── 文件管理与收藏分组卡片 ──
        Surface(
            color = palette.card,
            shape = KiyoriUiShapes.card,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                DocumentDrawerAction(
                    label = "已打开 ${workspace.openedDocuments.size} 份文档",
                    icon = Icons.Outlined.Layers,
                    blocked = null,
                    onClick = onWindows,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.divider)
                val secondaryActions = listOf(
                    DocumentFileAction.RENAME,
                    DocumentFileAction.MOVE,
                    DocumentFileAction.COPY,
                )
                secondaryActions.forEachIndexed { idx, action ->
                    val blocked = documentFileActionBlock(action, source, document.kind, busy)
                    DocumentDrawerAction(
                        label = action.label,
                        icon = documentFileActionIcon(action),
                        blocked = blocked,
                    ) {
                        blocked?.let(onBlocked) ?: onAction(action)
                    }
                    if (idx < secondaryActions.lastIndex) {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.divider)
                    }
                }
                val record = workspace.recent.firstOrNull { it.source == document.source && it.environment == document.environment }
                if (record != null) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.divider)
                    DocumentDrawerAction(
                        if (record.favorite) "取消收藏" else "添加到收藏",
                        if (record.favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                        null,
                    ) { workspace.toggleFavorite(record) }
                }
            }
        }

        if (document.kind.office || document.kind == DocumentKind.PDF) Surface(color = palette.card, shape = KiyoriUiShapes.card) {
            Column(Modifier.fillMaxWidth()) {
                val pageBlock = if (document.kind == DocumentKind.XLSX) "连续表格网格没有固定纸张页" else if (busy) "当前文档正在操作" else null
                DocumentDrawerAction("输出为 PDF（页面图像）", Icons.Outlined.PictureAsPdf, pageBlock) { pageBlock?.let(onBlocked) ?: onPdf() }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.divider)
                DocumentDrawerAction("输出当前页为 PNG", Icons.Outlined.Image, pageBlock) { pageBlock?.let(onBlocked) ?: onImage() }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.divider)
                DocumentDrawerAction("更多输出转换 / 私有副本", Icons.Outlined.FolderCopy, null, onOutputs)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.divider)
                DocumentDrawerAction("AI 生成提纲 / 摘要 / 脑图", Icons.Outlined.AutoAwesome, null) { onAi("根据本文生成提纲与摘要，并给出可复制的 Mermaid 脑图。所有节点必须有原文依据。") }
            }
        }
        Surface(color = palette.card, shape = KiyoriUiShapes.card) {
            Column(Modifier.fillMaxWidth()) {
                DocumentDrawerAction("中文校对与润色建议", Icons.Outlined.Spellcheck, null) { onAi("校对本文错别字、语病与术语不一致，逐条引用短原文并给出修改建议，不直接改写全文。") }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.divider)
                DocumentDrawerAction("全部服务与工具", Icons.Outlined.GridView, null, onTools)
            }
        }
        Surface(color = palette.card, shape = KiyoriUiShapes.card) {
            Column(Modifier.fillMaxWidth()) {
                val tailActions = listOf(DocumentFileAction.LOCATION, DocumentFileAction.INFO, DocumentFileAction.OPEN_WITH)
                tailActions.forEachIndexed { idx, action ->
                    val blocked = documentFileActionBlock(action, source, document.kind, busy)
                    DocumentDrawerAction(action.label, documentFileActionIcon(action), blocked) { blocked?.let(onBlocked) ?: onAction(action) }
                    if (idx < tailActions.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.divider)
                }
            }
        }

        // ── 关闭当前文档 ──
        val closeBlocked = documentFileActionBlock(DocumentFileAction.CLOSE, source, document.kind, busy)
        OutlinedButton(
            onClick = { closeBlocked?.let(onBlocked) ?: onAction(DocumentFileAction.CLOSE) },
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.control,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Icon(Icons.Outlined.Close, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("关闭当前文档")
        }
        }
    }
}

/**
 * WPS 风格底部「工具」抽屉：
 * 面向 Office 与 PDF 提供视图缩放面板、四格快捷能力、页面跳转滑块、光标选区、护眼/常亮/行列标题开关与办公处理。
 */
@Composable
internal fun DocumentToolsDrawer(
    workspace: DocumentWorkspace,
    document: WorkspaceDocument,
    mode: DocumentViewerMode,
    navigationSnapshot: DocumentCanvasNavigationSnapshot,
    officeSelection: DocumentOfficeSelectionEdge?,
    canSelectOfficeText: Boolean,
    onOfficeSelection: (DocumentOfficeSelectionEdge?) -> Unit,
    onGoToLine: () -> Unit,
    onOfficeExports: () -> Unit,
    onExportCopy: () -> Unit,
    onOpenOffice: (() -> Unit)?,
    onSettings: () -> Unit,
    onPdfText: () -> Unit,
    onPrint: () -> Unit,
    onOpenOutline: () -> Unit,
    onOpenPageJump: () -> Unit,
    onOpenCellJump: () -> Unit,
    onOpenStats: () -> Unit,
    onEnterEdit: () -> Unit,
    onEnterRead: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = rememberDocumentOfficePalette()
    val preferences = workspace.editorPreferences
    val accent = documentFormatAccentColor(document.kind, MaterialTheme.colorScheme.primary)
    val navItems = remember(navigationSnapshot.facts) {
        documentViewerNavigationItems(navigationSnapshot.facts).associateBy { it.action }
    }
    val statusText = if ((document.kind.office || document.kind == DocumentKind.PDF) && navigationSnapshot.facts.ready) {
        when {
            document.kind == DocumentKind.XLSX -> "${navigationSnapshot.zoomPercent}%"
            navigationSnapshot.facts.count > 0 -> "第 ${navigationSnapshot.facts.index + 1}/${navigationSnapshot.facts.count} 页 · ${navigationSnapshot.zoomPercent}%"
            else -> "${navigationSnapshot.zoomPercent}%"
        }
    } else null

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DocumentOfficeDrawerHeader(
            title = when (document.kind) {
                DocumentKind.DOCX -> "Word 工具"
                DocumentKind.XLSX -> "表格工具"
                DocumentKind.PPTX -> "演示工具"
                DocumentKind.PDF -> "PDF 工具"
                else -> "文档工具"
            },
            subtitle = statusText,
            icon = Icons.Outlined.GridView,
            palette = palette,
            badgeColor = accent.copy(alpha = 0.14f),
            badgeIconTint = accent,
            onDismiss = onDismiss,
        )
        HorizontalDivider(color = palette.divider)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(palette.panel)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {

        when {
            document.kind.office || document.kind == DocumentKind.PDF -> {
                // ── 1. WPS 快捷功能四格卡片 ──
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (document.kind) {
                        DocumentKind.DOCX -> {
                            DocumentDrawerGridTile(
                                label = if (mode == DocumentViewerMode.EDIT) "完成编辑" else "编辑文档",
                                icon = Icons.Outlined.Edit,
                                accent = accent,
                                enabled = !workspace.busy,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onEnterEdit() }
                            DocumentDrawerGridTile(
                                label = "适应手机",
                                icon = Icons.AutoMirrored.Outlined.MenuBook,
                                accent = accent,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onEnterRead() }
                            DocumentDrawerGridTile(
                                label = "文档大纲",
                                icon = Icons.AutoMirrored.Outlined.Segment,
                                accent = accent,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onOpenOutline() }
                            DocumentDrawerGridTile(
                                label = "跳页定位",
                                icon = Icons.Outlined.MyLocation,
                                accent = accent,
                                enabled = navigationSnapshot.facts.ready && navigationSnapshot.facts.count > 1,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onOpenPageJump() }
                        }
                        DocumentKind.PPTX -> {
                            DocumentDrawerGridTile(
                                label = "开始放映",
                                icon = Icons.Outlined.Slideshow,
                                accent = accent,
                                enabled = navigationSnapshot.facts.ready,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onEnterRead() }
                            DocumentDrawerGridTile(
                                label = "幻灯片目录",
                                icon = Icons.AutoMirrored.Outlined.Segment,
                                accent = accent,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onOpenOutline() }
                            DocumentDrawerGridTile(
                                label = "跳页定位",
                                icon = Icons.Outlined.MyLocation,
                                accent = accent,
                                enabled = navigationSnapshot.facts.ready && navigationSnapshot.facts.count > 1,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onOpenPageJump() }
                            DocumentDrawerGridTile(
                                label = "文档统计",
                                icon = Icons.Outlined.Analytics,
                                accent = accent,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onOpenStats() }
                        }
                        DocumentKind.XLSX -> {
                            DocumentDrawerGridTile(
                                label = "数据视图",
                                icon = Icons.Outlined.TableRows,
                                accent = accent,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onEnterRead() }
                            DocumentDrawerGridTile(
                                label = "定位单元格",
                                icon = Icons.Outlined.MyLocation,
                                accent = accent,
                                enabled = navigationSnapshot.facts.ready,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onOpenCellJump() }
                            DocumentDrawerGridTile(
                                label = "工作表目录",
                                icon = Icons.AutoMirrored.Outlined.Segment,
                                accent = accent,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onOpenOutline() }
                            DocumentDrawerGridTile(
                                label = "表格统计",
                                icon = Icons.Outlined.Analytics,
                                accent = accent,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onOpenStats() }
                        }
                        else -> {
                            // PDF
                            DocumentDrawerGridTile(
                                label = "跳页定位",
                                icon = Icons.Outlined.MyLocation,
                                accent = accent,
                                enabled = navigationSnapshot.facts.ready && navigationSnapshot.facts.count > 1,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onOpenPageJump() }
                            DocumentDrawerGridTile(
                                label = "AI 提文字",
                                icon = Icons.AutoMirrored.Outlined.TextSnippet,
                                accent = accent,
                                enabled = !workspace.busy,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onPdfText() }
                            DocumentDrawerGridTile(
                                label = "系统打印",
                                icon = Icons.Outlined.Print,
                                accent = accent,
                                enabled = !workspace.busy,
                                modifier = Modifier.weight(1f),
                            ) { onDismiss(); onPrint() }
                            DocumentDrawerGridTile(
                                label = "添加书签",
                                icon = Icons.Outlined.BookmarkAdd,
                                accent = accent,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                            ) { workspace.addBookmark(); onDismiss() }
                        }
                    }
                }

                // ── 2. 视图与缩放调节卡片 ──
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = KiyoriUiShapes.card,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("视图缩放", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            val zoomOut = navItems.getValue(DocumentNavigationAction.ZOOM_OUT)
                            val zoomIn = navItems.getValue(DocumentNavigationAction.ZOOM_IN)
                            FilledTonalIconButton(
                                onClick = { navigationSnapshot.invoke(DocumentNavigationAction.ZOOM_OUT) },
                                enabled = zoomOut.enabled,
                                modifier = Modifier.size(34.dp),
                            ) { Icon(Icons.Outlined.Remove, "缩小", Modifier.size(18.dp)) }
                            Text(
                                "${navigationSnapshot.zoomPercent}%",
                                Modifier.widthIn(min = 54.dp),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            FilledTonalIconButton(
                                onClick = { navigationSnapshot.invoke(DocumentNavigationAction.ZOOM_IN) },
                                enabled = zoomIn.enabled,
                                modifier = Modifier.size(34.dp),
                            ) { Icon(Icons.Outlined.Add, "放大", Modifier.size(18.dp)) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("适宽" to 1.0, "125%" to 1.25, "150%" to 1.5, "200%" to 2.0).forEach { (label, ratio) ->
                                val active = kotlin.math.abs(navigationSnapshot.zoomPercent - (ratio * 100).roundToInt()) <= 4
                                com.kiyori.ui.components.KiyoriCapsuleChip(
                                    label = label,
                                    selected = active,
                                    enabled = navigationSnapshot.facts.ready,
                                    onClick = { navigationSnapshot.setZoomRatio(ratio) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        // 页面快速滑块（Word / PPT / PDF 多页时直接滑动定位）
                        if (document.kind != DocumentKind.XLSX && navigationSnapshot.facts.ready && navigationSnapshot.facts.count > 1) {
                            val total = navigationSnapshot.facts.count
                            var sliderPage by remember(navigationSnapshot.facts.index, total) {
                                mutableFloatStateOf(navigationSnapshot.facts.index.toFloat())
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("页面进度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "第 ${sliderPage.roundToInt() + 1} / $total 页",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                )
                            }
                            com.kiyori.ui.components.KiyoriSlider(
                                value = sliderPage,
                                onValueChange = { sliderPage = it },
                                onValueChangeFinished = { navigationSnapshot.jumpToPage(sliderPage.roundToInt()) },
                                valueRange = 0f..(total - 1).toFloat(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // ── 3. Word 光标与文本选区快捷条 ──
                if (document.kind == DocumentKind.DOCX && canSelectOfficeText) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = KiyoriUiShapes.card,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("触控与选区模式", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                com.kiyori.ui.components.KiyoriCapsuleChip(
                                    label = "浏览页面",
                                    selected = officeSelection == null,
                                    onClick = { onOfficeSelection(null); onDismiss() },
                                )
                                DocumentOfficeSelectionEdge.entries.forEach { edge ->
                                    val label = when (edge) {
                                        DocumentOfficeSelectionEdge.RESET -> "定位光标"
                                        DocumentOfficeSelectionEdge.START -> "选区起点"
                                        DocumentOfficeSelectionEdge.END -> "选区终点"
                                    }
                                    com.kiyori.ui.components.KiyoriCapsuleChip(
                                        label = label,
                                        selected = officeSelection == edge,
                                        onClick = { onOfficeSelection(edge); onDismiss() },
                                    )
                                }
                            }
                            Text(
                                "选择端点后点击正文精确定位；日常流畅翻页请保持「浏览页面」。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // ── 4. 显示偏好开关卡片 ──
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = KiyoriUiShapes.card,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        DocumentDrawerToggle("护眼柔和滤镜", navigationSnapshot.eyeCareFilter) {
                            navigationSnapshot.toggleEyeCareFilter()
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        DocumentDrawerToggle("屏幕常亮", preferences.keepScreenOn) {
                            workspace.updateEditorPreferences(preferences.copy(keepScreenOn = it))
                        }
                        if (document.kind == DocumentKind.XLSX) {
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            DocumentDrawerToggle("显示行列标题（A/B/C · 1/2/3）", navigationSnapshot.showHeaders) {
                                navigationSnapshot.toggleHeaders()
                            }
                        }
                    }
                }

                // ── 5. 办公处理与导出卡片 ──
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = KiyoriUiShapes.card,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        if (document.kind.office) {
                            DocumentDrawerAction("导出同格式办公副本", Icons.Outlined.SaveAs, null) {
                                onDismiss(); onExportCopy()
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            DocumentDrawerAction("管理私有办公副本", Icons.Outlined.Inventory2, null) {
                                onDismiss(); onOfficeExports()
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            DocumentDrawerAction(
                                "办公处理与格式转换",
                                Icons.Outlined.AutoFixHigh,
                                if (onOpenOffice == null) "未找到办公控制台入口" else null,
                            ) { onDismiss(); onOpenOffice?.invoke() }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            DocumentDrawerAction("字数与文档统计", Icons.Outlined.Analytics, null) {
                                onDismiss(); onOpenStats()
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                        DocumentDrawerAction("添加阅读书签", Icons.Outlined.BookmarkAdd, null) {
                            workspace.addBookmark(); onDismiss()
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        DocumentDrawerAction("工作台设置", Icons.Outlined.Settings, null) {
                            onDismiss(); onSettings()
                        }
                    }
                }
            }

            mode == DocumentViewerMode.EDIT -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = KiyoriUiShapes.card,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        DocumentDrawerToggle("显示行号", preferences.lineNumbers) { workspace.updateEditorPreferences(preferences.copy(lineNumbers = it)) }
                        DocumentDrawerToggle("快捷符号栏", preferences.symbolBar) { workspace.updateEditorPreferences(preferences.copy(symbolBar = it)) }
                        DocumentDrawerToggle("自动换行", workspace.softWrap) { workspace.setReadingPreferences(wrap = it) }
                        DocumentDrawerStepper(
                            "编辑字号", "${preferences.fontSize} sp",
                            onLess = { workspace.updateEditorPreferences(preferences.copy(fontSize = preferences.fontSize - 1)) },
                            onMore = { workspace.updateEditorPreferences(preferences.copy(fontSize = preferences.fontSize + 1)) },
                        )
                        DocumentDrawerAction("跳转到行", Icons.Outlined.MyLocation, null) { onDismiss(); onGoToLine() }
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = KiyoriUiShapes.card,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        DocumentDrawerAction("添加阅读书签", Icons.Outlined.BookmarkAdd, null) { workspace.addBookmark(); onDismiss() }
                        DocumentDrawerAction("工作台设置", Icons.Outlined.Settings, null) { onDismiss(); onSettings() }
                    }
                }
            }

            else -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = KiyoriUiShapes.card,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        DocumentDrawerToggle("显示行号", preferences.lineNumbers) { workspace.updateEditorPreferences(preferences.copy(lineNumbers = it)) }
                        DocumentDrawerToggle("自动换行", workspace.softWrap) { workspace.setReadingPreferences(wrap = it) }
                        DocumentDrawerStepper(
                            "原文字号", "${preferences.fontSize} sp",
                            onLess = { workspace.updateEditorPreferences(preferences.copy(fontSize = preferences.fontSize - 1)) },
                            onMore = { workspace.updateEditorPreferences(preferences.copy(fontSize = preferences.fontSize + 1)) },
                        )
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = KiyoriUiShapes.card,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        DocumentDrawerAction("添加阅读书签", Icons.Outlined.BookmarkAdd, null) { workspace.addBookmark(); onDismiss() }
                        DocumentDrawerAction("工作台设置", Icons.Outlined.Settings, null) { onDismiss(); onSettings() }
                    }
                }
            }
        }
        }
    }
}

/** WPS 风格办公大纲 / 书签 / 幻灯片目录 / 工作表列表抽屉。 */
@Composable
internal fun DocumentOfficeOutlineDrawer(
    workspace: DocumentWorkspace,
    document: WorkspaceDocument,
    activeIndex: Int,
    initialTab: Int = 0,
    onSelectOutline: (DocumentOfficeOutlineItem) -> Unit,
    onSelectBookmark: (DocumentBookmark) -> Unit = { workspace.jumpToBookmark(it) },
    onDismiss: () -> Unit,
) {
    LaunchedEffect(document.id) { workspace.prepareOfficeIndex() }
    val palette = rememberDocumentOfficePalette()
    val index = workspace.officeIndex
    val supportsBookmarks = document.kind == DocumentKind.DOCX
    var tab by remember(document.id, initialTab) { mutableIntStateOf(if (supportsBookmarks) initialTab.coerceIn(0, 1) else 0) }
    var filter by remember(document.id) { mutableStateOf("") }
    val docBookmarks = workspace.bookmarks.filter { it.source == document.source && it.environment == document.environment }
    val title = when (document.kind) {
        DocumentKind.DOCX -> "文档导航"
        DocumentKind.PPTX -> "幻灯片目录"
        DocumentKind.XLSX -> "工作表目录"
        else -> "目录"
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DocumentOfficeDrawerHeader(
            title = title,
            subtitle = if (supportsBookmarks) "目录 ${index?.outline?.size ?: 0} 项 · 书签 ${docBookmarks.size} 条" else index?.let { "${it.outline.size} 项" },
            icon = Icons.AutoMirrored.Outlined.Segment,
            palette = palette,
            actions = {
                if (supportsBookmarks && tab == 1) {
                    TextButton(onClick = { workspace.addBookmark() }) {
                        Icon(Icons.Outlined.BookmarkAdd, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加")
                    }
                }
            },
            onDismiss = onDismiss,
        )
        if (supportsBookmarks) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("目录 (${index?.outline?.size ?: 0})", "书签 (${docBookmarks.size})").forEachIndexed { idx, label ->
                    val active = tab == idx
                    Column(
                        Modifier.clip(KiyoriUiShapes.small).clickable { tab = idx }.padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.accent else palette.secondaryInk,
                        )
                        Spacer(Modifier.height(5.dp))
                        Box(Modifier.width(24.dp).height(3.dp).background(if (active) palette.accent else Color.Transparent, KiyoriUiShapes.extraSmall))
                    }
                }
            }
        }
        HorizontalDivider(color = palette.divider)
        Column(Modifier.weight(1f).fillMaxWidth().background(palette.panel)) {
        if (supportsBookmarks && tab == 1) {
            if (docBookmarks.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Bookmarks, null, Modifier.size(32.dp), tint = palette.secondaryInk)
                        Text("暂无阅读书签，点击右上角「添加」即可保存当前位置。", style = MaterialTheme.typography.bodyMedium, color = palette.secondaryInk, textAlign = TextAlign.Center)
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(docBookmarks) { idx, bookmark ->
                        Surface(
                            color = palette.card,
                            shape = KiyoriUiShapes.card,
                            modifier = Modifier.fillMaxWidth().clip(KiyoriUiShapes.card).clickable {
                                onSelectBookmark(bookmark)
                                onDismiss()
                            },
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Bookmark, null, Modifier.size(20.dp), tint = palette.accent)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(bookmark.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = palette.ink)
                                    Text("书签 #${idx + 1} · 分段 ${bookmark.section + 1}", style = MaterialTheme.typography.labelSmall, color = palette.secondaryInk)
                                }
                                IconButton(onClick = { workspace.removeBookmark(bookmark) }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Outlined.DeleteOutline, "删除书签", Modifier.size(18.dp), tint = palette.secondaryInk)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val outline = index?.outline.orEmpty()
            if (outline.size > 6) {
                KiyoriOutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    singleLine = true,
                    label = { Text("筛选目录标题") },
                )
            }
            val visibleOutline = remember(outline, filter) {
                val needle = filter.trim()
                if (needle.isEmpty()) outline else outline.filter { it.title.contains(needle, ignoreCase = true) }
            }
            when {
                workspace.officeIndexLoading && index == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                index == null || outline.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        workspace.officeIndexError ?: if (document.kind == DocumentKind.DOCX) "未检测到样式标题（Heading 1–4），可使用「跳页定位」或「查找」快速跳转。" else "暂无目录项。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryInk,
                        textAlign = TextAlign.Center,
                    )
                }
                visibleOutline.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("没有匹配「${filter.trim()}」的目录项。", style = MaterialTheme.typography.bodyMedium, color = palette.secondaryInk)
                }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(visibleOutline) { idx, item ->
                        val isCurrent = (document.kind != DocumentKind.DOCX && item.partIndex == activeIndex)
                        Surface(
                            color = if (isCurrent) palette.accentSoft else palette.card,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = (item.depth.coerceAtMost(3) * 14).dp)
                                .clip(KiyoriUiShapes.control)
                                .clickable { onSelectOutline(item); onDismiss() },
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Surface(
                                    color = if (isCurrent) palette.accent else palette.panel,
                                    shape = KiyoriUiShapes.small,
                                ) {
                                    Text(
                                        if (document.kind == DocumentKind.DOCX) "H${item.depth + 1}" else "${idx + 1}",
                                        Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCurrent) Color.White else palette.secondaryInk,
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        item.title,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent || item.depth == 0) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isCurrent) palette.accent else palette.ink,
                                    )
                                    item.subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = palette.secondaryInk) }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
internal fun DocumentOfficePageJumpDialog(
    currentPage: Int,
    totalPages: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf((currentPage + 1).toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳转到指定页") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("当前第 ${currentPage + 1} 页，共 $totalPages 页", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                KiyoriOutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter(Char::isDigit); error = null },
                    label = { Text("页码（1–$totalPages）") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val number = input.toIntOrNull()
                if (number == null || number !in 1..totalPages) error = "请输入 1 到 $totalPages 之间的页码"
                else { onJump(number - 1); onDismiss() }
            }) { Text("跳转") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 底栏「页面」：只在阅读态出现。第一项固定是退出阅读——阅读态的五格里没有模式开关，
 * 除了分级返回键之外，这里是唯一可见的回退入口。
 */
@Composable
internal fun DocumentReadingLayoutDrawer(workspace: DocumentWorkspace, onExitReading: () -> Unit,
    onOutline: () -> Unit, onDismiss: () -> Unit) {
    val palette = rememberDocumentOfficePalette()
    val preferences = workspace.editorPreferences
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DocumentOfficeDrawerHeader(
            title = "页面与排版",
            icon = Icons.AutoMirrored.Outlined.MenuBook,
            palette = palette,
            onDismiss = onDismiss,
        )
        HorizontalDivider(color = palette.divider)
        Column(Modifier.weight(1f).fillMaxWidth().background(palette.panel).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        DocumentDrawerAction(
            if (workspace.document?.kind == DocumentKind.DOCX) "返回原版页面视图" else "退出阅读模式，回到原文",
            Icons.AutoMirrored.Outlined.MenuBook,
            null,
        ) { onDismiss(); onExitReading() }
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
}

/** 纸色选择。跟随系统在深色下解析为夜间；选项本身显示各自的纸色，不靠文字描述颜色。 */
@Composable
private fun DocumentPaperThemeRow(selected: DocumentPaperTheme, onSelect: (DocumentPaperTheme) -> Unit) {
    val systemDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    ListItem(headlineContent = { Text("纸色") },
        supportingContent = {
            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DocumentPaperTheme.entries.forEach { theme ->
                    val colors = documentPaperColors(documentPaperThemeFor(theme, systemDark))
                    val isSelected = selected == theme
                    Surface(
                        onClick = { onSelect(theme) },
                        shape = KiyoriUiShapes.pill,
                        color = Color(colors.background),
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (isSelected) 1.5.dp else com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color(colors.text).copy(alpha = 0.22f),
                        ),
                    ) {
                        Text(
                            text = theme.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = Color(colors.text),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        })
}

@Composable
internal fun DocumentInformationDialog(
    document: WorkspaceDocument,
    workspace: DocumentWorkspace? = null,
    pageCount: Int = 0,
    onDismiss: () -> Unit,
) {
    val source = documentSourceKind(document.source, document.environment)
    LaunchedEffect(document.id) { if (document.kind.office) workspace?.prepareOfficeIndex() }
    val stats = workspace?.officeIndex?.stats
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("文件信息与统计") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(document.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${document.kind.label} · ${source.label} · ${documentByteLabel(document.snapshot.length())}" +
                            if (pageCount > 0) " · 共 $pageCount 页" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (document.kind.office) {
                HorizontalDivider()
                if (workspace?.officeIndexLoading == true && stats == null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("正在统计文档内容…", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (stats != null) {
                    stats.summaryLines(document.kind).forEach { (k, v) ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(k, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(v, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (workspace?.officeIndex?.truncated == true) {
                        Text(DOCUMENT_OFFICE_TRUNCATION_NOTICE, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if (document.hasTextBuffer) {
                HorizontalDivider()
                val text = document.text
                val lines = text.count { it == '\n' } + 1
                Row(Modifier.fillMaxWidth()) {
                    Text("字符数", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${text.length}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
                Row(Modifier.fillMaxWidth()) {
                    Text("行数", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("$lines", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
            HorizontalDivider()
            SelectionContainer {
                Text(document.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                document.content.notice ?: if (document.kind.office) "办公文档修改后通过「导出副本」保存，不直接覆盖原文件。" else "文本修改采用另存副本，原文件不受影响。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
private fun DocumentDrawerGridTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Surface(
        color = containerColor,
        shape = KiyoriUiShapes.control,
        modifier = modifier
            .clip(KiyoriUiShapes.control)
            .clickable(onClick = onClick),
    ) {
        Column(
            Modifier.padding(vertical = 12.dp, horizontal = 6.dp).alpha(if (enabled) 1f else 0.42f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(KiyoriUiShapes.control)
                    .background(accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
            }
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = labelColor,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DocumentDrawerAction(label: String, icon: ImageVector, blocked: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyMedium) },
        supportingContent = blocked?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
        leadingContent = { Icon(icon, null, Modifier.size(21.dp)) },
        colors = if (blocked == null) ListItemDefaults.colors(containerColor = Color.Transparent)
        else ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = MaterialTheme.colorScheme.onSurfaceVariant,
            leadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        modifier = Modifier.clickableRow(onClick),
    )
}

@Composable
private fun DocumentDrawerToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyMedium) },
        trailingContent = { com.kiyori.ui.components.KiyoriSwitch(checked = checked, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickableRow { onChange(!checked) },
    )
}

@Composable
private fun DocumentDrawerStepper(label: String, value: String, onLess: () -> Unit, onMore: () -> Unit) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyMedium) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DocumentIconButton("减小$label", Icons.Outlined.Remove, onClick = onLess)
                Text(value, style = MaterialTheme.typography.labelLarge)
                DocumentIconButton("增大$label", Icons.Outlined.Add, onClick = onMore)
            }
        },
    )
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.then(
    Modifier.heightIn(min = 48.dp)
).clickable(onClick = onClick)

private fun documentFileActionIcon(action: DocumentFileAction): ImageVector = when (action) {
    DocumentFileAction.SAVE_COPY -> Icons.Outlined.SaveAs
    DocumentFileAction.FIND -> Icons.Outlined.Search
    DocumentFileAction.SHARE -> Icons.Outlined.Share
    DocumentFileAction.INFO -> Icons.Outlined.Description
    DocumentFileAction.LOCATION -> Icons.Outlined.FolderOpen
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
