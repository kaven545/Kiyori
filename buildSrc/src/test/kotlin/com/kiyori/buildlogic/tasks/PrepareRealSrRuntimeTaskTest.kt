package com.kiyori.buildlogic.tasks

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrepareRealSrRuntimeTaskTest {
    @get:Rule val folder = TemporaryFolder()
    private fun elf() = ByteBuffer.allocate(120).order(ByteOrder.LITTLE_ENDIAN).apply {
        put(byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1, 1)); putShort(18, 183); putLong(32, 64); putShort(54, 56); putShort(56, 1); putInt(64, 1); putLong(112, 16384)
    }.array()
    @Test fun packagingExcludesAllModelsAndKeepsDependenciesSeparateFromHost() {
        val project = ProjectBuilder.builder().withProjectDir(folder.newFolder()).build()
        val archive = project.file("runtime.apk")
        ZipOutputStream(archive.outputStream()).use { zip ->
            PrepareRealSrRuntimeTask.runtimeEntries.keys.forEach { name -> zip.putNextEntry(ZipEntry("assets/realsr/$name")); zip.write(elf()); zip.closeEntry() }
            zip.putNextEntry(ZipEntry("assets/realsr/models-se/x2.bin")); zip.write("weights must not ship".toByteArray()); zip.closeEntry()
        }
        val pin = project.file("source.properties").apply { writeText("bytes=${archive.length()}\nsha256=${PrepareLocalDreamRuntimeTask.sha256(archive.readBytes())}\n") }
        val notices = project.file("notices").apply { mkdirs(); resolve("NOTICE.txt").writeText("upstream") }
        val task = project.tasks.register("prepareRealSr", PrepareRealSrRuntimeTask::class.java).get()
        task.sourceLock.set(pin); task.noticesDirectory.set(notices); task.archiveCache.set(archive)
        task.assetsDirectory.set(project.file("assets")); task.librariesDirectory.set(project.file("jni")); task.prepare()
        assertEquals(setOf("libkiyori_realsr.so", "libkiyori_realcugan.so", "libkiyori_mnnsr.so"), project.file("jni/arm64-v8a").list()!!.toSet())
        val mnn = project.file("assets/image_processing/runtime/libMNN.so.gzip")
        assertTrue(mnn.isFile)
        assertArrayEquals(elf(), java.util.zip.GZIPInputStream(mnn.inputStream()).use { it.readBytes() })
        assertFalse(project.file("assets/image_processing/runtime/libMNN.so").exists())
        assertFalse(project.file("jni/arm64-v8a/libMNN.so").exists())
        assertFalse(project.file("assets").walkTopDown().any { it.extension in listOf("bin", "param", "mnn") })
        assertFalse("AGP auto-inflates .gz assets", project.file("assets").walkTopDown().any { it.extension == "gz" })
        val before = project.file("jni/arm64-v8a/libkiyori_realsr.so").readBytes()
        archive.appendBytes(byteArrayOf(0))
        assertThrows(IllegalStateException::class.java) { task.prepare() }
        assertArrayEquals(before, project.file("jni/arm64-v8a/libkiyori_realsr.so").readBytes())
    }
}
