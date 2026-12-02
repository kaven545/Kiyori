package com.kiyori.feature.documents

/**
 * 查看页的三种呈现状态。这里只描述「能不能进入」，不持有正文、修订或引擎状态。
 *
 * 阅读态的五格里没有模式开关（位置让给了目录/朗读/页面/设置），因此退出阅读依赖
 * 返回键分级与阅读版式抽屉首项；[documentViewerBack] 是这条规则的唯一出处。
 */
internal enum class DocumentViewerMode { PREVIEW, READ, EDIT }

/** 置灰原因是固定集合。散落的自由文案会让同一条限制在不同格式下解释不一致。 */
internal enum class DocumentViewerBlock(val reason: String) {
    NO_READING_LAYOUT("此格式没有阅读版式"),
    NOT_EDITABLE_HERE("此格式暂不支持在工作台内编辑"),
    OFFICE_EDIT_PENDING("表格与演示原位编辑尚未实现，可用「办公处理与转换」"),
    TOO_LARGE_TO_EDIT("正文超过 1 MiB，可继续阅读但不能编辑"),
}

/**
 * 判断某状态是否可进入；返回 null 表示可进入。
 *
 * @param editable 取 [WorkspaceDocument.editable]，即格式可编辑且正文未超过编辑上限。
 *   格式本身可编辑但正文过大时必须报「过大」而不是「不支持」，否则用户会以为换个文件也没用。
 */
internal fun documentViewerBlock(kind: DocumentKind, mode: DocumentViewerMode, editable: Boolean): DocumentViewerBlock? =
    when (mode) {
        DocumentViewerMode.PREVIEW -> null
        DocumentViewerMode.READ -> if (kind.readable) null else DocumentViewerBlock.NO_READING_LAYOUT
        DocumentViewerMode.EDIT -> when {
            kind == DocumentKind.DOCX -> null
            kind.office -> DocumentViewerBlock.OFFICE_EDIT_PENDING
            !kind.editable -> DocumentViewerBlock.NOT_EDITABLE_HERE
            !editable -> DocumentViewerBlock.TOO_LARGE_TO_EDIT
            else -> null
        }
    }

/**
 * 阅读/专注态覆盖：文本/代码/Markdown/EPUB 连续阅读、DOCX 适应手机重排阅读、
 * PPTX 幻灯片放映模式以及 XLSX 表格移动数据视图。PDF 保留原页面视图。
 */
internal val DocumentKind.readable: Boolean get() = editable || this == DocumentKind.EPUB || office

internal fun documentViewerModes(kind: DocumentKind, editable: Boolean): Set<DocumentViewerMode> =
    DocumentViewerMode.entries.filterTo(LinkedHashSet()) { documentViewerBlock(kind, it, editable) == null }

/**
 * 解析实际生效的状态。文档换成另一份、正文变得过大或格式不同都可能让已选状态失效，
 * 此时必须落回预览，而不是让 UI 停在一个画不出内容的状态上。
 */
internal fun documentViewerModeFor(kind: DocumentKind, editable: Boolean, requested: DocumentViewerMode): DocumentViewerMode =
    if (documentViewerBlock(kind, requested, editable) == null) requested else DocumentViewerMode.PREVIEW

/**
 * 返回键分级：阅读/编辑先回预览，其余状态交还给调用方（关抽屉、关查找、回工作台）。
 * 返回 null 表示本层不处理。
 */
internal fun documentViewerBack(mode: DocumentViewerMode): DocumentViewerMode? =
    if (mode != DocumentViewerMode.PREVIEW) DocumentViewerMode.PREVIEW else null
