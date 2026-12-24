package com.kiyori.integration.ai.engines

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.CodexWorkspaceRoot
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EntryOrigin
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.RuntimeWorkspacePromptContract
import com.kiyori.capability.engines.SandboxArtifactRef
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.engine.ipc.SandboxBucketSummary
import com.kiyori.engine.ipc.SandboxFileEntry
import com.kiyori.engine.ipc.SandboxStorageContract
import com.kiyori.engine.ipc.SandboxStorageSnapshot
import com.kiyori.feature.files.components.FileManagerStorageEntry
import com.kiyori.feature.files.components.defaultFileManagerStorageEntries
import com.kiyori.feature.files.components.isDefaultWorkspace
import com.kiyori.feature.files.components.storageId
import com.kiyori.runtime.engines.acp.AcpHostTools
import com.kiyori.runtime.engines.codex.CodexToolHandler
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class RuntimeSandboxStorageAndWorkspaceContractTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun acpInstructionsIncludeBoundWorkspacePathsAndDeliveryRules() {
        val bindings = listOf(
            CodexWorkspaceRoot(
                displayPath = "/storage/emulated/0/Download/Kiyori/workspace",
                hostPath = "/storage/emulated/0/Download/Kiyori/workspace",
                terminalPath = "/storage/emulated/0/Download/Kiyori/workspace",
                environment = "android",
                isDefaultPolicy = true,
            ),
            CodexWorkspaceRoot(
                displayPath = "/workspace",
                hostPath = "/data/user/0/com.kiyori/files/rootfs/workspace",
                terminalPath = "/workspace",
                environment = "linux",
                isDefaultPolicy = true,
            ),
        )
        val plan = TurnPlan(
            chatId = "chat_1",
            bindingId = BindingId("bind_1"),
            revision = 1L,
            engine = EngineId.ANTIGRAVITY,
            runtime = RuntimeId.ACP_ANTIGRAVITY,
            funding = FundingRef.HostAccount(RuntimeId.ACP_ANTIGRAVITY, ConnectionId("reg_1"), 1L, "Antigravity"),
            modelId = "model-1",
            effortId = null,
            capabilityRevision = "rev",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = EntryOrigin.FOREGROUND_COMPOSER,
            enabledTools = setOf("files", "terminal"),
            allowedToolIds = setOf("kiyori_fs_list", "kiyori_fs_write", "kiyori_terminal_exec"),
            workspaceBindings = bindings,
        )
        val noopHandler = CodexToolHandler { _, _, _, _ -> JSONObject().put("success", true) }
        val hostTools = AcpHostTools(plan, noopHandler)
        val instructions = hostTools.instructions()

        assertTrue(instructions.contains("/storage/emulated/0/Download/Kiyori/workspace"))
        assertTrue(instructions.contains("/workspace"))
        assertTrue(instructions.contains("kiyori_fs_write"))
        assertTrue(instructions.contains("empty-workspace"))

        val codexPrompt = RuntimeWorkspacePromptContract.buildCodexWorkspaceGuidance(bindings)
        assertTrue(codexPrompt.contains("user-visible delivery"))
        assertTrue(codexPrompt.contains("POSIX build/dev"))
    }

    @Test
    fun streamSandboxInputExportsAtomicallyWithoutOverwritingAndValidatesNames() {
        val exportDir = temp.newFolder("sandbox-imports")
        val content1 = "first report content".toByteArray(Charsets.UTF_8)
        val content2 = "second report content".toByteArray(Charsets.UTF_8)

        val r1 = RuntimeSandboxStorageRepository.streamSandboxInputToWorkspace(
            engineId = EngineId.ANTIGRAVITY,
            input = ByteArrayInputStream(content1),
            exportDir = exportDir,
            preferredFileName = "测试:报告/v1.md",
        )
        val r2 = RuntimeSandboxStorageRepository.streamSandboxInputToWorkspace(
            engineId = EngineId.ANTIGRAVITY,
            input = ByteArrayInputStream(content2),
            exportDir = exportDir,
            preferredFileName = "测试:报告/v1.md",
        )

        assertEquals("测试_报告_v1.md", r1.displayName)
        assertEquals("测试_报告_v1 (1).md", r2.displayName)
        assertEquals(content1.size.toLong(), r1.sizeBytes)
        assertEquals(content2.size.toLong(), r2.sizeBytes)
        assertNotEquals(r1.sha256, r2.sha256)
        assertEquals("first report content", File(r1.savedPath).readText(Charsets.UTF_8))
        assertEquals("second report content", File(r2.savedPath).readText(Charsets.UTF_8))
    }

    @Test
    fun drawerWorkspacesGroupPreservesBuiltinIdsAndSeparatesCustomRuntimeWorkspace() {
        val defaults = defaultFileManagerStorageEntries(
            workspacePath = "/storage/emulated/0/Download/Kiyori/workspace",
            externalStoragePath = "/storage/emulated/0",
        )
        val androidWs = defaults.single { it.title == "Android 工作区" }
        val linuxWs = defaults.single { it.title == "Linux 工作区" }

        assertEquals("工作区", androidWs.category)
        assertEquals("工作区", linuxWs.category)
        assertEquals("default-workspace", androidWs.storageId)
        assertEquals("linux-workspace", linuxWs.storageId)
        assertTrue(androidWs.isDefaultWorkspace)
        assertTrue(linuxWs.isDefaultWorkspace)

        val customCodex = FileManagerStorageEntry(
            title = "Codex 自定义工作区",
            path = "/storage/emulated/0/Projects/my-app",
            environment = "android",
            subtitle = "/storage/emulated/0/Projects/my-app",
            category = "工作区",
            isRuntimeCustomWorkspace = true,
        )
        assertFalse(customCodex.isDefaultWorkspace)
        assertNotEquals("default-workspace", customCodex.storageId)
        assertTrue(customCodex.storageId.startsWith("runtime-workspace:"))
    }

    @Test
    fun sandboxContractRoundTripAndPathValidation() {
        assertTrue(SandboxStorageContract.isSafeRelativePath("sess_1/output/report.html"))
        assertFalse(SandboxStorageContract.isSafeRelativePath("../oauth_creds.json"))
        assertFalse(SandboxStorageContract.isSafeRelativePath("/etc/passwd"))
        assertFalse(SandboxStorageContract.isSafeRelativePath("a\\b.txt"))
        assertFalse(SandboxStorageContract.isSafeRelativePath("sess_1/../other"))

        val snapshot = SandboxStorageSnapshot(
            runtimeId = "acp:antigravity",
            totalBytes = 2048L,
            totalFiles = 2,
            cleanableBytes = 1024L,
            activeSessionProtected = true,
            truncatedFiles = false,
            buckets = listOf(
                SandboxBucketSummary(
                    bucketId = SandboxStorageContract.BUCKET_AGY_SESSIONS,
                    label = "会话沙箱工作区",
                    description = "desc",
                    bytes = 1024L,
                    fileCount = 1,
                    cleanable = true,
                    inUse = false,
                ),
            ),
            files = listOf(
                SandboxFileEntry(
                    bucketId = SandboxStorageContract.BUCKET_AGY_SESSIONS,
                    relativePath = "abc123/report.html",
                    displayName = "report.html",
                    sizeBytes = 1024L,
                    lastModifiedMs = 1_750_000_000_000L,
                    inUse = false,
                ),
            ),
            inspectedAtMillis = 1_750_000_000_000L,
        )
        val encoded = SandboxStorageContract.encodeSnapshot(snapshot)
        val decoded = SandboxStorageContract.decodeSnapshot(encoded)
        assertNotNull(decoded)
        assertEquals(snapshot, decoded)

        val ref = SandboxArtifactRef(
            engineId = EngineId.ANTIGRAVITY,
            bucketId = SandboxStorageContract.BUCKET_AGY_BRAIN,
            relativePath = "sess_1/chart.png",
        )
        assertEquals("brain_artifacts", ref.bucketId)
    }
}
