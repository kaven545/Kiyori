package io.legado.app.help.readaloud.cast

import io.legado.app.feature.reader.core.cast.CastSyntaxHolder
import io.legado.app.feature.reader.core.layout.ReaderCastProfile
import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderBitmapOwnershipTest {
    private val policy = CastBitmapPolicy

    @Test
    fun allActiveImagesFitEvenAtTheLargestRequestedSize() {
        assertEquals(1, policy.weight(0))
        assertEquals(1, policy.weight(-1))
        assertEquals(12345, policy.weight(12345))
        val bytes = CastBitmapPolicy.AVATAR_BYTES
        val count = CastBitmapPolicy.AVATAR_COUNT
        assertEquals(64, count)
        assertEquals(46, policy.side(bytes, count, 45.1f))
        val edge = policy.side(bytes, count, Float.MAX_VALUE)
        assertTrue(edge.toLong() * edge * 4 * count <= bytes)
        assertTrue((edge + 1L) * (edge + 1) * 4 * count > bytes)
        assertEquals(8 * 1024 * 1024, policy.backgroundBytes(0))
        assertEquals(Int.MAX_VALUE / 2, policy.backgroundBytes(Long.MAX_VALUE))
        for (heap in listOf(64L, 192L, 512L)) {
            val budget = policy.backgroundBytes(heap * 1024 * 1024)
            val side = policy.side(budget, 6, 1024f)
            assertTrue(side in 1..1024)
            assertTrue(side.toLong() * side * 4 * 6 <= budget)
        }
    }

    @Test
    fun sampleUsesPowersOfTwoAndFitEnforcesTheFinalEdgeWithoutOverflow() {
        for (bad in listOf(0, -1, Int.MIN_VALUE)) {
            assertNull(policy.sample(1, bad, 1, false))
            assertNull(policy.sample(bad, 4, 1, true))
            assertNull(policy.sample(1, 4, bad, true))
        }
        assertEquals(1, policy.sample(157, 157, 156, true))
        assertEquals(2, policy.sample(600, 400, 156, true))
        assertEquals(1, policy.sample(2047, 1024, 1024, false))
        assertEquals(1024 to 512, policy.fit(2047, 1024, 1024))
        assertEquals(1 to 1024, policy.fit(1, Int.MAX_VALUE, 1024))
        assertEquals(1024 to 1024, policy.fit(Int.MAX_VALUE, Int.MAX_VALUE, 1024))
        assertEquals(13 to 7, policy.fit(13, 7, 1024))
        val narrow = requireNotNull(policy.sample(Int.MAX_VALUE, 1, 1, true))
        assertEquals(0, narrow and (narrow - 1))
        assertTrue(narrow.toLong() * 4 >= Int.MAX_VALUE)
    }

    private class Probe : ByteArrayInputStream(byteArrayOf(1)) {
        var closes = 0
        override fun close() {
            closes++
            super.close()
        }
    }

    @Test
    fun boundsCloseBeforeSecondOpenAndBadBoundsStopEarly() {
        val streams = mutableListOf<Probe>()
        fun open() = Probe().also {
            assertTrue(streams.all { prior -> prior.closes == 1 })
            streams += it
        }
        assertNull(readCastImage<Int>(::open, { 0 to 10 }, 32, false) { _, _ -> error("invalid bounds") })
        assertEquals(1, streams.size)
        val sample = readCastImage(::open, { 512 to 128 }, 64, false) { _, factor -> factor }
        assertEquals(8, sample)
        assertEquals(listOf(1, 1, 1), streams.map { it.closes })
    }

    @Test
    fun decodingAndSecondOpenFailuresCloseEachSuccessfulOpenExactlyOnce() {
        for (failOpen in listOf(true, false)) {
            val streams = mutableListOf<Probe>()
            val failure = IOException()
            val result = runCatching {
                readCastImage<Int>(
                    open = {
                        if (failOpen && streams.isNotEmpty()) throw failure
                        Probe().also { streams += it }
                    },
                    bounds = { 100 to 100 },
                    side = 40,
                    square = true,
                ) { _, _ -> throw failure }
            }
            assertSame(failure, result.exceptionOrNull())
            assertEquals(if (failOpen) 1 else 2, streams.size)
            assertTrue(streams.all { it.closes == 1 })
        }
    }

    @Test
    fun assignedAvatarsStayAheadOfProfilesAndAdjacentChapterPreloads() {
        val window = CastAvatarWindow()
        val active = List(64) { "current-$it" }
        val others = List(100) { "other-$it" }
        val assigned = sequenceOf("", active.first()) + active.asSequence()
        assertEquals(active, window.select("book", 4, 4, assigned, others.asSequence()).toList())
        assertEquals(active, window.select("book", 5, 4, others.asSequence(), emptySequence()).toList())
        assertEquals(active, window.select("book", 3, 4, sequenceOf("before"), emptySequence()).toList())
        val next = window.select("book", 6, 5, sequenceOf("after"), emptySequence())
        assertEquals(others.take(64), next.toList())
        assertFalse(window.accepts("book", "before"))
    }

    @Test
    fun visiblePageCanPromoteARoleBeyondTheFirstSixtyFour() {
        val window = CastAvatarWindow()
        val assigned = List(80) { "uri-$it" }
        val first = window.select("a", 2, 2, assigned.asSequence(), emptySequence(), sequenceOf("uri-79"))
        assertEquals(listOf("uri-79") + assigned.take(63), first.toList())
        val next = window.select("a", 3, 2, sequenceOf("extra"), emptySequence(), sequenceOf("uri-79"))
        assertEquals(first, next)
    }

    @Test
    fun latePreloadRequiresAnActiveMatchingBook() {
        assertNull(CastRenderOptions.avatarChapter("a", null, 3))
        assertNull(CastRenderOptions.avatarChapter("a", "b", 3))
        assertEquals(3, CastRenderOptions.avatarChapter("a", "a", 3))
    }

    @Test
    fun initialPaginationPromotesMarkersAfterTheReadingPosition() {
        val profiles = (0..79).associate { "角色$it" to ReaderCastProfile("id-$it", "uri-$it") }
        fun marker(index: Int) = requireNotNull(CastSyntaxHolder.current.markerText("角色$index", ""))
        val prefix = marker(0) + "正文"
        val text = prefix + marker(79) + marker(79) + marker(68)
        assertEquals(listOf("uri-79", "uri-68"), CastRenderOptions.avatarsFromPosition(text, prefix.length, profiles))
        assertTrue(CastRenderOptions.avatarsFromPosition(text, text.length, profiles).isEmpty())
    }

    @Test
    fun repeatedUriIsKeptOnceAndLateResultsFromPreviousBookAreIgnored() {
        val window = CastAvatarWindow()
        repeat(50) {
            val a = window.select("a", 1, 1, sequenceOf("shared", "shared", "a"), sequenceOf("shared"))
            assertEquals(listOf("shared", "a"), a.toList())
            assertTrue(window.accepts("a", "shared"))
            val b = window.select("b", 2, 2, sequenceOf("shared"), sequenceOf("b"))
            assertEquals(listOf("shared", "b"), b.toList())
            assertFalse(window.accepts("a", "shared"))
            assertFalse(window.accepts("b", "a"))
            assertTrue(window.accepts("b", "shared"))
        }
    }
}
