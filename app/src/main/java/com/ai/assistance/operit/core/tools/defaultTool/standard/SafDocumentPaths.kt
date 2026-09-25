package com.ai.assistance.operit.core.tools.defaultTool.standard

import android.net.Uri
import android.provider.DocumentsContract

/** 树授权 URI、树内文档 URI 与宿主合成 /name 的路径是三种不同身份。 */
internal object SafDocumentPaths {
    private val parentDocumentPattern = Regex("content://[^/]+/(?:tree/[^/]+(?:/document/[^/]+)?|document/[^/]+)", RegexOption.IGNORE_CASE)
    fun syntheticChild(path: String): Pair<String, String>? {
        val index = path.lastIndexOf('/')
        if (index <= 0 || index >= path.lastIndex) return null
        val parent = path.substring(0, index)
        val name = path.substring(index + 1)
        if (parent.endsWith("/document") || parent.endsWith("/tree")) return null
        return if (parentDocumentPattern.matches(parent) && name.isNotBlank()) parent to name else null
    }

    fun treeDocument(uri: Uri): Uri? {
        val authority = uri.authority ?: return null
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, treeId)
        val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: treeId
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
    }
}
