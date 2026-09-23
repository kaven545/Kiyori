package com.ai.assistance.operit.api.voice

import kotlinx.coroutines.Deferred

/**
 * 语音服务的可选排队能力。
 *
 * [VoiceService.speak] 的既有语义是「本次调用成功」：系统 TTS 只要提交成功即返回，HTTP 与本地推理
 * 引擎则要等这一句真正播完。顺序朗读若只依赖 `speak()` 串行执行，后一句的合成必须等前一句播完才
 * 开始，这段同步耗时（网络请求 + 合成）就会暴露成句间静默。
 *
 * 实现本接口即声明：[enqueueSentence] 只负责按序提交并立即返回句柄，句柄在该句**真正播完**时完成，
 * 且播放顺序与提交顺序一致。调用方据此先提交有界窗口内的后续句、再按原顺序回收，从而在**不改变
 * 播放顺序**的前提下消除句间静默。不满足该语义的引擎不要实现本接口。
 *
 * 实现约束：
 * - 提交顺序即播放顺序，不得重排；句柄只能在该句播放结束时完成，不能因后续句入队而提前完成。
 * - 暂停、停止与代际作废沿用各引擎既有语义：停止后已提交但未播放的句不得再出声。
 * - 不支持的参数必须显式拒绝，不做静默忽略。
 */
interface QueuedSpeechService {
    /**
     * 提交一句并返回「这一句真正播完」的句柄。
     *
     * @param interrupt 仅首个提交允许为 true；true 表示先清空既有队列与播放。
     * @param extraParams 引擎特定的请求参数，语义与 [VoiceService.speak] 一致。
     */
    suspend fun enqueueSentence(
        text: String,
        rate: Float?,
        interrupt: Boolean = false,
        extraParams: Map<String, String> = emptyMap(),
    ): Deferred<Boolean>
}
