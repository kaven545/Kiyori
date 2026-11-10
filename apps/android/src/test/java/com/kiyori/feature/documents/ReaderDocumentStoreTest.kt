package com.kiyori.feature.documents

import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaderDocumentStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = "9".repeat(64)

    @Test fun stableIdentityTracksOnlyContentChanges() {
        val store = ReaderDocumentStore(folder.root)
        val address = "$key.txt"
        store.put(key, "txt", "原文.txt", {}) { it.write("第一章".toByteArray()) }
        val (file, name) = store.find(address)
        assertEquals("原文.txt", name)
        val firstRevision = file.lastModified()
        store.put(key, "txt", "新显示名.txt", {}) { it.write("第一章".toByteArray()) }
        assertEquals(firstRevision, file.lastModified())
        assertEquals("新显示名.txt", store.find(address).second)
        store.put(key, "txt", "新显示名.txt", {}) { it.write("第二章".toByteArray()) }
        assertTrue(file.lastModified() > firstRevision)
        assertEquals("第二章", file.readText())
    }

    @Test fun rejectedAndInterruptedWritesDoNotChangePublishedBook() {
        val store = ReaderDocumentStore(folder.root)
        store.put(key, "epub", "book.epub", {}) { it.write(byteArrayOf(0, 1, 2)) }
        val (file, _) = store.find("$key.epub")
        assertThrows(FileNotFoundException::class.java) { store.find("../$key.epub") }
        assertThrows(IllegalArgumentException::class.java) {
            store.put(key, "epub", "../book.epub", {}) { it.write(42) }
        }
        assertThrows(IllegalStateException::class.java) {
            store.put(key, "epub", "book.epub", { error("interrupted") }) { it.write(42) }
        }
        assertTrue(file.readBytes().contentEquals(byteArrayOf(0, 1, 2)))
        assertFalse(folder.root.listFiles().orEmpty().any { it.name.endsWith(".pending") })
    }
}
