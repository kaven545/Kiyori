package com.kiyori.data.imageprocessing

import com.kiyori.runtime.imageprocessing.RealSrOptions
import com.kiyori.runtime.imageprocessing.RealSrRunner
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.Deflater
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RealSrModelsTest {
    @get:Rule val temp = TemporaryFolder()
    private fun catalog(): RealSrCatalog = RealSrCatalog.parse(File("src/main/assets/image_processing/models.json").readText())
    @Test fun allReferencePresetsHaveFixedPairedFilesAndMatchingEngines() {
        val catalog = catalog()
        assertEquals(30, catalog.models.size)
        assertEquals(setOf("realsr", "realcugan", "mnn"), catalog.models.map { it.engine }.toSet())
        assertEquals(30, catalog.models.map { it.id }.toSet().size)
        assertTrue(catalog.models.all { it.files.all { file -> file.compressedBytes > 0 && file.sha256.length == 64 } })
    }
    @Test fun rangeResumeChecksIdentityBeforeAppendingAndRetainsPartialData() {
        val catalog = catalog(); val record = catalog.models.first().files.first().copy(offset = 100, compressedBytes = 6)
        val part = temp.newFile().apply { writeText("abc") }
        var connection: FakeConnection? = null
        RealSrTransfer.receive(catalog, record, part, { false }, {}, { url ->
            FakeConnection(url, "def".toByteArray(), "bytes 103-105/${catalog.archiveBytes}").also { connection = it }
        })
        assertEquals("abcdef", part.readText()); assertEquals("bytes=103-105", connection?.getRequestProperty("Range"))
        part.writeText("abc")
        assertThrows(IllegalArgumentException::class.java) {
            RealSrTransfer.receive(catalog, record, part, { false }, {}, { url -> FakeConnection(url, "def".toByteArray(), "bytes 0-2/6") })
        }
        assertEquals("abc", part.readText())
        assertThrows(CancellationException::class.java) { RealSrTransfer.receive(catalog, record, part, { true }, {}, { error("Must not connect") }) }
    }
    @Test fun rawDeflateOutputRequiresExactLengthAndSha256() {
        val data = "fixed model data".repeat(100).toByteArray()
        val deflater = Deflater(6, true); deflater.setInput(data); deflater.finish()
        val compressed = ByteArray(data.size).let { it.copyOf(deflater.deflate(it)) }; deflater.end()
        val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        val record = RealSrFile("models-test/x2.bin", data.size.toLong(), sha, 10, compressed.size.toLong(), 8)
        val part = temp.newFile().apply { writeBytes(compressed) }; val output = temp.newFile()
        RealSrTransfer.unpack(record, part, output, { false }); assertArrayEquals(data, output.readBytes())
        assertThrows(IllegalArgumentException::class.java) { RealSrTransfer.unpack(record.copy(sha256 = "0".repeat(64)), part, output, { false }) }
        assertThrows(IllegalArgumentException::class.java) { RealSrTransfer.unpack(record.copy(bytes = 1), part, output, { false }) }
        assertThrows(CancellationException::class.java) { RealSrTransfer.unpack(record, part, output, { true }) }
    }
    @Test fun commandPreservesArgumentBoundariesAndModelSpecificOptions() {
        val catalog = catalog()
        fun command(model: RealSrModel, options: RealSrOptions) = RealSrRunner.command(File("/native/engine"), File("/native/launcher"), File("/private/input image.png"), File("/private/output.png"), File("/private/${model.modelPath}"), model, options)
        val cugan = catalog.models.first { it.engine == "realcugan" && it.noise == 3 }
        val args = command(cugan, RealSrOptions("cpu", 32, 3, true))
        assertTrue(File("/private/input image.png").absolutePath in args); assertTrue("1:3:1" in args); assertEquals("-1", args[args.indexOf("-g") + 1]); assertTrue("-x" in args)
        assertEquals("3", args[args.indexOf("-n") + 1])
        val mnn = catalog.models.first { it.engine == "mnn" }
        val mnnArgs = command(mnn, RealSrOptions("opencl", 64, 2, false))
        assertEquals("3", mnnArgs[mnnArgs.indexOf("-b") + 1]); assertFalse("-j" in mnnArgs)
        assertThrows(IllegalArgumentException::class.java) { command(cugan, RealSrOptions("opencl")) }
        assertThrows(IllegalArgumentException::class.java) { command(mnn, RealSrOptions(tta = true)) }
    }
    private class FakeConnection(url: URL, private val payload: ByteArray, private val range: String) : HttpURLConnection(url) {
        override fun getResponseCode() = 206
        override fun getHeaderField(name: String): String? = if (name == "Content-Range") range else null
        override fun getInputStream() = ByteArrayInputStream(payload)
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun connect() = Unit
    }
}
