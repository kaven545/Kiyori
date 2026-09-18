package com.ai.assistance.operit.ui.features.documents

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 显式选定真实 APK 时验证生产资源准备代码；不加载 Android native，也不冒充设备启动。 */
class DocumentOfficePackagedRuntimeTest {
    @Test fun `real packaged runtime can be prepared and reopened by the production resource owner`() {
        val path = System.getenv("KIYORI_OFFICE_TEST_APK")
        assumeTrue("需要显式的真实 APK 输入", !path.isNullOrBlank())
        val apk = File(requireNotNull(path))
        assertTrue("APK must exist", apk.isFile)
        val root = Files.createTempDirectory("kiyori-office-apk-").toFile()
        try {
            ZipFile(apk).use { zip ->
                val libraries = File(root, "libs").also { check(it.mkdir()) }
                DocumentOfficeRuntimeResources.libraryNames.forEach { name ->
                    zip.getInputStream(requireNotNull(zip.getEntry("lib/arm64-v8a/$name"))).use { input ->
                        File(libraries, name).outputStream().use { input.copyTo(it) }
                    }
                }
                val stages = mutableListOf<DocumentOfficeStartupStage>()
                val resources = DocumentOfficeRuntimeResources(File(root, "private"), stages::add) { name ->
                    zip.getInputStream(requireNotNull(zip.getEntry("assets/$name")))
                }
                val prepared = resources.prepare(apk, libraries)
                assertEquals(listOf(DocumentOfficeStartupStage.MANIFEST, DocumentOfficeStartupStage.LIBRARIES,
                    DocumentOfficeStartupStage.APK_ASSETS, DocumentOfficeStartupStage.EXTRACT), stages)
                assertEquals(prepared, resources.prepare(apk, libraries))
                assertTrue(File(prepared.data, "program/sofficerc").isFile)
                assertTrue(File(prepared.data, "profile/user/fonts").listFiles()!!.isNotEmpty())
            }
        } finally { root.deleteRecursively() }
    }
}
