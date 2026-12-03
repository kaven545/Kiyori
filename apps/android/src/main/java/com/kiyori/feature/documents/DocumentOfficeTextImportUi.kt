package com.kiyori.feature.documents

import android.content.ClipData
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.launch

@Composable
internal fun DocumentOfficeTextImportUi(workspace: DocumentWorkspace) {
    if (workspace.officeTextImportBusy) KiyoriAlertDialog(onDismissRequest = workspace::cancelOfficeTextScan,
        title = { Text("正在识别图片文字") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("使用应用已有的本地识别模型；结果将先供审阅，原图和正文尚未改变。")
            }
        }, confirmButton = { TextButton(onClick = workspace::cancelOfficeTextScan) { Text("取消识别") } })
    val draft = workspace.officeTextDraft ?: return
    val text = draft.text
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val submitting = workspace.officeTextDraftSubmitting
    KiyoriAlertDialog(onDismissRequest = workspace::discardOfficeTextDraft, title = { Text("${draft.ticket.label} · 审阅结果") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("请检查识别错误，确认后一次性插入原生光标位置。" + if (draft.ticket.label.startsWith("语音")) "语音由所选系统语音服务处理；记事仅保留转写文字。" else "原始图片不变，识别结果不会自动发送给 AI。")
            KiyoriOutlinedTextField(value = text, onValueChange = workspace::updateOfficeTextDraft,
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 280.dp), enabled = !submitting,
                label = { Text("识别文字") })
            Text("${text.length} 字符 · 单次插入最多 16384 字符，超出时可先复制或精简", style = MaterialTheme.typography.bodySmall,
                color = if (text.length > 16384) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            workspace.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(draft.ticket.label, text))) } }) { Text("复制结果") }
        }
    }, confirmButton = { TextButton(onClick = { workspace.insertOfficeTextDraft(text) }, enabled = !submitting && text.isNotBlank() && text.length <= 16384) { Text(if (submitting) "正在插入…" else "确认插入") } },
        dismissButton = { TextButton(onClick = workspace::discardOfficeTextDraft, enabled = !submitting) { Text("取消") } })
}
