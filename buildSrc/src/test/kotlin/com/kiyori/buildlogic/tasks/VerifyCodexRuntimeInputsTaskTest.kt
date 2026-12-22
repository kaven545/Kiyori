package com.kiyori.buildlogic.tasks

import java.nio.file.Files
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifyCodexRuntimeInputsTaskTest {
    @Test fun rejectsMissingOrChangedExecutable() {
        val root = Files.createTempDirectory("codex-runtime-task").toFile()
        try {
            val task = ProjectBuilder.builder().withProjectDir(root).build().tasks
                .register("checkCodexTest", VerifyCodexRuntimeInputsTask::class.java).get()
            val lock = root.resolve("lock.json")
            val binary = root.resolve("libcodex_cli.so")
            val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
            lock.writeText(
                """{"runtime_id":"codex-app-server","cli":{"protocol_v2_schema_sha256":"$hash"},
                "android_target":{"abi":"arm64-v8a","packaged_executable_name":"libcodex_cli.so","binary_sha256":"$hash","code_host":{"name":"libcodexcode_host.so","sha256":"$hash"}}}"""
            )
            task.lockFile.set(lock)
            task.requireBundledBinary.set(true)
            task.verificationStamp.set(root.resolve("stamp"))
            task.bundledBinaryFiles.from(binary)
            assertThrows(GradleException::class.java) { task.verify() }
            binary.writeText("abc")
            assertThrows(GradleException::class.java) { task.verify() }
            val host = root.resolve("libcodexcode_host.so").apply { writeText("wrong") }
            task.bundledBinaryFiles.from(host)
            assertThrows(GradleException::class.java) { task.verify() }
            host.writeText("abc")
            task.verify()
            assertTrue(root.resolve("stamp").readText().contains(hash))
            val extra = root.resolve("libextra.so").apply { writeText("other") }
            task.bundledBinaryFiles.from(extra)
            assertThrows(GradleException::class.java) { task.verify() }
            task.bundledBinaryFiles.setFrom(binary, host)
            binary.writeText("changed")
            assertThrows(GradleException::class.java) { task.verify() }
        } finally {
            root.deleteRecursively()
        }
    }
}
