package com.kiyori.buildlogic.tasks

import java.io.ByteArrayOutputStream
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.process.ExecOperations

abstract class GenerateShellStringsTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Input
    abstract val pythonExecutable: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val script: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val i18nDir: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val syncedSrcDir: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val overridesDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val log = ByteArrayOutputStream()
        val code = exec.exec {
            commandLine(
                pythonExecutable.get(),
                script.get().asFile.absolutePath,
                "--synced-src", syncedSrcDir.get().asFile.absolutePath,
                "--also-scan", overridesDir.get().asFile.absolutePath,
                "--app-i18n", i18nDir.get().asFile.absolutePath,
                "--out", outDir.get().asFile.absolutePath,
            )
            standardOutput = log
            errorOutput = log
            isIgnoreExitValue = true
        }.exitValue
        logger.lifecycle(log.toString(Charsets.UTF_8).trim())
        if (code != 0) {
            throw GradleException("generateShellStrings failed ($code)")
        }
    }
}
