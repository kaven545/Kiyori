package com.ai.assistance.operit.ui.features.documents

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test

class DocumentOfficeRuntimeResourcesTest {
    private val root = Files.createTempDirectory("kiyori-office-runtime-").toFile()
    private val privateRoot = File(root, "private")
    private val libraries = File(root, "libs").also { it.mkdir() }
    private val apk = File(root, "app.apk")
    private val files = linkedMapOf<String, ByteArray>()
    private var resourceJson: JSONObject
    private var nativeJson: JSONObject

    init {
        listOf("program/fundamentalrc", "program/bootstraprc", "program/unorc", "program/versionrc",
            "program/services.rdb", "program/services/services.rdb", "share/registry/main.xcd", "share/registry/res/registry_en-US.xcd",
            "unpack/program/sofficerc", "unpack/program/udkapi.rdb", "unpack/program/offapi.rdb", "unpack/program/oovbaapi.rdb",
            "office/licenses/LICENSE", "office/licenses/NOTICE", "unpack/profile/user/fonts/LiberationSans-Regular.ttf",
            "unpack/profile/user/fonts/opens___.ttf").forEach { path -> files[path] = "fixture $path".toByteArray() }
        files["unpack/etc/fonts/fonts.conf"] = "<fontconfig><dir>/system/fonts</dir><cachedir>/data/data/com.kiyori/fontconfig</cachedir></fontconfig>".toByteArray()
        resourceJson = JSONObject().put("schema", 1).put("artifact", "office_resources").put("application_id", "com.kiyori")
            .put("source_commit", "a".repeat(40)).put("files", JSONArray(files.map { (path, bytes) -> entry(path, bytes).put("unpack", path.startsWith("unpack/")) }))
        val libraryEntries = DocumentOfficeRuntimeResources.libraryNames.map { name ->
            val bytes = "native fixture $name".toByteArray()
            File(libraries, name).writeBytes(bytes)
            entry(name, bytes)
        }
        nativeJson = JSONObject().put("schema", 1).put("artifact", "office_native").put("abi", "arm64-v8a")
            .put("android_api", 26).put("source_commit", "a".repeat(40)).put("libraries", JSONArray(libraryEntries))
        publishManifests()
        writeApk()
    }

    @After fun cleanup() { root.deleteRecursively() }

    private fun entry(path: String, bytes: ByteArray) = JSONObject().put("path", path).put("size", bytes.size)
        .put("sha256", DocumentOfficeRuntimeResources.sha256(bytes))

    private fun publishManifests() {
        files["office/manifest.json"] = resourceJson.toString().toByteArray()
        nativeJson.put("resource_manifest_sha256", DocumentOfficeRuntimeResources.sha256(files.getValue("office/manifest.json")))
        files["office/native-manifest.json"] = nativeJson.toString().toByteArray()
    }

    private fun writeApk(compressed: String? = null) {
        ZipOutputStream(apk.outputStream()).use { zip ->
            files.forEach { (path, bytes) ->
                val entry = ZipEntry("assets/$path")
                if (path != compressed) {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry); zip.write(bytes); zip.closeEntry()
            }
        }
    }

    private fun prepare() = DocumentOfficeRuntimeResources(privateRoot) { path -> files.getValue(path).inputStream() }
        .prepare(apk, libraries)

    @Test fun `complete extraction is reusable and font cache follows the real application directory`() {
        val prepared = prepare()
        assertTrue(File(prepared.data, ".complete").isFile)
        assertArrayEquals(files.getValue("unpack/program/offapi.rdb"), File(prepared.data, "program/offapi.rdb").readBytes())
        val config = File(prepared.data, "etc/fonts/fonts.conf").readText()
        assertTrue(config.contains(File(prepared.cache, "fontconfig").absolutePath))
        assertFalse(config.contains("/data/data/com.kiyori/fontconfig"))
        assertTrue(File(prepared.data, "profile/user/fonts/opens___.ttf").isFile)
        assertFalse(File(prepared.data, "user/fonts").exists())
        assertFalse(File(prepared.data, "share/registry/main.xcd").exists())
        assertEquals(prepared, prepare())
        assertEquals(1, privateRoot.listFiles()!!.count { it.isDirectory })
    }

