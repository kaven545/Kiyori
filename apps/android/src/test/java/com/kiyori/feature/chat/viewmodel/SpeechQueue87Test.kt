package com.kiyori.feature.chat.viewmodel

import com.ai.assistance.operit.R
import com.kiyori.feature.chat.viewmodel.ChatSpeechSubmissions.Block
import com.kiyori.runtime.api.voice.BoundedSpeechPrefetch
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechQueue87Test {
    private val paused = MutableStateFlow(false)
    private val failures = mutableListOf<Int>()
    private var stops = 0
    private val sentences = List(4) { CompletableDeferred<Boolean>() }
    private val submitted = mutableListOf<Int>()

    private fun CoroutineScope.reader(play: suspend (Block, suspend () -> Unit) -> Int?) =
        ChatSpeechSubmissions(
            scope = this,
            paused = paused,
            play = play,
            onFailure = { message, _ -> failures += message },
            stopEngine = { stops++ },
        )

    private fun TestScope.readFour(): ChatSpeechSubmissions {
        val submissions = reader { _, beforeSubmit ->
            val played = BoundedSpeechPrefetch().run(
                count = sentences.size,
                beforeSubmit = { beforeSubmit() },
            ) { index ->
                submitted += index
                sentences[index]
            }
            if (played) null else R.string.chat_speak_failed
        }
        submissions.submit(Block("message", interrupt = true, automatic = false))
        runCurrent()
        return submissions
    }

    @Test
    fun pauseWhilePlayingRetainsFourthSentenceUntilResumeIsAccepted() = runTest {
        val submissions = readFour()
        assertEquals(listOf(0, 1, 2), submitted)
        val acknowledgement = CompletableDeferred<Boolean>()
        val pause = async(start = CoroutineStart.UNDISPATCHED) {
            submissions.setPaused(true) { acknowledgement.await() }
        }
        sentences.first().complete(true)
        runCurrent()
        assertFalse(paused.value)
        assertEquals(listOf(0, 1, 2), submitted)
        acknowledgement.complete(true)
        assertTrue(pause.await())
        assertTrue(paused.value)
        assertFalse(submissions.setPaused(false) { false })
        runCurrent()
        assertEquals(listOf(0, 1, 2), submitted)
        assertTrue(submissions.setPaused(false) { true })
        sentences.drop(1).forEach { it.complete(true) }
        runCurrent()
        assertTrue(failures.isEmpty())
        assertEquals(listOf(0, 1, 2, 3), submitted)
        assertFalse(paused.value)
    }

    @Test
    fun rejectedPauseReopensTheExistingWindowWithoutResubmission() = runTest {
        val submissions = readFour()
        assertFalse(submissions.setPaused(true) {
            sentences.first().complete(true)
            runCurrent()
            assertEquals(listOf(0, 1, 2), submitted)
            false
        })
        sentences.drop(1).forEach { it.complete(true) }
        runCurrent()
        assertTrue(failures.isEmpty())
        assertFalse(paused.value)
        assertEquals(listOf(0, 1, 2, 3), submitted)
    }

    @Test
    fun failedOrCancelledPausePropagatesAndDoesNotStrandTheProducer() = runTest {
        val submissions = readFour()
        for (failure in listOf(IOException("pause"), CancellationException("cancelled"))) {
            val error = runCatching { submissions.setPaused(true) { throw failure } }.exceptionOrNull()
            assertEquals(failure.javaClass, error?.javaClass)
            assertFalse(paused.value)
        }
        sentences.forEach { it.complete(true) }
        runCurrent()
        assertTrue(failures.isEmpty())
        assertEquals(listOf(0, 1, 2, 3), submitted)
    }

    @Test
    fun stopCancelsThePausedWindow() = runTest {
        val submissions = readFour()
        assertTrue(submissions.setPaused(true) { true })
        sentences.first().complete(true)
        runCurrent()
        assertTrue(paused.value)
        submissions.stop { stops++ }
        sentences.drop(1).forEach { it.complete(true) }
        runCurrent()
        assertEquals(1, stops)
        assertTrue(failures.isEmpty())
        assertFalse(paused.value)
        assertEquals(listOf(0, 1, 2), submitted)
    }

    @Test
    fun oldPauseSideEffectMustFinishBeforeInterruptingFirstSentence() = runTest {
        val events = mutableListOf<String>()
        var enginePaused = false
        val submissions = reader { block, beforeSubmit ->
            beforeSubmit()
            if (block.interrupt) enginePaused = false
            events += block.text
            if (block.text == "old") sentences.first().await()
            null
        }
        submissions.submit(Block("old", interrupt = true, automatic = false))
        runCurrent()
        val acknowledgement = CompletableDeferred<Boolean>()
        val pause = async(start = CoroutineStart.UNDISPATCHED) {
            submissions.setPaused(true) {
                acknowledgement.await()
                enginePaused = true
                events += "pause"
                true
            }
        }
        submissions.submit(Block("new", interrupt = true, automatic = false))
        runCurrent()
        assertEquals(listOf("old"), events)
        acknowledgement.complete(true)
        assertFalse(pause.await())
        runCurrent()
        assertEquals(listOf("old", "pause", "new"), events)
        assertFalse(enginePaused)
        assertFalse(paused.value)
    }

    @Test
    fun confirmedPauseBeforeFirstDrainIsKeptAcrossWorkerRestarts() = runTest {
        val submissions = reader { block, _ ->
            submitted += block.text.toInt()
            null
        }
        for (index in 0..1) {
            submissions.submit(Block(index.toString(), interrupt = index == 0, automatic = true))
            assertTrue(submissions.setPaused(true) { true })
            runCurrent()
            assertTrue(paused.value)
            assertEquals(index, submitted.size)
            assertTrue(submissions.setPaused(false) { true })
            runCurrent()
        }
        assertEquals(listOf(0, 1), submitted)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun firstAudibleSentenceInheritsInterruptAfterCleaningDropsFirstBlock() = runTest {
        val interrupts = mutableListOf<Boolean>()
        var enginePaused = true
        val submissions = reader { block, beforeSubmit ->
            if (block.text != "removed") {
                beforeSubmit()
                interrupts += block.interrupt
                if (block.interrupt) enginePaused = false
            }
            null
        }
        submissions.submit(Block("removed", interrupt = true, automatic = true))
        runCurrent()
        assertTrue(enginePaused)
        submissions.submit(Block("first", interrupt = false, automatic = true))
        submissions.submit(Block("second", interrupt = false, automatic = true))
        runCurrent()
        assertEquals(listOf(true, false), interrupts)
        assertFalse(enginePaused)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun pausedAutomaticBlocksResumeInOrderAndStopDiscardsTheRemainder() = runTest {
        val submissions = reader { block, _ ->
            val index = block.text.toInt()
            submitted += index
            sentences[index].await()
            null
        }
        submissions.submit(Block("0", interrupt = true, automatic = true))
        runCurrent()
        assertTrue(submissions.setPaused(true) { true })
        for (index in 1..3) submissions.submit(Block(index.toString(), interrupt = false, automatic = true))
        sentences[0].complete(true)
        runCurrent()
        assertEquals(listOf(0), submitted)
        assertTrue(submissions.setPaused(false) { true })
        runCurrent()
        assertEquals(listOf(0, 1), submitted)
        sentences[1].complete(true)
        runCurrent()
        assertEquals(listOf(0, 1, 2), submitted)
        submissions.stop { stops++ }
        submissions.submit(Block("3", interrupt = false, automatic = true))
        sentences[2].complete(true)
        runCurrent()
        assertEquals(listOf(0, 1, 2), submitted)
        assertEquals(1, stops)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun pausedBlockAndCharacterBudgetsFailOnceAndAllowANewMessage() = runTest {
        val submissions = reader { block, _ ->
            submitted += block.text.length
            if (block.text != "next") sentences.first().await()
            null
        }
        val full = "x".repeat(ChatSpeechSubmissions.MAX_CHARS)
        val extra = Block("x", interrupt = false, automatic = true)
        submissions.submit(Block("x", interrupt = true, automatic = true))
        runCurrent()
        assertTrue(submissions.setPaused(true) { true })
        repeat(ChatSpeechSubmissions.MAX_BLOCKS - 1) { submissions.submit(extra) }
        runCurrent()
        assertTrue(failures.isEmpty())
        repeat(2) { submissions.submit(extra) }
        runCurrent()
        assertEquals(listOf(R.string.chat_speak_failed), failures)
        assertFalse(paused.value)
        submissions.submit(Block(full, interrupt = true, automatic = true))
        runCurrent()
        assertTrue(submissions.setPaused(true) { true })
        assertEquals(1, failures.size)
        repeat(2) { submissions.submit(extra) }
        runCurrent()
        assertEquals(List(2) { R.string.chat_speak_failed }, failures)
        assertEquals(2, stops)
        submissions.submit(Block("next", interrupt = true, automatic = true))
        runCurrent()
        assertEquals(listOf(1, full.length, 4), submitted)
        assertFalse(paused.value)
    }

    @Test
    fun failedBlockClosesItsStreamAndCancellationDoesNotReportFailure() = runTest {
        val submissions = reader { block, _ ->
            submitted += block.text.toInt()
            when (block.text) {
                "0" -> R.string.chat_speak_failed
                "1" -> throw IOException("failed")
                "2" -> throw CancellationException("cancelled")
                else -> null
            }
        }
        for (index in 0..2) {
            submissions.submit(Block(index.toString(), interrupt = true, automatic = true))
            submissions.submit(Block("3", interrupt = false, automatic = true))
            runCurrent()
        }
        assertEquals(listOf(0, 1, 2), submitted)
        assertEquals(List(2) { R.string.chat_speak_failed }, failures)
        assertEquals(2, stops)
    }
}
