package com.kiyori.buildlogic.tasks
import org.gradle.api.*
import org.gradle.api.file.*
import org.gradle.api.tasks.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat
abstract class GenerateShellStringsTask : DefaultTask() {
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
        val windows = System.getProperty("os.name").lowercase().contains("windows")
        val python = listOf(project.rootProject.file(if (windows) ".venv/Scripts/python.exe" else ".venv/bin/python").absolutePath)
        val pb = ProcessBuilder(
            python + listOf(
                script.get().asFile.absolutePath,
                "--synced-src", syncedSrcDir.get().asFile.absolutePath,
                "--also-scan", overridesDir.get().asFile.absolutePath,
                "--app-i18n", i18nDir.get().asFile.absolutePath,
                "--out", outDir.get().asFile.absolutePath,
            )
        )
        pb.redirectErrorStream(true)
        val proc = pb.start()
        val log = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        logger.lifecycle(log.trim())
        if (code != 0) {
            throw GradleException("generateShellStrings failed ($code)")
        }
    }
}
