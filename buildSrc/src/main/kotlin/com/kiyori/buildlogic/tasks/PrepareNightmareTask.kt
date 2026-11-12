package com.kiyori.buildlogic.tasks

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.process.ExecOperations

/** 原版源码只读；来源核验和兼容变换统一生成至模块 build 目录。 */
@CacheableTask
abstract class PrepareNightmareTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val script: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val uiScript: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceLock: RegularFileProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val originalSources: DirectoryProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val foxletSources: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val nativeArchive: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val nativeScript: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val nativeLock: RegularFileProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val nativeInputs: DirectoryProperty
    @get:Input abstract val pythonExecutable: Property<String>
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty
    @get:OutputDirectory val testDirectory: DirectoryProperty = project.objects.directoryProperty().convention(outputDirectory.dir("../test/java"))
    @get:OutputDirectory val nativeDirectory: DirectoryProperty = project.objects.directoryProperty().convention(outputDirectory.dir("../native-source"))

    @TaskAction fun prepare() {
        exec.exec {
            commandLine(pythonExecutable.get(), "-B", script.get().asFile.absolutePath,
                "stage", "--output", outputDirectory.get().asFile.absolutePath)
        }.assertNormalExitValue()
    }
}
