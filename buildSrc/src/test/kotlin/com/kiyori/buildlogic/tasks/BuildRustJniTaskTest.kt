package com.kiyori.buildlogic.tasks

import java.io.File
import java.nio.file.Files
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BuildRustJniTaskTest {
    @Test
    fun invalidNativeInputsPreservePreviousOutputBeforeInvokingCargo() {
        val root = Files.createTempDirectory("rust-jni-task").toFile()
        try {
            val project = ProjectBuilder.builder().withProjectDir(root).build()
            val task = project.tasks.register("compileRuntime", BuildRustJniTask::class.java).get()
            val output = File(root, "generated/arm64-v8a/previous.so").apply {
                parentFile.mkdirs()
                writeText("previous-verified-build")
            }
            task.outputDirectory.set(File(root, "generated"))
            task.rustTarget.set("aarch64-linux-android")
            task.androidApiLevel.set(26)
            task.ndkDirectory.set(File(root, "missing-ndk"))
            for (name in listOf("../escape", "kiyori/runtime", "kiyori_runtime_jni")) {
                task.libraryName.set(name)
                assertThrows(IllegalStateException::class.java) { task.build() }
                assertEquals("previous-verified-build", output.readText())
            }
            val osName = System.getProperty("os.name").lowercase()
            val hostTag = when {
                osName.contains("windows") -> "windows-x86_64"
                osName.contains("linux") -> "linux-x86_64"
                else -> "darwin-x86_64"
            }
            val suffix = if (osName.contains("windows")) ".cmd" else ""
            File(root, "missing-ndk/toolchains/llvm/prebuilt/$hostTag/bin/aarch64-linux-android26-clang$suffix").apply {
                parentFile.mkdirs()
                writeText("not-executed")
            }
            // 只有 linker 仍不足以编译 C 依赖，缺少 NDK 归档器时保留上次产物。
            assertThrows(IllegalStateException::class.java) { task.build() }
            assertEquals("previous-verified-build", output.readText())
        } finally {
            root.deleteRecursively()
        }
    }
}
