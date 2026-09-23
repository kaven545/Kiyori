package com.ai.assistance.operit.api.voice

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedSpeechPrefetchTest {

    /**
     * 核心回归：后续句必须在第一句播完**之前**就已提交。
     * 旧实现是「await 完上一句才提交下一句」，同步合成延迟会变成句间静默。
     */
    @Test
    fun `submits the whole window before awaiting the first sentence`() = runBlocking {
        val submitted = mutableListOf<Int>()
        val gates = List(4) { CompletableDeferred<Boolean>() }

        coroutineScope {
            val job = launch {
                BoundedSpeechPrefetch(window = 3).run(count = 4) { index ->
                    submitted += index
                    gates[index]
                }
            }

            // 第一句还没播完，窗口内三句应已全部提交。
            withTimeout(5000) {
                while (submitted.size < 3) yield()
            }
            assertEquals(listOf(0, 1, 2), submitted)

            gates[0].complete(true)
            withTimeout(5000) {
                while (submitted.size < 4) yield()
            }
            gates.drop(1).forEach { it.complete(true) }
            job.join()
            assertEquals(listOf(0, 1, 2, 3), submitted)
        }
    }

    /** 播放顺序必须与提交顺序一致：回收结果不改变顺序。 */
    @Test
    fun `consumes sentence results in submission order`() = runBlocking {
        val consumed = mutableListOf<Int>()
        val result = BoundedSpeechPrefetch(window = 2).run(count = 3) { index ->
            CompletableDeferred(true).also { consumed += index }
        }

        assertTrue(result)
        assertEquals(listOf(0, 1, 2), consumed)
    }

    /**
     * 某句没播出来时立即返回失败，不继续等待后续句；已提交的句柄保持原状，
     * 由调用方决定是否真正停止引擎（取消句柄会误伤引擎自己的播放队列）。
     */
    @Test
    fun `stops on the first unplayed sentence and does not hang on the rest`() = runBlocking {
        val started = mutableListOf<Int>()
        val remaining = CompletableDeferred<Boolean>()

        val result = withTimeout(5000) {
            BoundedSpeechPrefetch(window = 2).run(count = 3) { index ->
                started += index
                if (index == 0) CompletableDeferred(false) else remaining
            }
        }

        assertFalse(result)
        assertEquals("失败后不得继续提交窗口外句子", listOf(0, 1), started)
    }

    /** 暂停语义：每次提交前都要等待，避免暂停期间把剩余句继续压进队列。 */
    @Test
    fun `runs beforeSubmit ahead of every submission`() = runBlocking {
        val order = mutableListOf<String>()
        BoundedSpeechPrefetch(window = 2).run(
            count = 3,
            beforeSubmit = { order += "wait$it" },
            submit = { index ->
                order += "submit$index"
                CompletableDeferred(true)
            },
        )

        assertEquals(listOf("wait0", "submit0", "wait1", "submit1", "wait2", "submit2"), order)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `window must be positive`() {
        BoundedSpeechPrefetch(window = 0)
    }
}
