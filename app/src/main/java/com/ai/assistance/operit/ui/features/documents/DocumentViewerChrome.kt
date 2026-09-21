package com.ai.assistance.operit.ui.features.documents

/**
 * 顶栏动作、底部五格与情境行的唯一取值来源。
 *
 * 「不同格式的顶栏底栏不同」在这里是一张可单测的表，不是散落在 Compose 里的条件分支；
 * Shell 只负责把 [DocumentViewerAction] 映射成图标并把点击路由回去，不自己判断该不该显示。
 * 本文件不依赖 Compose，保持可在 JVM 单测中直接求值。
 */
internal enum class DocumentViewerAction {
    SAVE_COPY, OPENED_DOCUMENTS, SHARE, FILE_DRAWER,
    MODE_EDIT, MODE_READ, AI, FIND, TOOLS,
    OUTLINE, NARRATE, PAGE_LAYOUT, SETTINGS,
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

/** 底部五格之上的一条；内容随格式与状态变化，与五格同组显隐。 */
internal enum class DocumentViewerContextRow { NONE, CHAPTER, EDIT_TOOLS, NARRATION }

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
)

internal fun documentViewerTopActions(capabilities: DocumentViewerCapabilities, openedCount: Int): List<DocumentViewerBarItem> {
    require(openedCount >= 0) { "已打开文档数不能为负" }
    val busy = capabilities.busy || capabilities.operating
    return listOf(
        barItem(DocumentViewerAction.SAVE_COPY, "保存副本",
            blocked = capabilities.saveBlocked ?: "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.OPENED_DOCUMENTS, "已打开 $openedCount 份文档"),
        barItem(DocumentViewerAction.SHARE, "分享副本", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.FILE_DRAWER, "文件操作"),
    )
}

/**
 * 底部五格。前两格在非阅读态恒为模式开关；阅读态整排换成目录/朗读/AI/页面/设置，
 * 因为此时用户要的是读书控件而不是模式控件。格数固定为 5，避免格式之间图标位置跳动。
 */
internal fun documentViewerBottomItems(capabilities: DocumentViewerCapabilities, mode: DocumentViewerMode): List<DocumentViewerBarItem> {
    val kind = capabilities.kind
    val busy = capabilities.busy || capabilities.operating
    if (mode == DocumentViewerMode.READ) return listOf(
        barItem(DocumentViewerAction.OUTLINE, "目录与书签"),
        barItem(DocumentViewerAction.NARRATE, if (capabilities.narrating) "停止朗读" else "朗读",
            selected = capabilities.narrating),
        barItem(DocumentViewerAction.AI, "AI 助手", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.PAGE_LAYOUT, "页面"),
        barItem(DocumentViewerAction.SETTINGS, "设置"),
    )
    val editBlock = documentViewerBlock(kind, DocumentViewerMode.EDIT, capabilities.editable)
    val readBlock = documentViewerBlock(kind, DocumentViewerMode.READ, capabilities.editable)
    return listOf(
        barItem(DocumentViewerAction.MODE_EDIT, "编辑模式", selected = mode == DocumentViewerMode.EDIT,
            blocked = editBlock?.reason ?: "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.MODE_READ, "阅读模式", blocked = readBlock?.reason),
        barItem(DocumentViewerAction.AI, "AI 助手", blocked = "当前文档正在操作".takeIf { busy }),
        barItem(DocumentViewerAction.FIND, if (mode == DocumentViewerMode.EDIT) "查找替换" else "查找",
            blocked = documentViewerFindBlock(kind)),
        barItem(DocumentViewerAction.TOOLS, "工具"),
    )
}

/** 办公画布的查找要经 UNO 通道，本轮没有实现；PDF 只有页面渲染没有可搜索文本层。 */
internal fun documentViewerFindBlock(kind: DocumentKind): String? = when {
    kind.office -> "办公文档查找尚未接入"
    kind == DocumentKind.PDF -> "PDF 暂不支持文字查找"
    else -> null
}

internal fun documentViewerContextRow(kind: DocumentKind, mode: DocumentViewerMode, narrating: Boolean): DocumentViewerContextRow = when {
    narrating && mode == DocumentViewerMode.READ -> DocumentViewerContextRow.NARRATION
    mode == DocumentViewerMode.READ -> DocumentViewerContextRow.CHAPTER
    mode == DocumentViewerMode.EDIT -> DocumentViewerContextRow.EDIT_TOOLS
    // PDF 与办公三格式的缩放、页与工作表导航当前仍由各自画布绘制（DocumentPdfReader、
    // DocumentOfficeCanvas）。在把那几排控件迁到情境行之前，这里再给一排会让同样的控件出现两次。
    else -> DocumentViewerContextRow.NONE
}

/** 工作表切换是顶栏下一行，不是情境行；它属于文档身份而不是当前阅读位置。 */
internal fun documentViewerHasSheetTabs(kind: DocumentKind): Boolean = kind == DocumentKind.XLSX

private fun barItem(action: DocumentViewerAction, label: String, selected: Boolean = false, blocked: String? = null) =
    DocumentViewerBarItem(action, label, selected = selected && blocked == null,
        enabled = blocked == null, blockedReason = blocked)
