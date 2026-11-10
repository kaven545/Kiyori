package com.kiyori.buildlogic.reader

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.HexFormat
import java.util.TreeMap
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.gradle.api.artifacts.transform.CacheableTransform
import org.gradle.api.artifacts.transform.InputArtifact
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.attributes.Attribute
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

/** 只改变固定阅读制品中的 CommonMark 包引用，AAR 的原版资源与 Android 身份完整保留。 */
@CacheableTransform
abstract class ReaderMarkdownTransform : TransformAction<TransformParameters.None> {
    @get:InputArtifact
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val inputArtifact: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val input = inputArtifact.get().asFile
        val bytes = input.readBytes()
        val digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        require(digest == hashes[input.name]) { "Unexpected reader Markdown artifact: ${input.name}" }
        outputs.file(input.name).writeBytes(relocate(bytes))
    }

    companion object {
        val attribute: Attribute<String> = Attribute.of("com.kiyori.reader.commonmark", String::class.java)
        val modules = listOf("io.noties.markwon:core", "io.noties.markwon:html",
            "io.noties.markwon:image-glide", "io.noties.markwon:ext-tables",
            "com.atlassian.commonmark:commonmark", "com.atlassian.commonmark:commonmark-ext-gfm-tables")
        private val hashes = mapOf(
            "core-4.6.2.aar" to "29e4c1de9aefa3d3c7f8a7948ba24c3696adc34b29e3d7d106eb35e8fa2c85fd",
            "html-4.6.2.aar" to "3a4b9a90ab0fac05087bf65cab6d2c7db8651a51b2f6fb91ad19c0f606a6a02f",
            "image-glide-4.6.2.aar" to "e3692c93c4ef200b380389f21e311021aeb39e3d3dd671cd33bed1e6203cf8b1",
            "ext-tables-4.6.2.aar" to "8ae267e82d66026b815cfc00a53f8262e775b585377825dca651912edbcf5759",
            "commonmark-0.13.0.jar" to "fd38aecef680649894ffd7b434e10081fc609e260c63e16c4323a3eaa2a9f096",
            "commonmark-ext-gfm-tables-0.13.0.jar" to "b4709a5149cd3cbfb9762216955ba0576abc88b52973b30dd6f697a7a6290d15",
        )
        private val remapper = object : Remapper(Opcodes.ASM9) {
            override fun map(internalName: String): String = if (internalName.startsWith("org/commonmark/"))
                "io/legado/embedded/commonmark/" + internalName.removePrefix("org/commonmark/") else internalName
        }

        internal fun relocate(bytes: ByteArray): ByteArray {
            val entries = TreeMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val name = entry.name
                    require(!name.startsWith('/') && name.split('/').none { it == ".." }) { "Unsafe archive entry" }
                    val value = input.readBytes()
                    val content = when {
                        name == "classes.jar" || name.startsWith("libs/") && name.endsWith(".jar") -> relocate(value)
                        name.endsWith(".class") -> {
                            val writer = ClassWriter(0)
                            ClassReader(value).accept(ClassRemapper(writer, remapper), 0)
                            writer.toByteArray()
                        }
                        else -> value
                    }
                    require(entries.put(remapper.map(name), content) == null) { "Duplicate archive entry: $name" }
                }
            }
            val buffer = ByteArrayOutputStream()
            ZipOutputStream(buffer).use { output ->
                entries.forEach { (name, content) ->
                    output.putNextEntry(ZipEntry(name).apply {
                        setTimeLocal(LocalDateTime.of(1980, 1, 1, 0, 0))
                        method = ZipEntry.STORED
                        size = content.size.toLong()
                        crc = CRC32().apply { update(content) }.value
                    })
                    output.write(content)
                    output.closeEntry()
                }
            }
            return buffer.toByteArray()
        }
    }
}
