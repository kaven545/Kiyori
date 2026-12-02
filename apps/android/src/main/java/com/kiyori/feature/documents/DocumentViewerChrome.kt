package com.kiyori.feature.documents

/**
 * 顶栏动作、底部五个动作与情境行的唯一取值来源。
 *
 * 「不同格式的顶栏底栏不同」在这里是一张可单测的表，不是散落在 Compose 里的条件分支；
 * Shell 只负责把 [DocumentViewerAction] 映射成图标并把点击路由回去，不自己判断该不该显示。
 * 本文件不依赖 Compose，保持可在 JVM 单测中直接求值。
 */
internal enum class DocumentViewerAction {
    SAVE_COPY, OPENED_DOCUMENTS, SHARE, FILE_DRAWER,
    MODE_EDIT, MODE_READ, AI, FIND, TOOLS,
    OUTLINE, NARRATE, PAGE_LAYOUT, SETTINGS,
    UNDO, REDO, GO_TO_LINE,
}

internal data class DocumentViewerBarItem(
    val action: DocumentViewerAction,
    val label: String,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    /** 仅在 [enabled] 为 false 时有值；用于长按提示，必须说明具体原因而不是泛泛的「不可用」。 */
    val blockedReason: String? = null,
) {
    init { require(enabled == (blockedReason == null)) { "禁用项必须给出原因，可用项不得带原因" } }
}

internal fun documentViewerFloatingCapsuleItems(items: List<DocumentViewerBarItem>): List<DocumentViewerBarItem> {
    require(items.size == 5 && items.count { it.action == DocumentViewerAction.AI } == 1)
    return items.filter { it.action != DocumentViewerAction.AI }
}

/** 底部五格之上的一条；内容随格式与状态变化，与五格同组显隐。 */
internal enum class DocumentViewerContextRow { NONE, CHAPTER, EDIT_TOOLS, OFFICE_EDIT, NARRATION, SHEET }

/**
 * Shell 需要的能力快照。全部由调用方从 Workspace / 引擎当前值投影，
 * 本文件不读任何可变状态，保证同样的输入永远得到同样的一排按钮。
 */
