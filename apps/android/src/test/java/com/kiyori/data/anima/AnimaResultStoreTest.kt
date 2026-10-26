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

    @Test fun canvasMetadataRoundTripsAndLegacySquareSchemaRetainsIdentity() {
        val root = Files.createTempDirectory("anima-result-canvases").toFile()
        try {
            val store = AnimaResultStore(root)
            for (canvas in AnimaCanvases.harem) {
                val selected = request.copy(width = canvas.width, height = canvas.height)
                val image = store.publish(png, selected, 1, "8.2.26")
                val json = JSONObject(image.metadata.readText())
                assertEquals(2, json.getInt("schema_version"))
                assertEquals("neuron8", json.getString("vae_backend"))
                assertEquals(selected, store.parameters(image.id).request)
                image.metadata.writeText(json.put("width", 3840).toString())
                assertThrows(IllegalArgumentException::class.java) { store.parameters(image.id) }
            }
            val legacy = request.copy(modelId = AnimaModelCatalog.legacyTurbo512.id, width = 512, height = 512)
            val image = store.publish(png, legacy, 1, "8.2.26")
            assertEquals(1, JSONObject(image.metadata.readText()).getInt("schema_version"))
            assertEquals(legacy, store.parameters(image.id).request)
        } finally { root.deleteRecursively() }
    }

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
            val parameters = store.parameters(saved.id)
            assertEquals(request, parameters.request)
            assertEquals(123L, parameters.elapsedMs)
            assertEquals("8.2.26", parameters.runtimeVersion)
            metadata.remove("cache_enabled")
            saved.metadata.writeText(metadata.toString())
            assertFalse(store.parameters(saved.id).request.cacheEnabled)
            metadata.put("cache_enabled", "true")
            saved.metadata.writeText(metadata.toString())
            assertThrows(IllegalArgumentException::class.java) { store.parameters(saved.id) }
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

    @Test fun historyIsBoundedSortedAndRejectsDamagedParametersWithoutRemovingImage() {
        val root = Files.createTempDirectory("anima-history").toFile()
        try {
            val store = AnimaResultStore(root)
            val first = store.publish(png, request, 1, "8.2.26")
            val second = store.publish(png, request.copy(seed = 42, steps = 12), 2, "8.2.26")
            assertTrue(first.image.parentFile!!.setLastModified(1_000))
            assertTrue(second.image.parentFile!!.setLastModified(2_000))
            File(root, ".save-pending").mkdir()
            assertEquals(listOf(second.id, first.id), store.list().map { it.id })
            assertEquals(listOf(second.id), store.list(1).map { it.id })
            assertThrows(IllegalArgumentException::class.java) { store.list(101) }
            val json = JSONObject(second.metadata.readText()).put("seed", 1.5)
            second.metadata.writeText(json.toString())
            assertThrows(IllegalArgumentException::class.java) { store.parameters(second.id) }
            assertArrayEquals(png, store.get(second.id).image.readBytes())
            second.metadata.writeText(" ".repeat(128 * 1024 + 1))
            assertThrows(IllegalArgumentException::class.java) { store.parameters(second.id) }
        } finally { root.deleteRecursively() }
    }

    @Test fun escapedLegalPromptRoundTripsAndMissingHistoryDirectoryIsNotAnEmptyHistory() {
        val root = Files.createTempDirectory("anima-history-escaped").toFile()
        try {
            val store = AnimaResultStore(root)
            val escaped = request.copy(prompt = "a" + "\u0001".repeat(15_000))
            val image = store.publish(png, escaped, 1, "8.2.26")
            assertTrue(image.metadata.length() > 64 * 1024)
            assertEquals(escaped, store.parameters(image.id).request)
            val missing = File(root, "missing")
            val missingStore = AnimaResultStore(missing)
            assertTrue(missing.delete())
            assertThrows(IllegalStateException::class.java) { missingStore.list() }
        } finally { root.deleteRecursively() }
    }

    @Test fun deletionFreezesAllResultsBeyondHistoryLimitAndPreservesLaterPublication() {
        val root = Files.createTempDirectory("anima-delete").toFile()
        try {
            val store = AnimaResultStore(root)
            repeat(55) { store.publish(png, request, 1, "8.2.26") }
            val snapshot = store.snapshotIds()
            assertEquals(55, snapshot.size)
            assertEquals(50, store.list().size)
            assertThrows(IllegalArgumentException::class.java) { store.deleteSnapshot(snapshot + "../outside") }
            assertEquals(snapshot, store.snapshotIds())
            val later = store.publish(png, request, 1, "8.2.26")
            store.deleteSnapshot(snapshot)
            assertEquals(listOf(later.id), store.snapshotIds())
            assertArrayEquals(png, store.get(later.id).image.readBytes())
            File(later.image.parentFile, "unknown.txt").writeText("keep")
            assertThrows(IllegalArgumentException::class.java) { store.delete(later.id) }
            assertTrue(later.image.exists())
            assertThrows(IllegalArgumentException::class.java) { store.delete("../outside") }
        } finally { root.deleteRecursively() }
    }

    @Test fun damagedResultCanBeDeletedButLinksAndUnknownFilesCannot() {
        val root = Files.createTempDirectory("anima-delete-damaged").toFile()
        try {
            val store = AnimaResultStore(root)
            val image = store.publish(png, request, 1, "8.2.26")
            assertTrue(image.metadata.delete())
            store.delete(image.id)
            assertTrue(store.snapshotIds().isEmpty())
            val other = store.publish(png, request, 1, "8.2.26")
            val outside = File(root, "outside").apply { writeText("keep") }
            assertTrue(other.image.delete())
            Files.createSymbolicLink(other.image.toPath(), outside.toPath())
            assertThrows(IllegalArgumentException::class.java) { store.delete(other.id) }
            assertEquals("keep", outside.readText())
        } finally { root.deleteRecursively() }
    }

    @Test fun interruptedDeletionIsInvisibleToHistoryAndCanBeExplicitlyRetried() {
        val root = Files.createTempDirectory("anima-delete-retry").toFile()
        try {
            val store = AnimaResultStore(root)
            val image = store.publish(png, request, 1, "8.2.26")
            val pending = File(root, ".delete-${image.id}-${java.util.UUID.randomUUID()}")
            Files.move(image.image.parentFile!!.toPath(), pending.toPath())
            assertTrue(store.list().isEmpty())
            assertEquals(listOf(image.id), store.snapshotIds())
            AnimaResultStore(root).deleteSnapshot(store.snapshotIds())
            assertFalse(pending.exists())
            assertTrue(store.snapshotIds().isEmpty())
        } finally { root.deleteRecursively() }
    }
}
