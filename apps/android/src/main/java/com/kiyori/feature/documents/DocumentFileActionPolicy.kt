package com.kiyori.feature.documents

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
    SAVE_COPY("另存副本"), FIND("查找"), SHARE("分享"), INFO("文件信息"),
    OPEN_WITH("打开方式"), RENAME("重命名"), MOVE("移动"), COPY("复制"), PRINT("打印"),
    LOCATION("打开文件位置"), CLOSE("关闭当前文档")
}

private const val OPERATING = "当前文档正在操作"

/** 仅真实路径可定位；不得把外部授权 URI 换成工作台内部快照目录。 */
internal fun documentSourceParent(source: String): String? = source.takeIf {
    it.startsWith('/') && !it.contains("://")
}?.substringBeforeLast('/', "")?.ifEmpty { "/" }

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
    DocumentFileAction.LOCATION -> when {
        busy -> OPERATING
        source == DocumentSourceKind.DRAFT -> "草稿尚未保存，没有原文件目录"
        source == DocumentSourceKind.GRANTED_URI -> "外部授权未提供可打开的原文件目录"
        else -> null
    }
    DocumentFileAction.SAVE_COPY, DocumentFileAction.CLOSE -> OPERATING.takeIf { busy }
    DocumentFileAction.FIND -> documentViewerFindBlock(kind)
    DocumentFileAction.SHARE -> when {
        busy -> OPERATING
        source == DocumentSourceKind.GRANTED_URI -> "这份文档来自外部授权，没有可分享的本机路径"
        source == DocumentSourceKind.DRAFT -> "草稿尚未写入文件，请先另存副本"
        else -> null
    }
    DocumentFileAction.OPEN_WITH -> when {
        busy -> OPERATING
        source == DocumentSourceKind.DRAFT -> "草稿尚未写入文件，请先另存副本"
        source == DocumentSourceKind.GRANTED_URI -> "这份文档来自外部授权，无法直接通过本机路径转发"
        else -> null
    }
    DocumentFileAction.COPY -> when {
        busy -> OPERATING
        source == DocumentSourceKind.DRAFT -> "草稿尚未写入文件，请先另存副本"
        source == DocumentSourceKind.GRANTED_URI -> "这份文档来自外部授权，请使用「另存副本」保存"
        else -> null
    }
    DocumentFileAction.RENAME, DocumentFileAction.MOVE -> when {
        busy -> OPERATING
        source == DocumentSourceKind.DRAFT -> "草稿没有可改名或移动的原文件"
        source == DocumentSourceKind.GRANTED_URI -> "这份文档来自外部授权，系统未开放该操作"
        else -> null
    }
    DocumentFileAction.PRINT -> when {
        busy -> OPERATING
        kind == DocumentKind.EPUB -> "电子书暂不支持直接打印，请使用系统导出"
        else -> null
    }
}

/** 抽屉条目顺序固定：常用高频操作在前，文件管理次之，关闭置底。 */
internal val documentFileActionOrder: List<DocumentFileAction> = listOf(
    DocumentFileAction.SAVE_COPY, DocumentFileAction.FIND, DocumentFileAction.SHARE, DocumentFileAction.INFO,
    DocumentFileAction.OPEN_WITH, DocumentFileAction.RENAME, DocumentFileAction.MOVE, DocumentFileAction.COPY,
    DocumentFileAction.PRINT, DocumentFileAction.LOCATION, DocumentFileAction.CLOSE,
)
