package com.kiyori.app.ai.shell

import com.ai.assistance.operit.data.preferences.FileManagerHomeLayout
import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.kiyori.app.shell.KiyoriShellState
import com.kiyori.design.theme.KiyoriSemanticTone
import org.junit.Assert.*
import org.junit.Test

class KiyoriFileStorageTest {
    @Test
    fun `recycle bin keeps danger red identity`() {
        assertEquals(
            KiyoriSemanticTone.RED,
            kiyoriFileStorageTone(KiyoriFileStorageKind.RECYCLE_BIN),
        )
    }

    @Test fun `compact capacity label uses actual decimal GB and never invents capacity when unavailable`() {
        assertEquals("可用 74.44 GB/共492 GB", KiyoriDeviceStorageCapacity(492_000_000_000L, 74_440_000_000L).compactLabel())
        assertEquals("可用 0 GB/共1 GB", KiyoriDeviceStorageCapacity(1_000_000_000L, 0).compactLabel())
        assertEquals("容量暂不可用", KiyoriDeviceStorageCapacityState(loading = false).compactLabel())
        assertEquals("读取中…", KiyoriDeviceStorageCapacityState().compactLabel())
    }

    private val rows = kiyoriFileStorageRowItems("/storage/emulated/0", "/custom/workspace", "/projects")
    private val linux = rows.single { it.kind == KiyoriFileStorageKind.LINUX }
    private val workspace = rows.single { it.kind == KiyoriFileStorageKind.ANDROID_WORKSPACE }

    @Test fun `old removal cannot delete either fixed workspace but explicit visibility still applies`() {
        for (entry in rows.filter { it.isWorkspace }) {
            val removed = FileManagerSettings(drawerRemoved = setOf(entry.storageId))
            assertTrue(kiyoriFileStorageRowVisible(entry, removed))
            assertFalse(kiyoriFileStorageRowVisible(entry, removed.copy(drawerHidden = setOf(entry.storageId))))
        }
    }

    @Test
    fun `all five targets carry the exact path and environment including both workspaces`() {
        assertEquals(listOf("/storage/emulated/0", "/", "/custom/workspace", "/projects", "/回收站"), rows.map { it.path })
        assertEquals(listOf(null, "linux", null, "linux", "recycle"), rows.map { it.environment })
        assertEquals("default-workspace", workspace.storageId)
        assertEquals("linux-workspace", rows.single { it.kind == KiyoriFileStorageKind.LINUX_WORKSPACE }.storageId)
    }

    @Test
    fun `explicit storage targets replace a retained Linux request without closing the shared session`() {
        val retained = KiyoriShellState().openFileManager("/previous", "linux").minimizeFileManager()
        rows.forEach { row ->
            val opened = retained.openFileManager(row.path, row.environment)
            assertEquals(row.path, opened.fileManagerPendingPath)
            assertEquals(row.environment, opened.fileManagerPendingEnvironment)
            assertTrue(opened.fileManagerSessionOpen)
            assertFalse(opened.fileManagerMinimized)
        }
    }

    @Test
    fun `removed locations and hidden workspace group project the actual visible state`() {
        val settings = FileManagerSettings(drawerRemoved = setOf(linux.storageId), showWorkspaces = false)
        assertEquals(rows.filter { it.fixed }, kiyoriVisibleFileStorageRowItems(rows, settings))
        assertFalse(kiyoriFileStorageRowVisible(linux, settings))
        assertFalse(kiyoriFileStorageRowVisible(workspace, settings))
    }

    @Test fun `home storage migration preserves old visibility and does not mutate sidebar or paths`() {
        val old = FileManagerSettings(drawerRemoved = setOf(linux.storageId), showWorkspaces = false,
            defaultWorkspacePath = "/custom/workspace", drawerNames = mapOf(linux.storageId to "Linux 名称"))
        val migrated = old.withMigratedFileHomeStorage(rows)
        assertEquals(setOf("LINUX", "ANDROID_WORKSPACE", "LINUX_WORKSPACE"), migrated.homeLayouts.getValue("storage").hidden)
        assertEquals(old, migrated.copy(homeLayouts = emptyMap()))
        val customized = migrated.copy(homeLayouts = mapOf("storage" to
            com.ai.assistance.operit.data.preferences.FileManagerHomeLayout(listOf("RECYCLE_BIN"), setOf("INTERNAL"))))
        assertEquals(customized, customized.withMigratedFileHomeStorage(rows))
        assertEquals(customized, customized.withMigratedFileHomeStorage(rows.reversed()))
    }

