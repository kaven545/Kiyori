package com.kiyori.runtime.tools.builtin.standard

import kotlinx.coroutines.CancellationException
import android.Manifest
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.AppListData
import com.ai.assistance.operit.core.tools.AppOperationData
import com.ai.assistance.operit.core.tools.AppUsageTimeEntry
import com.ai.assistance.operit.core.tools.AppUsageTimeResultData
import com.ai.assistance.operit.core.tools.BluetoothBondedDevicesData
import com.ai.assistance.operit.core.tools.BluetoothDeviceData
import com.ai.assistance.operit.core.tools.BluetoothStateData
import com.ai.assistance.operit.core.tools.LocationData
import com.ai.assistance.operit.core.tools.NotificationData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.SystemSettingData
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionPermissionRequestCoordinator
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.services.notification.OperitNotificationStore
import com.kiyori.platform.util.AndroidUserPathUtils
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.OperitPaths
import com.kiyori.runtime.tools.agent.BackgroundAppTaskManager
import com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 提供系统级操作的工具类 包括系统设置修改、应用安装和卸载等 这些操作需要用户明确授权 */
open class StandardSystemOperationTools(private val context: Context) {

    companion object {
        private const val TAG = "SystemOperationTools"

        private const val AI_REPLY_CHANNEL_ID = "AI_REPLY_CHANNEL"
        private const val AI_REPLY_CHANNEL_NAME = "Chat Completion Reminder"

        // 进程级共享手电筒硬件观测状态：仅由 CameraManager.TorchCallback 写入，控制写入不伪造观测值。
        private val torchCallbackRegistered = AtomicBoolean(false)
        internal val torchObservationStore = TorchObservationStore()
    }

