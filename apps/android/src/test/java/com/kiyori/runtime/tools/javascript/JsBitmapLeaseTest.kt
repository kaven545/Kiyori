package com.kiyori.runtime.tools.javascript

import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class JsBitmapLeaseTest {
    // 两张大小相同的图按值相等，不能因此合并所有权。
    private data class Image(val bytes: Int) {
        var recycled = 0
    }

    private val registry = JsBitmapRegistry<Image>({ it.bytes }, { it.recycled++ })
    private val owner = requireNotNull(registry.generation())

    @Test
    fun fullCropUsesTwoIdsAndOneAllocationInEitherReleaseOrder() {
        for (originalFirst in listOf(true, false)) {
            val image = Image(128)
            val original = registry.register(owner, image)
            val crop = registry.withBitmap(owner, original) { registry.register(owner, it) }
            assertNotEquals(original, crop)
            assertEquals(crop, UUID.fromString(crop).toString())
            val first = if (originalFirst) original else crop
            val last = if (originalFirst) crop else original
            registry.release(owner, first)
            registry.release(owner, first)
            assertEquals(128L, registry.allocatedBytes)
            assertEquals(0, image.recycled)
            registry.withBitmap(owner, last) { assertSame(image, it) }
            registry.release(owner, last)
            assertEquals(1, image.recycled)
            assertEquals(0L, registry.allocatedBytes)
        }
    }

    @Test
    fun distinctEqualImagesUseLongAccountingAndResetOnlyReleasesOnce() {
        val a = Image(Int.MAX_VALUE)
        val b = Image(Int.MAX_VALUE)
        registry.register(owner, a)
        registry.register(owner, a)
        registry.register(owner, b)
        assertEquals(2L * Int.MAX_VALUE, registry.allocatedBytes)
        registry.reset()
        registry.reset(destroy = true)
        registry.reset()
        assertNull(registry.generation())
        assertEquals(1, a.recycled)
        assertEquals(1, b.recycled)
        assertEquals(0L, registry.allocatedBytes)
    }

    @Test
    fun nestedCompositeLoansBothSurviveReleaseAndAnException() {
        val a = Image(32)
        val b = Image(64)
        val base = registry.register(owner, a)
        val source = registry.register(owner, b)
        val failure = IllegalStateException("draw failed")
        val error = runCatching {
            registry.withBitmap(owner, base) {
                registry.withBitmap<Unit>(owner, source) {
                    registry.release(owner, base)
                    registry.release(owner, source)
                    assertEquals(96L, registry.allocatedBytes)
                    assertEquals(0, a.recycled + b.recycled)
                    throw failure
                }
            }
        }.exceptionOrNull()
        assertSame(failure, error)
        assertEquals(1, a.recycled)
        assertEquals(1, b.recycled)
        assertEquals(0L, registry.allocatedBytes)
    }

    @Test
    fun resetRejectsLateDecodeAndDoesNotRecycleBorrowedCropTwice() {
        val source = Image(50)
        val fresh = Image(60)
        val id = registry.register(owner, source)
        registry.withBitmap(owner, id) { borrowed ->
            registry.reset()
            assertFalse(registry.isCurrent(owner))
            assertNotNull(registry.generation())
            for (result in listOf(borrowed, fresh)) {
                val error = runCatching { registry.register(owner, result) }.exceptionOrNull()
                assertTrue(error is CancellationException)
            }
            assertEquals(1, fresh.recycled)
            assertEquals(0, source.recycled)
            assertEquals(50L, registry.allocatedBytes)
        }
        assertEquals(1, source.recycled)
        assertEquals(0L, registry.allocatedBytes)
    }

    @Test
    fun oldRequestsCannotBorrowReleaseOrPublishInNewGeneration() {
        val previous = Image(70)
        val oldId = registry.register(owner, previous)
        val queued = { registry.isCurrent(owner) }
        assertTrue(queued())
        registry.reset()
        val current = requireNotNull(registry.generation())
        val image = Image(80)
        val id = registry.register(current, image)
        registry.release(owner, id)
        assertFalse(queued())
        val stale = runCatching { registry.withBitmap(owner, id) { it } }
        assertTrue(stale.exceptionOrNull() is CancellationException)
        val expired = runCatching { registry.withBitmap(current, oldId) { it } }
        assertTrue(expired.exceptionOrNull() is IllegalArgumentException)
        registry.withBitmap(current, id) { assertSame(image, it) }
        assertEquals(1, previous.recycled)
        assertEquals(80L, registry.allocatedBytes)
        registry.release(current, id)
        assertEquals(1, image.recycled)
        assertEquals(0L, registry.allocatedBytes)
    }

    @Test
    fun destroyWhileEncodingDefersRecycleUntilCancelledBorrowReturns() {
        val image = Image(100)
        val id = registry.register(owner, image)
        val borrowed = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val worker = FutureTask<Boolean> {
            val error = runCatching {
                registry.withBitmap<Unit>(owner, id) {
                    borrowed.countDown()
                    check(resume.await(5, TimeUnit.SECONDS))
                    throw CancellationException("encoder cancelled")
                }
            }.exceptionOrNull()
            error is CancellationException
        }
        Thread(worker).start()
        try {
            assertTrue(borrowed.await(5, TimeUnit.SECONDS))
            registry.release(owner, id)
            registry.reset()
            registry.reset(destroy = true)
            assertFalse(registry.isCurrent(owner))
            assertNull(registry.generation())
            assertEquals(100L, registry.allocatedBytes)
            assertEquals(0, image.recycled)
        } finally {
            resume.countDown()
        }
        assertTrue(worker.get(5, TimeUnit.SECONDS))
        assertEquals(1, image.recycled)
        assertEquals(0L, registry.allocatedBytes)
    }
}
