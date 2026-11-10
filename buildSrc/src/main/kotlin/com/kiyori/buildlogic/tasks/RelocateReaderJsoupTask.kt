package com.kiyori.buildlogic.tasks

import com.kiyori.buildlogic.reader.RelocateReaderJsoup
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** 阅读保留旧解析语义；宿主的新版 Jsoup 不被替换或降级。 */
@CacheableTask
abstract class RelocateReaderJsoupTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jsoupJar: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val xpathJar: RegularFileProperty

    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @TaskAction
    fun relocate() {
        val output = outputJar.get().asFile.toPath()
        Files.createDirectories(output.parent)
        // 失败不能留下可被后续打包误用的半份 JAR；只替换完整、校验后的结果。
        val staging = Files.createTempFile(output.parent, "reader-parser-", ".pending")
        try {
            Files.delete(staging)
            RelocateReaderJsoup.main(arrayOf(
                jsoupJar.get().asFile.absolutePath,
                xpathJar.get().asFile.absolutePath,
                staging.toString(),
            ))
            Files.move(staging, output, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(staging)
        }
    }
}
