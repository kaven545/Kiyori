package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import java.util.Locale
import org.json.JSONObject

internal sealed interface DeviceActionCardData {
    data class Flashlight(
        val enabled: Boolean?,
        val stateLabel: String,
        val requestedState: String?,
        val confirmed: Boolean,
        val outcome: String,
        val message: String,
        val strength: Int?,
        val maxStrength: Int,
        val supportsStrength: Boolean,
    ) : DeviceActionCardData

    data class Volume(
        val stream: String,
        val percent: Int,
        val level: Int?,
        val maxLevel: Int?,
        val muted: Boolean,
        val ringerMode: String?,
        val message: String,
    ) : DeviceActionCardData

    data class Brightness(
        val percent: Int?,
        val mode: String,
        val partial: Boolean,
        val message: String,
    ) : DeviceActionCardData

    data class Toggle(
        val toggleName: String,
        val state: String,
        val scope: String?,
        val requiresUserConfirmation: Boolean,
        val message: String,
    ) : DeviceActionCardData

    data class Confirmation(
        val confirmKind: String,
        val primaryLabel: String,
        val detailLine: String?,
        val message: String,
    ) : DeviceActionCardData

    data class DeviceStatus(
        val batteryLevel: String?,
        val batteryCharging: Boolean?,
        val memorySummary: String?,
        val storageSummary: String?,
        val deviceModel: String?,
        val androidVersion: String?,
        val network: String?,
    ) : DeviceActionCardData
}

internal object DeviceActionResultParser {
    private val SUPPORTED_TOOLS =
        setOf(
            "daily_life:toggle_flashlight",
            "daily_life:get_flashlight_state",
            "daily_life:adjust_volume",
            "daily_life:get_volume",
            "daily_life:set_brightness",
            "daily_life:device_status",
            "daily_life:toggle_wifi",
            "daily_life:toggle_dark_mode",
            "daily_life:set_alarm",
            "daily_life:set_reminder",
            "control_flashlight",
            "control_volume",
            "control_brightness",
        )

