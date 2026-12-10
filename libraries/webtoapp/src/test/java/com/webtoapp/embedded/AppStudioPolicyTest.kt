package com.webtoapp.embedded

import android.app.Application
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.core.apkbuilder.BuildHistoryReader
import com.webtoapp.core.kernel.BrowserIdentityResolver
import com.webtoapp.core.kernel.KernelFlavor
import com.webtoapp.data.model.*
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class AppStudioPolicyTest {
    private fun rejects(block: () -> Unit) {
        try {
            block()
            fail("Expected validation rejection")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun rejectsMalformedInputsBeforeWriting() {
        for (entry in listOf("../index.html", "/index.html", "a/../../index.html", "a\\..\\index.html", "a//index.html", "a.txt")) {
            rejects { AppStudioInputs.relativeEntry(entry) }
        }
        assertEquals("sub/index.html", AppStudioInputs.relativeEntry("sub/index.html"))
        for (url in listOf("not a url", "javascript:alert(1)", "https://", "https://a:99999", "https://u:p@example.com", "https://bad..host.com")) {
            rejects { AppStudioInputs.url(url) }
        }
        assertEquals("https://example.com", AppStudioInputs.url("example.com"))
        assertEquals("http://127.0.0.1:8080/a", AppStudioInputs.url("http://127.0.0.1:8080/a"))
        for (
            request in listOf(
                """{"version_code":0}""",
                """{"version_code":1.5}""",
                """{"orientation":"SIDEWAYS"}""",
                """{"fullscreen":"false"}""",
                """{"name":null}""",
                """{"html_content":""}""",
                """{"unknown":true}""",
                """{"operation_id":"bad id with spaces"}""",
                """{"operation_id":""}""",
            )
        ) {
            rejects { AppStudioInputs.validateRequest(JSONObject(request)) }
        }
        val valid = JSONObject("""{"action":"pack_apk","operation_id":"op-123_abc","name":"Demo","url":"example.com"}""")
        AppStudioInputs.validateRequest(valid)
        assertEquals("op-123_abc", valid.getString("operation_id"))
        assertEquals("https://example.com", valid.getString("url"))
    }

    @Test
    fun sameNamesGetDistinctStableIdentitiesAndConflictsFail() {
        val original = WebApp(name = "同名", url = "https://example.com")
        val first = AppStudioProjects.prepare(original, emptyList(), true).copy(id = 1)
        val second = AppStudioProjects.prepare(original, listOf(first), true)
        assertNotEquals(ApkBuilder.resolvePackageName(first), ApkBuilder.resolvePackageName(second))
        assertEquals(first.packageName, AppStudioProjects.prepare(first, listOf(first), false).packageName)
        rejects { AppStudioProjects.prepare(second.copy(packageName = first.packageName), listOf(first), true) }
        rejects { AppStudioProjects.prepare(first.copy(packageName = "com.1bad..x"), emptyList(), false) }
    }

    @Test
    fun htmlUpdatePreparesNewRevisionAndFailurePreservesPreviousFiles() = runBlocking {
        val context = WebToAppContext(RuntimeEnvironment.getApplication())
        val previous = AppStudioHtmlStore.prepare(
            context, "old", "index.html", null,
            "<h1>original</h1>", "original-css", "original-js",
        )
        val old = File(previous.projectDir!!)
        val next = AppStudioHtmlStore.prepare(
            context, "new", "index.html", null, null,
            "new-css", null, previous = previous,
        )
        assertEquals("original-css", File(old, "styles.css").readText())
        assertEquals("new-css", File(next.projectDir!!, "styles.css").readText())
        assertEquals("<h1>original</h1>", File(next.projectDir, "index.html").readText())

        val staging = File(context.cacheDir, "invalid-input/source").apply { mkdirs() }
        File(staging, "only.txt").writeText("not html")
        try {
            AppStudioHtmlStore.prepare(context, "failed", "index.html", staging.parentFile, null, null, null, previous = previous)
            fail("Invalid project accepted")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals("<h1>original</h1>", File(old, "index.html").readText())
        assertFalse(File(context.filesDir, "html_projects/failed").exists())

        // 显式指定不存在的 entry_file 必须报错，绝不静默回退到 index.html
        try {
            AppStudioHtmlStore.prepare(
                context, "missing-entry", "missing.html", null, null, null, null,
                previous = previous, requireExplicitEntry = true,
            )
            fail("Missing explicit entry_file should be rejected")
        } catch (err: IllegalArgumentException) {
            assertTrue(err.message.orEmpty().contains("missing.html"))
        }
        assertEquals("<h1>original</h1>", File(old, "index.html").readText())
        assertFalse(File(context.filesDir, "html_projects/missing-entry").exists())
    }

    @Test
    fun cancellationWhileWaitingDoesNotAcquireOrReplayMutation() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var mutations = 0
        val first = launch { AppStudioOperations.exclusive { entered.complete(Unit); release.await() } }
        entered.await()
        val waiting = launch { AppStudioOperations.exclusive { mutations++ } }
        yield()
        waiting.cancelAndJoin()
        release.complete(Unit)
        first.join()
        AppStudioOperations.exclusive { AppStudioOperations.exclusive { mutations++ } }
        assertEquals(1, mutations)
    }

    @Test
    fun perProjectBuildLeaseBlocksSameProjectWithoutBlockingCatalogOrOtherProjects() = runBlocking {
        val buildEntered = CompletableDeferred<Unit>()
        val releaseBuild = CompletableDeferred<Unit>()
        val buildJob = launch {
            AppStudioOperations.withBuildLease(101L) {
                buildEntered.complete(Unit)
                releaseBuild.await()
            }
        }
        buildEntered.await()

        assertTrue(AppStudioOperations.isProjectBuilding(101L))
        assertFalse(AppStudioOperations.isProjectBuilding(202L))
        try {
            AppStudioOperations.requireProjectNotBuilding(101L)
            fail("Expected BUSY for building project")
        } catch (err: IllegalStateException) {
            assertTrue(err.message.orEmpty().startsWith("BUSY:"))
        }

        // 其他项目和目录元数据操作不会被 101L 的构建租约阻塞
        var otherCompleted = false
        withTimeout(1_000L) {
            AppStudioOperations.exclusive {
                AppStudioOperations.forProject(202L) {
                    otherCompleted = true
                }
            }
        }
        assertTrue(otherCompleted)

        releaseBuild.complete(Unit)
        buildJob.join()
        assertFalse(AppStudioOperations.isProjectBuilding(101L))
    }

    @Test
    fun htmlFlagsAndBrowserToolbarHaveOneEffectiveValue() {
        val app = WebApp(
            name = "HTML",
            url = "",
            appType = AppType.HTML,
            htmlConfig = HtmlConfig(projectId = "example"),
        )
        val request = JSONObject("""{"enable_javascript":false,"enable_local_storage":false,"fullscreen":true,"hide_toolbar":false}""")
        AppStudioInputs.validateRequest(request)
        val updated = AppStudioOptions.apply(app, request)
        assertFalse(updated.webViewConfig.javaScriptEnabled)
        assertFalse(updated.htmlConfig!!.enableJavaScript)
        assertFalse(updated.htmlConfig.enableLocalStorage)
        assertTrue(updated.webViewConfig.hideToolbar)
        assertTrue(updated.webViewConfig.browserToolbarEnabled)
    }

    @Test
    fun explicitArbitraryUserAgentWinsOverDesktopWithoutInventedClientHints() {
        val identity = BrowserIdentityResolver.resolve(
            KernelFlavor.SYSTEM_DEFAULT, UserAgentMode.CUSTOM,
            "QA-UA/1.0", true, "Mozilla/5.0 (Windows NT 10.0) Chrome/120.0", null, null,
        )
        assertEquals("QA-UA/1.0", identity.userAgent)
        assertFalse(identity.profile!!.supportsClientHints)
        assertTrue(identity.profile.brands.isEmpty())
    }

    @Test
    fun rejectsFakeIconsAndUnsignedExportsAndCleansOrphanBuildRecords() {
        val context = WebToAppContext(RuntimeEnvironment.getApplication())
        val fake = File(context.cacheDir, "fake.png").apply { writeText("not a picture") }
        rejects { AppStudioInputs.icon(fake) }
        rejects { AppStudioArtifacts.verifyApk(fake) }

        assertEquals("Demo_v1.2.0", AppStudioArtifacts.formatExportDisplayName("Demo", "1.2.0"))
        assertEquals("Demo", AppStudioArtifacts.formatExportDisplayName("Demo", ""))
        assertEquals("WebApp", AppStudioArtifacts.formatExportDisplayName("  ", null))

        // 验证 cleanup_builds 能妥善清理已丢失 APK 文件的孤立 .build.json 记录
        val builtDir = WebToAppBuildSessionManager.resolveBuiltApksDir(context)
        val pkg = "com.w2a.orphancheck"
        val newerApk = File(builtDir, "OrphanApp_v1.0.1_new.apk").apply { writeBytes(ByteArray(128)) }
        File(builtDir, "OrphanApp_v1.0.1_new.build.json").writeText(
            """{"generatedAtMs":2000,"app":{"name":"OrphanApp","packageName":"$pkg","versionName":"1.0.1","versionCode":2},"apk":{"sizeBytes":128}}""",
        )
        val orphanSidecar = File(builtDir, "OrphanApp_v1.0.0_old.build.json").apply {
            writeText(
                """{"generatedAtMs":1000,"app":{"name":"OrphanApp","packageName":"$pkg","versionName":"1.0.0","versionCode":1},"apk":{"sizeBytes":256}}""",
            )
        }
        val cleanup = AppStudioArtifacts.deleteProjectBuilds(context, pkg, "OrphanApp", keepCount = 1)
        assertEquals(1, cleanup.removedCount)
        assertEquals(1, cleanup.keptCount)
        assertEquals(0L, cleanup.freedBytes)
        assertFalse(orphanSidecar.exists())
        assertTrue(newerApk.exists())
        assertEquals(1, BuildHistoryReader(context).listFor(pkg, "OrphanApp").size)
    }
}
