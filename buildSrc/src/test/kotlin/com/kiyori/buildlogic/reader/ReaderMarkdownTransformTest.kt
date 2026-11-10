package com.kiyori.buildlogic.reader

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes

class ReaderMarkdownTransformTest {
    private fun archive(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { buffer ->
        ZipOutputStream(buffer).use { zip -> entries.forEach { (name, bytes) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
        } }
    }.toByteArray()

    private fun entries(bytes: ByteArray): Map<String, ByteArray> = buildMap {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) { val entry = zip.nextEntry ?: break; put(entry.name, zip.readBytes()) }
        }
    }

    private fun nodeReference(name: String): ByteArray = ClassWriter(0).apply {
        visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null)
        visitField(Opcodes.ACC_PUBLIC, "node", "Lorg/commonmark/node/Node;", null, null).visitEnd()
        visitEnd()
    }.toByteArray()

    @Test fun `AAR preserves resources and Android class identity while parser references move`() {
        val classes = archive(mapOf("io/noties/markwon/Markwon.class" to nodeReference("io/noties/markwon/Markwon")))
        val resources = "<resources><item name=\"markwon_drawables_scheduler\" type=\"id\"/></resources>".toByteArray()
        val input = archive(mapOf("classes.jar" to classes, "res/values/values.xml" to resources,
            "AndroidManifest.xml" to "original manifest".toByteArray(), "META-INF/LICENSE" to "original license".toByteArray()))
        val output = entries(ReaderMarkdownTransform.relocate(input))
        assertArrayEquals(resources, output.getValue("res/values/values.xml"))
        assertArrayEquals("original license".toByteArray(), output.getValue("META-INF/LICENSE"))
        val code = entries(output.getValue("classes.jar")).getValue("io/noties/markwon/Markwon.class")
        assertTrue(code.toString(Charsets.ISO_8859_1).contains("io/legado/embedded/commonmark/node/Node"))
        assertFalse(code.toString(Charsets.ISO_8859_1).contains("Lorg/commonmark/"))
        assertArrayEquals(ReaderMarkdownTransform.relocate(input), ReaderMarkdownTransform.relocate(input))
    }

    @Test fun `parser entry names move and traversal input fails`() {
        val input = archive(mapOf("org/commonmark/node/Node.class" to nodeReference("org/commonmark/node/Node")))
        assertTrue(entries(ReaderMarkdownTransform.relocate(input)).containsKey("io/legado/embedded/commonmark/node/Node.class"))
        assertThrows(IllegalArgumentException::class.java) {
            ReaderMarkdownTransform.relocate(archive(mapOf("../secret" to byteArrayOf(1))))
        }
    }
}