    fun parse(toolName: String, resultContent: String): DeviceActionCardData? {
        val normalizedTool = toolName.trim().lowercase(Locale.ROOT)
        if (normalizedTool !in SUPPORTED_TOOLS) return null
        val trimmed = resultContent.trim()
        if (!trimmed.startsWith("{")) return null
        val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        val payload = root.optJSONObject("data") ?: root
        val cardType = payload.optString("card_type", root.optString("card_type", "")).trim().lowercase(Locale.ROOT)
        val isPartial = payload.optBoolean("partial", root.optBoolean("partial", false))
        val outcome = payload.optString("outcome", root.optString("outcome", "")).trim().lowercase(Locale.ROOT)
        if (root.has("success") && !root.optBoolean("success", true)) {
            // Allow rendering structured partial/unknown/unavailable cards (e.g. brightness partial write or flashlight unconfirmed/unavailable)
            val allowFailedStructured =
                isPartial ||
                    outcome == "partial" ||
                    outcome == "unknown" ||
                    cardType == "flashlight" && payload.optString("state", "").trim().lowercase(Locale.ROOT) in setOf("unknown", "unavailable")
            if (!allowFailedStructured) return null
        }

        return when {
            cardType == "flashlight" || normalizedTool.contains("flashlight") -> {
                val stateStr = payload.optString("state", "").trim().lowercase(Locale.ROOT)
                val enabled: Boolean? =
                    when {
                        stateStr == "unknown" || stateStr == "unavailable" -> null
                        payload.has("enabled") && !payload.isNull("enabled") -> payload.optBoolean("enabled")
                        stateStr == "on" -> true
                        stateStr == "off" -> false
                        else -> null
                    }
                val resolvedState =
                    stateStr.ifBlank {
                        when (enabled) {
                            true -> "on"
                            false -> "off"
                            null -> "unknown"
                        }
                    }
                val confirmed =
                    if (payload.has("confirmed") && !payload.isNull("confirmed")) {
                        payload.optBoolean("confirmed", false)
                    } else if (root.has("confirmed") && !root.isNull("confirmed")) {
                        root.optBoolean("confirmed", false)
                    } else {
                        resolvedState == "on" || resolvedState == "off"
                    }
                val requestedState =
                    payload.optString("requested_state", root.optString("requested_state", ""))
                        .trim()
                        .lowercase(Locale.ROOT)
                        .ifEmpty { null }
                val maxStrength = payload.optInt("max_strength", 1).coerceAtLeast(1)
                val strength =
                    if (payload.has("strength") && !payload.isNull("strength")) {
                        payload.optInt("strength", -1).takeIf { it > 0 }
                    } else {
                        null
                    }
                DeviceActionCardData.Flashlight(
                    enabled = enabled,
                    stateLabel = resolvedState,
                    requestedState = requestedState,
                    confirmed = confirmed,
                    outcome = outcome.ifBlank { if (confirmed) "completed" else "unknown" },
                    message = root.optString("message", "").trim(),
                    strength = strength,
                    maxStrength = maxStrength,
                    supportsStrength = payload.optBoolean("supports_strength", false) && maxStrength > 1,
                )
            }

            cardType == "volume" || normalizedTool.contains("volume") -> {
                if (!payload.has("percent") && !payload.has("level")) return null
                val percent = payload.optInt("percent", 0).coerceIn(0, 100)
                val level = if (payload.has("level") && !payload.isNull("level")) payload.optInt("level") else null
                val maxLevel = if (payload.has("max_level") && !payload.isNull("max_level")) payload.optInt("max_level") else null
                DeviceActionCardData.Volume(
                    stream = payload.optString("stream", "media").trim(),
                    percent = percent,
                    level = level,
                    maxLevel = maxLevel,
                    muted = payload.optBoolean("muted", false),
                    ringerMode = payload.optString("ringer_mode", "").trim().ifEmpty { null },
                    message = root.optString("message", "").trim(),
                )
            }

            cardType == "brightness" || normalizedTool.contains("brightness") -> {
                if (!payload.has("percent") && !payload.has("mode")) return null
                val percent =
                    if (payload.has("percent") && !payload.isNull("percent")) {
                        payload.optInt("percent", -1).takeIf { it in 0..100 }
                    } else {
                        null
                    }
                DeviceActionCardData.Brightness(
                    percent = percent,
                    mode = payload.optString("mode", "unknown").trim().lowercase(Locale.ROOT),
                    partial = isPartial || outcome == "partial",
                    message = root.optString("message", "").trim(),
                )
            }

            cardType == "reminder_confirm" || normalizedTool == "daily_life:set_alarm" || normalizedTool == "daily_life:set_reminder" -> {
                val confirmKind =
                    payload.optString("confirm_kind", "").trim().ifEmpty {
                        if (normalizedTool == "daily_life:set_alarm") "alarm" else "calendar"
                    }
                val primaryLabel =
                    if (confirmKind == "alarm") {
                        val alarmTime = payload.optString("alarm_time", "").trim()
                        val label = payload.optString("label", "").trim()
                        listOf(alarmTime, label).filter(String::isNotEmpty).joinToString(" · ")
                            .ifEmpty { "Alarm" }
                    } else {
                        payload.optString("title", "").trim().ifEmpty { "Calendar Reminder" }
                    }
                val repeatDays = payload.optJSONArray("repeat_days")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i -> arr.optInt(i, -1).takeIf { it in 1..7 } }
                }.orEmpty()
                val detailLine =
                    when {
                        confirmKind == "alarm" && repeatDays.isNotEmpty() ->
                            repeatDays.joinToString(", ") { dayNumberToShortLabel(it) }
                        confirmKind == "calendar" ->
                            payload.optString("due_date", "").trim().ifEmpty { null }
                        else -> null
                    }
                DeviceActionCardData.Confirmation(
                    confirmKind = confirmKind,
                    primaryLabel = primaryLabel,
                    detailLine = detailLine,
                    message = root.optString("message", "").trim(),
                )
            }

