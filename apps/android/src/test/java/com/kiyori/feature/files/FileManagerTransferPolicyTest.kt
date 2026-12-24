package com.kiyori.feature.files

import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerCopyRequest
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.fileManagerLocationLabel
import com.kiyori.feature.files.models.fileManagerTransferError
import org.junit.Assert.*
import org.junit.Test

class FileManagerTransferPolicyTest {
    private fun request(target: String, environment: String? = null, move: Boolean = false) =
        FileManagerCopyRequest(listOf(FileItem("folder", true)), FileManagerLocation("/storage", null), FileManagerLocation(target, environment), move)

    @Test fun `copy within source directory can ask for another name but same directory move is rejected`() {
        assertNull(fileManagerTransferError(request("/storage/./")))
        assertNotNull(fileManagerTransferError(request("/storage/./", move = true)))
    }
    @Test fun `descendants are rejected using path boundaries and normalized dot segments`() {
        assertNotNull(fileManagerTransferError(request("/storage/folder")))
        assertNotNull(fileManagerTransferError(request("/storage/other/../folder/child")))
        assertNull(fileManagerTransferError(request("/storage/folder-other")))
        assertNull(fileManagerTransferError(request("/storage/another")))
    }
    @Test fun `linux and android names do not imply same location`() {
        assertNull(fileManagerTransferError(request("/storage", "linux", move = true)))
        assertNull(fileManagerTransferError(request("/storage/folder/child", "linux")))
        assertEquals("Linux · /storage", fileManagerLocationLabel(FileManagerLocation("/storage", "linux")))
    }
    @Test fun `browse only environments never become transfer targets`() {
        listOf("recycle", "network:id", "repo:uri").forEach {
            assertNotNull(fileManagerTransferError(request("/storage", it)))
        }
        assertNull(fileManagerTransferError(request("/storage", "android")))
        assertNull(fileManagerTransferError(request("/sandbox_work/managed/p1", "sandbox:codex")))
        assertNull(fileManagerTransferError(request("/session_workspaces/s1", "sandbox:antigravity")))
        assertEquals("Codex · /sandbox_work", fileManagerLocationLabel(FileManagerLocation("/sandbox_work", "sandbox:codex")))
        assertEquals("Antigravity · /brain_artifacts", fileManagerLocationLabel(FileManagerLocation("/brain_artifacts", "sandbox:antigravity")))
        assertEquals("回收站 · /回收站", fileManagerLocationLabel(FileManagerLocation("/回收站", "recycle")))
    }
}
