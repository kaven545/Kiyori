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
        val host = target["code_host"] as? Map<*, *>
        if (host?.get("name") != "libcodexcode_host.so" || !sha.matches(host["sha256"].toString())) {
            throw GradleException("Missing code mode host lock")
        }
        val expected = mapOf("libcodex_cli.so" to target["binary_sha256"], "libcodexcode_host.so" to host["sha256"])
        if (requireBundledBinary.get() || files.isNotEmpty()) {
            if (files.size != expected.size || files.map { it.name }.toSet() != expected.keys) {
                throw GradleException("Expected only the CLI and code mode host. Run tools/android/prepare_codex_runtime.py")
            }
        }
        val lockDigest = sha256(lock.readBytes())
        val digests = files.associate { file ->
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            val hex = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
            if (expected[file.name] != hex) throw GradleException("Codex digest mismatch for ${file.name}")
            file.name to hex
        }
        val binaryDigest = digests["libcodex_cli.so"] ?: "not_bundled"
        val hostDigest = digests["libcodexcode_host.so"] ?: "not_bundled"
        val stamp = verificationStamp.get().asFile
        stamp.parentFile.mkdirs()
        stamp.writeText("lock_sha256=$lockDigest\nbinary_sha256=$binaryDigest\nhost_sha256=$hostDigest\n", Charsets.UTF_8)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
