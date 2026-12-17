package com.kiyori.runtime.api.speech

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 全屏语音通话声学路由与硬件回声消除（AEC）协调器。
 *
 * - 进入全屏语音通话时将通信标记置位并切换 `AudioManager.MODE_IN_COMMUNICATION`，
 *   使 `SpeechAudioInput` 自动启用 `VOICE_COMMUNICATION` + 硬件 AEC/NS/AGC，
 *   并使 `QueuedTtsPlayback` 切换 `USAGE_VOICE_COMMUNICATION` 作为 HAL 回声参考信号。
 * - 实时检测外设（有线耳机 / 蓝牙耳机 / USB 耳机），外放与耳机采用差异化半双工/打断策略。
 */
object SpeechVoiceCallAudioPolicy {
    private val voiceCallActive = AtomicBoolean(false)
    private val savedAudioMode = AtomicInteger(AudioManager.MODE_INVALID)

    val isVoiceCallActive: Boolean
        get() = voiceCallActive.get()

    fun setVoiceCallActive(context: Context, active: Boolean) {
        val previous = voiceCallActive.getAndSet(active)
        if (previous == active) return
        val audioManager =
            runCatching { context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
                .getOrNull() ?: return
        if (active) {
            runCatching {
                savedAudioMode.compareAndSet(AudioManager.MODE_INVALID, audioManager.mode)
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            }
        } else {
            runCatching {
                val restore = savedAudioMode.getAndSet(AudioManager.MODE_INVALID)
                if (restore != AudioManager.MODE_INVALID) {
                    audioManager.mode = restore
                } else if (audioManager.mode == AudioManager.MODE_IN_COMMUNICATION) {
                    audioManager.mode = AudioManager.MODE_NORMAL
                }
            }
        }
    }

    fun isHeadsetOutputConnected(context: Context): Boolean {
        val audioManager =
            runCatching { context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
                .getOrNull() ?: return false
        return runCatching {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.any { device ->
                when (device.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    -> true
                    else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
            }
        }.getOrDefault(false)
    }
}
