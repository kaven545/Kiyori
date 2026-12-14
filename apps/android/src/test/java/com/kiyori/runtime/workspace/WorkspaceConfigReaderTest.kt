package com.kiyori.runtime.workspace

import com.ai.assistance.operit.core.workspace.WorkspaceConfigReader
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class WorkspaceConfigReaderTest {
    @Test fun onlyAbsentConfigurationUsesTheExistingWebDefault() {
        val root = Files.createTempDirectory("workspace-config").toFile()
        try {
            assertTrue(WorkspaceConfigReader.readConfig(root.path).server.enabled)
            root.resolve(".operit").mkdir()
            root.resolve(".operit/config.json").writeText("""{"server":{"enabled":false},"commands":[{"id":"build","label":"Build","command":"make","workingDir":"src"}]}""")
            val config = WorkspaceConfigReader.readConfig(root.path)
            assertFalse(config.server.enabled)
            assertEquals("src", config.commands.single().workingDir)
        } finally { root.deleteRecursively() }
    }

    @Test fun malformedConfigurationDoesNotBecomeDefaultOrLeakItsContent() {
        val error = runCatching { WorkspaceConfigReader.parseConfig("{private-content: \"unfinished") }.exceptionOrNull()
        assertNotNull(error)
        assertFalse(error.toString().contains("private-content"))
    }

    @Test fun unreadableConfigurationObjectAndMissingWorkspaceFail() {
        val root = Files.createTempDirectory("workspace-config-invalid").toFile()
        try {
            root.resolve(".operit/config.json").mkdirs()
            assertTrue(runCatching { WorkspaceConfigReader.readConfig(root.path) }.isFailure)
            assertTrue(runCatching { WorkspaceConfigReader.readConfig(root.resolve("absent").path) }.isFailure)
        } finally { root.deleteRecursively() }
    }

    @Test fun danglingConfigLinkIsNotAnAbsentConfiguration() {
        val root = Files.createTempDirectory("workspace-config-link")
        val folder = Files.createDirectory(root.resolve(".operit"))
        val link = folder.resolve("config.json")
        try {
            Files.createSymbolicLink(link, root.resolve("missing.json"))
            assertTrue(runCatching { WorkspaceConfigReader.readConfig(root.toString()) }.isFailure)
        } finally {
            Files.deleteIfExists(link)
            root.toFile().deleteRecursively()
        }
    }

    @Test fun kiyoriConfigTakesPrecedenceOverLegacyOperitAndDetectsStaticWebEntry() {
        val root = Files.createTempDirectory("workspace-kiyori-config").toFile()
        try {
            assertFalse(WorkspaceConfigReader.hasStaticWebEntry(root.path))
            val absentDetailed = WorkspaceConfigReader.readConfigDetailed(root.path)
            assertFalse(absentDetailed.hasExplicitConfig)

            root.resolve("index.html").writeText("<html></html>")
            assertTrue(WorkspaceConfigReader.hasStaticWebEntry(root.path))

            root.resolve(".operit").mkdir()
            root.resolve(".operit/config.json").writeText("""{"projectType":"legacy","server":{"enabled":false}}""")
            val legacyRead = WorkspaceConfigReader.readConfigDetailed(root.path)
            assertTrue(legacyRead.hasExplicitConfig)
            assertTrue(legacyRead.usedLegacyOperitPath)
            assertEquals("legacy", legacyRead.config.projectType)

            root.resolve(".kiyori").mkdir()
            root.resolve(".kiyori/config.json").writeText("""{"projectType":"kiyori-app","server":{"enabled":true}}""")
            val kiyoriRead = WorkspaceConfigReader.readConfigDetailed(root.path)
            assertTrue(kiyoriRead.hasExplicitConfig)
            assertFalse(kiyoriRead.usedLegacyOperitPath)
            assertEquals("kiyori-app", kiyoriRead.config.projectType)
            assertTrue(kiyoriRead.config.server.enabled)
        } finally {
            root.deleteRecursively()
        }
    }
}
