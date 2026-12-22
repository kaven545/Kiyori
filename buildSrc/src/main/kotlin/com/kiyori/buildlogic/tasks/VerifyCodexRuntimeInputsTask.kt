package com.kiyori.buildlogic.tasks

import java.security.MessageDigest
import org.gradle.api.DefaultTask
import groovy.json.JsonSlurper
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
        val document = JsonSlurper().parse(lock, "UTF-8") as? Map<*, *>
        val cli = document?.get("cli") as? Map<*, *>
        val target = document?.get("android_target") as? Map<*, *>
        val sha = Regex("[0-9a-f]{64}")
        if (document?.get("runtime_id") != "codex-app-server" ||
            !sha.matches(cli?.get("protocol_v2_schema_sha256").toString()) ||
            target?.get("abi") != "arm64-v8a" || target["packaged_executable_name"] != "libcodex_cli.so" ||
            !sha.matches(target["binary_sha256"].toString())
        ) {
            throw GradleException("Invalid Codex runtime lock file structure: ${lock.absolutePath}")
        }
        val files = bundledBinaryFiles.files.filter { it.isFile }
        if (files.size > 1 || files.any { it.name != "libcodex_cli.so" }) {
            throw GradleException("Unexpected native library in the Codex runtime")
        }
        val binaryFile = files.singleOrNull()
        if (requireBundledBinary.get() && binaryFile == null) {
            throw GradleException("Run tools/android/prepare_codex_runtime.py before building :codex-runtime")
        }
        val lockDigest = sha256(lock.readBytes())
        val binaryDigest = binaryFile?.let { it.inputStream().use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
            digest.digest().joinToString("") { byte -> "%02x".format(byte) }
        } } ?: "not_bundled"
        if (binaryFile != null && target["binary_sha256"] != binaryDigest) {
            throw GradleException("Codex executable digest does not match the lock")
        }
        val stamp = verificationStamp.get().asFile
        stamp.parentFile.mkdirs()
        stamp.writeText("lock_sha256=$lockDigest\nbinary_sha256=$binaryDigest\n", Charsets.UTF_8)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
