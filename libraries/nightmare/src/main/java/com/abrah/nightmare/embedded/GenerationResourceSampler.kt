package com.abrah.nightmare.embedded

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONObject

/** 随原任务每 5 秒观察一次，任务结束即取消；采样失败只记录诊断，不影响生成或释放锁。 */
internal suspend fun sampleGenerationResources(context: Context, store: GenerationLogStore) {
    while (currentCoroutineContext().isActive) {
        try {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
            val power = context.getSystemService(PowerManager::class.java)
            store.append("资源", JSONObject().put("systemTotalBytes", info.totalMem)
                .put("systemAvailableBytes", info.availMem).put("systemLowMemory", info.lowMemory)
                .put("lowMemoryThresholdBytes", info.threshold)
                .put("uiProcessPssBytes", Debug.getPss() * 1024L)
                .put("uiProcessPssScope", "仅图片生成界面进程，不含独立后端或DSP")
                .put("thermalStatus", if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else -1)
                .put("powerSaveMode", power.isPowerSaveMode).toString(2))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            store.append("资源", "[WARNING] 资源采样不可用：${error.message ?: error.javaClass.simpleName}")
        }
        delay(5_000)
    }
}
