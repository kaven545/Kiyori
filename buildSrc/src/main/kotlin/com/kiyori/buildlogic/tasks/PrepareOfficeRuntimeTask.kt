package com.kiyori.buildlogic.tasks

import groovy.json.JsonSlurper
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/** 消费显式生成的办公候选包；不会在 Gradle 内静默下载或重新编译 LibreOffice。 */
@DisableCachingByDefault(because = "Validates local source-built office runtime bytes before copying Android inputs.")
abstract class PrepareOfficeRuntimeTask : DefaultTask() {
    private data class VerifiedInput(val file: File, val sha256: String)
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val runtimeDirectory: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val sourceLock: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val playerArchive: RegularFileProperty
    @get:OutputDirectory abstract val assetsDirectory: DirectoryProperty
    @get:OutputDirectory abstract val librariesDirectory: DirectoryProperty

    @TaskAction fun prepare() {
        val runtime = runtimeDirectory.get().asFile
        val lock = json(sourceLock.get().asFile)
        val resources = json(runtime.resolve("assets/office/manifest.json"))
        val native = json(runtime.resolve("assets/office/native-manifest.json"))
        check(resources["schema"] == 1 && resources["artifact"] == "office_resources" &&
            resources["application_id"] == "com.kiyori" && resources["source_commit"] == lock["commit"])
        val patches = listOf(lock["source_patch"]) + ((lock["additional_patches"] as? List<*>) ?: emptyList<Any>())
        check(resources["source_patches"] == patches) { "Office source patches changed; rebuild the runtime" }
        check(native["schema"] == 1 && native["artifact"] == "office_native" &&
            native["source_commit"] == lock["commit"] && native["abi"] == lock["abi"] &&
            native["android_api"] == lock["android_api"])
        check(sha256(runtime.resolve("assets/office/manifest.json")) == native["resource_manifest_sha256"]) {
            "Office resources and native manifest differ"
        }
        check(sha256(playerArchive.get().asFile) == native["player_aar_sha256"]) { "Office C++ runtime owner changed" }
        val resourcesRows = rows(resources, "files")
        val librariesRows = rows(native, "libraries")
        check(librariesRows.map { it["path"] }.toSet() == (lock["native_outputs"] as List<*>).toSet())
        val assetFiles = resourcesRows.associate { row ->
            val relative = path(row)
            check(listOf("program/", "share/", "unpack/", "office/licenses/").any(relative::startsWith))
            relative to verified(runtime.resolve("assets"), row)
        }.toMutableMap()
        for (name in listOf("manifest.json", "native-manifest.json")) {
            val file = runtime.resolve("assets/office/$name")
            assetFiles["office/$name"] = VerifiedInput(file, sha256(file))
        }
        val libraryFiles = mutableMapOf<String, VerifiedInput>()
        ZipFile(playerArchive.get().asFile).use { archive ->
            librariesRows.forEach { row ->
                val name = path(row)
                check('/' !in name && name.endsWith(".so"))
                if (name == "libc++_shared.so") {
                    val matches = archive.entries().asSequence().filter { it.name == "jni/arm64-v8a/$name" }.toList()
                    check(matches.size == 1 && matches.single().size == (row["size"] as Number).toLong())
                    check(archive.getInputStream(matches.single()).use(::sha256) == row["sha256"])
                    check(!runtime.resolve("jniLibs/arm64-v8a/$name").exists()) { "Duplicate office C++ runtime owner" }
                } else libraryFiles["arm64-v8a/$name"] = verified(runtime.resolve("jniLibs/arm64-v8a"), row)
            }
        }
        check(inventory(runtime.resolve("assets")) == assetFiles.keys) { "Unexpected office asset input" }
        check(inventory(runtime.resolve("jniLibs")) == libraryFiles.keys) { "Unexpected office native input" }
        // 校验全部输入后才替换本任务自己的生成目录，避免部分输入通过就发布半份资源。
        publish(assetsDirectory.get().asFile, assetFiles)
        publish(librariesDirectory.get().asFile, libraryFiles)
    }

    private fun publish(output: File, files: Map<String, VerifiedInput>) {
        check(!output.exists() || output.deleteRecursively()) { "Cannot clear generated office output" }
        check(output.mkdirs())
        files.forEach { (name, source) ->
            val target = output.resolve(name)
            check(target.parentFile.mkdirs() || target.parentFile.isDirectory)
            Files.copy(source.file.toPath(), target.toPath())
            check(sha256(target) == source.sha256) { "Office input changed while copying: $name" }
        }
    }
    private fun inventory(root: File): Set<String> = root.walkTopDown().onEnter {
        check(!Files.isSymbolicLink(it.toPath())) { "Office input directory must not be a link" }; true
    }.filter { it.isFile }.map {
        check(!Files.isSymbolicLink(it.toPath())) { "Office input file must not be a link" }
        it.relativeTo(root).invariantSeparatorsPath
    }.toSet()

    private fun verified(root: File, row: Map<*, *>): VerifiedInput {
        val file = root.resolve(path(row))
        check(file.isFile && file.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
        check(file.length() == (row["size"] as Number).toLong() && sha256(file) == row["sha256"]) {
            "Office input does not match manifest: ${row["path"]}"
        }
        return VerifiedInput(file, row["sha256"] as String)
    }
    private fun path(row: Map<*, *>): String {
        val value = row["path"] as String
        check(value.length in 1..512 && value.split('/').all {
            it != "." && it != ".." && it.matches(Regex("[A-Za-z0-9_.@+-]+"))
        }) { "Invalid office input path" }
        return value
    }
    private fun rows(json: Map<*, *>, key: String): List<Map<*, *>> {
        val result = (json[key] as List<*>).map { it as Map<*, *> }
        check(result.isNotEmpty() && result.map(::path).toSet().size == result.size) { "Duplicate office input" }
        return result
    }
    private fun json(file: File): Map<*, *> = JsonSlurper().parse(file, "UTF-8") as Map<*, *>
    private fun sha256(file: File): String = file.inputStream().use(::sha256)
    private fun sha256(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