            cardType == "device_toggle" || normalizedTool.contains("toggle_wifi") || normalizedTool.contains("toggle_dark_mode") -> {
                val toggleName =
                    payload.optString("toggle_name", "").trim().ifEmpty {
                        if (normalizedTool.contains("wifi")) "wifi" else "dark_mode"
                    }
                DeviceActionCardData.Toggle(
                    toggleName = toggleName,
                    state = payload.optString("state", "").trim().lowercase(Locale.ROOT),
                    scope = payload.optString("scope", "").trim().ifEmpty { null },
                    requiresUserConfirmation = payload.optBoolean("requires_user_confirmation", root.optBoolean("requires_user_confirmation", false)),
                    message = root.optString("message", "").trim(),
                )
            }

            cardType == "device_status" || normalizedTool == "daily_life:device_status" -> {
                val battery = payload.optJSONObject("battery")
                val memory = payload.optJSONObject("memory")
                val storage = payload.optJSONObject("storage")
                val device = payload.optJSONObject("device")
                if (battery == null && memory == null && device == null) return null
                val batteryLevel = battery?.opt("level")?.toString()?.trim()?.ifEmpty { null }
                val batteryCharging =
                    if (battery != null && battery.has("charging") && !battery.isNull("charging")) {
                        battery.optBoolean("charging")
                    } else {
                        null
                    }
                val memAvail = memory?.optString("available", "")?.trim().orEmpty()
                val memTotal = memory?.optString("total", "")?.trim().orEmpty()
                val storAvail = storage?.optString("available", "")?.trim().orEmpty()
                val storTotal = storage?.optString("total", "")?.trim().orEmpty()
                DeviceActionCardData.DeviceStatus(
                    batteryLevel = batteryLevel,
                    batteryCharging = batteryCharging,
                    memorySummary = if (memAvail.isNotEmpty() && memTotal.isNotEmpty()) "$memAvail / $memTotal" else memAvail.ifEmpty { null },
                    storageSummary = if (storAvail.isNotEmpty() && storTotal.isNotEmpty()) "$storAvail / $storTotal" else storAvail.ifEmpty { null },
                    deviceModel = listOfNotNull(
                        device?.optString("manufacturer", "")?.trim()?.ifEmpty { null },
                        device?.optString("model", "")?.trim()?.ifEmpty { null },
                    ).joinToString(" ").ifEmpty { null },
                    androidVersion = device?.optString("androidVersion", "")?.trim()?.ifEmpty { null },
                    network = payload.optString("network", "").trim().ifEmpty { null },
                )
            }

