package com.webtoapp.embedded

import com.android.apksig.ApkVerifier
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.core.apkbuilder.BuildResult
import com.webtoapp.data.model.*
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 实际改写模板、嵌入网页和签名；不把 JVM 构建当作设备运行证据。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebToAppExportTest {
    @Test fun buildsAnIndependentlyVerifiedSignedHtmlApk() = runBlocking {
        val context = WebToAppContext(RuntimeEnvironment.getApplication())
        val source = File(context.cacheDir, "export-test").apply { mkdirs() }
        val html = "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\"><title>Kiyori packaging probe</title></head><body><p>webtoapp-integration-sentinel</p></body></html>"
        File(source, "index.html").writeText(html)
        val project = WebApp(name = "Packaging probe", url = "", appType = AppType.HTML,
            packageName = "com.example.kiyoripackagingprobe",
            htmlConfig = WebToAppHtmlInput.fromDirectory("integration-probe", source),
            apkExportConfig = ApkExportConfig(customPackageName = "com.example.kiyoripackagingprobe",
                customVersionName = "0.1.0", customVersionCode = 1, autoVersionBump = false))
        val result = ApkBuilder(context).buildApk(project)
        assertTrue("Actual export failed: $result", result is BuildResult.Success)
        val apk = (result as BuildResult.Success).apkFile
        val verified = ApkVerifier.Builder(apk).build().verify()
        assertTrue("Signature verification: ${verified.errors}", verified.isVerified)
        ZipFile(apk).use { zip ->
            assertEquals(html, zip.getInputStream(zip.getEntry("assets/html/index.html")).bufferedReader().use { it.readText() })
            assertNotNull(zip.getEntry("assets/app_config.json"))
            assertFalse(zip.entries().asSequence().any { it.name.startsWith("assets/template/") })
        }
        val original = apk.readBytes()
        File(source, "index.html").writeText(html.replace("sentinel", "updated"))
        val rebuilt = ApkBuilder(context).buildApk(project, forceFullRebuild = true)
        assertTrue("Rebuild failed: $rebuilt", rebuilt is BuildResult.Success)
        assertNotEquals(apk.canonicalPath, (rebuilt as BuildResult.Success).apkFile.canonicalPath)
        assertArrayEquals(original, apk.readBytes())
    }
}
