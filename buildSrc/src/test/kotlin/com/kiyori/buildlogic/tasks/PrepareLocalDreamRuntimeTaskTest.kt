package com.kiyori.buildlogic.tasks

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.gradle.testfixtures.ProjectBuilder
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

class PrepareLocalDreamRuntimeTaskTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun elf(align: Long = 16384, arch: Short = 183): ByteArray = ByteBuffer.allocate(120).order(ByteOrder.LITTLE_ENDIAN).apply {
        put(byteArrayOf(0x7f,0x45,0x4c,0x46,2,1,1)); putShort(18, arch); putLong(32, 64); putShort(54,56); putShort(56,1)
        putInt(64,1); putLong(112,align)
    }.array()
    @Test fun acceptsArm64AndRejectsOldAlignmentWrongArchitectureAndMalformedHeaders() {
        PrepareLocalDreamRuntimeTask.verifyArm64Elf(elf())
        listOf(elf(4096),elf(16384,62),elf().copyOf(70),ByteArray(64)).forEach {
            assertThrows(IllegalStateException::class.java) { PrepareLocalDreamRuntimeTask.verifyArm64Elf(it) }
        }
    }
    @Test fun digestUsesFullBytes() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", PrepareLocalDreamRuntimeTask.sha256(byteArrayOf()))
        assertNotEquals(PrepareLocalDreamRuntimeTask.sha256(elf()),PrepareLocalDreamRuntimeTask.sha256(elf(4096)))
    }
    @Test fun extractsOnlyPinnedComponentsAndRejectsCorruptCacheBeforeReplacingOutputs() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val archive = project.file("runtime.apk")
        ZipOutputStream(archive.outputStream()).use { zip ->
            fun entry(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
            listOf("libstable_diffusion_core.so", "libdit_engine.so").forEach { entry("lib/arm64-v8a/$it", elf()) }
            listOf("libQnnHtp.so", "libQnnSystem.so").forEach { entry("assets/qnnlibs/$it", elf()) }
            listOf(68, 69, 73, 75, 79, 81, 85).forEach { arch ->
                listOf("libQnnHtpV$arch.so", "libQnnHtpV${arch}Skel.so", "libQnnHtpV${arch}Stub.so").forEach {
                    entry("assets/qnnlibs/$it", if (it.endsWith("Stub.so")) elf() else "DSP fixture".toByteArray())
                }
            }
            listOf(79, 81, 85).forEach { entry("assets/ditlibs/libggml-htp-v$it.so", "DSP fixture".toByteArray()) }
            listOf("LICENSE.pdf", "NOTICE.txt", "QNN_NOTICE.txt", "SHA256SUMS").forEach {
                entry("assets/licenses/qnn-2.51.0.260929/$it", "notice fixture".toByteArray())
            }
            entry("classes.dex", "must not ship".toByteArray()); entry("lib/arm64-v8a/libextra.so", elf())
        }
        val pins = project.file("source.properties").apply { writeText("bytes=${archive.length()}\nsha256=${PrepareLocalDreamRuntimeTask.sha256(archive.readBytes())}\n") }
        val task = project.tasks.register("prepareLocalDream", PrepareLocalDreamRuntimeTask::class.java).get()
        task.sourceLock.set(pins); task.archiveCache.set(archive)
        task.librariesDirectory.set(project.file("generated/jni")); task.assetsDirectory.set(project.file("generated/assets"))
        task.prepare()
        val names = project.file("generated").walkTopDown().filter { it.isFile }.map { it.name }.toList()
        assertFalse("classes.dex" in names); assertFalse("libextra.so" in names)
        assertTrue("libggml-htp-v81.so" in names); assertTrue("QNN_NOTICE.txt" in names)
        assertFalse(project.file("generated/assets/local_image/licenses/NOTICE.txt").exists())
        assertEquals("notice fixture", project.file("generated/assets/local_image/licenses/qnn-2.51.0.260929/NOTICE.txt").readText())
        val original = project.file("generated/jni/arm64-v8a/libstable_diffusion_core.so").readBytes()
        archive.appendBytes(byteArrayOf(0))
        assertThrows(IllegalStateException::class.java) { task.prepare() }
        assertArrayEquals(original, project.file("generated/jni/arm64-v8a/libstable_diffusion_core.so").readBytes())
    }
}
