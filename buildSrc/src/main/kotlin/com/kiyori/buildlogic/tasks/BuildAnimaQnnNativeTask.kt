package com.kiyori.buildlogic.tasks

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault

/** 从固定Local Dream输入构建统一core与显式大画布执行档；Harem仍保持独立组件。 */
@DisableCachingByDefault(because = "Builds pinned native sources with the selected Android toolchain.")
abstract class BuildAnimaQnnNativeTask @Inject constructor(private val execOperations: ExecOperations) : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDirectory: DirectoryProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val attentionSourceDirectory: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val toolchainsFile: RegularFileProperty
    @get:Input abstract val pythonExecutable: Property<String>
    @get:Input abstract val cmakeExecutable: Property<String>
    @get:Input abstract val ninjaExecutable: Property<String>
    @get:Internal abstract val repositoryDirectory: DirectoryProperty
    @get:Internal abstract val sdkDirectory: DirectoryProperty
    @get:Internal abstract val ndkDirectory: DirectoryProperty
    @get:OutputDirectory abstract val librariesDirectory: DirectoryProperty
    @get:OutputDirectory abstract val assetsDirectory: DirectoryProperty

    @TaskAction fun build() {
        execOperations.exec {
            workingDir(repositoryDirectory.get().asFile)
            executable(pythonExecutable.get())
            args("-B", sourceDirectory.file("build_native.py").get().asFile.absolutePath,
                "--repository", repositoryDirectory.get().asFile.absolutePath,
                "--sdk", sdkDirectory.get().asFile.absolutePath,
                "--ndk", ndkDirectory.get().asFile.absolutePath,
                "--cmake", cmakeExecutable.get(),
                "--jni-output", librariesDirectory.get().asFile.absolutePath,
                "--assets-output", assetsDirectory.get().asFile.absolutePath)
            if (ninjaExecutable.get().isNotBlank()) args("--ninja", ninjaExecutable.get())
        }.assertNormalExitValue()
        val binary = librariesDirectory.get().asFile.resolve("arm64-v8a/libkiyori_anima_core.so")
        check(binary.isFile) { "Anima native profile was not produced" }
        PrepareLocalDreamRuntimeTask.verifyArm64Elf(binary.readBytes())
        check(assetsDirectory.get().asFile.resolve("local_image/anima_native/source.json").isFile) {
            "Anima native source identity was not produced"
        }
        execOperations.exec {
            workingDir(repositoryDirectory.get().asFile)
            executable(pythonExecutable.get())
            args("-B", sourceDirectory.file("build_flexible_runtime.py").get().asFile.absolutePath,
                "--repository", repositoryDirectory.get().asFile.absolutePath,
                "--ndk", ndkDirectory.get().asFile.absolutePath,
                "--jni-output", librariesDirectory.get().asFile.absolutePath,
                "--assets-output", assetsDirectory.get().asFile.absolutePath)
        }.assertNormalExitValue()
        val client = librariesDirectory.get().asFile.resolve("arm64-v8a/libkiyori_attention_client.so")
        check(client.isFile) { "Anima flexible attention client was not produced" }
        PrepareLocalDreamRuntimeTask.verifyArm64Elf(client.readBytes())
        val flexibleAssets = assetsDirectory.get().asFile.resolve("local_image/anima_flexible")
        check(flexibleAssets.resolve("source.json").isFile &&
            flexibleAssets.resolve("libkiyori_hmx_skel.so.gzip").isFile) {
            "Anima flexible runtime identity or kernel was not produced"
        }
    }
}
