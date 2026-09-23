package com.ai.assistance.operit.api.voice

import java.util.ArrayDeque
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.coroutineScope

/**
 * 顺序朗读的有界预取。
 *
 * 实现 [QueuedSpeechService] 的引擎按**提交顺序**播放，因此「上一句播完才开始合成下一句」会把
 * 同步合成延迟直接变成句间静默。本类先把窗口内的句子全部提交，再按原顺序回收结果：用户听到的
 * 顺序不变，而后续句的合成已经提前完成。
 *
 * 提交与等待分开是本类的核心约束——只要少提交一句，那段合成延迟就仍会落在句间。
 * 窗口固定为 [window]，不允许把整段正文一次性压进内存或磁盘。[beforeSubmit] 在每次提交前执行，
 * 暂停等竞态仍由调用方在同一处控制。
 */
internal class BoundedSpeechPrefetch(private val window: Int = DEFAULT_WINDOW) {
    init {
        require(window >= 1) { "预取窗口至少为 1，当前为 $window" }
    }

    /**
     * @param count 句子数量。
     * @param beforeSubmit 提交第 index 句前的等待（例如暂停）；必须在下单前完成。
     * @param submit 提交第 index 句，返回「这一句是否真的播完」的句柄；按顺序调用且不得阻塞。
     * @return 全部句都播完为 true；某句未播放（引擎失败或被其它语音占用）时立即返回 false，
     *   且**不取消**已提交的句柄——引擎队列仍持有它们，是否停止由调用方决定。
     */
    suspend fun run(
        count: Int,
        beforeSubmit: suspend (Int) -> Unit = {},
        submit: suspend (Int) -> Deferred<Boolean>,
    ): Boolean = coroutineScope {
        val pending = ArrayDeque<Deferred<Boolean>>()
        var next = 0
        while (next < count && pending.size < window) {
            beforeSubmit(next)
            pending.addLast(submit(next))
            next++
        }

        while (pending.isNotEmpty()) {
            if (!pending.removeFirst().await()) {
                return@coroutineScope false
            }
            if (next < count) {
                beforeSubmit(next)
                pending.addLast(submit(next))
                next++
            }
        }
        true
    }

    internal companion object {
        /** 与文档工作台朗读一致：最多提前两句，够覆盖一次网络合成往返。 */
        internal const val DEFAULT_WINDOW = 3
    }
}
