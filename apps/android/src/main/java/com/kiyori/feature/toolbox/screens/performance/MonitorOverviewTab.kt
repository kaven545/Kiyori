package com.kiyori.feature.toolbox.screens.performance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.DeviceThermostat
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriLayoutTokens
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.performance.monitor.MonitorAccess
import com.kiyori.runtime.performance.monitor.MonitorSample
import com.kiyori.runtime.performance.monitor.MonitorState
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.ToolboxSection

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MonitorOverviewTab(
    state: MonitorState,
    onOpenAccessDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sample = state.sample
    val cpuReading = sample?.readings?.get("cpu")
    val gpuReading = sample?.readings?.get("gpu")
    val gpuMhzReading = sample?.readings?.get("gpu_mhz")
    val tempReading = sample?.readings?.get("temperature")
    val powerReading = sample?.readings?.get("power")
    val memory = sample?.memory
    val battery = sample?.battery
    val network = sample?.network

    val cpuPeakFreq = sample?.cores?.mapNotNull { it.mhz.value }?.maxOrNull()
    val socTemp = sample?.readings?.get("soc_temp")?.value

    var selectedChartKey by rememberSaveable { mutableStateOf("cpu") }
    var showProvenance by rememberSaveable { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = KiyoriLayoutTokens.formMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = KiyoriLayoutTokens.pagePadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. 英雄四宫格实时遥测仪表盘（CPU / GPU / 内存 / 温功耗）
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val cpuColors = loadToneForPercent(cpuReading?.value)
                HeroGaugeCard(
                    title = "CPU 整机",
                    progress = cpuReading?.value?.div(100.0)?.toFloat(),
                    centerValue = monitorNumber(cpuReading?.value, 0),
                    centerUnit = "%",
                    subtitle = cpuPeakFreq?.let { "峰值 ${formatFrequency(it)}" }
                        ?: cpuReading?.reason?.take(14) ?: "等待采样",
                    accentColor = cpuColors.icon,
                    sparkValues = state.history.takeLast(24).map { it.readings["cpu"]?.value },
                    modifier = Modifier.weight(1f),
                )

                val gpuColors = performanceToneColors(KiyoriSemanticTone.PURPLE)
                HeroGaugeCard(
                    title = "GPU 图形",
                    progress = gpuReading?.value?.div(100.0)?.toFloat(),
                    centerValue = monitorNumber(gpuReading?.value, 0),
                    centerUnit = "%",
                    subtitle = gpuMhzReading?.value?.let { formatFrequency(it) }
                        ?: if (state.config.access == MonitorAccess.BASIC) "需特权权限" else "未公开节点",
                    accentColor = gpuColors.icon,
                    sparkValues = state.history.takeLast(24).map { it.readings["gpu"]?.value },
                    modifier = Modifier.weight(1f),
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val memColors = performanceToneColors(KiyoriSemanticTone.CYAN)
                HeroGaugeCard(
                    title = "系统内存",
                    progress = memory?.usedPercent?.div(100.0)?.toFloat(),
                    centerValue = monitorNumber(memory?.usedPercent, 0),
                    centerUnit = "%",
                    subtitle = memory?.let { "${formatMemorySize(it.usedMiB)} / ${formatMemorySize(it.totalMiB)}" } ?: "等待采样",
                    accentColor = memColors.icon,
                    sparkValues = state.history.takeLast(24).map { it.memory?.usedPercent },
                    modifier = Modifier.weight(1f),
                )

                val tempColors = thermalToneForCelsius(tempReading?.value)
                HeroGaugeCard(
                    title = "温度与功耗",
                    progress = tempReading?.value?.let { ((it - 20.0) / 40.0).toFloat() },
                    centerValue = monitorNumber(tempReading?.value, 1),
                    centerUnit = "°C",
                    subtitle = buildString {
                        append(formatPowerWatts(powerReading?.value))
                        if (socTemp != null) append(" · 芯 ${monitorNumber(socTemp, 0)}°")
                    },
                    accentColor = tempColors.icon,
                    sparkValues = state.history.takeLast(24).map { it.readings["temperature"]?.value },
                    modifier = Modifier.weight(1f),
                )
            }

            // 普通模式升级提示条（仅普通模式且 GPU 或 CPU 不可读时克制提示）
            if (state.config.access == MonitorAccess.BASIC && (cpuReading?.value == null || gpuReading?.value == null)) {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KiyoriUiShapes.card)
                        .clickable(onClick = onOpenAccessDialog),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "部分系统节点（/proc/stat、GPU、热区）受普通沙箱限制，点此配置 Shizuku / Root 解锁完整采集",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // 2. 交互式实时多指标趋势图
            ToolboxSection(
                title = "实时遥测曲线",
                icon = Icons.AutoMirrored.Outlined.ShowChart,
                trailing = {
                    Text(
                        text = "${state.history.size} 点 · ${sample?.samplingMs ?: 0} ms",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                val chartKeys = listOf("cpu", "gpu", "temperature", "power", "memory")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    chartKeys.forEach { key ->
                        val spec = PerformanceMetricCatalog.spec(key)
                        KiyoriCapsuleChip(
                            label = spec.shortLabel,
                            selected = selectedChartKey == key,
                            onClick = { selectedChartKey = key },
                            compact = true,
                        )
                    }
                }

                val spec = PerformanceMetricCatalog.spec(selectedChartKey)
                val series = remember(state.history, selectedChartKey, state.config.intervalMs) {
                    buildGapAwareSeries(state.history, state.config.intervalMs) { s ->
                        s.readings[selectedChartKey]?.value
                    }
                }
                InteractiveTelemetryChart(
                    values = series.first,
                    timestampsMs = series.second,
                    unit = spec.unit,
                    accentColor = performanceToneColors(spec.tone).icon,
                    minimumPeak = if (selectedChartKey == "memory") (memory?.totalMiB ?: 1024.0) else spec.defaultPeak,
                    allowNegative = selectedChartKey == "power" || selectedChartKey == "current",
                    referenceLine = spec.referenceLine,
                )
            }

            // 3. Scene 风格 CPU 集群与核心监控矩阵
            ToolboxSection(
                title = "CPU 集群与核心频率",
                icon = Icons.Outlined.DeveloperBoard,
                trailing = {
                    val onlineCount = sample?.cores?.count { it.online != false } ?: state.deviceProfile?.coreCount ?: 0
                    val totalCount = sample?.cores?.size ?: state.deviceProfile?.coreCount ?: 0
                    KiyoriStatusBadge(
                        label = "$onlineCount / $totalCount 核心在线",
                        containerColor = performanceToneColors(KiyoriSemanticTone.BLUE).container,
                        contentColor = performanceToneColors(KiyoriSemanticTone.BLUE).icon,
                    )
                },
            ) {
                CpuClusterMatrix(
                    clusters = sample?.clusters.orEmpty(),
                    cores = sample?.cores.orEmpty(),
                )
                Text(
                    text = "整机 CPU 按全部逻辑核总容量归一化；休眠离线或受限核心保留「—」不填零。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 4. GPU 与系统内存细分
            ToolboxSection(
                title = "内存与交换空间",
                icon = Icons.Outlined.Memory,
                trailing = sample?.gpuMemoryMiB?.let { gpuMem ->
                    {
                        KiyoriStatusBadge(
                            label = "显存 ${formatMemorySize(gpuMem)}",
                            containerColor = performanceToneColors(KiyoriSemanticTone.PURPLE).container,
                            contentColor = performanceToneColors(KiyoriSemanticTone.PURPLE).icon,
                        )
                    }
                },
            ) {
                if (memory != null) {
                    MemoryBreakdownVisualizer(memory)
                } else {
                    Text(
                        text = "等待内存快照…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 5. 电池与功耗遥测卡
            ToolboxSection(
                title = "电池与功耗遥测",
                icon = if (battery?.isCharging == true) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatteryStd,
                trailing = battery?.levelPercent?.let { level ->
                    {
                        KiyoriStatusBadge(
                            label = "$level% · ${battery.status}",
                            containerColor = if (battery.isCharging) {
                                performanceToneColors(KiyoriSemanticTone.GREEN).container
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (battery.isCharging) {
                                performanceToneColors(KiyoriSemanticTone.GREEN).icon
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                },
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactKpiTile(
                        label = "电池端功率",
                        value = formatPowerWatts(battery?.powerW),
                        accent = performanceToneColors(KiyoriSemanticTone.PINK).icon,
                        modifier = Modifier.weight(1f),
                    )
                    CompactKpiTile(
                        label = "瞬时电流",
                        value = battery?.currentMa?.let { "${monitorNumber(it, 0)} mA" } ?: "—",
                        modifier = Modifier.weight(1f),
                    )
                    CompactKpiTile(
                        label = "电池电压",
                        value = battery?.voltageMv?.let { "${monitorNumber(it / 1000.0, 2)} V" } ?: "—",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactKpiTile(
                        label = "电池温度",
                        value = battery?.temperatureC?.let { "${monitorNumber(it, 1)} °C" } ?: "—",
                        accent = thermalToneForCelsius(battery?.temperatureC).icon,
                        modifier = Modifier.weight(1f),
                    )
                    CompactKpiTile(
                        label = "供电方式",
                        value = battery?.plugged ?: "—",
                        modifier = Modifier.weight(1f),
                    )
                    CompactKpiTile(
                        label = "健康度",
                        value = battery?.health ?: "—",
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = "电池温度来自电池热敏传感器；功率为电池端 V×I（正值充电、负值放电），不代表 CPU 单芯片或墙上整机功耗。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 6. 热区传感器矩阵 + 网络实时吞吐
            ToolboxSection(
                title = "芯片与机身热区",
                icon = Icons.Outlined.DeviceThermostat,
                trailing = {
                    Text(
                        text = "${sample?.thermals?.size ?: 0} 传感器",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                ThermalZoneGrid(sample?.thermals.orEmpty())
            }

            ToolboxSection(
                title = "整机实时网络吞吐",
                icon = Icons.Outlined.NetworkCheck,
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactKpiTile(
                        label = "下行下载速率",
                        value = formatNetworkRate(network?.rxBytesPerSec),
                        accent = performanceToneColors(KiyoriSemanticTone.GREEN).icon,
                        modifier = Modifier.weight(1f),
                    )
                    CompactKpiTile(
                        label = "上行上传速率",
                        value = formatNetworkRate(network?.txBytesPerSec),
                        accent = performanceToneColors(KiyoriSemanticTone.BLUE).icon,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 7. 硬件规格与数据来源审计（可折叠，保持主视图精致干净）
            ToolboxSection(
                title = "设备规格与指标来源",
                icon = Icons.Outlined.Info,
                trailing = {
                    Row(
                        modifier = Modifier
                            .clip(KiyoriUiShapes.small)
                            .clickable { showProvenance = !showProvenance }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (showProvenance) "收起" else "展开详情",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            if (showProvenance) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
            ) {
                state.deviceProfile?.let { profile ->
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SpecPill("${profile.brand} ${profile.model}".trim())
                        if (profile.socName.isNotBlank()) SpecPill("SoC · ${profile.socName}")
                        SpecPill("Android ${profile.androidVersion} (API ${profile.sdkInt})")
                        SpecPill("${profile.coreCount} 核 · ${profile.abi}")
                        if (profile.resolution.isNotBlank()) {
                            SpecPill("${profile.resolution} @ ${profile.refreshRateHz.toInt()}Hz")
                        }
                    }
                }
                AnimatedVisibility(visible = showProvenance) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        state.sample?.readings.orEmpty().forEach { (key, reading) ->
                            val spec = PerformanceMetricCatalog.spec(key)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${spec.title} · ${reading.source}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                reading.reason?.let { reason ->
                                    Text(
                                        text = reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Text(
                            text = "节点发现与差分算法参考 Scene 5.0.0 Alpha（GPL-3.0，仅移植只读监控能力）；完整开源归属见 Kiyori 设置 → 开源协议。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun HeroGaugeCard(
    title: String,
    progress: Float?,
    centerValue: String,
    centerUnit: String,
    subtitle: String,
    accentColor: Color,
    sparkValues: List<Double?>,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sparkValues.any { it != null }) {
                    MiniSparkline(
                        values = sparkValues,
                        accentColor = accentColor,
                        modifier = Modifier.size(width = 44.dp, height = 18.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadialTelemetryGauge(
                    progress = progress,
                    valueText = centerValue,
                    unitText = centerUnit,
                    accentColor = accentColor,
                    size = 66.dp,
                    strokeWidth = 6.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun CompactKpiTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color? = null,
    supporting: String? = null,
) {
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.SemiBold,
                color = accent ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (supporting != null) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun SpecPill(text: String) {
    Surface(
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 按真实时间间隔插入 null 断点，避免暂停或后台休眠后伪造平滑连线。 */
internal fun buildGapAwareSeries(
    history: List<MonitorSample>,
    intervalMs: Long,
    extractor: (MonitorSample) -> Double?,
): Pair<List<Double?>, List<Long?>> {
    if (history.isEmpty()) return emptyList<Double?>() to emptyList()
    val baseElapsed = history.first().elapsedMs
    val values = ArrayList<Double?>(history.size + 4)
    val offsets = ArrayList<Long?>(history.size + 4)
    history.forEachIndexed { index, sample ->
        if (index > 0 && sample.elapsedMs - history[index - 1].elapsedMs > intervalMs * 2 + 600L) {
            values += null
            offsets += null
        }
        values += extractor(sample)
        offsets += (sample.elapsedMs - baseElapsed).coerceAtLeast(0L)
    }
    return values to offsets
}
