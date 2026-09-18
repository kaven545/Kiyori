package com.kiyori.buildlogic.tasks

import groovy.json.JsonOutput
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrepareOfficeRuntimeTaskTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun hash(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    private fun json(file: File, data: Any) { file.parentFile.mkdirs(); file.writeText(JsonOutput.toJson(data)) }
    private fun row(file: File, path: String) = mapOf("path" to path, "size" to file.length(), "sha256" to hash(file))

    private fun fixture(): PrepareOfficeRuntimeTask {
        val project = ProjectBuilder.builder().withProjectDir(temporary.root).build()
        val runtime = temporary.newFolder("runtime")
        val assets = runtime.resolve("assets").apply { mkdir() }
        val core = runtime.resolve("jniLibs/arm64-v8a/liblo-native-code.so").apply { parentFile.mkdirs(); writeText("core fixture") }
        val resource = assets.resolve("program/unorc").apply { parentFile.mkdirs(); writeText("registry fixture") }
        val cpp = temporary.newFile("libc++_shared.so").apply { writeText("player fixture") }
        val player = temporary.newFile("player.aar")
        ZipOutputStream(player.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("jni/arm64-v8a/libc++_shared.so")); zip.write(cpp.readBytes()); zip.closeEntry()
        }
        val lock = temporary.newFile("lock.json")
        json(lock, mapOf("commit" to "fixed-source", "abi" to "arm64-v8a", "android_api" to 26,
            "source_patch" to mapOf("sha256" to "fixed-patch"),
            "native_outputs" to listOf("liblo-native-code.so", "libc++_shared.so")))
        val resourceManifest = assets.resolve("office/manifest.json")
        json(resourceManifest, mapOf("schema" to 1, "artifact" to "office_resources", "application_id" to "com.kiyori",
            "source_patches" to listOf(mapOf("sha256" to "fixed-patch")),
            "source_commit" to "fixed-source", "files" to listOf(row(resource, "program/unorc"))))
        json(assets.resolve("office/native-manifest.json"), mapOf("schema" to 1, "artifact" to "office_native",
            "source_commit" to "fixed-source", "abi" to "arm64-v8a", "android_api" to 26,
            "resource_manifest_sha256" to hash(resourceManifest), "player_aar_sha256" to hash(player),
            "libraries" to listOf(row(core, core.name), row(cpp, cpp.name))))
        return project.tasks.register("prepareOffice", PrepareOfficeRuntimeTask::class.java).get().apply {
            runtimeDirectory.set(runtime); sourceLock.set(lock); playerArchive.set(player)
            assetsDirectory.set(temporary.root.resolve("generated/assets"))
            librariesDirectory.set(temporary.root.resolve("generated/libs"))
        }
    }
    @Test fun copiesVerifiedInputsWithoutSecondCppOwner() {
        val task = fixture(); task.prepare()
        assertEquals("registry fixture", task.assetsDirectory.file("program/unorc").get().asFile.readText())
        assertTrue(task.librariesDirectory.file("arm64-v8a/liblo-native-code.so").get().asFile.isFile)
        assertFalse(task.librariesDirectory.file("arm64-v8a/libc++_shared.so").get().asFile.exists())
    }
    @Test fun damagedInputDoesNotReplaceExistingGeneratedOutput() {
        val task = fixture(); task.prepare()
        task.runtimeDirectory.file("assets/program/unorc").get().asFile.writeText("corrupt")
        assertThrows(IllegalStateException::class.java) { task.prepare() }
        assertEquals("registry fixture", task.assetsDirectory.file("program/unorc").get().asFile.readText())
    }
    @Test fun additionalLibraryCannotSilentlyJoinPackage() {
        val task = fixture()
        task.runtimeDirectory.file("jniLibs/arm64-v8a/extra.so").get().asFile.writeText("unexpected")
        assertThrows(IllegalStateException::class.java) { task.prepare() }
        assertFalse(task.assetsDirectory.get().asFile.exists())
    }
    @Test fun changedPlayerArchiveRejectsStaleCoreBinding() {
        val task = fixture()
        task.playerArchive.get().asFile.appendText("changed")
        assertThrows(IllegalStateException::class.java) { task.prepare() }
        assertFalse(task.assetsDirectory.get().asFile.exists())
    }
    @Test fun changedPatchCannotReuseOldRuntimeEvenAtSameSourceCommit() {
        val task = fixture()
        val lock = task.sourceLock.get().asFile
        lock.writeText(lock.readText().replace("fixed-patch", "changed-patch"))
        assertThrows(IllegalStateException::class.java) { task.prepare() }
        assertFalse(task.assetsDirectory.get().asFile.exists())
    }
}
