package com.kiyori.runtime.extensions.toolpkg

import com.ai.assistance.operit.core.tools.packTool.ToolPkgArchiveParser
import com.ai.assistance.operit.core.tools.packTool.ToolPkgMainRegistration
import com.ai.assistance.operit.core.tools.packTool.ToolPkgMainRegistrationParseResult
import com.ai.assistance.operit.core.tools.packTool.ToolPkgSourceType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ToolPkgCategoryManifestTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun `optional category preserves old manifests and explicit purposes without changing package type`() {
        listOf(null to "", "  content  " to "content", "Research" to "Research").forEach { (declared, expected) ->
            val root = temporaryFolder.newFolder()
            File(root, "manifest.json").writeText("""
                {"schema_version":1,"toolpkg_id":"category-test","main":"index.js"
                ${declared?.let { ",\"category\":\"$it\"" }.orEmpty()}}
            """.trimIndent())
            File(root, "index.js").writeText("export {}")
            val result = ToolPkgArchiveParser.parseToolPkgFromIndexedEntries(
                entryIndex = ToolPkgArchiveParser.buildDirectoryEntryIndex(root),
                readEntryText = { path -> File(root, path).takeIf(File::isFile)?.readText() },
                sourceType = ToolPkgSourceType.EXTERNAL, sourcePath = root.absolutePath,
                artifactSha256 = "test-sha256", isBuiltIn = false,
                parseJsPackage = { _, _ -> null },
                parseMainRegistration = { _, _, _, _ ->
                    ToolPkgMainRegistrationParseResult.Success(ToolPkgMainRegistration())
                },
                reportPackageLoadError = { _, _ -> },
            )
            assertEquals(expected, result.containerRuntime.category)
            assertEquals("ToolPkg", result.containerPackage.category)
            assertEquals("category-test", result.containerRuntime.packageName)
        }
    }
}
