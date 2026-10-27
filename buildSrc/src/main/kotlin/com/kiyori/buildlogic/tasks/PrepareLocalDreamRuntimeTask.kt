package com.kiyori.buildlogic.tasks

import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/** 独立进程制品不与 MNNWrapper 链接；只有固定发布包中的明确白名单进入 APK。 */
@DisableCachingByDefault(because = "Verifies and extracts a pinned third-party native distribution.")
abstract class PrepareLocalDreamRuntimeTask : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val sourceLock: RegularFileProperty
    @get:Internal abstract val archiveCache: RegularFileProperty
    @get:OutputDirectory abstract val librariesDirectory: DirectoryProperty
    @get:OutputDirectory abstract val assetsDirectory: DirectoryProperty

    @TaskAction fun prepare() {
        val pins = Properties().apply { sourceLock.get().asFile.inputStream().use(::load) }
        fun pin(key: String) = requireNotNull(pins.getProperty(key))
        val archive = archiveCache.get().asFile
        if (!archive.isFile) {
            archive.parentFile.mkdirs()
            val pending = File(archive.parentFile, "${archive.name}.download")
            try {
                val url = URI(pin("url")).toURL()
                check(url.protocol == "https" && url.host == "github.com")
                url.openConnection().apply { connectTimeout = 30_000; readTimeout = 60_000 }.getInputStream().use { input ->
                    pending.outputStream().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            check(total <= pin("bytes").toLong()) { "Local Dream distribution exceeds pinned size" }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                verifyArchive(pending, pin("bytes").toLong(), pin("sha256"))
                Files.move(pending.toPath(), archive.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally { Files.deleteIfExists(pending.toPath()) }
        }
        verifyArchive(archive, pin("bytes").toLong(), pin("sha256"))
        val libraries = librariesDirectory.get().asFile
        val assets = assetsDirectory.get().asFile
        check(!libraries.exists() || libraries.deleteRecursively())
        check(!assets.exists() || assets.deleteRecursively())
        val runtime = assets.resolve("local_image/runtime").apply { mkdirs() }
        val notices = assets.resolve("local_image/licenses").apply { mkdirs() }
        val hashes = mutableListOf<String>()
        ZipFile(archive).use { zip ->
            val entries = linkedMapOf(
                "lib/arm64-v8a/libstable_diffusion_core.so" to libraries.resolve("arm64-v8a/libstable_diffusion_core.so"),
                "lib/arm64-v8a/libdit_engine.so" to libraries.resolve("arm64-v8a/libdit_engine.so"),
            )
            val qnn = mutableListOf("libQnnHtp.so", "libQnnSystem.so")
            listOf(68, 69, 73, 75, 79, 81, 85).forEach { arch ->
                qnn += listOf("libQnnHtpV$arch.so", "libQnnHtpV${arch}Skel.so", "libQnnHtpV${arch}Stub.so")
            }
            qnn.forEach { entries["assets/qnnlibs/$it"] = runtime.resolve(it) }
            listOf(79, 81, 85).forEach { entries["assets/ditlibs/libggml-htp-v$it.so"] = runtime.resolve("libggml-htp-v$it.so") }
            listOf("LICENSE.pdf", "NOTICE.txt", "QNN_NOTICE.txt", "SHA256SUMS").forEach {
                // 保留上游原名，同时避免合并 assets 时覆盖 Kiyori 自己的归属说明。
                entries["assets/licenses/qnn-2.51.0.260929/$it"] = notices.resolve("qnn-2.51.0.260929/$it")
            }
            entries.forEach { (name, destination) ->
                val entry = requireNotNull(zip.getEntry(name)) { "Missing pinned runtime component: $name" }
                check(!entry.isDirectory && entry.size in 1..80_000_000)
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                check(bytes.size.toLong() == entry.size)
                if (name.startsWith("lib/") || name.endsWith("Stub.so") || name.endsWith("libQnnHtp.so") || name.endsWith("libQnnSystem.so"))
                    verifyArm64Elf(bytes)
                destination.parentFile.mkdirs()
                destination.writeBytes(bytes)
                if (destination.parentFile == runtime) hashes += "${sha256(bytes)} ${destination.name}"
            }
        }
        runtime.resolve("SHA256SUMS").writeText(hashes.sorted().joinToString("\n", postfix = "\n"), Charsets.UTF_8)
        notices.resolve("source.properties").writeBytes(sourceLock.get().asFile.readBytes())
    }

    companion object {
        internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        internal fun verifyArchive(file: File, size: Long, expected: String) {
            check(file.length() == size) { "Local Dream distribution size mismatch" }
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input -> val buffer = ByteArray(128 * 1024)
                while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) } }
            check(digest.digest().joinToString("") { "%02x".format(it) } == expected) { "Local Dream distribution SHA-256 mismatch" }
        }
        internal fun verifyArm64Elf(bytes: ByteArray) {
            check(bytes.size >= 64 && bytes.take(7) == listOf(0x7f, 0x45, 0x4c, 0x46, 2, 1, 1).map(Int::toByte)) { "Expected ELF64 little-endian" }
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            check(data.getShort(18).toInt() == 183) { "Expected AArch64" }
            val offset = data.getLong(32)
            val stride = data.getShort(54).toInt() and 65535
            val count = data.getShort(56).toInt() and 65535
            check(stride >= 56 && count in 1..128 && offset >= 64 && offset + stride.toLong() * count <= bytes.size)
            var loads = 0
            repeat(count) { index -> val start = (offset + index * stride).toInt()
                if (data.getInt(start) == 1) { loads++; check(data.getLong(start + 48) >= 16384) { "Native runtime requires 16 KB LOAD alignment" } } }
            check(loads > 0)
        }
    }
}
