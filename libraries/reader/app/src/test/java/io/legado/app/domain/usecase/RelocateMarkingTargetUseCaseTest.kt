package io.legado.app.domain.usecase

import io.legado.app.domain.model.TextProcessAnchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelocateMarkingTargetUseCaseTest {
    private val useCase = RelocateMarkingTargetUseCase()

    @Test
    fun `uses surrounding context to find the current source position`() {
        val target = useCase.locate(
            TextProcessAnchor(2, 100, "同一句话", "门被推开，", "灯光亮起。", "hash"),
            listOf(
                RelocateMarkingTargetUseCase.Candidate(
                    5,
                    "序言。门被推开，同一句话灯光亮起。结尾。"
                )
            ),
        )
        assertEquals(RelocateMarkingTargetUseCase.Target(5, 8), target)
    }

    @Test
    fun `does not automatically choose equally scored duplicate text`() {
        val target = useCase.locate(
            TextProcessAnchor(2, 100, "同一句话", normalizedTextHash = "hash"),
            listOf(RelocateMarkingTargetUseCase.Candidate(2, "同一句话。中间。同一句话。")),
        )
        assertNull(target)
    }

    @Test
    fun `overlapping hits need a unique context even when the old offset is stale`() {
        val anchor = TextProcessAnchor(2, 8, "哈哈哈", normalizedTextHash = "hash")
        val chapters = listOf(RelocateMarkingTargetUseCase.Candidate(2, "哈哈哈哈。"))
        assertNull(useCase.locate(anchor, chapters))
        assertEquals(
            RelocateMarkingTargetUseCase.Target(2, 1),
            useCase.locate(anchor.copy(contextAfter = "。"), chapters),
        )
        val later = RelocateMarkingTargetUseCase.Candidate(5, "甲哈哈哈")
        val withContext = anchor.copy(contextBefore = "甲")
        assertEquals(RelocateMarkingTargetUseCase.Target(5, 1), useCase.locate(withContext, chapters + later))
        assertNull(useCase.locate(withContext, chapters + later + later.copy(chapterIndex = 6)))
    }

    @Test
    fun `never match half a surrogate pair and keep original UTF-16 offsets`() {
        val chapters = listOf(RelocateMarkingTargetUseCase.Candidate(3, "😀😀😀尾"))
        val anchor = TextProcessAnchor(3, 8, "😀😀", normalizedTextHash = "hash")
        assertNull(useCase.locate(anchor, chapters))
        assertEquals(
            RelocateMarkingTargetUseCase.Target(3, 2),
            useCase.locate(anchor.copy(contextAfter = "尾"), chapters),
        )
        val single = listOf(RelocateMarkingTargetUseCase.Candidate(3, "甲😀乙"))
        for (fragment in listOf("甲\uD83D", "\uDE00乙", "", "   ")) {
            assertNull(useCase.locate(anchor.copy(selectedText = fragment), single))
        }
    }

    @Test
    fun `agrees with independently scoring every legal start in short chapters`() {
        for (body in listOf("aaaaa", "abababa", "😀a😀a😀", "前aaaa后", "a aa a")) {
            val chapters = listOf(RelocateMarkingTargetUseCase.Candidate(1, body))
            val starts = generateSequence(0) { offset ->
                if (offset == body.length) null else body.offsetByCodePoints(offset, 1)
            }.toList()
            for (text in listOf("a", "aa", "aba", "😀a😀", "b")) {
                val hits = starts.filter { body.startsWith(text, it) }
                for (before in listOf("", "a", "前", " ")) {
                    for (after in listOf("", "a", "后")) {
                        val anchor = TextProcessAnchor(1, 8, text, before, after, "hash")
                        val ranked = hits.groupBy { offset ->
                            listOf(
                                before.isNotBlank() && body.substring(0, offset).endsWith(before),
                                after.isNotBlank() && body.substring(offset + text.length).startsWith(after),
                            ).count { it }
                        }
                        val expected = ranked.maxByOrNull { it.key }?.value?.singleOrNull()
                        assertEquals("$body / $anchor", expected, useCase.locate(anchor, chapters)?.chapterPosition)
                    }
                }
            }
        }
    }
}
