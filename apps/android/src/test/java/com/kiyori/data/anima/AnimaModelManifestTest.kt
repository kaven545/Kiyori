package com.kiyori.data.anima

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimaModelManifestTest {
    @Test fun legacyManifestsRetainTheirOriginalTrustedIdentityForManagement() {
        for ((file, catalog) in listOf("package_manifest_legacy_r1.json" to AnimaModelCatalog.legacyTurbo512,
            "package_manifest_base_lora_legacy_r1.json" to AnimaModelCatalog.legacyBaseTurboLora512)) {
            val bytes = javaClass.getResourceAsStream("/anima/$file")!!.use { it.readBytes() }
            val manifest = AnimaModelManifest.parse(bytes, catalog)
            assertTrue(manifest.totalBytes > 5_000_000_000L)
            assertTrue(!manifest.catalog.generationSupported)
        }
        assertEquals(3, AnimaModelCatalog.entries.count { it.generationSupported })
    }

    private fun fixture() = javaClass.getResourceAsStream("/anima/package_manifest.json")!!.use { it.readBytes() }

    @Test fun realPythonPackageMatchesAndroidContractAndCatalog() {
        val manifest = AnimaModelManifest.parse(fixture(), AnimaModelCatalog.turbo512)
        assertEquals(215, manifest.files.size)
        assertEquals(5_219_525_814L, manifest.totalBytes)
        assertEquals(AnimaModelManifest.fileBounds().keys, manifest.files.map { it.path }.toSet())
        assertEquals(140, manifest.files.count { it.path.endsWith(".dla") })
    }

    @Test fun changedBytesNeverBorrowTrustedCatalogIdentity() {
        val changed = fixture() + byteArrayOf(32)
        assertThrows(IllegalArgumentException::class.java) { AnimaModelManifest.parse(changed, AnimaModelCatalog.turbo512) }
        assertThrows(IllegalArgumentException::class.java) { AnimaModelManifest.parse(ByteArray(256 * 1024 + 1), AnimaModelCatalog.turbo512) }
    }

    @Test fun realBaseLoraPackageKeepsSeparateLicenseAndCompleteAndroidCoverage() {
        val bytes = javaClass.getResourceAsStream("/anima/package_manifest_base_lora.json")!!.use { it.readBytes() }
        val catalog = AnimaModelCatalog.baseTurboLora512
        val manifest = AnimaModelManifest.parse(bytes, catalog)
        assertEquals(217, manifest.files.size)
        assertEquals(5_219_541_488L, manifest.totalBytes)
        assertEquals(AnimaModelManifest.fileBounds(catalog).keys, manifest.files.map { it.path }.toSet())
        assertEquals(140, manifest.files.count { it.path.endsWith(".dla") })
        assertTrue(catalog.turboLoraMerged)
        assertEquals(17_688L, manifest.files.single { it.path == "licenses/Turbo-LoRA-LICENSE.md" }.bytes)
        assertEquals("3ab19eea6d1a4a08d1256851c32e5df533dfd7b760313c56797b78ee2ee24724",
            manifest.files.single { it.path == "licenses/Turbo-LoRA-LICENSE.md" }.sha256)
        // 即便测试显式绑定修改后的摘要，也不能借 Base 标签省略独立 LoRA 许可。
        val changed = JSONObject(bytes.toString(Charsets.UTF_8)).put("license", AnimaModelManifest.LICENSE_NAME)
            .toString().toByteArray(Charsets.UTF_8)
        assertThrows(IllegalArgumentException::class.java) {
            AnimaModelManifest.parse(changed, catalog.copy(manifestSha256 = AnimaModelManifest.digest(changed)))
        }
        assertThrows(IllegalArgumentException::class.java) { AnimaModelManifest.parse(bytes, AnimaModelCatalog.turbo512) }
    }

    @Test fun malformedSemanticsRejectedEvenUnderExplicitTestCatalogDigest() {
        for (kind in listOf("path", "duplicate", "size", "hash", "count", "total", "float", "cfg", "claim", "source", "unknown")) {
            val json = JSONObject(fixture().toString(Charsets.UTF_8))
            val files = json.getJSONArray("files")
            when (kind) {
                "path" -> files.getJSONObject(0).put("path", "../outside")
                "duplicate" -> files.put(1, files.getJSONObject(0))
                "size" -> files.getJSONObject(0).put("bytes", -1)
                "hash" -> files.getJSONObject(0).put("sha256", "invalid")
                "count" -> files.remove(0)
                "total" -> json.put("total_bytes", 1)
                "float" -> json.getJSONObject("generation").put("height", 512.5)
                "cfg" -> json.getJSONObject("generation").put("cfg", true)
                "claim" -> json.getJSONObject("verification").put("device_executed", true)
                "source" -> (0 until files.length()).map { files.getJSONObject(it) }.single { it.getString("path") == "source-lock.json" }
                    .put("sha256", "0".repeat(64))
                else -> json.put("unexpected", 1)
            }
            val bytes = json.toString().toByteArray()
            val explicitTestCatalog = AnimaModelCatalog.turbo512.copy(manifestSha256 = AnimaModelManifest.digest(bytes))
            assertThrows("kind=$kind", IllegalArgumentException::class.java) { AnimaModelManifest.parse(bytes, explicitTestCatalog) }
        }
    }
}
