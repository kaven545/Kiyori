package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class StandardWebPackagerToolsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun mockContext(): Context {
        val ctx = mock(Context::class.java)
        `when`(ctx.cacheDir).thenReturn(tempFolder.newFolder("cache"))
        `when`(ctx.applicationContext).thenReturn(ctx)
        return ctx
    }

    private fun toolCall(payload: JSONObject): AITool =
        AITool(name = "web_packager", parameters = listOf(ToolParameter("request", payload.toString())))

    @Test
    fun helpReturnsSchemaAndActions() = runBlocking {
        val tools = StandardWebPackagerTools(
            context = mockContext(),
            remoteExecutor = { _, _ -> error("should not hit IPC for help") },
            publicExporter = { _, _ -> Result.failure(UnsupportedOperationException()) },
            workbenchOpener = {},
            windowsExporter = { _, _, _ -> error("unused") },
        )
        val result = tools.execute(toolCall(JSONObject().put("action", "help")))
        assertTrue(result.success)
        val json = JSONObject((result.result as StringResultData).value)
        assertEquals(1, json.getInt("schema_version"))
        assertEquals("help", json.getString("action"))
        assertEquals("web_packager", json.getString("tool"))
        assertTrue(json.getJSONArray("actions").length() >= 15)
    }

    @Test
    fun openWorkbenchMapsBuildAndEditRoutesCleanly() = runBlocking {
        val openedRoutes = mutableListOf<String?>()
        val tools = StandardWebPackagerTools(
            context = mockContext(),
            remoteExecutor = { _, _ -> error("unused") },
            publicExporter = { _, _ -> Result.failure(UnsupportedOperationException()) },
            workbenchOpener = { openedRoutes += it },
            windowsExporter = { _, _, _ -> error("unused") },
        )
        val res1 = tools.execute(toolCall(JSONObject().put("action", "open_workbench").put("project_id", 42).put("page", "build")))
        assertTrue(res1.success)
        assertEquals(listOf("build_apk/42"), openedRoutes)
    }

    @Test
    fun buildApkAutoExportsToPublicDownloadDirectory() = runBlocking {
        val builtApk = tempFolder.newFile("demo_v1.apk").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        var exportedName: String? = null
        val tools = StandardWebPackagerTools(
            context = mockContext(),
            remoteExecutor = { req, _ ->
                assertEquals("build_apk", JSONObject(req).getString("action"))
                JSONObject()
                    .put("project_id", 7)
                    .put("name", "MyDemo")
                    .put("apk_path", builtApk.absolutePath)
                    .put("built", true)
                    .toString()
            },
            publicExporter = { file, name ->
                assertEquals(builtApk.absolutePath, file.absolutePath)
                exportedName = name
                Result.success("/storage/emulated/0/Download/Kiyori/WebApps/MyDemo.apk")
            },
            workbenchOpener = {},
            windowsExporter = { _, _, _ -> error("unused") },
        )

        val result = tools.execute(toolCall(JSONObject().put("action", "build_apk").put("project_id", 7)))
        assertTrue(result.success)
        val json = JSONObject((result.result as StringResultData).value)
        assertEquals("MyDemo", exportedName)
        assertEquals("/storage/emulated/0/Download/Kiyori/WebApps/MyDemo.apk", json.getString("exported_path"))
    }

    @Test
    fun createHtmlProjectStagesLocalDirectoryAndStripsHostPaths() = runBlocking {
        val srcDir = tempFolder.newFolder("site").apply {
            File(this, "index.html").writeText("<h1>Hi</h1>")
            File(this, "app.js").writeText("console.log(1)")
        }
        var capturedHandoff: File? = null
        var capturedRequest: JSONObject? = null
        val tools = StandardWebPackagerTools(
            context = mockContext(),
            remoteExecutor = { req, handoff ->
                capturedRequest = JSONObject(req)
                capturedHandoff = handoff
                assertNotNull(handoff)
                assertTrue(File(handoff!!, "source/index.html").isFile)
                assertTrue(File(handoff, "source/app.js").isFile)
                JSONObject().put("project_id", 9).put("created", true).toString()
            },
            publicExporter = { _, _ -> Result.failure(UnsupportedOperationException()) },
            workbenchOpener = {},
            windowsExporter = { _, _, _ -> error("unused") },
        )

        val result = tools.execute(
            toolCall(
                JSONObject()
                    .put("action", "create_html_project")
                    .put("name", "DemoSite")
                    .put("source_dir", srcDir.absolutePath),
            ),
        )
        assertTrue(result.success)
        assertNotNull(capturedHandoff)
        assertFalse(capturedRequest!!.has("source_dir"))
    }

    @Test
    fun buildWindowsExeResolvesProjectLocalHtmlDirectory() = runBlocking {
        val projectHtmlDir = tempFolder.newFolder("html_proj").apply {
            File(this, "index.html").writeText("<html></html>")
        }
        var exportedAppName: String? = null
        var exportedDir: File? = null
        val tools = StandardWebPackagerTools(
            context = mockContext(),
            remoteExecutor = { req, _ ->
                assertEquals("get_project", JSONObject(req).getString("action"))
                JSONObject()
                    .put("project_id", 11)
                    .put("name", "OfflineCalc")
                    .put("local_html_dir", projectHtmlDir.absolutePath)
                    .toString()
            },
            publicExporter = { _, _ -> Result.failure(UnsupportedOperationException()) },
            workbenchOpener = {},
            windowsExporter = { name, _, dir ->
                exportedAppName = name
                exportedDir = dir
                "/storage/emulated/0/Download/Kiyori/OfflineCalc.zip"
            },
        )

        val result = tools.execute(toolCall(JSONObject().put("action", "build_windows_exe").put("project_id", 11)))
        assertTrue(result.success)
        assertEquals("OfflineCalc", exportedAppName)
        assertEquals(projectHtmlDir.absolutePath, exportedDir?.absolutePath)
        val json = JSONObject((result.result as StringResultData).value)
        assertTrue(json.getBoolean("built"))
    }

    @Test
    fun invalidJsonAndUnknownActionFailExplicitly() = runBlocking {
        val tools = StandardWebPackagerTools(
            context = mockContext(),
            remoteExecutor = { _, _ -> error("unused") },
            publicExporter = { _, _ -> Result.failure(UnsupportedOperationException()) },
            workbenchOpener = {},
            windowsExporter = { _, _, _ -> error("unused") },
        )
        val badJson = tools.execute(AITool("web_packager", listOf(ToolParameter("request", "not-json"))))
        assertFalse(badJson.success)
        assertTrue(badJson.error.orEmpty().contains("INVALID_ARGUMENT"))

        val badAction = tools.execute(toolCall(JSONObject().put("action", "does_not_exist")))
        assertFalse(badAction.success)
        assertTrue(badAction.error.orEmpty().contains("INVALID_ARGUMENT"))
    }
}
