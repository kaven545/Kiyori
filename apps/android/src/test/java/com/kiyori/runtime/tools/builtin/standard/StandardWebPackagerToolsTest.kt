package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito

class StandardWebPackagerToolsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newTools(
        workspaceRoots: List<File> = emptyList(),
        remoteExecutor: suspend (String, File?) -> String = { _, _ -> """{"ok":true}""" },
        publicExporter: suspend (File, String) -> Result<String> = { apk, _ -> Result.success("/export/${apk.name}") },
        workbenchOpener: (String?) -> Unit = {},
        windowsExporter: suspend (String, File?, File) -> String = { name, _, _ -> "/export/$name.zip" },
    ): StandardWebPackagerTools {
        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.cacheDir).thenReturn(tempFolder.root)
        return StandardWebPackagerTools(
            context = context,
            remoteExecutor = remoteExecutor,
            publicExporter = publicExporter,
            workbenchOpener = workbenchOpener,
            windowsExporter = windowsExporter,
            searchRootsProvider = { workspaceRoots },
        )
    }

    private fun callTool(tools: StandardWebPackagerTools, payload: JSONObject) = runBlocking {
        tools.execute(
            AITool(
                name = "web_packager",
                parameters = listOf(ToolParameter("request", payload.toString())),
            ),
        )
    }

    @Test
    fun `help advertises pack_apk, diagnose, and core actions`() {
        val tools = newTools()
        val res = callTool(tools, JSONObject().put("action", "help"))
        assertTrue(res.success)
        val json = JSONObject((res.result as StringResultData).value)
        assertEquals("web_packager", json.getString("tool"))
        val actions = json.getJSONArray("actions")
        val names = (0 until actions.length()).map { actions.getString(it) }.toSet()
        assertTrue(names.contains("diagnose"))
        assertTrue(names.contains("pack_apk"))
        assertTrue(names.contains("create_html_project"))
        assertTrue(names.contains("build_apk"))
        assertTrue(names.contains("build_windows_exe"))
    }

    @Test
    fun `pack_apk resolves relative workspace directory, stages files, and exports public apk`() {
        val workspaceRoot = tempFolder.newFolder("workspace")
        val gameDir = File(workspaceRoot, "touhou-bullet").apply { mkdirs() }
        File(gameDir, "index.html").writeText("<html><body>Touhou</body></html>")
        val fakeApk = tempFolder.newFile("touhou_signed.apk").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

        var capturedHandoffIndexExists = false
        var capturedRequestJson = ""
        val tools = newTools(
            workspaceRoots = listOf(workspaceRoot),
            remoteExecutor = { reqJson, handoff ->
                capturedRequestJson = reqJson
                capturedHandoffIndexExists = handoff != null && File(handoff, "source/index.html").isFile
                JSONObject()
                    .put("project_id", 9L)
                    .put("name", "东方弹幕")
                    .put("apk_path", fakeApk.absolutePath)
                    .put("built", true)
                    .put("one_shot", true)
                    .toString()
            },
            publicExporter = { _, displayName -> Result.success("/storage/emulated/0/Download/Kiyori/WebApps/$displayName.apk") },
        )

        val res = callTool(
            tools,
            JSONObject()
                .put("action", "pack_apk")
                .put("name", "东方弹幕")
                .put("source_dir", "workspace/touhou-bullet")
                .put("orientation", "PORTRAIT"),
        )
        assertTrue(res.error, res.success)
        assertTrue(capturedHandoffIndexExists)
        val forwarded = JSONObject(capturedRequestJson)
        assertFalse(forwarded.has("source_dir"))
        assertEquals("PORTRAIT", forwarded.getString("orientation"))

        val out = JSONObject((res.result as StringResultData).value)
        assertEquals(9L, out.getLong("project_id"))
        assertEquals("/storage/emulated/0/Download/Kiyori/WebApps/东方弹幕.apk", out.getString("exported_path"))
    }

    @Test
    fun `pack_apk gracefully handles html file passed as source_dir`() {
        val workspaceRoot = tempFolder.newFolder("ws2")
        val gameDir = File(workspaceRoot, "mini").apply { mkdirs() }
        File(gameDir, "game.html").writeText("<html><body>Game</body></html>")
        File(gameDir, "unrelated.txt").writeText("should not be copied")
        val fakeApk = tempFolder.newFile("mini.apk").apply { writeBytes(byteArrayOf(5, 6)) }

        var stagedGame = false
        var stagedUnrelated = true
        var forwardedEntry = ""
        val tools = newTools(
            workspaceRoots = listOf(workspaceRoot),
            remoteExecutor = { reqJson, handoff ->
                forwardedEntry = JSONObject(reqJson).optString("entry_file")
                stagedGame = handoff != null && File(handoff, "source/game.html").isFile
                stagedUnrelated = handoff != null && File(handoff, "source/unrelated.txt").exists()
                JSONObject().put("project_id", 10L).put("name", "Mini").put("apk_path", fakeApk.absolutePath).put("built", true).toString()
            },
        )

        val res = callTool(
            tools,
            JSONObject()
                .put("action", "pack_apk")
                .put("name", "Mini")
                .put("source_dir", "mini/game.html"),
        )
        assertTrue(res.error, res.success)
        assertTrue(stagedGame)
        assertFalse(stagedUnrelated)
        assertEquals("game.html", forwardedEntry)
    }

    @Test
    fun `rejects parent traversal path in source_dir`() {
        val tools = newTools()
        val res = callTool(
            tools,
            JSONObject()
                .put("action", "create_html_project")
                .put("name", "Bad")
                .put("source_dir", "../secret"),
        )
        assertFalse(res.success)
        assertTrue(res.error.orEmpty().contains("INVALID_ARGUMENT"))
    }

    @Test
    fun `create_html_project stages local source directory and strips raw paths before ipc`() {
        val srcDir = tempFolder.newFolder("demo_site")
        File(srcDir, "index.html").writeText("<h1>Hello</h1>")
        val iconFile = tempFolder.newFile("icon.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        var stagedHasIndex = false
        var stagedHasIcon = false
        var receivedJson = ""
        val tools = newTools(
            remoteExecutor = { reqJson, handoff ->
                receivedJson = reqJson
                stagedHasIndex = handoff != null && File(handoff, "source/index.html").isFile
                stagedHasIcon = handoff != null && File(handoff, "icon").isFile
                """{"project_id":42,"created":true}"""
            },
        )

        val res = callTool(
            tools,
            JSONObject()
                .put("action", "create_html_project")
                .put("name", "Demo")
                .put("source_dir", srcDir.absolutePath)
                .put("icon_path", iconFile.absolutePath),
        )
        assertTrue(res.error, res.success)
        assertTrue(stagedHasIndex)
        assertTrue(stagedHasIcon)
        val forwarded = JSONObject(receivedJson)
        assertFalse(forwarded.has("source_dir"))
        assertFalse(forwarded.has("icon_path"))
    }

    @Test
    fun `build_apk automatically exports built apk to public directory when enabled`() {
        val fakeApk = tempFolder.newFile("sample_signed.apk").apply { writeBytes(byteArrayOf(9, 8, 7, 6)) }
        var exportedDisplayName = ""
        val tools = newTools(
            remoteExecutor = { _, _ ->
                JSONObject()
                    .put("project_id", 7L)
                    .put("name", "Kiyori Demo")
                    .put("apk_path", fakeApk.absolutePath)
                    .put("built", true)
                    .toString()
            },
            publicExporter = { _, displayName ->
                exportedDisplayName = displayName
                Result.success("/storage/emulated/0/Download/Kiyori/WebApps/Kiyori_Demo.apk")
            },
        )

        val res = callTool(tools, JSONObject().put("action", "build_apk").put("project_id", 7L))
        assertTrue(res.error, res.success)
        assertEquals("Kiyori Demo", exportedDisplayName)
        val out = JSONObject((res.result as StringResultData).value)
        assertEquals("/storage/emulated/0/Download/Kiyori/WebApps/Kiyori_Demo.apk", out.getString("exported_path"))
    }

    @Test
    fun `open_workbench maps page targets to initial routes`() {
        val openedRoutes = mutableListOf<String?>()
        val tools = newTools(workbenchOpener = { openedRoutes += it })

        callTool(tools, JSONObject().put("action", "open_workbench").put("project_id", 12L).put("page", "build"))
        callTool(tools, JSONObject().put("action", "open_workbench").put("page", "plugins"))
        callTool(tools, JSONObject().put("action", "open_workbench"))

        assertEquals(listOf("build_apk/12", "plugins", null), openedRoutes)
    }

    @Test
    fun `rejects invalid json and symlink inputs`() {
        val tools = newTools()
        val badJson = runBlocking {
            tools.execute(AITool(name = "web_packager", parameters = listOf(ToolParameter("request", "not-json"))))
        }
        assertFalse(badJson.success)
        assertTrue(badJson.error.orEmpty().contains("INVALID_ARGUMENT"))

        val target = tempFolder.newFile("real.html").apply { writeText("<p>ok</p>") }
        val linkFile = File(tempFolder.root, "link.html")
        val symlinkSupported = runCatching {
            Files.createSymbolicLink(linkFile.toPath(), target.toPath())
            true
        }.getOrDefault(false)
        if (symlinkSupported) {
            val res = callTool(
                tools,
                JSONObject()
                    .put("action", "create_html_project")
                    .put("name", "SymlinkTest")
                    .put("html_file", linkFile.absolutePath),
            )
            assertFalse(res.success)
            assertTrue(res.error.orEmpty().contains("符号链接"))
        }
    }
}
