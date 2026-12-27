package com.ai.assistance.operit.provider

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.kiyori.platform.util.AppLogger
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/**
 * Workspace目录的DocumentsProvider
 * 
 * 通过Storage Access Framework暴露内部存储的workspace目录
 * 路径: /data/data/com.kiyori/files/workspace
 */
class WorkspaceDocumentsProvider : DocumentsProvider() {
    
    companion object {
        private const val TAG = "WorkspaceDocumentsProvider"
        
        // Authority在AndroidManifest.xml中使用${applicationId}.documents.workspace声明
        
        // Root ID
        private const val ROOT_ID = "workspace_root"
        private const val ROOT_DOCUMENT_ID = "/"
        
        // 默认文档列
        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_MIME_TYPES,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_ICON,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_SUMMARY,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_AVAILABLE_BYTES
        )
        
        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS,
            DocumentsContract.Document.COLUMN_SIZE
        )
    }
    
    private val workspaceRootLock = Any()

    // 即使没有 SAF 请求，Android 也会在 Application.onCreate 之前安装提供方。
    override fun onCreate(): Boolean = context != null

    // 持久授权可以绕过 queryRoots。每次请求都重新检查根，枚举目录时复用本次检查结果。
    private fun requireWorkspaceRoot(): File = synchronized(workspaceRootLock) {
        val files = context?.filesDir ?: throw FileNotFoundException("Workspace storage unavailable")
        val root = File(files, "workspace")
        val path = root.toPath()
        if (Files.isDirectory(path, NOFOLLOW_LINKS)) return@synchronized root
        // 其他调用方也可能同时创建。以最终的目录类型为准，不跟随根链接。
        if (Files.notExists(path, NOFOLLOW_LINKS)) root.mkdir()
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)) {
            throw FileNotFoundException("Workspace root is not an accessible directory")
        }
        root
    }
    
    override fun queryRoots(projection: Array<out String>?): Cursor {
        val workspaceRoot = requireWorkspaceRoot()
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        
        val row = result.newRow()
        row.add(DocumentsContract.Root.COLUMN_ROOT_ID, ROOT_ID)
        row.add(DocumentsContract.Root.COLUMN_MIME_TYPES, "*/*")
        row.add(
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.FLAG_SUPPORTS_CREATE or
            DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD
        )
        row.add(DocumentsContract.Root.COLUMN_ICON, android.R.drawable.ic_menu_view)
        row.add(DocumentsContract.Root.COLUMN_TITLE, "Kiyori Workspace")
        row.add(DocumentsContract.Root.COLUMN_SUMMARY, "Access workspace files")
        row.add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, ROOT_DOCUMENT_ID)
        row.add(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES, workspaceRoot.freeSpace)
        
        return result
    }
    
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val workspaceRoot = requireWorkspaceRoot()
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        includeFile(result, getFileForDocId(documentId, workspaceRoot), workspaceRoot)
        return result
    }
    
    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val workspaceRoot = requireWorkspaceRoot()
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val parent = getFileForDocId(parentDocumentId, workspaceRoot)
        
        if (!parent.isDirectory) {
            AppLogger.w(TAG, "queryChildDocuments called on non-directory: $parentDocumentId")
            return result
        }
        
        val files = parent.listFiles() ?: emptyArray()
        for (file in files) {
            includeFile(result, file, workspaceRoot)
        }
        
        return result
    }
    
    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        val file = getFileForDocId(documentId, requireWorkspaceRoot())
        
        val accessMode = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, accessMode)
    }
    
    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String
    ): String? {
        val workspaceRoot = requireWorkspaceRoot()
        val parent = getFileForDocId(parentDocumentId, workspaceRoot)
        
        if (!parent.isDirectory) {
            throw IllegalArgumentException("Parent is not a directory")
        }
        
        val file = newChild(parent, displayName, workspaceRoot)
        
        try {
            if (DocumentsContract.Document.MIME_TYPE_DIR == mimeType) {
                if (!file.mkdir()) {
                    throw IllegalStateException("Failed to create directory")
                }
            } else {
                if (!file.createNewFile()) {
                    throw IllegalStateException("Failed to create file")
                }
            }
            
            return getDocIdForFile(file, workspaceRoot)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to create document", e)
            throw e
        }
    }
    
    override fun deleteDocument(documentId: String) {
        val workspaceRoot = requireWorkspaceRoot()
        val file = getFileForDocId(documentId, workspaceRoot)
        require(file != workspaceRoot) { "Cannot delete the workspace root" }
        
        if (!file.delete()) {
            throw IllegalStateException("Failed to delete file")
        }
    }
    
    override fun renameDocument(documentId: String, displayName: String): String? = synchronized(workspaceRootLock) {
        val workspaceRoot = requireWorkspaceRoot()
        val sourceFile = getFileForDocId(documentId, workspaceRoot)
        require(sourceFile != workspaceRoot) { "Cannot rename the workspace root" }
        if (sourceFile.name == displayName) return@synchronized getDocIdForFile(sourceFile, workspaceRoot)
        val destFile = newChild(requireNotNull(sourceFile.parentFile), displayName, workspaceRoot)
        Files.move(sourceFile.toPath(), destFile.toPath())
        getDocIdForFile(destFile, workspaceRoot)
    }
    
    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val workspaceRoot = requireWorkspaceRoot()
        val parent = getFileForDocId(parentDocumentId, workspaceRoot)
        val child = getFileForDocId(documentId, workspaceRoot)
        
        return try {
            val ancestor = parent.canonicalFile.toPath()
            val descendant = child.canonicalFile.toPath()
            descendant != ancestor && descendant.startsWith(ancestor)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error checking child document", e)
            false
        }
    }
    
    /**
     * 将文件信息添加到cursor
     */
    private fun includeFile(result: MatrixCursor, file: File, workspaceRoot: File) {
        val docId = getDocIdForFile(file, workspaceRoot)
        
        var flags = 0
        if (file.isDirectory) {
            // 目录支持创建子文件
            if (file.canWrite()) {
                flags = flags or DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
            }
        } else if (file.canWrite()) {
            // 文件支持写入和删除
            flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_WRITE
            flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_DELETE
        }
        
        // 支持重命名
        if (file != workspaceRoot && file.parentFile?.canWrite() == true) {
            flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_RENAME
        }
        
        val displayName = file.name
        val mimeType = if (file.isDirectory) {
            DocumentsContract.Document.MIME_TYPE_DIR
        } else {
            getMimeType(file)
        }
        
        val row = result.newRow()
        row.add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, docId)
        row.add(DocumentsContract.Document.COLUMN_MIME_TYPE, mimeType)
        row.add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, displayName)
        row.add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, file.lastModified())
        row.add(DocumentsContract.Document.COLUMN_FLAGS, flags)
        row.add(DocumentsContract.Document.COLUMN_SIZE, file.length())
    }
    
    /**
     * 根据文件获取Document ID
     * 使用相对于workspace根目录的路径作为ID
     */
    private fun getDocIdForFile(file: File, workspaceRoot: File): String {
        val path = file.absolutePath
        val rootPath = workspaceRoot.absolutePath
        
        return if (path == rootPath) {
            ROOT_DOCUMENT_ID
        } else if (path.startsWith(rootPath + File.separator)) {
            checkChild(file, workspaceRoot)
            path.substring(rootPath.length)
        } else {
            throw FileNotFoundException("Document is not in this workspace")
        }
    }

    // 文档 ID 保留原相对路径。检查实际目标时使用完整路径分量，允许工作区内的正常链接。
    private fun checkChild(file: File, workspaceRoot: File) {
        val root = workspaceRoot.canonicalFile.toPath()
        val target = file.canonicalFile.toPath()
        if (target == root || !target.startsWith(root)) {
            throw FileNotFoundException("Document is not in this workspace")
        }
    }

    private fun newChild(parent: File, displayName: String, workspaceRoot: File): File {
        require(displayName.isNotEmpty() && displayName != "." && displayName != ".." &&
            '/' !in displayName && '\u0000' !in displayName) { "Expected a single document name" }
        val file = File(parent, displayName)
        checkChild(file, workspaceRoot)
        check(Files.notExists(file.toPath(), NOFOLLOW_LINKS)) { "Document name unavailable" }
        return file
    }
    
    /**
     * 根据Document ID获取文件
     */
    private fun getFileForDocId(documentId: String, workspaceRoot: File): File {
        val file = if (documentId == ROOT_DOCUMENT_ID) {
            workspaceRoot
        } else {
            // 移除开头的/，拼接到workspace根目录
            val relativePath = documentId.trimStart('/')
            if (relativePath.split('/').any { it.isEmpty() || it == "." || it == ".." }) {
                throw FileNotFoundException("Invalid workspace document ID")
            }
            File(workspaceRoot, relativePath).also { checkChild(it, workspaceRoot) }
        }
        
        if (!file.exists()) {
            throw FileNotFoundException("Workspace document not found")
        }
        
        return file
    }
    
    /**
     * 获取文件的MIME类型
     */
    private fun getMimeType(file: File): String {
        val extension = file.extension.lowercase()
        
        return when {
            extension.isEmpty() -> "application/octet-stream"
            else -> {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                    ?: "application/octet-stream"
            }
        }
    }
}
