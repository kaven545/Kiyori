package com.ai.assistance.operit.ui.features.documents

/**
 * 顶栏三横抽屉（文件级操作）的能力判定。
 *
 * 同一个条目在不同来源下能力不同：外部授权的 `content://` 记录没有可供系统分享或改名的本机路径，
 * 草稿根本还没有原文件。禁用项一律显示并说明**具体**原因，不弹一个注定失败的对话框，
 * 也不把「暂未实现」和「来源不支持」混成同一句话——两者的后续动作完全不同。
 */
internal enum class DocumentSourceKind(val label: String) {
    LOCAL_PATH("本机路径"), LINUX_PATH("Linux 路径"), GRANTED_URI("外部授权"), DRAFT("草稿")
}

internal enum class DocumentFileAction(val label: String) {
    SAVE_COPY("另存副本"), FIND("查找替换"), SHARE("分享"), INFO("文件信息"),
    OPEN_WITH("打开方式"), RENAME("重命名"), MOVE("移动"), COPY("复制"), PRINT("打印"),
    CLOSE("关闭当前文档")
}

private const val PENDING_FILE_DRAWER = "将随文件操作抽屉完整版开放"
private const val PENDING_PRINT = "打印将在导出 PDF 能力完成后开放"
private const val OPERATING = "当前文档正在操作"

internal fun documentSourceKind(source: String, environment: String?): DocumentSourceKind = when {
    source.startsWith("draft:") -> DocumentSourceKind.DRAFT
    environment != null -> DocumentSourceKind.LINUX_PATH
    source.startsWith("/") -> DocumentSourceKind.LOCAL_PATH
    else -> DocumentSourceKind.GRANTED_URI
}

/** 返回 null 表示可用；否则是展示给用户的具体原因。 */
internal fun documentFileActionBlock(action: DocumentFileAction, source: DocumentSourceKind,
    kind: DocumentKind, busy: Boolean): String? = when (action) {
    DocumentFileAction.INFO -> null
    DocumentFileAction.SAVE_COPY, DocumentFileAction.CLOSE -> OPERATING.takeIf { busy }
    DocumentFileAction.FIND -> documentViewerFindBlock(kind)
    DocumentFileAction.SHARE -> when {
        busy -> OPERATING
        source == DocumentSourceKind.GRANTED_URI -> "这份文档来自外部授权，没有可分享的本机路径"
        source == DocumentSourceKind.DRAFT -> "草稿尚未写入文件，请先另存副本"
        else -> null
    }
    DocumentFileAction.OPEN_WITH, DocumentFileAction.COPY ->
        if (source == DocumentSourceKind.DRAFT) "草稿尚未写入文件，请先另存副本" else PENDING_FILE_DRAWER
    DocumentFileAction.RENAME, DocumentFileAction.MOVE -> when (source) {
        DocumentSourceKind.DRAFT -> "草稿没有可改名或移动的原文件"
        DocumentSourceKind.GRANTED_URI -> "这份文档来自外部授权，系统未开放该操作"
        else -> PENDING_FILE_DRAWER
    }
    DocumentFileAction.PRINT -> PENDING_PRINT
}

/** 抽屉条目顺序固定：先是已具备的能力，再是按阶段开放的能力，最后是关闭。 */
internal val documentFileActionOrder: List<DocumentFileAction> = listOf(
    DocumentFileAction.SAVE_COPY, DocumentFileAction.FIND, DocumentFileAction.SHARE, DocumentFileAction.INFO,
    DocumentFileAction.OPEN_WITH, DocumentFileAction.RENAME, DocumentFileAction.MOVE, DocumentFileAction.COPY,
    DocumentFileAction.PRINT, DocumentFileAction.CLOSE,
)