    @Test fun `native and resource identity and manifest hash must match before extraction`() {
        nativeJson.put("source_commit", "b".repeat(40)); publishManifests()
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        nativeJson.put("source_commit", "a".repeat(40)).put("resource_manifest_sha256", "0".repeat(64))
        files["office/native-manifest.json"] = nativeJson.toString().toByteArray()
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        assertFalse(privateRoot.exists())
    }

    @Test fun `missing or corrupted native dependency prevents publication`() {
        File(libraries, "libnss3.so").writeText("corrupt")
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        assertFalse(privateRoot.exists())
        val entries = nativeJson.getJSONArray("libraries")
        entries.remove(0); publishManifests()
        assertThrows(IllegalArgumentException::class.java) { prepare() }
    }

    @Test fun `compressed or tampered direct apk asset is rejected`() {
        writeApk(compressed = "program/services.rdb")
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        files["program/services.rdb"] = "changed".toByteArray(); writeApk()
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        assertFalse(privateRoot.exists())
    }

    @Test fun `interrupted asset copy cleans only its own staging and permits explicit resource retry`() {
        val marker = File(privateRoot, "unrelated-record").also { requireNotNull(it.parentFile).mkdirs(); it.writeText("keep") }
        val resources = DocumentOfficeRuntimeResources(privateRoot) { path ->
            if (path == "unpack/program/offapi.rdb") throw IOException("simulated read interruption")
            files.getValue(path).inputStream()
        }
        assertThrows(IOException::class.java) { resources.prepare(apk, libraries) }
        assertEquals("keep", marker.readText())
        assertEquals(0, privateRoot.listFiles()!!.count { it.isDirectory })
        assertTrue(prepare().data.isDirectory)
    }

    @Test fun `existing incomplete or corrupted resource bundle is not silently replaced`() {
        val prepared = prepare()
        File(prepared.data, ".complete").writeText("incomplete")
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        assertEquals("incomplete", File(prepared.data, ".complete").readText())
    }

    @Test fun `changed extracted bytes or font cache path are rejected on reuse`() {
        val prepared = prepare()
        val config = File(prepared.data, "etc/fonts/fonts.conf")
        val original = config.readBytes()
        config.writeText("redirect cache")
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        config.writeBytes(original)
        File(prepared.data, "program/offapi.rdb").writeText("changed")
        assertThrows(IllegalArgumentException::class.java) { prepare() }
    }

    @Test fun `traversal duplicate and reserved unpack paths are rejected before writing`() {
        val entries = resourceJson.getJSONArray("files")
        val original = entries.getJSONObject(0).getString("path")
        for (path in listOf("../outside", "/absolute", "program/../outside", "unpack/.complete", "unpack/cache/entry")) {
            entries.getJSONObject(0).put("path", path).put("unpack", path.startsWith("unpack/")); publishManifests()
            assertThrows(IllegalArgumentException::class.java) { prepare() }
        }
        entries.getJSONObject(0).put("path", original).put("unpack", false)
        entries.put(entries.getJSONObject(0)); publishManifests()
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        assertFalse(privateRoot.exists())
    }

    @Test fun `unpacked input hash mismatch leaves no complete bundle`() {
        files["unpack/profile/user/fonts/opens___.ttf"] = "bad font".toByteArray()
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        assertEquals(0, privateRoot.listFiles()!!.count { it.isDirectory })
    }

    @Test fun `symlink inside an existing bundle is rejected without touching its target`() {
        val prepared = prepare()
        val path = File(prepared.data, "program/offapi.rdb").toPath()
        Files.delete(path)
        val outside = File(root, "outside.rdb").also { it.writeBytes(files.getValue("unpack/program/offapi.rdb")) }
        try { Files.createSymbolicLink(path, outside.toPath()) }
        catch (failure: Exception) { Assume.assumeNoException("Host cannot create symbolic links", failure) }
        assertThrows(IllegalArgumentException::class.java) { prepare() }
        assertArrayEquals(files.getValue("unpack/program/offapi.rdb"), outside.readBytes())
    }
}
