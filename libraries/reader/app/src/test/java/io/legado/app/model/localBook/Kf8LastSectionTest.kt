package io.legado.app.model.localBook

import io.legado.app.lib.mobi.entities.Fragment
import io.legado.app.lib.mobi.entities.KF8Section
import io.legado.app.lib.mobi.entities.Skeleton
import io.legado.app.lib.mobi.kf8SectionBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Kf8LastSectionTest {
    // 原始记录中骨架在前，片段依次紧随。插入位置基于已插入前序片段的整节。
    private val first = KF8Section(
        index = 0,
        skeleton = Skeleton(0, "first", 3, 13, 7),
        frags = listOf(
            Fragment(16, "", 10, 0, 4),
            Fragment(20, "", 11, 4, 3),
            Fragment(23, "", 12, 7, 3),
        ),
        fragEnd = 3, length = 17, totalLength = 17, href = "kindle:pos:fid:000A:off:0000000000",
    )
    private val second = KF8Section(
        index = 1,
        skeleton = Skeleton(1, "second", 1, 30, 7),
        frags = listOf(Fragment(33, "", 13, 0, 4)),
        fragEnd = 4, length = 11, totalLength = 28, href = "kindle:pos:fid:000D:off:0000000000",
    )

    private fun read(href: String, next: String = "", sections: List<KF8Section> = listOf(first)): String =
        kf8SectionBytes(sections, href, next) { offset, length ->
            val raw = when (offset) {
                13 -> "<p></p>甲AMIDEND"
                30 -> "<q></q>LAST"
                else -> error("Unexpected section")
            }.encodeToByteArray()
            assertEquals(raw.size, length)
            raw
        }.decodeToString()

    @Test
    fun lastChapterStartsAtByteOffsetAndRetainsEveryRemainingFragmentOnce() {
        assertEquals("<p>AMIDEND</p>", read("2:kindle:pos:fid:000A:off:0000000003"))
        assertEquals("<p>IDEND</p>", read("kindle:pos:fid:B:off:1"))
        assertEquals("<p></p>", read("kindle:pos:fid:C:off:3"))
    }

    @Test
    fun sameSectionPreservesExclusiveEndForOneOrSeveralFragments() {
        val start = "1:kindle:pos:fid:A:off:3"
        assertEquals("<p>甲</p>", read(first.href, start))
        assertEquals("<p>AMIDEN</p>", read(start, "2:kindle:pos:fid:C:off:2"))
        assertEquals("<p></p>", read(start, start))
    }

    @Test
    fun laterSectionDoesNotTrimCurrentSectionOrGetAppendedByTheSlice() {
        val sections = listOf(first, second)
        val last = "3:kindle:pos:fid:D:off:1"
        assertEquals("<q>AST</q>", read(last, sections = sections))
        assertEquals("<p>MIDEND</p>", read("kindle:pos:fid:B:off:0", last, sections))
        assertEquals("<p>甲AMIDEND</p>", read(first.href, sections = sections))
        assertEquals("<q>AST</q>", read(last, sections = sections))
    }

    @Test
    fun malformedUnknownReversedAndOutOfBoundsLinksFailBeforeReading() {
        val start = "kindle:pos:fid:B:off:1"
        val sections = listOf(first, second)
        for (next in listOf(
            " ", "broken", "bad:$start", "$start!", "kindle:pos:fid:Z:off:0",
            "kindle:pos:fid:E:off:0", "kindle:pos:fid:B:off:VVVVVVVVVV",
            first.href, "kindle:pos:fid:B:off:0", "kindle:pos:fid:B:off:4", "kindle:pos:fid:D:off:5",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                kf8SectionBytes(sections, start, next) { _, _ -> error("Unexpected read") }
            }
        }
        assertThrows(IllegalArgumentException::class.java) { read(second.href, first.href, sections) }
        assertThrows(IllegalArgumentException::class.java) { read("kindle:pos:fid:B:off:4") }
    }
}
