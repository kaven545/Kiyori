package com.kiyori.buildlogic.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.*
import org.gradle.process.ExecOperations
import javax.inject.Inject

/** protoc 本身不依赖 AGP DSL，避免旧 protobuf 插件对 BaseExtension 的强制类型转换。 */
abstract class GenerateWebToAppProtoTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val compiler: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val definitions: RegularFileProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty
    @TaskAction fun generate() {
        val binary = compiler.get().asFile
        check(binary.setExecutable(true) || binary.canExecute()) { "protoc is not executable" }
        val root = sources.get().asFile
        val target = output.get().asFile.apply { mkdirs() }
        val include = target.resolve("_include").apply { mkdirs() }
        java.util.zip.ZipFile(definitions.get().asFile).use { zip ->
            zip.entries().asSequence().filter { it.name.startsWith("google/protobuf/") && it.name.endsWith(".proto") }.forEach { entry ->
                val file = include.resolve(entry.name).apply { parentFile.mkdirs() }
                zip.getInputStream(entry).use { input -> file.outputStream().use { input.copyTo(it) } }
            }
        }
        exec.exec {
            commandLine(listOf(binary.absolutePath, "--proto_path=${root.absolutePath}", "--proto_path=${include.absolutePath}", "--java_out=lite:${target.absolutePath}") +
                root.walkTopDown().filter { it.isFile && it.extension == "proto" }.sortedBy { it.path }.map { it.absolutePath }.toList())
        }.assertNormalExitValue()
    }
}