    private fun ensureTorchCallbackRegistered(cameraManager: CameraManager): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        if (!torchCallbackRegistered.compareAndSet(false, true)) return true
        return try {
            cameraManager.registerTorchCallback(
                object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        torchObservationStore.onTorchModeChanged(cameraId, enabled)
                    }

                    override fun onTorchModeUnavailable(cameraId: String) {
                        torchObservationStore.onTorchModeUnavailable(cameraId)
                    }

                    override fun onTorchStrengthLevelChanged(cameraId: String, newStrengthLevel: Int) {
                        torchObservationStore.onTorchStrengthLevelChanged(cameraId, newStrengthLevel)
                    }
                },
                Handler(Looper.getMainLooper())
            )
            true
        } catch (e: Exception) {
            torchCallbackRegistered.set(false)
            AppLogger.w(TAG, "Failed to register TorchCallback: ${e.message}")
            false
        }
    }

    private fun findFlashCamera(cameraManager: CameraManager): Pair<String, CameraCharacteristics>? {
        var fallback: Pair<String, CameraCharacteristics>? = null
        for (cameraId in cameraManager.cameraIdList) {
            val characteristics = runCatching {
                cameraManager.getCameraCharacteristics(cameraId)
            }.getOrNull() ?: continue
            val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            if (!hasFlash) continue
            val lensFacing = characteristics.get(CameraCharacteristics.LENS_FACING)
            if (lensFacing == CameraCharacteristics.LENS_FACING_BACK) {
                return cameraId to characteristics
            }
            if (fallback == null) {
                fallback = cameraId to characteristics
            }
        }
        return fallback
    }

    /** 使用标准 Android CameraManager 控制或查询设备手电筒（基于真实 TorchCallback 观测，不伪造硬件状态）。 */
    open suspend fun controlFlashlight(tool: AITool): ToolResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Flashlight control requires Android 6.0 (API 23) or higher"
            )
        }

        val rawAction =
            (tool.parameters.find { it.name == "action" }?.value
                ?: tool.parameters.find { it.name == "state" }?.value
                ?: "status")
                .trim()
                .lowercase(Locale.ROOT)
        val rawStrength = tool.parameters.find { it.name == "strength" }?.value?.trim()
        val rawStrengthPercent = tool.parameters.find { it.name == "strength_percent" }?.value?.trim()

        val normalizedAction =
            when (rawAction) {
                "on", "true", "1", "enable", "open" -> "on"
                "off", "false", "0", "disable", "close" -> "off"
                "toggle" -> "toggle"
                "status", "get", "state", "" -> "status"
                else -> {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Invalid flashlight state/action '$rawAction'. Expected 'on', 'off', 'toggle', or 'status'."
                    )
                }
            }

        if (!rawStrength.isNullOrEmpty() && !rawStrengthPercent.isNullOrEmpty()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Specify either 'strength' or 'strength_percent', not both."
            )
        }
        if ((normalizedAction == "off" || normalizedAction == "status") &&
            (!rawStrength.isNullOrEmpty() || !rawStrengthPercent.isNullOrEmpty())
        ) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Flashlight strength parameters are only valid when turning the flashlight on."
            )
        }

        val cameraManager =
            context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "CameraManager service is unavailable on this device"
                )

        val callbackRegistered = ensureTorchCallbackRegistered(cameraManager)

        return try {
            val (cameraId, characteristics) =
                findFlashCamera(cameraManager)
                    ?: return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "No flashlight hardware available on this device (NO_FLASHLIGHT_HARDWARE)"
                    )

            val maxStrength =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    (characteristics.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1)
                        .coerceAtLeast(1)
                } else {
                    1
                }
            val supportsStrength =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && maxStrength > 1

            fun resolveStrengthOrError(): Pair<Int?, String?> {
                val hasStrengthParam = !rawStrength.isNullOrEmpty() || !rawStrengthPercent.isNullOrEmpty()
                if (!hasStrengthParam) return null to null
                if (!supportsStrength) {
                    return null to "This device does not support variable flashlight strength levels (max_strength=$maxStrength)."
                }
                if (!rawStrength.isNullOrEmpty()) {
                    val parsed = rawStrength.toIntOrNull()
                    if (parsed == null || parsed < 1 || parsed > maxStrength) {
                        return null to "Invalid strength '$rawStrength': must be an integer between 1 and $maxStrength."
                    }
                    return parsed to null
                }
                val pct = rawStrengthPercent!!.toDoubleOrNull()
                if (pct == null || !pct.isFinite() || pct < 1.0 || pct > 100.0) {
                    return null to "Invalid strength_percent '$rawStrengthPercent': must be a number between 1 and 100."
                }
                val mapped =
                    when {
                        pct <= 1.0 -> 1
                        pct >= 100.0 -> maxStrength
                        else -> (1.0 + ((pct - 1.0) / 99.0) * (maxStrength - 1)).roundToInt().coerceIn(1, maxStrength)
                    }
                return mapped to null
            }

            if (normalizedAction == "status") {
                val obs =
                    if (callbackRegistered) {
                        torchObservationStore.awaitInitialObservation(cameraId)
                    } else {
                        torchObservationStore.current(cameraId)
                    }
                val currentStrength =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && obs.enabled == true) {
                        runCatching { cameraManager.getTorchStrengthLevel(cameraId) }.getOrNull() ?: obs.strength
                    } else {
                        null
                    }
                val payload =
                    JSONObject()
                        .put("camera_id", cameraId)
                        .put("available", obs.availability != TorchAvailability.UNAVAILABLE)
                        .put("enabled", obs.enabled ?: JSONObject.NULL)
                        .put("state", obs.stateWire)
                        .put("outcome", if (obs.availability == TorchAvailability.UNAVAILABLE) "blocked" else "completed")
                        .put("confirmed", obs.enabled != null)
                        .put("supports_strength", supportsStrength)
                        .put("max_strength", maxStrength)
                        .put("strength", currentStrength ?: JSONObject.NULL)
                        .put("observed_at_ms", obs.observedAtEpochMs ?: JSONObject.NULL)
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData(payload.toString())
                )
            }

            val (requestedStrength, strengthError) = resolveStrengthOrError()
            if (strengthError != null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = strengthError
                )
            }

            torchObservationStore.mutexFor(cameraId).withLock {
                val initialObs =
                    if (callbackRegistered) {
                        torchObservationStore.awaitInitialObservation(cameraId)
                    } else {
                        torchObservationStore.current(cameraId)
                    }
                if (initialObs.availability == TorchAvailability.UNAVAILABLE) {
                    return@withLock ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Flashlight is currently unavailable (TORCH_UNAVAILABLE, e.g. camera is in use)."
                    )
                }
                val targetEnabled =
                    when (normalizedAction) {
                        "on" -> true
                        "off" -> false
                        "toggle" -> {
                            val known = initialObs.enabled
                                ?: return@withLock ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result = StringResultData(""),
                                    error = "Cannot toggle flashlight because current hardware state is unknown (TORCH_STATE_UNKNOWN). Specify state='on' or state='off' explicitly."
                                )
                            !known
                        }
                        else -> false
                    }

                // 若当前已知观测状态已满足目标且无需调档，则直接返回已满足，避免冗余写入。
                val alreadyMatches =
                    initialObs.availability == TorchAvailability.AVAILABLE &&
                        initialObs.enabled == targetEnabled &&
                        (!targetEnabled || requestedStrength == null || initialObs.strength == requestedStrength)
                if (alreadyMatches) {
                    val existingStrength =
                        if (targetEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            runCatching { cameraManager.getTorchStrengthLevel(cameraId) }.getOrNull() ?: initialObs.strength
                        } else {
                            null
                        }
                    val payload =
                        JSONObject()
                            .put("camera_id", cameraId)
                            .put("available", true)
                            .put("requested_state", if (targetEnabled) "on" else "off")
                            .put("enabled", targetEnabled)
                            .put("state", if (targetEnabled) "on" else "off")
                            .put("outcome", "completed")
                            .put("confirmed", true)
                            .put("already_in_target_state", true)
                            .put("supports_strength", supportsStrength)
                            .put("max_strength", maxStrength)
                            .put("strength", existingStrength ?: JSONObject.NULL)
                            .put("observed_at_ms", initialObs.observedAtEpochMs ?: JSONObject.NULL)
                            .put("message", if (targetEnabled) "Flashlight is already on" else "Flashlight is already off")
                    return@withLock ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = StringResultData(payload.toString())
                    )
                }

                val preRevision = initialObs.revision
                if (targetEnabled) {
                    if (supportsStrength && requestedStrength != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        cameraManager.turnOnTorchWithStrengthLevel(cameraId, requestedStrength)
                    } else {
                        cameraManager.setTorchMode(cameraId, true)
                    }
                } else {
                    cameraManager.setTorchMode(cameraId, false)
                }

                val (observedAfter, confirmed) =
                    if (callbackRegistered) {
                        torchObservationStore.awaitTargetConfirmation(cameraId, preRevision, targetEnabled)
                    } else {
                        torchObservationStore.current(cameraId) to false
                    }

                val observedStrength =
                    if (confirmed && targetEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        runCatching { cameraManager.getTorchStrengthLevel(cameraId) }.getOrNull() ?: observedAfter.strength
                    } else {
                        null
                    }

                val requestedWire = if (targetEnabled) "on" else "off"
                val payload =
                    JSONObject()
                        .put("camera_id", cameraId)
                        .put("available", observedAfter.availability != TorchAvailability.UNAVAILABLE)
                        .put("requested_state", requestedWire)
                        .put("enabled", observedAfter.enabled ?: JSONObject.NULL)
                        .put("state", observedAfter.stateWire)
                        .put("outcome", if (confirmed) "completed" else "unknown")
                        .put("confirmed", confirmed)
                        .put("supports_strength", supportsStrength)
                        .put("max_strength", maxStrength)
                        .put("strength", observedStrength ?: JSONObject.NULL)
                        .put("observed_at_ms", observedAfter.observedAtEpochMs ?: JSONObject.NULL)
                        .put(
                            "message",
                            when {
                                confirmed && targetEnabled -> "Flashlight turned on"
                                confirmed && !targetEnabled -> "Flashlight turned off"
                                targetEnabled -> "Turn-on requested; flashlight state unconfirmed"
                                else -> "Turn-off requested; flashlight state unconfirmed"
                            }
                        )
                ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData(payload.toString())
                )
            }
        } catch (e: CameraAccessException) {
            val reason =
                when (e.reason) {
                    CameraAccessException.CAMERA_IN_USE -> "CAMERA_IN_USE (camera is currently occupied by another app)"
                    CameraAccessException.MAX_CAMERAS_IN_USE -> "MAX_CAMERAS_IN_USE (too many active camera devices)"
                    CameraAccessException.CAMERA_DISABLED -> "CAMERA_DISABLED (camera is disabled by device policy)"
                    CameraAccessException.CAMERA_DISCONNECTED -> "CAMERA_DISCONNECTED (camera device is unavailable)"
                    else -> "CAMERA_ERROR (code=${e.reason})"
                }
            AppLogger.e(TAG, "CameraAccessException toggling flashlight: $reason", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Flashlight control failed: $reason - ${e.message}"
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to control flashlight", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Flashlight control failed: ${e.message}"
            )
        }
    }

    /** 使用标准 Android AudioManager 读取或调节系统音量（无需无障碍/Root/Shizuku 特权）。 */
    open suspend fun controlVolume(tool: AITool): ToolResult {
        val audioManager =
            context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "AudioManager service is unavailable on this device"
                )

        val streamName =
            (tool.parameters.find { it.name == "stream" }?.value ?: "media")
                .trim()
                .lowercase(Locale.ROOT)
        val streamType =
            when (streamName) {
                "media", "music", "" -> AudioManager.STREAM_MUSIC
                "ring", "ringer" -> AudioManager.STREAM_RING
                "alarm" -> AudioManager.STREAM_ALARM
                "notification", "notify" -> AudioManager.STREAM_NOTIFICATION
                "call", "voice", "voice_call" -> AudioManager.STREAM_VOICE_CALL
                "system" -> AudioManager.STREAM_SYSTEM
                else -> {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Unsupported stream '$streamName'. Expected: media, ring, alarm, notification, call, or system."
                    )
                }
            }
        val canonicalStream =
            when (streamType) {
                AudioManager.STREAM_MUSIC -> "media"
                AudioManager.STREAM_RING -> "ring"
                AudioManager.STREAM_ALARM -> "alarm"
                AudioManager.STREAM_NOTIFICATION -> "notification"
                AudioManager.STREAM_VOICE_CALL -> "call"
                AudioManager.STREAM_SYSTEM -> "system"
                else -> "media"
            }

        val action =
            (tool.parameters.find { it.name == "action" }?.value ?: "get")
                .trim()
                .lowercase(Locale.ROOT)
        val showUi =
            tool.parameters.find { it.name == "show_ui" }?.value?.trim()?.equals("true", ignoreCase = true) == true
        val flags = if (showUi) AudioManager.FLAG_SHOW_UI else 0

        return try {
            val maxVol = audioManager.getStreamMaxVolume(streamType).coerceAtLeast(0)
            val minVol =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    audioManager.getStreamMinVolume(streamType).coerceIn(0, maxVol)
                } else {
                    0
                }
            val isFixedVolume = audioManager.isVolumeFixed
            if (action !in setOf("get", "status", "") && isFixedVolume) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Device uses a fixed-volume audio output (FIXED_VOLUME); volume cannot be adjusted programmatically."
                )
            }

            var requestedLevel: Int? = null
            when (action) {
                "get", "status", "" -> Unit
                "up", "raise", "increase" -> {
                    val rawCount =
                        (tool.parameters.find { it.name == "count" }?.value
                            ?: tool.parameters.find { it.name == "steps" }?.value
                            ?: "1").trim()
                    val count = rawCount.toIntOrNull()
                    if (count == null || count !in 1..20) {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Invalid count '$rawCount': must be an integer between 1 and 20"
                        )
                    }
                    repeat(count) {
                        audioManager.adjustStreamVolume(streamType, AudioManager.ADJUST_RAISE, flags)
                    }
                }
                "down", "lower", "decrease" -> {
                    val rawCount =
                        (tool.parameters.find { it.name == "count" }?.value
                            ?: tool.parameters.find { it.name == "steps" }?.value
                            ?: "1").trim()
                    val count = rawCount.toIntOrNull()
                    if (count == null || count !in 1..20) {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Invalid count '$rawCount': must be an integer between 1 and 20"
                        )
                    }
                    repeat(count) {
                        audioManager.adjustStreamVolume(streamType, AudioManager.ADJUST_LOWER, flags)
                    }
                }
                "mute" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        audioManager.adjustStreamVolume(streamType, AudioManager.ADJUST_MUTE, flags)
                    } else {
                        audioManager.setStreamVolume(streamType, minVol, flags)
                    }
                }
                "unmute" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        audioManager.adjustStreamVolume(streamType, AudioManager.ADJUST_UNMUTE, flags)
                    }
                }
                "toggle_mute" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        audioManager.adjustStreamVolume(streamType, AudioManager.ADJUST_TOGGLE_MUTE, flags)
                    }
                }
                "set" -> {
                    val rawPercent = tool.parameters.find { it.name == "percent" }?.value?.trim()
                    val rawLevel = tool.parameters.find { it.name == "level" }?.value?.trim()
                    if (!rawPercent.isNullOrEmpty() && !rawLevel.isNullOrEmpty()) {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "Specify either 'percent' or 'level', not both."
                        )
                    }
                    val targetLevel =
                        when {
                            !rawPercent.isNullOrEmpty() -> {
                                val pct = rawPercent.toDoubleOrNull()
                                if (pct == null || !pct.isFinite() || pct < 0.0 || pct > 100.0) {
                                    return ToolResult(
                                        toolName = tool.name,
                                        success = false,
                                        result = StringResultData(""),
                                        error = "Invalid percent '$rawPercent': must be a number between 0 and 100"
                                    )
                                }
                                (minVol + ((maxVol - minVol) * (pct / 100.0))).roundToInt()
                                    .coerceIn(minVol, maxVol)
                            }
                            !rawLevel.isNullOrEmpty() -> {
                                val parsed = rawLevel.toIntOrNull()
                                if (parsed == null || parsed !in minVol..maxVol) {
                                    return ToolResult(
                                        toolName = tool.name,
                                        success = false,
                                        result = StringResultData(""),
                                        error = "Invalid level '$rawLevel': must be an integer between $minVol and $maxVol"
                                    )
                                }
                                parsed
                            }
                            else -> {
                                return ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result = StringResultData(""),
                                    error = "Action 'set' requires either 'percent' (0-100) or 'level' ($minVol-$maxVol)"
                                )
                            }
                        }
                    requestedLevel = targetLevel
                    audioManager.setStreamVolume(streamType, targetLevel, flags)
                }
                else -> {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Invalid volume action '$action'. Expected: get, up, down, set, mute, unmute, or toggle_mute."
                    )
                }
            }

            val currentVol = audioManager.getStreamVolume(streamType)
            val isMuted =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    audioManager.isStreamMute(streamType)
                } else {
                    currentVol <= minVol
                }
            val percent =
                if (maxVol > minVol) {
                    (((currentVol - minVol).toDouble() / (maxVol - minVol).toDouble()) * 100.0).roundToInt()
                        .coerceIn(0, 100)
                } else {
                    0
                }
            val ringerMode =
                when (audioManager.ringerMode) {
                    AudioManager.RINGER_MODE_SILENT -> "silent"
                    AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                    else -> "normal"
                }

            val payload =
                JSONObject()
                    .put("stream", canonicalStream)
                    .put("action", action)
                    .put("level", currentVol)
                    .put("min_level", minVol)
                    .put("max_level", maxVol)
                    .put("percent", percent)
                    .put("muted", isMuted)
                    .put("is_fixed_volume", isFixedVolume)
                    .put("ringer_mode", ringerMode)
                    .put("outcome", "completed")
                    .apply {
                        if (requestedLevel != null) put("requested_level", requestedLevel)
                    }
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(payload.toString())
            )
        } catch (e: SecurityException) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Volume adjustment blocked by Android Do Not Disturb policy (NOTIFICATION_POLICY_ACCESS required for ring/notification mute): ${e.message}"
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to control volume", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Volume control failed: ${e.message}"
            )
        }
    }

    /** 读取或调节屏幕亮度（严格校验每次 Settings.System.putInt 返回值与回读状态，避免部分写入假成功）。 */
    open suspend fun controlBrightness(tool: AITool): ToolResult {
        val action =
            (tool.parameters.find { it.name == "action" }?.value ?: "get")
                .trim()
                .lowercase(Locale.ROOT)
        val resolver = context.contentResolver

        return try {
            fun readSnapshot(): JSONObject {
                val rawLevel =
                    Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, -1)
                val modeInt =
                    Settings.System.getInt(
                        resolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        -1
                    )
                val mode =
                    when (modeInt) {
                        Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC -> "auto"
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL -> "manual"
                        else -> "unknown"
                    }
                val validLevel = rawLevel.takeIf { it in 0..255 }
                val percent = validLevel?.let { ((it / 255.0) * 100.0).roundToInt().coerceIn(0, 100) }
                return JSONObject()
                    .put("level", validLevel ?: JSONObject.NULL)
                    .put("max_level", 255)
                    .put("percent", percent ?: JSONObject.NULL)
                    .put("mode", mode)
            }

            if (action == "get" || action == "status" || action.isEmpty()) {
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData(readSnapshot().put("outcome", "completed").toString())
                )
            }

            if (action !in setOf("auto", "manual", "set")) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Invalid brightness action '$action'. Expected: get, set, auto, or manual."
                )
            }

            // Validate target parameters BEFORE checking permission or mutating any setting.
            var targetLevel: Int? = null
            if (action == "set") {
                val rawPercent = tool.parameters.find { it.name == "percent" }?.value?.trim()
                val rawLevel = tool.parameters.find { it.name == "level" }?.value?.trim()
                if (!rawPercent.isNullOrEmpty() && !rawLevel.isNullOrEmpty()) {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Specify either 'percent' or 'level', not both."
                    )
                }
                targetLevel =
                    when {
                        !rawPercent.isNullOrEmpty() -> {
                            val pct = rawPercent.toDoubleOrNull()
                            if (pct == null || !pct.isFinite() || pct < 0.0 || pct > 100.0) {
                                return ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result = StringResultData(""),
                                    error = "Invalid percent '$rawPercent': must be a number between 0 and 100"
                                )
                            }
                            ((pct / 100.0) * 255.0).roundToInt().coerceIn(0, 255)
                        }
                        !rawLevel.isNullOrEmpty() -> {
                            val parsed = rawLevel.toIntOrNull()
                            if (parsed == null || parsed !in 0..255) {
                                return ToolResult(
                                    toolName = tool.name,
                                    success = false,
                                    result = StringResultData(""),
                                    error = "Invalid level '$rawLevel': must be an integer between 0 and 255"
                                )
                            }
                            parsed
                        }
                        else -> {
                            return ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = "Action 'set' requires 'percent' (0-100) or 'level' (0-255)"
                            )
                        }
                    }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "WRITE_SETTINGS permission is required to modify screen brightness. Please grant 'Modify system settings' for Kiyori in Android Settings."
                )
            }

            when (action) {
                "auto" -> {
                    val modeWritten =
                        Settings.System.putInt(
                            resolver,
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                        )
                    if (!modeWritten) {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "System rejected writing SCREEN_BRIGHTNESS_MODE=auto (BRIGHTNESS_MODE_WRITE_FAILED)"
                        )
                    }
                }
                "manual" -> {
                    val modeWritten =
                        Settings.System.putInt(
                            resolver,
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                        )
                    if (!modeWritten) {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "System rejected writing SCREEN_BRIGHTNESS_MODE=manual (BRIGHTNESS_MODE_WRITE_FAILED)"
                        )
                    }
                }
                "set" -> {
                    val modeWritten =
                        Settings.System.putInt(
                            resolver,
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                        )
                    if (!modeWritten) {
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = "System rejected switching brightness mode to manual; brightness level was not written (BRIGHTNESS_MODE_WRITE_FAILED)"
                        )
                    }
                    val levelWritten =
                        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, requireNotNull(targetLevel))
                    if (!levelWritten) {
                        val partialSnapshot =
                            readSnapshot()
                                .put("outcome", "partial")
                                .put("partial", true)
                                .put("reason_code", "BRIGHTNESS_VALUE_WRITE_FAILED")
                                .put("requested_level", targetLevel)
                                .put("mode_changed", true)
                        return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(partialSnapshot.toString()),
                            error = "Brightness mode changed to manual, but writing SCREEN_BRIGHTNESS=$targetLevel failed (BRIGHTNESS_VALUE_WRITE_FAILED)"
                        )
                    }
                }
            }

            val snapshot = readSnapshot().put("outcome", "completed")
            if (targetLevel != null) {
                snapshot.put("requested_level", targetLevel)
            }
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(snapshot.toString())
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Failed to control brightness", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Brightness control failed: ${e.message}"
            )
        }
    }

    /** 使用 Android 原生 java.time.ZoneId / ZoneRules 精确计算 IANA 时区与夏令时换算。 */
    open suspend fun convertTimezone(tool: AITool): ToolResult {
        val targetTimezone = tool.parameters.find { it.name == "target_timezone" }?.value.orEmpty()
        val rawTime = tool.parameters.find { it.name == "time" }?.value
        return try {
            val payload = TimezoneConverter.convert(targetTimezone, rawTime)
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(payload.toString())
            )
        } catch (e: IllegalArgumentException) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = e.message ?: "Invalid timezone conversion arguments"
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Timezone conversion failed: ${e.message}"
            )
        }
    }

    private fun isOperitInternalPath(path: String): Boolean {
        val normalizedPath = path.trim()
        val appPackage = BuildConfig.APPLICATION_ID
        return normalizedPath.startsWith("/data/data/$appPackage") ||
            AndroidUserPathUtils.isCurrentUserPackageDataPath(normalizedPath, appPackage)
    }

    private fun stageApkForInstallIfNeeded(apkFile: File): File {
        val apkPath = apkFile.absolutePath
        if (!isOperitInternalPath(apkPath)) {
            return apkFile
        }

        val cleanOnExitDir = OperitPaths.cleanOnExitDir()
        if (!cleanOnExitDir.exists() && !cleanOnExitDir.mkdirs()) {
            throw IllegalStateException("Cannot create cleanOnExit dir: ${cleanOnExitDir.absolutePath}")
        }

        val stagedFileName = "install_${System.currentTimeMillis()}_${apkFile.name}"
        val stagedFile = File(cleanOnExitDir, stagedFileName)
        apkFile.copyTo(stagedFile, overwrite = true)
        AppLogger.d(TAG, "Staged internal apk for installer: $apkPath -> ${stagedFile.absolutePath}")
        return stagedFile
    }

    // API 26-28 没有新的同语义查询入口；此处只读取本应用的既有 AppOp 状态。
    @Suppress("DEPRECATION")
    private fun hasUsageStatsAccess(): Boolean {
        val appOpsManager = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOpsManager.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOpsManager.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }

        return mode == AppOpsManager.MODE_ALLOWED
    }

    open suspend fun toast(tool: AITool): ToolResult {
        val message = tool.parameters.find { it.name == "message" }?.value
        if (message.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide message parameter"
            )
        }

        return try {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
            }
            ToolResult(toolName = tool.name, success = true, result = StringResultData("OK"))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Toast failed: ${e.message}"
            )
        }
    }

    open suspend fun sendNotification(tool: AITool): ToolResult {
        val title = tool.parameters.find { it.name == "title" }?.value?.takeIf { it.isNotBlank() } ?: "Notification"
        val message = tool.parameters.find { it.name == "message" }?.value
        if (message.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide message parameter"
            )
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager =
                    context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channel = NotificationChannel(
                    AI_REPLY_CHANNEL_ID,
                    AI_REPLY_CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                )
                manager.createNotificationChannel(channel)
            }

            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            val pendingIntent = if (launchIntent != null) {
                PendingIntent.getActivity(
                    context,
                    0,
                    launchIntent,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    } else {
                        PendingIntent.FLAG_UPDATE_CURRENT
                    }
                )
            } else {
                null
            }

            val builder =
                NotificationCompat.Builder(context, AI_REPLY_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_kiyori_notification)
                    .setContentTitle(title)
                    .setContentText(message.take(100))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setAutoCancel(true)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(message))

            if (pendingIntent != null) {
                builder.setContentIntent(pendingIntent)
            }

            val notification = builder.build()
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val id = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
            manager.notify(id, notification)

            ToolResult(toolName = tool.name, success = true, result = StringResultData("OK"))
        } catch (e: SecurityException) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to send notification (missing permission): ${e.message}"
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to send notification: ${e.message}"
            )
        }
    }

    /** 修改系统设置 支持修改各种系统设置，如音量、亮度等 */
    open suspend fun modifySystemSetting(tool: AITool): ToolResult {
        val setting = tool.parameters.find { it.name == "setting" }?.value ?: ""
        val value = tool.parameters.find { it.name == "value" }?.value ?: ""
        val namespace = tool.parameters.find { it.name == "namespace" }?.value ?: "system"

        if (setting.isBlank() || value.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide setting and value parameters"
            )
        }

        val validNamespaces = listOf("system", "secure", "global")
        if (!validNamespaces.contains(namespace)) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Namespace must be one of: ${validNamespaces.joinToString(", ")}"
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            // 自动打开系统设置页面引导用户授权
            try {
                val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "No permission to modify system settings. Settings page opened for you, please grant WRITE_SETTINGS permission and retry."
                )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "打开设置页面失败", e)
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "No permission to modify system settings and cannot open settings page: ${e.message}"
                )
            }
        }

        return try {
            when (namespace) {
                "system" -> Settings.System.putString(context.contentResolver, setting, value)
                "secure" -> Settings.Secure.putString(context.contentResolver, setting, value)
                "global" -> Settings.Global.putString(context.contentResolver, setting, value)
            }
            val resultData = SystemSettingData(namespace = namespace, setting = setting, value = value)
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "修改系统设置时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Security exception when modifying system settings: ${e.message}. This may require higher permissions."
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "修改系统设置时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error modifying system settings: ${e.message}"
            )
        }
    }

    /** 获取系统设置的当前值 */
    open suspend fun getSystemSetting(tool: AITool): ToolResult {
        val setting = tool.parameters.find { it.name == "setting" }?.value ?: ""
        val namespace = tool.parameters.find { it.name == "namespace" }?.value ?: "system"

        if (setting.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide setting parameter"
            )
        }

        val validNamespaces = listOf("system", "secure", "global")
        if (!validNamespaces.contains(namespace)) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Namespace must be one of: ${validNamespaces.joinToString(", ")}"
            )
        }

        return try {
            val value = when (namespace) {
                "system" -> Settings.System.getString(context.contentResolver, setting)
                "secure" -> Settings.Secure.getString(context.contentResolver, setting)
                "global" -> Settings.Global.getString(context.contentResolver, setting)
                else -> null
            }

            if (value != null) {
                val resultData = SystemSettingData(namespace = namespace, setting = setting, value = value)
                ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
            } else {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to get setting: setting '$setting' not found in namespace '$namespace'."
                )
            }
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "获取系统设置时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Security exception when getting system settings: ${e.message}. This may require higher permissions."
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "获取系统设置时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error getting system settings: ${e.message}"
            )
        }
    }

    /** 安装应用程序 需要APK文件的路径 */
    open suspend fun installApp(tool: AITool): ToolResult {
        val apkPath = tool.parameters.find { it.name == "path" }?.value ?: ""

        if (apkPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = context.getString(R.string.sys_op_must_provide_apk_path)
            )
        }

        val file = File(apkPath)
        if (!file.exists()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "APK file does not exist: $apkPath"
            )
        }

        return try {
            val installFile = stageApkForInstallIfNeeded(file)
            val apkUri =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        installFile
                    )
                } else {
                    Uri.fromFile(installFile)
                }

            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(apkUri, "application/vnd.android.package-archive")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)

            val resultData = AppOperationData(
                operationType = "install_request",
                packageName = apkPath,
                success = true,
                details = context.getString(R.string.sys_op_install_request_sent)
            )
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "请求安装应用时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error requesting app installation: ${e.message}"
            )
        }
    }

    /** 卸载应用程序 需要提供包名 */
    open suspend fun uninstallApp(tool: AITool): ToolResult {
        val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""

        if (packageName.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide package_name parameter"
            )
        }

        try {
            context.packageManager.getPackageInfo(packageName, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "App not installed: $packageName"
            )
        }

        return try {
            val intent = Intent(Intent.ACTION_DELETE)
            intent.data = Uri.parse("package:$packageName")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)

            val resultData = AppOperationData(
                operationType = "uninstall_request",
                packageName = packageName,
                success = true,
                details = context.getString(R.string.sys_op_uninstall_request_sent)
            )
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "请求卸载应用时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error requesting app uninstallation: ${e.message}"
            )
        }
    }

    /** 获取已安装的应用列表 */
    suspend fun listInstalledApps(tool: AITool): ToolResult {
        val includeSystemApps =
                tool.parameters.find { it.name == "include_system_apps" }?.value?.toBoolean()
                        ?: false
        return try {
            val pm = context.packageManager
            val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            val appDetails = mutableListOf<String>()

            apps.forEach { appInfo ->
                val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (includeSystemApps || !isSystemApp) {
                    val packageName = appInfo.packageName
                    val appName =
                            try {
                                appInfo.loadLabel(pm).toString()
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                AppLogger.w(
                                        TAG,
                                        "Failed to load application label for $packageName",
                                        e
                                )
                                packageName
                            }
                    appDetails.add("$appName ($packageName)")
                }
            }

            val sortedAppDetails = appDetails.sorted()
            val resultData = AppListData(
                includesSystemApps = includeSystemApps, 
                packages = sortedAppDetails
            )
            
            ToolResult(toolName = tool.name, success = true, result = resultData)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "获取已安装应用列表时出错", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to get app list: ${e.message}"
            )
        }
    }

    /** 获取近期后台应用列表（供 AI 识别用户已打开并停留在后台的目标应用）。 */
    open suspend fun listRecentApps(tool: AITool): ToolResult {
        val limit = tool.parameters.find { it.name == "limit" }?.value?.toIntOrNull()?.coerceIn(1, 20) ?: 8
        return try {
            val tasks = BackgroundAppTaskManager.listRecentBackgroundApps(context, limit)
            val arr = JSONArray()
            for (task in tasks) {
                arr.put(
                    JSONObject().apply {
                        put("package_name", task.packageName)
                        put("app_name", task.appLabel)
                        if (!task.topActivity.isNullOrBlank()) put("top_activity", task.topActivity)
                        if (task.taskId != null) put("task_id", task.taskId)
                        if (task.displayId != null) put("display_id", task.displayId)
                        put("source", task.source)
                    },
                )
            }
            val payload = JSONObject().apply {
                put("count", tasks.size)
                put("recent_apps", arr)
            }.toString()
            ToolResult(toolName = tool.name, success = true, result = StringResultData(payload), error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "获取近期后台应用失败", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to list recent apps: ${e.message}",
            )
        }
    }

    /** 启动应用程序 如果提供了activity参数，将启动指定的活动 否则默认优先恢复后台已有页面（launch_mode=resume），传入 fresh 时冷启动首页 */
    open suspend fun startApp(tool: AITool): ToolResult {
        val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""
        val activityName = tool.parameters.find { it.name == "activity" }?.value ?: ""
        val launchModeRaw = tool.parameters.find { it.name == "launch_mode" }?.value
        val launchMode = try {
            PhoneAgentLaunchMode.parse(launchModeRaw, hasTargetApp = true)
        } catch (e: IllegalArgumentException) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = e.message ?: "Invalid launch_mode",
            )
        }

        if (packageName.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide package_name parameter"
            )
        }

        return try {
            val intent: Intent? = if (activityName.isBlank()) {
                context.packageManager.getLaunchIntentForPackage(packageName)
            } else {
                Intent(Intent.ACTION_MAIN).also {
                    it.addCategory(Intent.CATEGORY_LAUNCHER)
                    it.component = ComponentName(packageName, activityName)
                }
            }

            if (intent != null) {
                if (launchMode == PhoneAgentLaunchMode.FRESH) {
                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                } else {
                    // 仅保留 FLAG_ACTIVITY_NEW_TASK，移除 CLEAR_TASK / CLEAR_TOP / RESET_TASK_IF_NEEDED，
                    // 让 Android 按既有任务直接恢复后台停留页面而不是重启首页。
                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                val details = buildString {
                    if (activityName.isNotBlank()) append("Activity: $activityName")
                    if (launchMode == PhoneAgentLaunchMode.FRESH) {
                        if (isNotEmpty()) append("; ")
                        append("mode=fresh")
                    } else if (activityName.isBlank()) {
                        append("mode=resume")
                    }
                }
                val resultData = AppOperationData(
                    operationType = if (launchMode == PhoneAgentLaunchMode.FRESH) "start" else "resume",
                    packageName = packageName,
                    success = true,
                    details = details
                )
                ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
            } else {
                ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to start app: Cannot find app launch Intent. Please check package name or Activity name."
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "启动应用时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error starting app: ${e.message}"
            )
        }
    }

    /** 停止应用程序 */
    open suspend fun stopApp(tool: AITool): ToolResult {
        val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""

        if (packageName.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide package_name parameter"
            )
        }

        return try {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            activityManager.killBackgroundProcesses(packageName)
            val resultData = AppOperationData(
                operationType = "stop",
                packageName = packageName,
                success = true,
                details = context.getString(R.string.sys_op_stop_app_requested)
            )
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "停止应用时出现安全异常", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to stop app: ${e.message}. Requires KILL_BACKGROUND_PROCESSES permission."
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "停止应用时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error stopping app: ${e.message}"
            )
        }
    }

    /** 读取设备通知内容 获取当前设备上的通知信息 */
    open suspend fun getNotifications(tool: AITool): ToolResult {
        val limit = tool.parameters.find { it.name == "limit" }?.value?.toIntOrNull() ?: 10
        val includeOngoing =
            tool.parameters.find { it.name == "include_ongoing" }?.value?.toBoolean() ?: false

        val enabledListeners =
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: ""
        val myPackageName = context.packageName

        val hasNotificationAccess = enabledListeners
            .split(":")
            .asSequence()
            .mapNotNull { ComponentName.unflattenFromString(it) }
            .any { it.packageName == myPackageName }

        if (!hasNotificationAccess) {
            try {
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "打开通知使用权设置页面失败", e)
            }

            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Cannot read notifications. This app needs to be authorized as a Notification Listener Service."
            )
        }

        return try {
            val notifications = OperitNotificationStore.snapshot(
                limit = limit,
                includeOngoing = includeOngoing
            )
            val resultData = NotificationData(
                notifications = notifications,
                timestamp = System.currentTimeMillis()
            )
            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "获取通知时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error getting notifications: ${e.message}"
            )
        }
    }

    /** 获取应用使用时长（前台使用时间） */
    open suspend fun getAppUsageTime(tool: AITool): ToolResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "App usage time is only supported on Android 5.0 and above."
            )
        }

        val requestedPackageName =
            tool.parameters.find { it.name == "package_name" }?.value?.trim().orEmpty()
        val sinceHours = tool.parameters.find { it.name == "since_hours" }?.value?.toIntOrNull() ?: 24
        val limit = tool.parameters.find { it.name == "limit" }?.value?.toIntOrNull() ?: 10
        val includeSystemApps =
            tool.parameters.find { it.name == "include_system_apps" }?.value?.toBoolean() ?: false

        if (sinceHours <= 0) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "since_hours must be a positive integer."
            )
        }

        if (limit <= 0) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "limit must be a positive integer."
            )
        }

        if (!hasUsageStatsAccess()) {
            try {
                val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e(TAG, "打开使用情况访问设置页面失败", e)
            }

            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Cannot read app usage time. This app needs Usage Access permission. Settings page opened for you."
            )
        }

        return try {
            val endTime = System.currentTimeMillis()
            val startTime = endTime - sinceHours * 60L * 60L * 1000L
            val usageStatsManager =
                context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val rawStats =
                usageStatsManager.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY,
                    startTime,
                    endTime
                ) ?: emptyList()

            val aggregatedStats =
                rawStats
                    .groupBy { it.packageName.orEmpty() }
                    .mapNotNull { (packageName, stats) ->
                        if (packageName.isBlank()) {
                            return@mapNotNull null
                        }

                        val totalForegroundTimeMs = stats.sumOf { it.totalTimeInForeground }
                        if (totalForegroundTimeMs <= 0L) {
                            return@mapNotNull null
                        }

                        val lastTimeUsed = stats.maxOfOrNull { it.lastTimeUsed } ?: 0L
                        val applicationInfo =
                            try {
                                context.packageManager.getApplicationInfo(packageName, 0)
                            } catch (_: PackageManager.NameNotFoundException) {
                                null
                            }
                        val isSystemApp =
                            applicationInfo?.let {
                                (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                            } ?: false

                        if (requestedPackageName.isBlank() && !includeSystemApps && isSystemApp) {
                            return@mapNotNull null
                        }

                        if (requestedPackageName.isNotBlank() && requestedPackageName != packageName) {
                            return@mapNotNull null
                        }

                        val appName =
                            if (applicationInfo != null) {
                                try {
                                    applicationInfo.loadLabel(context.packageManager).toString()
                                } catch (error: Exception) {
                                    if (error is CancellationException) throw error
                                    packageName
                                }
                            } else {
                                packageName
                            }

                        AppUsageTimeEntry(
                            packageName = packageName,
                            appName = appName,
                            totalForegroundTimeMs = totalForegroundTimeMs,
                            lastTimeUsed = lastTimeUsed,
                            isSystemApp = isSystemApp
                        )
                    }
                    .sortedByDescending { it.totalForegroundTimeMs }

            val limitedEntries =
                if (requestedPackageName.isBlank()) aggregatedStats.take(limit) else aggregatedStats.take(1)

            val resultData =
                AppUsageTimeResultData(
                    startTime = startTime,
                    endTime = endTime,
                    sinceHours = sinceHours,
                    requestedPackageName = requestedPackageName.ifBlank { null },
                    includesSystemApps = includeSystemApps,
                    totalEntries = limitedEntries.size,
                    entries = limitedEntries
                )

            ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "读取应用使用时长时出现权限异常", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Security exception when reading app usage time: ${e.message}"
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "读取应用使用时长时出错", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error getting app usage time: ${e.message}"
            )
        }
    }

    private fun getBluetoothAdapter(): BluetoothAdapter? {
        return BluetoothSessionManager.adapter(context)
    }

    private fun needsBluetoothConnectPermission(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        if (!needsBluetoothConnectPermission()) {
            return true
        }
        return context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
    }

    private fun hasBluetoothScanPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) ==
                    PackageManager.PERMISSION_GRANTED
        }
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                        PackageManager.PERMISSION_GRANTED
    }

    private fun requiredBluetoothPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    private fun bluetoothConnectPermissionError(toolName: String): ToolResult {
        return ToolResult(
                toolName = toolName,
                success = false,
                result = StringResultData(""),
                error = "Bluetooth nearby devices permission is required. Call request_bluetooth_permission first."
        )
    }

    private fun bluetoothScanPermissionError(toolName: String): ToolResult {
        return ToolResult(
                toolName = toolName,
                success = false,
                result = StringResultData(""),
                error = "Bluetooth scan permission is required. Call request_bluetooth_permission first."
        )
    }

    private fun bluetoothStateName(state: Int): String {
        return when (state) {
            BluetoothAdapter.STATE_OFF -> "off"
            BluetoothAdapter.STATE_TURNING_ON -> "turning_on"
            BluetoothAdapter.STATE_ON -> "on"
            BluetoothAdapter.STATE_TURNING_OFF -> "turning_off"
            else -> "unknown"
        }
    }

    private fun bluetoothDeviceTypeName(type: Int): String {
        return BluetoothSessionManager.deviceTypeName(type)
    }

    private fun bluetoothBondStateName(state: Int): String {
        return BluetoothSessionManager.bondStateName(state)
    }

    open suspend fun requestBluetoothPermission(tool: AITool): ToolResult {
        if (hasBluetoothConnectPermission() && hasBluetoothScanPermission()) {
            return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData("Bluetooth permission granted")
            )
        }

        val results =
                WebSessionPermissionRequestCoordinator.requestPermissions(
                        context,
                        requiredBluetoothPermissions()
                )
        val granted =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    results[Manifest.permission.BLUETOOTH_CONNECT] == true &&
                            results[Manifest.permission.BLUETOOTH_SCAN] == true
                } else {
                    results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                }
        return ToolResult(
                toolName = tool.name,
                success = granted,
                result = StringResultData(if (granted) "Bluetooth permission granted" else ""),
                error = if (granted) "" else "Bluetooth nearby devices permission was denied."
        )
    }

    open suspend fun getBluetoothState(tool: AITool): ToolResult {
        val adapter = getBluetoothAdapter()
        if (adapter == null) {
            return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothStateData(supported = false, enabled = false, state = "unsupported"),
                    error = ""
            )
        }

        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            val stateName = bluetoothStateName(adapter.state)
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                            BluetoothStateData(
                                    supported = true,
                                    enabled = adapter.isEnabled,
                                    state = stateName
                            ),
                    error = ""
            )
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "读取蓝牙状态时出现权限异常", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Security exception when reading Bluetooth state: ${e.message}"
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "读取蓝牙状态时出错", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error reading Bluetooth state: ${e.message}"
            )
        }
    }

    open suspend fun requestEnableBluetooth(tool: AITool): ToolResult {
        val adapter = getBluetoothAdapter()
        if (adapter == null) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Bluetooth is not supported on this device."
            )
        }

        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            if (adapter.isEnabled) {
                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = StringResultData("Bluetooth is already enabled"),
                        error = ""
                )
            }

            withContext(Dispatchers.Main) {
                val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }

            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = StringResultData("Bluetooth enable request opened"),
                    error = ""
            )
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "请求开启蓝牙时出现权限异常", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Security exception when requesting Bluetooth enable: ${e.message}"
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "请求开启蓝牙时出错", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error requesting Bluetooth enable: ${e.message}"
            )
        }
    }

    open suspend fun listBluetoothBondedDevices(tool: AITool): ToolResult {
        val adapter = getBluetoothAdapter()
        if (adapter == null) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Bluetooth is not supported on this device."
            )
        }

        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            val devices =
                    adapter.bondedDevices
                            .map { device ->
                                BluetoothDeviceData(
                                        name = device.name,
                                        address = device.address,
                                        type = bluetoothDeviceTypeName(device.type),
                                        bondState = bluetoothBondStateName(device.bondState)
                                )
                            }
                            .sortedWith(compareBy<BluetoothDeviceData> { it.name ?: "" }.thenBy { it.address })

            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothBondedDevicesData(devices),
                    error = ""
            )
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "读取已配对蓝牙设备时出现权限异常", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Security exception when listing bonded Bluetooth devices: ${e.message}"
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "读取已配对蓝牙设备时出错", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error listing bonded Bluetooth devices: ${e.message}"
            )
        }
    }

    open suspend fun scanBluetoothDevices(tool: AITool): ToolResult {
        val durationMs = tool.parameters.find { it.name == "duration_ms" }?.value?.toLongOrNull() ?: 10000L
        val includeBle = tool.parameters.find { it.name == "include_ble" }?.value?.toBoolean() ?: true

        if (!hasBluetoothScanPermission()) {
            return bluetoothScanPermissionError(tool.name)
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothSessionManager.scan(context, durationMs, includeBle),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "扫描蓝牙设备时出错", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error scanning Bluetooth devices: ${e.message}"
            )
        }
    }

    open suspend fun connectBluetooth(tool: AITool): ToolResult {
        val address = tool.parameters.find { it.name == "address" }?.value?.trim().orEmpty()
        val uuid = tool.parameters.find { it.name == "uuid" }?.value
        if (address.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide address parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothSessionManager.connectClassic(context, address, BluetoothSessionManager.parseUuid(uuid)),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "连接蓝牙设备时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error connecting Bluetooth device: ${e.message}")
        }
    }

    open suspend fun listenBluetooth(tool: AITool): ToolResult {
        val name = tool.parameters.find { it.name == "name" }?.value?.takeIf { it.isNotBlank() } ?: "Kiyori Bluetooth"
        val uuid = tool.parameters.find { it.name == "uuid" }?.value
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothSessionManager.listenClassic(context, name, BluetoothSessionManager.parseUuid(uuid)),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "创建蓝牙监听时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error listening for Bluetooth connections: ${e.message}")
        }
    }

    open suspend fun acceptBluetooth(tool: AITool): ToolResult {
        val listenerId = tool.parameters.find { it.name == "listener_session_id" }?.value?.trim().orEmpty()
        val timeoutMs = tool.parameters.find { it.name == "timeout_ms" }?.value?.toIntOrNull() ?: 30000
        if (listenerId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide listener_session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothSessionManager.acceptClassic(listenerId, timeoutMs),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "接受蓝牙连接时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error accepting Bluetooth connection: ${e.message}")
        }
    }

    private fun bluetoothPayload(tool: AITool): ByteArray {
        val text = tool.parameters.find { it.name == "text" }?.value
        val dataBase64 = tool.parameters.find { it.name == "data_base64" }?.value
        return BluetoothSessionManager.decodePayload(text, dataBase64)
    }

    open suspend fun sendBluetooth(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothSessionManager.sendClassic(sessionId, bluetoothPayload(tool)),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "发送蓝牙数据时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error sending Bluetooth data: ${e.message}")
        }
    }

    open suspend fun readBluetooth(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        val maxBytes = tool.parameters.find { it.name == "max_bytes" }?.value?.toIntOrNull() ?: 4096
        val timeoutMs = tool.parameters.find { it.name == "timeout_ms" }?.value?.toLongOrNull() ?: 3000L
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothSessionManager.readClassic(sessionId, maxBytes, timeoutMs),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "读取蓝牙数据时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error reading Bluetooth data: ${e.message}")
        }
    }

    open suspend fun sendAndReadBluetooth(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        val maxBytes = tool.parameters.find { it.name == "max_bytes" }?.value?.toIntOrNull() ?: 4096
        val timeoutMs = tool.parameters.find { it.name == "timeout_ms" }?.value?.toLongOrNull() ?: 3000L
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothSessionManager.sendAndReadClassic(sessionId, bluetoothPayload(tool), maxBytes, timeoutMs),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "发送并读取蓝牙数据时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error sending and reading Bluetooth data: ${e.message}")
        }
    }

    open suspend fun closeBluetooth(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        return try {
            BluetoothSessionManager.closeAny(context, sessionId)
            ToolResult(toolName = tool.name, success = true, result = StringResultData("Bluetooth session closed"), error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "关闭蓝牙会话时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error closing Bluetooth session: ${e.message}")
        }
    }

    open suspend fun connectBle(tool: AITool): ToolResult {
        val address = tool.parameters.find { it.name == "address" }?.value?.trim().orEmpty()
        val autoConnect = tool.parameters.find { it.name == "auto_connect" }?.value?.toBoolean() ?: false
        if (address.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide address parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }

        return try {
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = BluetoothSessionManager.connectBle(context, address, autoConnect),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "连接 BLE 设备时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error connecting BLE device: ${e.message}")
        }
    }

    open suspend fun discoverBleServices(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        val timeoutMs = tool.parameters.find { it.name == "timeout_ms" }?.value?.toLongOrNull() ?: 10000L
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }
        return try {
            ToolResult(toolName = tool.name, success = true, result = BluetoothSessionManager.discoverBleServices(sessionId, timeoutMs), error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "发现 BLE 服务时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error discovering BLE services: ${e.message}")
        }
    }

    private fun uuidParameter(tool: AITool, name: String) =
            java.util.UUID.fromString(tool.parameters.find { it.name == name }?.value?.trim().orEmpty())

    private fun serviceUuid(tool: AITool) = uuidParameter(tool, "service_uuid")

    private fun characteristicUuid(tool: AITool) = uuidParameter(tool, "characteristic_uuid")

    open suspend fun readBleCharacteristic(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        val timeoutMs = tool.parameters.find { it.name == "timeout_ms" }?.value?.toLongOrNull() ?: 5000L
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }
        return try {
            ToolResult(toolName = tool.name, success = true, result = BluetoothSessionManager.readBleCharacteristic(sessionId, serviceUuid(tool), characteristicUuid(tool), timeoutMs), error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "读取 BLE 特征时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error reading BLE characteristic: ${e.message}")
        }
    }

    open suspend fun writeBleCharacteristic(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }
        return try {
            ToolResult(toolName = tool.name, success = true, result = BluetoothSessionManager.writeBleCharacteristic(sessionId, serviceUuid(tool), characteristicUuid(tool), bluetoothPayload(tool)), error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "写入 BLE 特征时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error writing BLE characteristic: ${e.message}")
        }
    }

    open suspend fun writeAndReadBleCharacteristic(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        val timeoutMs = tool.parameters.find { it.name == "timeout_ms" }?.value?.toLongOrNull() ?: 5000L
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }
        return try {
            BluetoothSessionManager.writeBleCharacteristic(
                    sessionId,
                    uuidParameter(tool, "write_service_uuid"),
                    uuidParameter(tool, "write_characteristic_uuid"),
                    bluetoothPayload(tool)
            )
            ToolResult(
                    toolName = tool.name,
                    success = true,
                    result =
                            BluetoothSessionManager.readBleCharacteristic(
                                    sessionId,
                                    uuidParameter(tool, "read_service_uuid"),
                                    uuidParameter(tool, "read_characteristic_uuid"),
                                    timeoutMs
                            ),
                    error = ""
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "写入并读取 BLE 特征时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error writing and reading BLE characteristic: ${e.message}")
        }
    }

    open suspend fun subscribeBleCharacteristic(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        val enable = tool.parameters.find { it.name == "enable" }?.value?.toBoolean() ?: true
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }
        return try {
            ToolResult(toolName = tool.name, success = true, result = BluetoothSessionManager.subscribeBleCharacteristic(sessionId, serviceUuid(tool), characteristicUuid(tool), enable), error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "订阅 BLE 特征时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error subscribing BLE characteristic: ${e.message}")
        }
    }

    open suspend fun readBleNotifications(tool: AITool): ToolResult {
        val sessionId = tool.parameters.find { it.name == "session_id" }?.value?.trim().orEmpty()
        val limit = tool.parameters.find { it.name == "limit" }?.value?.toIntOrNull() ?: 20
        if (sessionId.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Must provide session_id parameter")
        }
        if (!hasBluetoothConnectPermission()) {
            return bluetoothConnectPermissionError(tool.name)
        }
        return try {
            ToolResult(toolName = tool.name, success = true, result = BluetoothSessionManager.readBleNotifications(sessionId, limit), error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "读取 BLE 通知时出错", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Error reading BLE notifications: ${e.message}")
        }
    }

    /** 获取设备位置信息 通过系统API获取当前设备位置 */
    suspend fun getDeviceLocation(tool: AITool): ToolResult {
        val timeout = tool.parameters.find { it.name == "timeout" }?.value?.toIntOrNull() ?: 10
        val highAccuracy =
                tool.parameters.find { it.name == "high_accuracy" }?.value?.toBoolean() ?: false
        val includeAddress =
                tool.parameters.find { it.name == "include_address" }?.value?.toBoolean() ?: true

        return try {
            // 检查位置权限
            val hasFineLocationPermission =
                    context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED

            val hasCoarseLocationPermission =
                    context.checkSelfPermission(
                            android.Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED

            // 如果没有任何位置权限，返回错误
            if (!hasFineLocationPermission && !hasCoarseLocationPermission) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = context.getString(R.string.sys_op_location_permission_not_granted)
                )
            }

            // 根据精度要求和权限情况决定使用哪种精度
            val actualHighAccuracy = highAccuracy && hasFineLocationPermission

            // 使用Dispatchers.Main确保在主线程上执行位置操作
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            val locationResult =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        kotlinx.coroutines.suspendCancellableCoroutine<Location?> { continuation ->
                            val locationManager =
                                    context.getSystemService(Context.LOCATION_SERVICE) as
                                            LocationManager

                            // 选择合适的位置提供者
                            val provider =
                                    when {
                                        actualHighAccuracy &&
                                                locationManager.isProviderEnabled(
                                                        LocationManager.GPS_PROVIDER
                                                ) -> LocationManager.GPS_PROVIDER
                                        locationManager.isProviderEnabled(
                                                LocationManager.NETWORK_PROVIDER
                                        ) -> LocationManager.NETWORK_PROVIDER
                                        locationManager.isProviderEnabled(
                                                LocationManager.PASSIVE_PROVIDER
                                        ) -> LocationManager.PASSIVE_PROVIDER
                                        else -> null
                                    }

                            if (provider == null) {
                                continuation.resume(null) { cause, _, _ ->
                                    AppLogger.e(TAG, "位置请求取消", cause)
                                }
                                return@suspendCancellableCoroutine
                            }

                            // 尝试获取最后已知位置
                            val lastKnownLocation =
                                    try {
                                        if (actualHighAccuracy && hasFineLocationPermission) {
                                            locationManager.getLastKnownLocation(
                                                    LocationManager.GPS_PROVIDER
                                            )
                                                    ?: locationManager.getLastKnownLocation(
                                                            LocationManager.NETWORK_PROVIDER
                                                    )
                                        } else if (hasCoarseLocationPermission) {
                                            locationManager.getLastKnownLocation(
                                                    LocationManager.NETWORK_PROVIDER
                                            )
                                                    ?: locationManager.getLastKnownLocation(
                                                            LocationManager.PASSIVE_PROVIDER
                                                    )
                                        } else {
                                            null
                                        }
                                    } catch (e: SecurityException) {
                                        AppLogger.e(TAG, "获取最后已知位置失败", e)
                                        null
                                    }

                            // 如果有最后已知位置且足够新（10分钟内），直接返回
                            if (lastKnownLocation != null &&
                                            System.currentTimeMillis() - lastKnownLocation.time <
                                                    10 * 60 * 1000
                            ) {
                                continuation.resume(lastKnownLocation) { cause, _, _ ->
                                    AppLogger.e(TAG, "位置请求取消", cause)
                                }
                                return@suspendCancellableCoroutine
                            }

                            // 否则请求位置更新
                            var timeoutJob: kotlinx.coroutines.Job? = null
                            val locationListener =
                                    object : android.location.LocationListener {
                                        override fun onLocationChanged(location: Location) {
                                            timeoutJob?.cancel()
                                            if (!continuation.isCompleted) {
                                                locationManager.removeUpdates(this)
                                                continuation.resume(location) { cause, _, _ ->
                                                    AppLogger.e(TAG, "位置请求取消", cause)
                                                }
                                            }
                                        }

                                        override fun onProviderDisabled(provider: String) {
                                            // 如果提供者被禁用，尝试使用最后已知位置
                                            if (!continuation.isCompleted) {
                                                timeoutJob?.cancel()
                                                locationManager.removeUpdates(this)
                                                if (lastKnownLocation != null) {
                                                    continuation.resume(lastKnownLocation) { cause, _, _ ->
                                                        AppLogger.e(TAG, "位置请求取消", cause)
                                                    }
                                                } else {
                                                    continuation.resume(null) { cause, _, _ ->
                                                        AppLogger.e(TAG, "位置请求取消", cause)
                                                    }
                                                }
                                            }
                                        }

                                        override fun onProviderEnabled(provider: String) {
                                            // 不需要处理
                                        }

                                        @Deprecated("Deprecated in Java")
                                        override fun onStatusChanged(
                                                provider: String,
                                                status: Int,
                                                extras: android.os.Bundle
                                        ) {
                                            // 不需要处理
                                        }
                                    }

                            try {
                                // 设置位置请求参数
                                locationManager.requestLocationUpdates(
                                        provider,
                                        0, // 最小时间间隔
                                        0f, // 最小距离变化
                                        locationListener
                                )

                                if (!continuation.isCompleted) {
                                    // 超时任务绑定到当前请求，页面或工具调用取消时会一并停止。
                                    timeoutJob =
                                        kotlinx.coroutines.CoroutineScope(continuation.context).launch {
                                            delay(timeout * 1000L)
                                        if (!continuation.isCompleted) {
                                            locationManager.removeUpdates(locationListener)
                                            // 如果超时，尝试使用最后已知位置
                                            continuation.resume(lastKnownLocation) { cause, _, _ ->
                                                AppLogger.e(TAG, "位置请求取消", cause)
                                            }
                                        }
                                    }
                                }

                                // 如果协程被取消，移除位置更新
                                continuation.invokeOnCancellation {
                                    timeoutJob?.cancel()
                                    Handler(Looper.getMainLooper()).post {
                                        try {
                                            locationManager.removeUpdates(locationListener)
                                        } catch (e: Exception) {
                                            if (e is CancellationException) throw e
                                            AppLogger.e(TAG, "移除位置更新失败", e)
                                        }
                                    }
                                }
                            } catch (e: SecurityException) {
                                continuation.resume(lastKnownLocation) { cause, _, _ ->
                                    AppLogger.e(TAG, "位置请求取消", cause)
                                }
                                AppLogger.e(TAG, "请求位置更新失败", e)
                            }
                        }
                    }

            // 处理位置结果
            if (locationResult == null) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = context.getString(R.string.sys_op_cannot_get_location)
                )
            }

            val resultData =
                    if (includeAddress) {
                        // 获取地址信息
                        val addressInfo =
                                getAddressFromLocation(
                                        locationResult.latitude,
                                        locationResult.longitude
                                )

                        LocationData(
                                latitude = locationResult.latitude,
                                longitude = locationResult.longitude,
                                accuracy = locationResult.accuracy,
                                provider = locationResult.provider ?: "unknown",
                                timestamp = locationResult.time,
                                rawData = locationResult.toString(),
                                city = addressInfo.city,
                                address = addressInfo.address,
                                country = addressInfo.country,
                                province = addressInfo.province
                        )
                    } else {
                        LocationData(
                                latitude = locationResult.latitude,
                                longitude = locationResult.longitude,
                                accuracy = locationResult.accuracy,
                                provider = locationResult.provider ?: "unknown",
                                timestamp = locationResult.time,
                                rawData = locationResult.toString()
                        )
                    }

            return ToolResult(toolName = tool.name, success = true, result = resultData, error = "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "获取位置信息时出错", e)
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error getting location information: ${e.message}"
            )
        }
    }

    /**
     * 从经纬度获取地址信息
     * @param latitude 纬度
     * @param longitude 经度
     * @return 包含地址信息的数据类
     */
    // API 26-32 仅提供同步 Geocoder 接口；调用方已在 IO 调度器执行该工具。
    @Suppress("DEPRECATION")
    private fun getAddressFromLocation(latitude: Double, longitude: Double): AddressInfo {
        try {
            val geocoder = Geocoder(context, Locale.getDefault())

            // 尝试获取地址
            val addresses = geocoder.getFromLocation(latitude, longitude, 1)

            if (addresses != null && addresses.isNotEmpty()) {
                val address = addresses[0]

                return AddressInfo(
                        address = address.getAddressLine(0) ?: "",
                        city = address.locality ?: address.subAdminArea ?: "",
                        province = address.adminArea ?: "",
                        country = address.countryName ?: "",
                        postalCode = address.postalCode ?: ""
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "获取地址信息时出错", e)
        }

        // 如果无法获取地址信息，返回空对象
        return AddressInfo("", "", "", "", "")
    }

    /** 地址信息数据类 */
    data class AddressInfo(
            val address: String, // 完整地址
            val city: String, // 城市
            val province: String, // 省/州
            val country: String, // 国家
            val postalCode: String // 邮政编码
    )
}
