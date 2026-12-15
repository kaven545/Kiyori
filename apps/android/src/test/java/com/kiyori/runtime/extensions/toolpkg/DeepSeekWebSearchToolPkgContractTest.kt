package com.kiyori.runtime.extensions.toolpkg

import android.content.Context
import com.ai.assistance.operit.core.tools.EnvVarConsumer
import com.ai.assistance.operit.core.tools.EnvVarInputType
import com.ai.assistance.operit.core.tools.EnvVarScope
import com.ai.assistance.operit.core.tools.packTool.ToolPkgArchiveParser
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipFile
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class DeepSeekWebSearchToolPkgContractTest {
    @Test
    fun `manifest exposes one disabled container and one enabled search subpackage`() {
        val sourceDirectory = repositoryDirectory("extensions/deepseek_web_search")
        val manifest =
            ToolPkgArchiveParser.parseManifest(
                File(sourceDirectory, "manifest.json").readText(),
                "manifest.json",
            )

        assertEquals(DeepSeekWebSearchContract.TOOLPKG_ID, manifest.toolpkgId)
        assertEquals(DeepSeekWebSearchContract.TOOLPKG_VERSION, manifest.version)
        assertFalse(manifest.enabledByDefault)
        assertEquals(1, manifest.subpackages.size)
        assertEquals(DeepSeekWebSearchContract.SUBPACKAGE_NAME, manifest.subpackages.single().id)
        assertEquals(
            "dist/packages/deepseek_web_search.js",
            manifest.subpackages.single().entry,
        )

        val metadata = readSubpackageMetadata(sourceDirectory)
        assertEquals(DeepSeekWebSearchContract.SUBPACKAGE_NAME, metadata.getString("name"))
        assertTrue(metadata.getBoolean("enabledByDefault"))
        val tools = metadata.getJSONArray("tools")
        assertEquals(1, tools.length())
        val tool = tools.getJSONObject(0)
        assertEquals("deepseek_search", tool.getString("name"))
        val parameters = tool.getJSONArray("parameters")
        val parameterTypes =
            (0 until parameters.length()).associate { index ->
                val parameter = parameters.getJSONObject(index)
                parameter.getString("name") to parameter.getString("type")
            }
        assertEquals("string", parameterTypes.getValue("query"))
        assertEquals("number", parameterTypes.getValue("count"))
        assertEquals("boolean", parameterTypes.getValue("need_content"))
        assertEquals("string", parameterTypes.getValue("ori_question"))
        assertEquals(
            DeepSeekWebSearchContract.TOOL_NAME,
            "${metadata.getString("name")}:${tool.getString("name")}",
        )
    }

    @Test
    fun `all environment variables are package scoped host only and match the contract`() {
        val manifest =
            ToolPkgArchiveParser.parseManifest(
                File(repositoryDirectory("extensions/deepseek_web_search"), "manifest.json").readText(),
                "manifest.json",
            )

        assertEquals(4, manifest.environment.size)
        assertEquals(
            DeepSeekWebSearchContract.ENVIRONMENT_NAMES.toSet(),
            manifest.environment.map { environment -> environment.name }.toSet(),
        )
        manifest.environment.forEach { environment ->
            assertEquals(EnvVarScope.PACKAGE, environment.scope)
            assertEquals(EnvVarConsumer.HOST_SERVICE, environment.consumer)
        }
        val apiKey =
            manifest.environment.single { environment ->
                environment.name == DeepSeekWebSearchContract.ENV_API_KEY
            }
        assertTrue(apiKey.sensitive)
        assertTrue(apiKey.required)
        assertEquals(EnvVarInputType.PASSWORD, apiKey.inputType)
        assertEquals(null, apiKey.defaultValue)
        val defaults =
            manifest.environment.associate { environment ->
                environment.name to environment.defaultValue
            }
        assertEquals("10", defaults[DeepSeekWebSearchContract.ENV_DEFAULT_COUNT])
        assertEquals("false", defaults[DeepSeekWebSearchContract.ENV_NEED_CONTENT])
        assertEquals("60", defaults[DeepSeekWebSearchContract.ENV_TIMEOUT_SECONDS])
        assertEquals(
            EnvVarInputType.NUMBER,
            manifest.environment.single { it.name == DeepSeekWebSearchContract.ENV_TIMEOUT_SECONDS }.inputType,
        )
        assertEquals(
            EnvVarInputType.BOOLEAN,
            manifest.environment.single { it.name == DeepSeekWebSearchContract.ENV_NEED_CONTENT }.inputType,
        )
    }

    @Test
    fun `runtime JavaScript can only call the dedicated host service`() {
        val distDirectory = repositoryDirectory("extensions/deepseek_web_search/dist")
        val runtimeJavaScript =
            distDirectory
                .walkTopDown()
                .filter { file -> file.isFile && file.extension.equals("js", ignoreCase = true) }
                .sortedBy(File::getPath)
                .joinToString("\n") { file -> file.readText() }

        assertTrue(runtimeJavaScript.contains("ToolPkg.services.deepSeekWebSearch"))
        listOf(
            "getEnv(",
            "fetch(",
            "XMLHttpRequest",
            "Java.type",
            "Java.com",
            "registerAiProvider",
            "api.deepseek.com",
            "DEEPSEEK_WEB_SEARCH_API_KEY",
        ).forEach { forbidden ->
            assertFalse("Unexpected JavaScript capability: $forbidden", runtimeJavaScript.contains(forbidden))
        }
    }

    @Test
    fun `query workbench renders without automatic search and validates locally`() {
        val sourceDirectory = repositoryDirectory("extensions/deepseek_web_search")
        val ui =
            File(sourceDirectory, "src/ui/index.ui.ts").readText()
        assertTrue(ui.contains("ToolPkg.services.deepSeekWebSearch.search"))
        assertTrue(ui.contains("ToolPkg.services.deepSeekWebSearch.cancel"))
        assertTrue(ui.contains("ToolPkg.services.deepSeekWebSearch.getStatus"))
        assertTrue(ui.contains("ToolPkg.services.deepSeekWebSearch.openConfiguration"))
        assertTrue(ui.contains("onLoad: () => refreshStatus()"))
        assertTrue(ui.contains("shape: { cornerRadius: 12 }"))
        val mainSource = File(sourceDirectory, "src/main.ts").readText()
        assertTrue(mainSource.contains("registerToolboxUiModule"))
        assertTrue(mainSource.contains("deepseek_web_search_settings"))
    }

    @Test
    fun `builder and scanner accept a credential free runtime only archive`() {
        val root = Files.createTempDirectory("deepseek-web-search-toolpkg").toFile()
        try {
            val cacheDirectory = File(root, "cache").apply { mkdirs() }
            val context = mock<Context> { on { cacheDir } doReturn cacheDirectory }
            val result =
                ToolPkgArtifactBuilder(context)
                    .build(repositoryDirectory("extensions/deepseek_web_search"))

            assertTrue(result.report.findings.toString(), result.report.accepted)
            assertEquals(DeepSeekWebSearchContract.TOOLPKG_ID, result.report.toolPkgId)
            assertEquals(DeepSeekWebSearchContract.TOOLPKG_VERSION, result.report.toolPkgVersion)
            ZipFile(result.archiveFile).use { archive ->
                val entries =
                    archive
                        .entries()
                        .asSequence()
                        .filterNot { entry -> entry.isDirectory }
                        .map { entry -> entry.name }
                        .toSet()
                assertEquals(
                    setOf(
                        "manifest.json",
                        "dist/main.js",
                        "dist/shared.js",
                        "dist/packages/deepseek_web_search.js",
                        "dist/ui/index.ui.js",
                    ),
                    entries,
                )
                entries.forEach { entry ->
                    val normalized = entry.lowercase()
                    assertFalse(normalized.startsWith("src/"))
                    assertFalse(normalized.endsWith(".ts"))
                }
                val archiveText =
                    entries
                        .filter { entry -> entry.endsWith(".json") || entry.endsWith(".js") }
                        .sorted()
                        .joinToString("\n") { entry ->
                            archive.getInputStream(archive.getEntry(entry)).use { input ->
                                input.readBytes().toString(StandardCharsets.UTF_8)
                            }
                        }
                assertFalse(archiveText.contains("DEEPSEEK_WEB_SEARCH_API_KEY="))
                assertFalse(archiveText.contains("https://api.deepseek.com/v1/tools/search"))
                assertFalse(archiveText.contains("Authorization"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private fun readSubpackageMetadata(sourceDirectory: File): JSONObject {
        val source = File(sourceDirectory, "dist/packages/deepseek_web_search.js").readText()
        val metadata =
            Regex(
                """/\*\s*METADATA\s*(\{.*?})\s*\*/""",
                setOf(RegexOption.DOT_MATCHES_ALL),
            ).find(source)
                ?.groupValues
                ?.get(1)
                ?: throw AssertionError("DeepSeek Search subpackage metadata not found")
        return JSONObject(metadata)
    }

    private fun repositoryDirectory(relativePath: String): File {
        var current: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(4) {
            val candidate = current?.let { directory -> File(directory, relativePath) }
            if (candidate?.isDirectory == true) return candidate
            current = current?.parentFile
        }
        throw AssertionError("Repository directory not found: $relativePath")
    }
}
