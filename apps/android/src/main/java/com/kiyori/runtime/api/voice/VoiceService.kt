package com.kiyori.runtime.api.voice

import kotlinx.coroutines.flow.Flow

/** 语音服务接口，定义与不同语音引擎进行交互的标准方法 */
interface VoiceService {
    /** 只生成文件，不播放、不更改全局配置；不支持时明确失败，禁止录音冒充合成。 */
    suspend fun synthesizeToFile(text: String, output: java.io.File, rate: Float, pitch: Float) {
        error("当前引擎尚不支持生成音频文件")
    }
    /** 当前语音引擎是否初始化完成 */
    val isInitialized: Boolean

    /** 当前语音引擎是否正在播放 */
    val isSpeaking: Boolean

    /** 当前语音引擎是否仍有待合成/待播放/正在播放的队列任务（用于消除句间合成间隙的假空闲误判） */
    val hasPendingPlayback: Boolean
        get() = isSpeaking

    /** 语音状态Flow，用于UI观察状态变化 */
    val speakingStateFlow: Flow<Boolean>

    /**
     * 初始化语音引擎
     *
     * @return 初始化是否成功
     */
    suspend fun initialize(): Boolean

    /**
     * 文本转语音，将文本通过TTS引擎转换为语音并播放
     *
     * @param text 要转换为语音的文本
     * @param interrupt 是否中断当前正在播放的语音，默认为true
     * @param rate 语速覆盖值（可选）。为 null 时使用设置中的全局语速。
     * @param pitch 音调覆盖值（可选）。为 null 时使用设置中的全局音调。
     * @param extraParams 额外的请求参数，用于传递特定于实现的参数
     * @return 操作是否成功
     */
    suspend fun speak(
            text: String,
            interrupt: Boolean = true,
            rate: Float? = null,
            pitch: Float? = null,
            extraParams: Map<String, String> = emptyMap()
    ): Boolean

    /**
     * 停止当前正在播放的语音
     *
     * @return 操作是否成功
     */
    suspend fun stop(): Boolean

    /**
     * 暂停当前正在播放的语音
     *
     * @return 操作是否成功
     */
    suspend fun pause(): Boolean

    /**
     * 继续播放暂停的语音
     *
     * @return 操作是否成功
     */
    suspend fun resume(): Boolean

    /** 释放语音引擎资源 */
    fun shutdown()

    /**
     * 获取当前可用的语音列表
     *
     * @return 语音列表，包含语音ID和语音名称
     */
    suspend fun getAvailableVoices(): List<Voice>

    /**
     * 设置当前使用的语音
     *
     * @param voiceId 语音ID
     * @return 设置是否成功
     */
    suspend fun setVoice(voiceId: String): Boolean

    /**
     * 表示TTS语音的数据类
     *
     * @property id 语音唯一标识符
     * @property name 语音名称
     * @property locale 语音对应的语言和地区
     * @property gender 语音性别，可能为MALE、FEMALE或NEUTRAL
     */
    data class Voice(val id: String, val name: String, val locale: String, val gender: String)
}
