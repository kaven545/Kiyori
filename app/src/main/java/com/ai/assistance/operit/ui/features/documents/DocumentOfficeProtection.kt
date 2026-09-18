package com.ai.assistance.operit.ui.features.documents

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

@Composable
internal fun officeProtectionState(workspace: DocumentWorkspace): DocumentOfficeProtection {
    val engine = workspace.officeEngine ?: return DocumentOfficeProtection()
    val state by engine.state.collectAsState()
    return workspace.officeProtection(state)
}

/** 引擎事实的只读投影；私有密封修订不是用户位置的保存承诺。 */
internal data class DocumentOfficeProtection(
    val changed: Boolean = false,
    val uncertain: Boolean = false,
    val operating: Boolean = false,
    val label: String = "原版布局 · 只读预览",
) {
    val requiresConfirmation get() = changed || uncertain
}

internal fun documentOfficeProtection(identity: String, state: DocumentOfficeEngineState?, deliveryUnknown: Boolean): DocumentOfficeProtection {
    if (state?.source?.identity != identity) return DocumentOfficeProtection()
    val changed = state.contentRevision > (state.lastDeliveredRevision ?: 0L)
    val uncertain = deliveryUnknown || state.editOutcomeUnknown || state.saveResult?.status == DocumentOfficeSaveStatus.UNKNOWN
    val operating = state.pendingEditCount > 0 || state.status in setOf(DocumentOfficeEngineStatus.LOADING,
        DocumentOfficeEngineStatus.SAVING, DocumentOfficeEngineStatus.CLOSING)
    return DocumentOfficeProtection(changed, uncertain, operating, when {
        uncertain -> "操作结果待确认 · 请保留当前文档"
        operating -> "正在处理文档"
        changed && state.lastSealedRevision == state.contentRevision -> "已保留私有副本 · 尚未导出当前修改"
        changed -> "有未导出的修改"
        state.lastDeliveredRevision == state.contentRevision -> "当前修订已导出副本 · 原文件未改写"
        else -> "原版布局 · 只读预览"
    })
}
