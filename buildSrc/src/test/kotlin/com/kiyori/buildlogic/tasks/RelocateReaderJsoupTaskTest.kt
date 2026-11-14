package com.kiyori.buildlogic.tasks

import java.nio.file.Files
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class RelocateReaderJsoupTaskTest {
    @Test
    fun `unexpected artifact fails before replacing published parser`() {
        val root = Files.createTempDirectory("reader-parser-test").toFile()
        val project = ProjectBuilder.builder().withProjectDir(root).build()
        val task = project.tasks.register("relocateReader", RelocateReaderJsoupTask::class.java).get()
        val original = byteArrayOf(4, 8, 16)
        val output = root.resolve("published/reader-jsoup.jar").apply { parentFile.mkdirs(); writeBytes(original) }
        task.jsoupJar.set(root.resolve("jsoup.jar").apply { writeText("untrusted input") })
        task.xpathJar.set(root.resolve("xpath.jar").apply { writeText("untrusted input") })
        task.outputJar.set(output)

        assertThrows(java.io.IOException::class.java) { task.relocate() }

        assertArrayEquals(original, output.readBytes())
        assertFalse(output.parentFile.listFiles()!!.any { it.extension == "pending" })
    }
}
