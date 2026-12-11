package com.kiyori.buildlogic.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.process.ExecOperations
import javax.inject.Inject

abstract class PrepareWebToAppTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val script: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceLock: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourcePatches: RegularFileProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val upstream: DirectoryProperty
    @get:Input abstract val python: Property<String>
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun prepare() {
        exec.exec {
            commandLine(python.get(), script.get().asFile.absolutePath, "prepare", "--output", output.get().asFile.absolutePath)
        }.assertNormalExitValue()
    }
}
