package io.legado.app.utils

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ACacheQuotaTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun assertUsage(cache: ACache, size: Long, count: Long) {
        val manager = requireNotNull(cache.mCache)
        assertEquals(size to count, manager.usage())
        assertEquals(size to count, manager.usage(rescan = true))
    }

    @Test fun repeatedWritesAccountOnlyForChangesToTheSameKey() {
        val directory = temporary.newFolder()
        val cache = ACache.get(directory, maxSize = 8, maxCount = 2)
        assertSame(cache, ACache.get(File(directory, ".")))
        cache.put("other", "keep")
        repeat(30) { cache.put("target", ByteArray(4) { it.toByte() }) }
        assertUsage(cache, 8, 2)
        cache.put("target", "中")
        assertUsage(cache, 7, 2)
        assertEquals("keep", cache.getAsString("other"))
        assertEquals("target".hashCode().toString(), cache.file("target")?.name)
        assertTrue(cache.remove("target"))
        assertFalse(cache.remove("target"))
        assertUsage(cache, 4, 1)
        cache.clear()
        assertUsage(cache, 0, 0)
    }

    @Test fun encodedTtlAndUtf8AreIncludedBeforeOverwriting() {
        val cache = ACache.get(temporary.newFolder(), maxSize = 20, maxCount = 1)
        cache.put("note", "中", 60)
        assertUsage(cache, 20, 1)
        val file = requireNotNull(cache.file("note"))
        val old = file.readBytes()
        assertThrows(ACacheQuotaException::class.java) { cache.put("note", "中文", 60) }
        assertThrows(ACacheQuotaException::class.java) { cache.put("note", ByteArray(4), 60) }
        assertThrows(ACacheQuotaException::class.java) { cache.put("other", ByteArray(21)) }
        assertArrayEquals(old, file.readBytes())
        assertEquals("中", cache.getAsString("note"))
        assertUsage(cache, 20, 1)
    }

    @Test(timeout = 5000) fun failedDeletesTryEachCandidateOnceAndNeverTheCurrentKey() {
        val cache = ACache.get(temporary.newFolder(), maxSize = 9, maxCount = 3)
        val manager = requireNotNull(cache.mCache)
        cache.put("target", "old")
        cache.put("one", "111")
        cache.put("two", "222")
        val attempts = mutableListOf<File>()
        assertThrows(ACacheQuotaException::class.java) {
            manager.write("target", ByteArray(9)) { candidate ->
                attempts.add(candidate)
                if (attempts.size == 1) throw SecurityException("denied")
                false
            }
        }
        assertEquals(listOf(manager.newFile("one"), manager.newFile("two")), attempts)
        assertEquals("old", cache.getAsString("target"))
        assertUsage(cache, 9, 3)
    }

    @Test(timeout = 5000) fun deletionMustActuallyFreeAnEntryEvenForZeroByteFiles() {
        val cache = ACache.get(temporary.newFolder(), maxSize = 4, maxCount = 2)
        val manager = requireNotNull(cache.mCache)
        cache.put("locked", ByteArray(0))
        cache.put("next", "next")
        val attempts = mutableListOf<File>()
        manager.write("new", byteArrayOf(1)) { candidate ->
            attempts.add(candidate)
            candidate != manager.newFile("locked") && candidate.delete()
        }
        assertEquals(listOf(manager.newFile("locked"), manager.newFile("next")), attempts)
        assertUsage(cache, 1, 2)
        assertTrue(cache.remove("locked"))
        assertUsage(cache, 1, 1)
        val disabled = ACache.get(temporary.newFolder(), maxSize = 4, maxCount = 0)
        assertThrows(ACacheQuotaException::class.java) { disabled.put("entry", ByteArray(0)) }
        assertUsage(disabled, 0, 0)
    }

    @Test fun externallyRemovedEntryIsNotChargedAgainstANewWrite() {
        val cache = ACache.get(temporary.newFolder(), maxSize = 3, maxCount = 1)
        cache.put("old", "123")
        assertTrue(requireNotNull(cache.file("old")).delete())
        cache.put("new", "456")
        assertEquals("456", cache.getAsString("new"))
        assertUsage(cache, 3, 1)
    }

    @Test fun externallyRemovedEntryNeverForcesEvictionOfASurvivor() {
        for (missing in listOf("first", "second")) {
            val cache = ACache.get(temporary.newFolder(), maxSize = 8, maxCount = 2)
            cache.put("first", "1234")
            cache.put("second", "1234")
            assertTrue(requireNotNull(cache.file(missing)).delete())
            requireNotNull(cache.mCache).write("new", ByteArray(4)) { error("no eviction needed") }
            val survivor = if (missing == "first") "second" else "first"
            assertEquals("1234", cache.getAsString(survivor))
            assertUsage(cache, 8, 2)
        }
    }

    @Test fun failedAcknowledgementAndRecreatedCandidatesAreChargedByActualSize() {
        for (recreate in listOf(false, true)) {
            val cache = ACache.get(temporary.newFolder(), maxSize = 8, maxCount = 2)
            val manager = requireNotNull(cache.mCache)
            cache.put("target", "keep")
            cache.put("candidate", "data")
            var attempts = 0
            assertThrows(ACacheQuotaException::class.java) {
                manager.write("target", ByteArray(8)) { file ->
                    attempts++
                    if (recreate) {
                        assertTrue(file.delete())
                        file.writeText("new")
                    }
                    true
                }
            }
            assertEquals(1, attempts)
            assertEquals("keep", cache.getAsString("target"))
            assertUsage(cache, if (recreate) 7L else 8L, 2)
        }
    }

    @Test fun reconciliationKeepsInMemoryAccessOrderAndStopsOnConfirmedAbsence() {
        for (throwOnDelete in listOf(false, true)) {
            val cache = ACache.get(temporary.newFolder(), maxSize = 6, maxCount = 3)
            val manager = requireNotNull(cache.mCache)
            cache.put("first", "11")
            cache.put("second", "22")
            cache.put("third", "33")
            assertEquals("11", cache.getAsString("first"))
            val attempts = mutableListOf<File>()
            manager.write("new", byteArrayOf(1, 2)) { file ->
                attempts.add(file)
                assertTrue(file.delete())
                if (throwOnDelete) throw java.io.IOException("acknowledgement lost")
                false
            }
            assertEquals(listOf(manager.newFile("second")), attempts)
            assertEquals("11", cache.getAsString("first"))
            assertUsage(cache, 6, 3)
        }
    }

    @Test fun firstReadAndRescanKeepAccessOrderEvenWithStaleFileTimes() {
        val directory = temporary.newFolder()
        val cache = ACache.get(directory, maxSize = 4, maxCount = 2)
        val manager = requireNotNull(cache.mCache)
        val first = manager.newFile("first").apply { writeText("11") }
        val second = manager.newFile("second").apply { writeText("22") }
        assertEquals("11", cache.getAsString("first"))
        assertTrue(first.setLastModified(1_000_000L))
        assertTrue(second.setLastModified(2_000_000L))
        assertThrows(ACacheQuotaException::class.java) {
            manager.write("new", ByteArray(2)) { false }
        }
        cache.put("new", "33")
        assertEquals("11", cache.getAsString("first"))
        assertFalse(second.exists())
        assertUsage(cache, 4, 2)
    }

    @Test fun concurrentFirstWritesRespectExistingEntriesAndLeaveOtherDirectoriesAlone() {
        val cacheDir = temporary.newFolder("cache", "ACache")
        val rules = temporary.newFolder("files", "ACache")
        val rule = File(rules, "directLinkUploadRule.json".hashCode().toString()).apply { writeText("keep") }
        val existing = File(cacheDir, "old".hashCode().toString()).apply { writeText("12345678") }
        val unrelated = File(cacheDir, "unowned.pending").apply { writeText("other") }
        val pool = Executors.newFixedThreadPool(4)
        try {
            val writes = List(32) { index ->
                pool.submit {
                    val directory = if (index % 2 == 0) cacheDir else File(cacheDir, ".")
                    ACache.get(directory, maxSize = 8, maxCount = 2).put("item-${index % 2}", ByteArray(4))
                }
            }
            writes.forEach { it.get(10, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        val cache = ACache.get(cacheDir)
        assertFalse(existing.exists())
        assertUsage(cache, 8, 2)
        cache.clear()
        assertEquals("keep", rule.readText())
        assertEquals("other", unrelated.readText())
        assertEquals(listOf(unrelated), cacheDir.listFiles()!!.toList())
    }
}