            else -> null
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeviceActionToolResultDisplay(
    data: DeviceActionCardData,
    modifier: Modifier = Modifier,
) {
    val appLocale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val isZh = appLocale.language.startsWith("zh", ignoreCase = true)
    Card(
        modifier = modifier.fillMaxWidth().padding(vertical = 3.dp),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        when (data) {
            is DeviceActionCardData.Flashlight -> {
                val isOn = data.enabled == true && data.confirmed
                val isUnconfirmed = !data.confirmed && data.requestedState != null
                val isUnavailable = data.stateLabel == "unavailable"
                val isUnknown = data.enabled == null && !isUnavailable
                val tone =
                    when {
                        isOn -> KiyoriSemanticTone.ORANGE.resolveColors()
                        isUnavailable || isUnconfirmed -> KiyoriSemanticTone.ORANGE.resolveColors()
                        else -> KiyoriSemanticTone.CYAN.resolveColors()
                    }
                val icon =
                    when {
                        isOn -> Icons.Outlined.FlashlightOn
                        isUnknown || isUnconfirmed -> Icons.AutoMirrored.Outlined.HelpOutline
                        else -> Icons.Outlined.FlashlightOff
                    }
                val pillText =
                    when {
                        isUnavailable -> if (isZh) "暂不可用" else "Unavailable"
                        isUnconfirmed -> if (isZh) "待核实" else "Unconfirmed"
                        data.enabled == true -> if (isZh) "已开启" else "ON"
                        data.enabled == false -> if (isZh) "已关闭" else "OFF"
                        else -> if (isZh) "状态未知" else "Unknown"
                    }
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeviceIconBadge(
                            icon = icon,
                            tint = tone.icon,
                            container = tone.container,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isZh) "手电筒" else "Flashlight",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val fallbackDesc =
                                when {
                                    data.message.isNotBlank() -> data.message
                                    isUnknown -> if (isZh) "暂时未收到设备的实际开关状态" else "No hardware state observed yet"
                                    else -> ""
                                }
                            if (fallbackDesc.isNotBlank()) {
                                Text(
                                    text = fallbackDesc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        StatusPill(
                            text = pillText,
                            containerColor = tone.container,
                            contentColor = tone.icon,
                        )
                    }
                    if (isOn && data.supportsStrength && data.strength != null) {
                        val fraction = (data.strength.toFloat() / data.maxStrength.toFloat()).coerceIn(0f, 1f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.weight(1f).height(6.dp),
                                color = tone.icon,
                                trackColor = tone.container,
                                strokeCap = StrokeCap.Round,
                            )
                            Text(
                                text = "${data.strength}/${data.maxStrength}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            is DeviceActionCardData.Volume -> {
                val tone = if (data.muted) KiyoriSemanticTone.ORANGE.resolveColors() else KiyoriSemanticTone.BLUE.resolveColors()
                val streamTitle =
                    if (isZh) {
                        when (data.stream) {
                            "ring" -> "铃声音量"
                            "alarm" -> "闹钟音量"
                            "notification" -> "通知音量"
                            "call" -> "通话音量"
                            "system" -> "系统音量"
                            else -> "媒体音量"
                        }
                    } else {
                        "${data.stream.replaceFirstChar { it.titlecase(Locale.ROOT) }} Volume"
                    }
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeviceIconBadge(
                            icon = if (data.muted || data.percent == 0) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                            tint = tone.icon,
                            container = tone.container,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = streamTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val subtitle = buildString {
                                if (data.level != null && data.maxLevel != null) {
                                    append("${data.level}/${data.maxLevel}")
                                }
                                if (data.muted) {
                                    if (isNotEmpty()) append(" · ")
                                    append(if (isZh) "静音" else "Muted")
                                }
                            }
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        StatusPill(
                            text = "${data.percent}%",
                            containerColor = tone.container,
                            contentColor = tone.icon,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (data.percent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = tone.icon,
                        trackColor = tone.container,
                        strokeCap = StrokeCap.Round,
                    )
                }
            }

            is DeviceActionCardData.Brightness -> {
                val tone = KiyoriSemanticTone.ORANGE.resolveColors()
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeviceIconBadge(
                            icon = Icons.Outlined.Brightness6,
                            tint = tone.icon,
                            container = tone.container,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isZh) "屏幕亮度" else "Screen Brightness",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text =
                                    when {
                                        data.partial && data.message.isNotBlank() -> data.message
                                        data.mode == "auto" -> if (isZh) "自动亮度" else "Auto brightness"
                                        data.mode == "manual" -> if (isZh) "手动调节" else "Manual"
                                        else -> if (isZh) "模式未知" else "Mode unknown"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        StatusPill(
                            text =
                                when {
                                    data.partial -> if (isZh) "部分完成" else "Partial"
                                    data.percent != null -> "${data.percent}%"
                                    else -> if (isZh) "未知" else "Unknown"
                                },
                            containerColor = tone.container,
                            contentColor = tone.icon,
                        )
                    }
                    if (data.percent != null) {
                        LinearProgressIndicator(
                            progress = { (data.percent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = tone.icon,
                            trackColor = tone.container,
                            strokeCap = StrokeCap.Round,
                        )
                    }
                }
            }

            is DeviceActionCardData.Confirmation -> {
                val isAlarm = data.confirmKind == "alarm"
                val tone = KiyoriSemanticTone.ORANGE.resolveColors()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DeviceIconBadge(
                        icon = if (isAlarm) Icons.Outlined.Alarm else Icons.Outlined.Event,
                        tint = tone.icon,
                        container = tone.container,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = data.primaryLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val desc = listOfNotNull(data.detailLine, data.message.ifBlank { null }).joinToString(" · ")
                        if (desc.isNotBlank()) {
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    StatusPill(
                        text = if (isZh) "待保存" else "Confirm",
                        containerColor = tone.container,
                        contentColor = tone.icon,
                    )
                }
            }

            is DeviceActionCardData.Toggle -> {
                val isWifi = data.toggleName == "wifi"
                val isOn = data.state == "on"
                val tone =
                    if (data.requiresUserConfirmation) KiyoriSemanticTone.ORANGE.resolveColors()
                    else if (isOn) KiyoriSemanticTone.GREEN.resolveColors()
                    else KiyoriSemanticTone.CYAN.resolveColors()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DeviceIconBadge(
                        icon =
                            when {
                                isWifi && isOn -> Icons.Outlined.Wifi
                                isWifi -> Icons.Outlined.WifiOff
                                else -> Icons.Outlined.DarkMode
                            },
                        tint = tone.icon,
                        container = tone.container,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text =
                                if (isWifi) "Wi-Fi"
                                else if (isZh) "深色模式" else "Dark Mode",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (data.message.isNotBlank()) {
                            Text(
                                text = data.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    StatusPill(
                        text =
                            if (data.requiresUserConfirmation) {
                                if (isZh) "需确认" else "Confirm"
                            } else {
                                data.state.uppercase(Locale.ROOT)
                            },
                        containerColor = tone.container,
                        contentColor = tone.icon,
                    )
                }
            }

            is DeviceActionCardData.DeviceStatus -> {
                val tone = KiyoriSemanticTone.BLUE.resolveColors()
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeviceIconBadge(
                            icon = Icons.Outlined.Smartphone,
                            tint = tone.icon,
                            container = tone.container,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = data.deviceModel ?: if (isZh) "设备状态" else "Device Status",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = listOfNotNull(
                                data.androidVersion?.let { "Android $it" },
                                data.network,
                            ).joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        data.batteryLevel?.let { level ->
                            MetricPill(
                                icon = if (data.batteryCharging == true) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatteryStd,
                                text = if (level.endsWith("%")) level else "$level%",
                            )
                        }
                        data.memorySummary?.let { mem ->
                            MetricPill(icon = Icons.Outlined.Memory, text = mem)
                        }
                        data.storageSummary?.let { stor ->
                            MetricPill(icon = Icons.Outlined.Storage, text = stor)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceIconBadge(
    icon: ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    container: androidx.compose.ui.graphics.Color,
) {
    Surface(
        modifier = Modifier.size(34.dp),
        shape = KiyoriUiShapes.control,
        color = container,
    ) {
        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Surface(shape = KiyoriUiShapes.pill, color = containerColor) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
        )
    }
}

@Composable
private fun MetricPill(
    icon: ImageVector,
    text: String,
) {
    Surface(
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun dayNumberToShortLabel(day: Int): String =
    when (day) {
        1 -> "Sun"
        2 -> "Mon"
        3 -> "Tue"
        4 -> "Wed"
        5 -> "Thu"
        6 -> "Fri"
        7 -> "Sat"
        else -> day.toString()
    }