internal data class DocumentViewerCapabilities(
    val kind: DocumentKind,
    val editable: Boolean,
    val busy: Boolean = false,
    val operating: Boolean = false,
    val saveBlocked: String? = null,
    val narrating: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

internal fun documentViewerTopActions(capabilities: DocumentViewerCapabilities, openedCount: Int,
    mode: DocumentViewerMode = DocumentViewerMode.PREVIEW): List<DocumentViewerBarItem> {
    require(openedCount >= 0) { "已打开文档数不能为负" }
    val busy = capabilities.busy || capabilities.operating
    if (mode == DocumentViewerMode.EDIT && capabilities.kind == DocumentKind.DOCX) return listOf(
        barItem(DocumentViewerAction.UNDO, "撤销", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.REDO, "重做", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.OPENED_DOCUMENTS, "已打开 $openedCount 份文档"),
        barItem(DocumentViewerAction.SHARE, "分享副本", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.FILE_DRAWER, "文件操作"),
        barItem(DocumentViewerAction.MODE_EDIT, "完成编辑", selected = true, blocked = "当前文档正在操作".takeIf { busy }),
    )
    if (capabilities.kind.office || capabilities.kind == DocumentKind.PDF) return listOf(
        barItem(DocumentViewerAction.NARRATE, "朗读", selected = capabilities.narrating),
        barItem(DocumentViewerAction.SAVE_COPY, "导出副本", blocked = capabilities.saveBlocked ?: "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.OPENED_DOCUMENTS, "已打开 $openedCount 份文档"),
        barItem(DocumentViewerAction.SHARE, "分享副本", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.FILE_DRAWER, "文件操作"),
    )
    if (mode == DocumentViewerMode.EDIT) return listOf(
        barItem(DocumentViewerAction.SAVE_COPY, "保存副本", blocked = capabilities.saveBlocked ?: "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.UNDO, "撤销", blocked = when { busy -> "当前文档正在操作"; !capabilities.canUndo -> "没有可撤销的修改"; else -> null }),
        barItem(DocumentViewerAction.REDO, "重做", blocked = when { busy -> "当前文档正在操作"; !capabilities.canRedo -> "没有可重做的修改"; else -> null }),
        barItem(DocumentViewerAction.FIND, "查找替换"),
        barItem(DocumentViewerAction.GO_TO_LINE, "跳转到行"),
        barItem(DocumentViewerAction.FILE_DRAWER, "文件操作"),
    )
    return listOf(
        barItem(DocumentViewerAction.SAVE_COPY, if (capabilities.kind.office) "导出副本" else "保存副本",
            blocked = capabilities.saveBlocked ?: "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.OPENED_DOCUMENTS, "已打开 $openedCount 份文档"),
        barItem(DocumentViewerAction.SHARE, "分享副本", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.FILE_DRAWER, "文件操作"),
    )
}

/**
 * 底部恒有五个动作。普通文本按五格呈现；Office/PDF 将编辑、阅读、查找、工具组成四格胶囊，
 * AI 由 Shell 呈现为独立圆形按钮。小说阅读态仍保留原有目录、朗读、AI、界面与设置。
 */
internal fun documentViewerBottomItems(capabilities: DocumentViewerCapabilities, mode: DocumentViewerMode): List<DocumentViewerBarItem> {
    val kind = capabilities.kind
    val busy = capabilities.busy || capabilities.operating
    if (mode == DocumentViewerMode.READ && kind in setOf(DocumentKind.TEXT, DocumentKind.EPUB)) return listOf(
        barItem(DocumentViewerAction.OUTLINE, "目录"),
        barItem(DocumentViewerAction.NARRATE, "朗读",
            selected = capabilities.narrating),
        barItem(DocumentViewerAction.AI, "AI 助手", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.PAGE_LAYOUT, "界面"),
        barItem(DocumentViewerAction.SETTINGS, "设置"),
    )
    if (mode == DocumentViewerMode.READ && !kind.office && kind != DocumentKind.PDF) return listOf(
        barItem(DocumentViewerAction.OUTLINE, "目录与书签"),
        barItem(DocumentViewerAction.NARRATE, if (capabilities.narrating) "停止朗读" else "朗读", selected = capabilities.narrating),
        barItem(DocumentViewerAction.AI, "AI 助手", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.PAGE_LAYOUT, "页面"),
        barItem(DocumentViewerAction.SETTINGS, "设置"),
    )
    val editBlock = documentViewerBlock(kind, DocumentViewerMode.EDIT, capabilities.editable)
    val readBlock = documentViewerBlock(kind, DocumentViewerMode.READ, capabilities.editable)
    val readLabel = when (kind) {
        DocumentKind.PPTX -> "放映"
        DocumentKind.XLSX -> "数据视图"
        DocumentKind.DOCX -> if (mode == DocumentViewerMode.READ) "退出沉浸" else "阅读模式"
        else -> "阅读模式"
    }
    return listOf(
        barItem(DocumentViewerAction.MODE_EDIT, if (mode == DocumentViewerMode.EDIT) "完成编辑" else "编辑",
            selected = mode == DocumentViewerMode.EDIT,
            blocked = editBlock?.reason ?: "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.MODE_READ, readLabel, selected = mode == DocumentViewerMode.READ, blocked = readBlock?.reason),
        barItem(DocumentViewerAction.AI, "AI 助手", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.FIND, if (mode == DocumentViewerMode.EDIT && !kind.office) "查找替换" else "查找",
            blocked = documentViewerFindBlock(kind)),
        barItem(DocumentViewerAction.TOOLS, "工具"),
    )
}

/** Word / Excel / PPT 已接入轻量全文索引查找；PDF 仅提供页面渲染，暂不支持文字查找。 */
internal fun documentViewerFindBlock(kind: DocumentKind): String? = when (kind) {
    DocumentKind.PDF -> "PDF 暂不支持文字查找"
    else -> null
}

internal fun documentViewerContextRow(kind: DocumentKind, mode: DocumentViewerMode, narrating: Boolean): DocumentViewerContextRow = when {
    narrating && mode == DocumentViewerMode.READ -> DocumentViewerContextRow.NARRATION
    mode == DocumentViewerMode.READ && (kind.editable || kind == DocumentKind.EPUB) && kind != DocumentKind.MARKDOWN ->
        DocumentViewerContextRow.CHAPTER
    mode == DocumentViewerMode.EDIT && kind == DocumentKind.DOCX -> DocumentViewerContextRow.OFFICE_EDIT
    mode == DocumentViewerMode.EDIT -> DocumentViewerContextRow.EDIT_TOOLS
    kind == DocumentKind.XLSX && mode == DocumentViewerMode.PREVIEW -> DocumentViewerContextRow.SHEET
    else -> DocumentViewerContextRow.NONE
}

/** 工作表切换是顶栏下一行，不是情境行；它属于文档身份而不是当前阅读位置。 */
internal fun documentViewerHasSheetTabs(kind: DocumentKind): Boolean = kind == DocumentKind.XLSX

private fun barItem(action: DocumentViewerAction, label: String, selected: Boolean = false, blocked: String? = null) =
    DocumentViewerBarItem(action, label, selected = selected && blocked == null,
        enabled = blocked == null, blockedReason = blocked)

internal enum class DocumentNavigationAction { ZOOM_OUT, FIT, ZOOM_IN, PREVIOUS, NEXT, SEEK, PART, GO_TO_CELL, HEADERS }
internal data class DocumentNavigationItem(val action: DocumentNavigationAction, val label: String, val blockedReason: String? = null) {
    val enabled: Boolean get() = blockedReason == null
}
internal data class DocumentNavigationFacts(val ready: Boolean = false, val busy: Boolean = false,
    val index: Int = 0, val count: Int = 0, val scale: Double = 1.0, val minimum: Double = 1.0, val maximum: Double = 5.0)

/** Shell 导航启用位唯一表；画布提供事实，不在 Composable 内推导禁用规则。 */
internal fun documentViewerNavigationItems(facts: DocumentNavigationFacts): List<DocumentNavigationItem> {
    val blocked = when {
        facts.busy -> "当前文档正在操作"
        !facts.ready -> "页面尚未就绪，请等待加载完成"
        else -> null
    }
    return DocumentNavigationAction.entries.map { action ->
        val (label, reason) = when (action) {
            DocumentNavigationAction.ZOOM_OUT -> "缩小" to "已达到最小缩放".takeIf { facts.scale <= facts.minimum }
            DocumentNavigationAction.FIT -> "适合视图" to null
            DocumentNavigationAction.ZOOM_IN -> "放大" to "已达到最大缩放".takeIf { facts.scale >= facts.maximum }
            DocumentNavigationAction.PREVIOUS -> "上一页" to "已经是第一页".takeIf { facts.index <= 0 }
            DocumentNavigationAction.NEXT -> "下一页" to "已经是最后一页".takeIf { facts.index >= facts.count - 1 }
            DocumentNavigationAction.SEEK -> "页面定位" to "当前只有一页".takeIf { facts.count <= 1 }
            DocumentNavigationAction.GO_TO_CELL -> "跳转到单元格" to null
            DocumentNavigationAction.HEADERS -> "行列标题" to null
            DocumentNavigationAction.PART -> "切换页面" to "当前没有可切换的页面".takeIf { facts.count <= 1 }
        }
        DocumentNavigationItem(action, label, blocked ?: reason)
    }
}

internal fun documentViewerHasZipper(kind: DocumentKind, mode: DocumentViewerMode): Boolean =
    (kind == DocumentKind.DOCX || kind == DocumentKind.XLSX || kind == DocumentKind.PPTX) && mode != DocumentViewerMode.READ
internal fun documentViewerHasCellNavigation(kind: DocumentKind): Boolean = kind == DocumentKind.XLSX

/** 单页放大后也能纵向滚动，拉链不能用页数作为启用条件。 */
internal fun documentViewerZipperItem(facts: DocumentNavigationFacts, maximumTop: Double): DocumentNavigationItem =
    DocumentNavigationItem(DocumentNavigationAction.SEEK, "快速定位", when {
        facts.busy -> "当前文档正在操作"
        !facts.ready -> "页面尚未就绪，请等待加载完成"
        maximumTop <= 0 -> "当前页面已完整显示"
        else -> null
    })
