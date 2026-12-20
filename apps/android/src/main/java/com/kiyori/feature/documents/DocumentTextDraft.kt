package com.kiyori.feature.documents

import android.util.AtomicFile
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import org.json.JSONObject
import org.json.JSONTokener

internal data class DocumentTextDraft(val metadata: JSONObject, val text: String, val saved: String)

/** AtomicFile 的旧版备份由 openRead 自己恢复。孤立的 .new 是未完成写入，不能视作已提交版本。 */
internal fun hasDocumentRecord(file: File): Boolean =
    file.isFile || File(file.parentFile, "${file.name}.bak").isFile

internal fun removeDocumentDraft(root: File) {
    val file = File(root, "draft.json")
    AtomicFile(file).delete()
    check(listOf(file, File(root, "draft.json.bak"), File(root, "draft.json.new")).none { it.exists() }) {
        "无法清除私有草稿"
    }
}

/** 在工作区 storageLock 内使用。finishWrite 可能只记录平台错误，不能仅依赖没有异常。 */
internal fun persistDocumentDraft(root: File, current: WorkspaceDocument, checkActive: () -> Unit) {
    checkActive()
    if (!current.needsRecovery) {
        removeDocumentDraft(root)
        return
    }
    val metadata = JSONObject()
        .put("name", current.name)
        .put("source", current.source)
        .put("environment", current.environment.orEmpty())
        .put("kind", current.kind.name)
        .put("saveUnknown", current.saveUnknown)
        .put("archivePreview", current.archivePreview)
        .put("commitId", UUID.randomUUID().toString())
    val file = AtomicFile(File(root, "draft.json"))
    val stream = file.startWrite()
    val receipt = try {
        val written = writeDocumentTextDraft(stream, DocumentTextDraft(metadata, current.text, current.savedText), checkActive)
        checkActive()
        file.finishWrite(stream)
        written
    } catch (failure: Exception) {
        file.failWrite(stream)
        throw failure
    }
    file.openRead().use { receipt.verify(it, file.baseFile.length()) }
}

internal fun writeDocumentTextDraft(
    output: OutputStream,
    draft: DocumentTextDraft,
    checkActive: () -> Unit = {},
): DocumentDraftCodec.Receipt =
    DocumentDraftCodec.write(
        output, draft.metadata.toString(), draft.text, draft.saved, DOCUMENT_EDIT_LIMIT, Runnable { checkActive() },
    )

internal fun readDocumentJson(raw: String): JSONObject {
    val tokens = JSONTokener(raw)
    val json = tokens.nextValue()
    require(json is JSONObject && tokens.nextClean() == '\u0000' && '\u0000' !in raw) { "文档记录格式无效" }
    return json
}

internal fun readDocumentTextDraft(input: InputStream, checkActive: () -> Unit = {}): DocumentTextDraft {
    val record = DocumentDraftCodec.read(input, DOCUMENT_EDIT_LIMIT, Runnable { checkActive() })
    val json = readDocumentJson(record.metadata)
    if (!record.legacy()) return DocumentTextDraft(json, record.text, record.saved)
    // Android JSONObject.getString 会将非字符串值转为显示文本，不能拿它恢复损坏的正文。
    val text = json.get("text")
    val saved = json.get("savedText")
    require(text is String && saved is String) { "旧版草稿缺少正文" }
    validateEditableText(text)
    validateEditableText(saved)
    return DocumentTextDraft(json, text, saved)
}

internal fun DocumentTextDraft.requireIdentity(): Pair<String, String> {
    val name = metadata.get("name")
    val source = metadata.get("source")
    require(name is String && name.isNotBlank() && source is String && source.isNotBlank()) { "草稿缺少来源" }
    for (key in listOf("saveUnknown", "archivePreview")) {
        require(!metadata.has(key) || metadata.get(key) is Boolean) { "草稿状态无效" }
    }
    require(!metadata.has("environment") || metadata.isNull("environment") || metadata.get("environment") is String)
    return name to source
}
