package com.kiyori.data.anima

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimaResultStoreTest {
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0)
    private val request = AnimaGenerationRequest("猫", Long.MIN_VALUE, 8)

    @Test fun publicationBindsImageParametersAndActualRuntimeAndSurvivesOwnerRecreation() {
        val root = Files.createTempDirectory("anima-results").toFile()
        try {
            val store = AnimaResultStore(root)
            assertNull(store.latest())
            val saved = store.publish(png, request, 123, "8.2.26")
            assertArrayEquals(png, saved.image.readBytes())
            val metadata = JSONObject(saved.metadata.readText())
            assertEquals(request.seed, metadata.getLong("seed"))
            assertEquals("splitmix64_box_muller_52_v1", metadata.getString("noise_algorithm"))
            assertEquals("8.2.26", metadata.getString("neuron_version"))
            assertFalse(metadata.getBoolean("quality_accepted"))
            assertEquals(saved.id, AnimaResultStore(root).latest()!!.id)
            assertThrows(IllegalArgumentException::class.java) { store.get("../outside") }
        } finally { root.deleteRecursively() }
    }

    @Test fun cancellationAndInvalidPngCannotPublishOrLeavePartialResults() {
        val root = Files.createTempDirectory("anima-results-cancel").toFile()
        try {
            val store = AnimaResultStore(root)
            assertThrows(CancellationException::class.java) { store.publish(png, request, 123, "8.2.26") { true } }
            assertThrows(IllegalArgumentException::class.java) { store.publish(byteArrayOf(1), request, 0, "8.2.26") }
            assertThrows(IllegalArgumentException::class.java) { store.publish(png, request, 0, "9.0.0") }
            assertTrue(root.listFiles()!!.isEmpty())
            val outside = File(root.parentFile, "unrelated-${root.name}").apply { writeText("keep") }
            try {
                assertThrows(IllegalArgumentException::class.java) { store.get(outside.absolutePath) }
                assertEquals("keep", outside.readText())
            } finally { outside.delete() }
        } finally { root.deleteRecursively() }
    }
}
