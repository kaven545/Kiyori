package com.kiyori.buildlogic.tasks

import java.security.MessageDigest
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

abstract class VerifyCodexRuntimeInputsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val lockFile: RegularFileProperty

    @get:Input
    abstract val requireBundledBinary: Property<Boolean>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val bundledBinaryFiles: ConfigurableFileCollection

    @get:OutputFile
    abstract val verificationStamp: RegularFileProperty

    @TaskAction
    fun verify() {
        val lock = lockFile.get().asFile
        if (!lock.isFile) {
            throw GradleException("Missing Codex runtime lock file: ${lock.absolutePath}")
        }
        val text = lock.readText(Charsets.UTF_8)
        if (!text.contains("protocol_v2_schema_sha256") || !text.contains("codex-app-server")) {
            throw GradleException("Invalid Codex runtime lock file structure: ${lock.absolutePath}")
        }
        val binaryFile = bundledBinaryFiles.files.firstOrNull { it.isFile && it.name == "libcodex_cli.so" }
        if (requireBundledBinary.get() && binaryFile == null) {
            throw GradleException("Release build requires verified libcodex_cli.so in apps/codex-runtime/src/main/jniLibs/arm64-v8a")
        }
        val lockDigest = sha256(lock.readBytes())
        val binaryDigest = binaryFile?.let { sha256(it.readBytes()) } ?: "not_bundled"
        val stamp = verificationStamp.get().asFile
        stamp.parentFile.mkdirs()
        stamp.writeText("lock_sha256=$lockDigest\nbinary_sha256=$binaryDigest\n", Charsets.UTF_8)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