    @Test
    fun `capacity remains bounded for empty full and very large storage`() {
        assertEquals(0f, KiyoriDeviceStorageCapacity(100, 100).usedFraction)
        assertEquals(1f, KiyoriDeviceStorageCapacity(100, 0).usedFraction)
        val large = KiyoriDeviceStorageCapacity(Long.MAX_VALUE, Long.MAX_VALUE / 2)
        assertEquals(0.5f, large.usedFraction, 0.0001f)
        assertEquals(Long.MAX_VALUE - Long.MAX_VALUE / 2, large.usedBytes)
    }

    @Test
    fun `invalid capacity fails instead of showing fabricated free space`() {
        listOf(0L to 0L, -1L to 0L, 100L to -1L, 100L to 101L).forEach { (total, available) ->
            assertThrows(IllegalArgumentException::class.java) { KiyoriDeviceStorageCapacity(total, available) }
        }
    }
    @Test fun `old workspace order and hiding follow the selected environment exactly once`() {
        for ((environment, selected, other) in listOf(
            Triple("android", "ANDROID_WORKSPACE", "LINUX_WORKSPACE"),
            Triple("linux", "LINUX_WORKSPACE", "ANDROID_WORKSPACE"))) {
            val old = FileManagerSettings(homeWorkspaceEnvironment = environment, homeLayouts = mapOf(
                "storage" to FileManagerHomeLayout(listOf("WORKSPACE", "RECYCLE_BIN", "LINUX", "INTERNAL"), setOf("WORKSPACE", "LINUX")),
                "quick" to FileManagerHomeLayout(listOf("downloads"), setOf("camera"))))
            val migrated = old.withMigratedFileHomeStorage(rows)
            val layout = migrated.homeLayouts.getValue("storage")
            assertEquals(listOf(selected, other, "RECYCLE_BIN", "LINUX", "INTERNAL"), layout.order)
            assertEquals(setOf(selected, "LINUX"), layout.hidden)
            assertEquals(old.homeLayouts["quick"], migrated.homeLayouts["quick"])
            assertEquals(old, migrated.copy(homeLayouts = old.homeLayouts))
            assertEquals(migrated, migrated.withMigratedFileHomeStorage(rows))
            assertEquals(listOf(other, "RECYCLE_BIN", "INTERNAL"), layout.visible(rows.map { it.kind.name }))
        }
    }

    @Test fun `hidden only legacy workspace migrates without a saved order`() {
        val settings = FileManagerSettings(homeWorkspaceEnvironment = "linux", homeLayouts = mapOf(
            "storage" to FileManagerHomeLayout(hidden = setOf("WORKSPACE"))))
        val layout = settings.withMigratedFileHomeStorage(rows).homeLayouts.getValue("storage")
        assertEquals(setOf("LINUX_WORKSPACE"), layout.hidden)
        assertEquals(listOf("INTERNAL", "LINUX", "ANDROID_WORKSPACE", "RECYCLE_BIN"), layout.visible(rows.map { it.kind.name }))
    }

    @Test fun `workspace paths can change independently without changing layout identities`() {
        val changed = kiyoriFileStorageRowItems("/storage/emulated/0", "/new/android", "/new/linux")
        assertEquals(rows.map { it.kind to it.storageId }, changed.map { it.kind to it.storageId })
        assertEquals(listOf("/new/android", "/new/linux"), changed.filter { it.isWorkspace }.map { it.path })
        val layout = FileManagerHomeLayout(listOf("LINUX_WORKSPACE", "ANDROID_WORKSPACE"), setOf("ANDROID_WORKSPACE"))
        assertEquals("LINUX_WORKSPACE", layout.visible(changed.map { it.kind.name }).first())
    }

    @Test
    fun `ai project top level summary matches recycle bin folder and file format`() {
        val dir = java.nio.file.Files.createTempDirectory("kiyori-proj-summary").toFile()
        try {
            java.io.File(dir, "src").mkdir()
            java.io.File(dir, ".git").mkdir()
            java.io.File(dir, "README.md").writeText("hello")
            java.io.File(dir, "build.gradle").writeText("plugins {}")
            java.io.File(dir, ".env").writeText("SECRET=1")

            assertEquals("文件夹: 1 文件: 2", summarizeAiProjectTopLevelEntries(listOf(dir.absolutePath), includeHidden = false))
            assertEquals("文件夹: 2 文件: 3", summarizeAiProjectTopLevelEntries(listOf(dir.absolutePath), includeHidden = true))
            assertEquals("Linux 目录", summarizeAiProjectTopLevelEntries(listOf("/workspace/demo"), includeHidden = false))
            assertEquals("未配置目录", summarizeAiProjectTopLevelEntries(emptyList(), includeHidden = false))
        } finally {
            dir.deleteRecursively()
        }
    }
}
