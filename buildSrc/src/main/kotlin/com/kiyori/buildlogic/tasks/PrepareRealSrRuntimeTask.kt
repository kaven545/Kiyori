package com.kiyori.buildlogic.tasks

import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.zip.ZipFile
import java.util.zip.GZIPOutputStream
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.*
import org.gradle.work.DisableCachingByDefault

/** 原生可执行程序安装在 nativeLibraryDir；依赖隔离在私有目录，不覆盖宿主 MNN。 */
@DisableCachingByDefault(because = "Extracts a checksum-pinned third-party native distribution")
abstract class PrepareRealSrRuntimeTask : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val sourceLock: RegularFileProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val noticesDirectory: DirectoryProperty
    @get:Internal abstract val archiveCache: RegularFileProperty
    @get:OutputDirectory abstract val librariesDirectory: DirectoryProperty
    @get:OutputDirectory abstract val assetsDirectory: DirectoryProperty

    @TaskAction fun prepare() {
        val pins = Properties().apply { sourceLock.get().asFile.inputStream().use(::load) }
        val size = pins.getProperty("bytes").toLong()
        val sha = pins.getProperty("sha256")
        val archive = archiveCache.get().asFile
        if (!archive.isFile) {
            archive.parentFile.mkdirs()
            val pending = File(archive.parentFile, "${archive.name}.download")
            try {
                val url = URI(pins.getProperty("url")).toURL()
                require(url.protocol == "https" && url.host == "github.com")
                url.openConnection().apply { connectTimeout = 30_000; readTimeout = 60_000 }.getInputStream().use { input ->
                    pending.outputStream().use { output ->
                        val buffer = ByteArray(128 * 1024); var total = 0L
                        while (true) { val count = input.read(buffer); if (count < 0) break
                            total += count; check(total <= size); output.write(buffer, 0, count) }
                    }
                }
                PrepareLocalDreamRuntimeTask.verifyArchive(pending, size, sha)
                Files.move(pending.toPath(), archive.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally { Files.deleteIfExists(pending.toPath()) }
        }
        PrepareLocalDreamRuntimeTask.verifyArchive(archive, size, sha)
        val libs = librariesDirectory.get().asFile
        val assets = assetsDirectory.get().asFile
        check(!libs.exists() || libs.deleteRecursively()); check(!assets.exists() || assets.deleteRecursively())
        val runtime = assets.resolve("image_processing/runtime").apply { mkdirs() }
        val hashes = mutableListOf<String>()
        ZipFile(archive).use { zip ->
            runtimeEntries.forEach { (name, destination) ->
                val info = requireNotNull(zip.getEntry("assets/realsr/$name"))
                check(!info.isDirectory && info.size in 1..40_000_000)
                val bytes = zip.getInputStream(info).use { it.readBytes() }
                check(bytes.size.toLong() == info.size)
                PrepareLocalDreamRuntimeTask.verifyArm64Elf(bytes)
                val executable = destination.startsWith("lib/")
                // AGP 会把以 .gz 结尾的 assets 自动解压并去掉后缀；用 .gzip 保持独立压缩数据身份。
                val file = if (executable) libs.resolve(destination.removePrefix("lib/")) else runtime.resolve("$destination.gzip")
                file.parentFile.mkdirs()
                if (executable) file.writeBytes(bytes) else {
                    // 私有依赖保持为不可直接加载的压缩数据，只有独立进程准备阶段才能校验并展开。
                    GZIPOutputStream(file.outputStream()).use { it.write(bytes) }
                    hashes += "${PrepareLocalDreamRuntimeTask.sha256(bytes)} $destination"
                }
            }
        }
        runtime.resolve("SHA256SUMS").writeText(hashes.sorted().joinToString("\n", postfix = "\n"), Charsets.UTF_8)
        noticesDirectory.get().asFile.copyRecursively(assets.resolve("image_processing/licenses"), overwrite = false)
        sourceLock.get().asFile.copyTo(assets.resolve("image_processing/licenses/source.properties"))
    }

    companion object {
        internal val runtimeEntries = linkedMapOf(
            "realsr-ncnn" to "lib/arm64-v8a/libkiyori_realsr.so",
            "realcugan-ncnn" to "lib/arm64-v8a/libkiyori_realcugan.so",
            "mnnsr-ncnn" to "lib/arm64-v8a/libkiyori_mnnsr.so",
        ) + listOf("libncnn.so", "libomp.so", "libc++_shared.so", "libMNN.so", "libMNNOpenCV.so",
            "libMNN_CL.so", "libMNN_Express.so", "libMNN_Vulkan.so", "libdiffusion.so", "libmnncore.so").associateWith { it }
    }
}
