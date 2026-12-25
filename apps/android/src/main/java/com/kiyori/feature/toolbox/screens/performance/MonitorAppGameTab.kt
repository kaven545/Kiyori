package com.kiyori.feature.toolbox.screens.performance

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriLayoutTokens
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.performance.monitor.FrameCaptureSource
import com.kiyori.runtime.performance.monitor.MonitorAccess
import com.kiyori.runtime.performance.monitor.MonitorState
import com.kiyori.runtime.performance.monitor.PerformanceMonitor
import com.kiyori.runtime.performance.monitor.PerformanceProbe
import com.kiyori.runtime.performance.monitor.SceneMetricParser
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.KiyoriSwitch
import com.kiyori.ui.components.ToolboxSection
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class InstalledAppItem(
    val label: String,
    val packageName: String,
    val isSystem: Boolean,
    val icon: ImageBitmap?,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MonitorAppGameTab(
    monitor: PerformanceMonitor,
    state: MonitorState,
    onOpenAccessDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAppPicker by remember { mutableStateOf(false) }
    var candidateLayers by remember { mutableStateOf<List<String>?>(null) }
    var loadingLayers by remember { mutableStateOf(false) }
    var selectedChartKey by rememberSaveable { mutableStateOf("fps") }

    val privileged = state.config.access == MonitorAccess.PRIVILEGED
    val displayPackage = state.activePackage ?: state.config.packageName

    // 异步读取当前已选应用的名称与图标
    var appDisplayLabel by remember(displayPackage) { mutableStateOf<String?>(null) }
    var appIcon by remember(displayPackage) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(displayPackage) {
        if (displayPackage == null) {
            appDisplayLabel = null
            appIcon = null
        } else {
            val resolved = withContext(Dispatchers.IO) {
                runCatching {
                    val pm = context.packageManager
                    val info = pm.getApplicationInfo(displayPackage, 0)
                    pm.getApplicationLabel(info).toString() to drawableToBitmapSafe(pm.getApplicationIcon(info))
                }.getOrNull()
            }
            appDisplayLabel = resolved?.first
            appIcon = resolved?.second
        }
    }

    LaunchedEffect(state.config.packageName, state.config.access, state.recording) {
        candidateLayers = null
    }

    // 汇总历史窗口内全部帧时间用于实时直方图与稳帧指数
    val rollingFrameStats = remember(state.history) {
        val allTimes = state.history.flatMap { it.frameTimesMs }
        SceneMetricParser.frameStatistics(allTimes)
    }

    val sample = state.sample
    val fpsReading = sample?.readings?.get("fps")
    val p95Reading = sample?.readings?.get("frame_p95")
    val lowReading = sample?.readings?.get("frame_low")
    val appCpuReading = sample?.readings?.get("app_cpu")
    val appRssReading = sample?.readings?.get("app_rss")
    val refreshHz = state.deviceProfile?.refreshRateHz ?: 60f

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
            // 未开启特权模式时的引导卡片
            if (!privileged) {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "跨应用与游戏帧率监控需要 Shizuku / Root",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "Android 沙箱限制普通权限读取其他应用的 /proc 进程指标、SurfaceFlinger 呈现图层与 gfxinfo 帧统计。授权后即可在下方选择目标游戏或应用。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Button(
                            onClick = onOpenAccessDialog,
                            shape = KiyoriUiShapes.control,
                        ) {
                            Text("配置并切换特权模式")
                        }
                    }
                }
            }

            // 1. 目标应用与帧率采集引擎卡片
            ToolboxSection(
                title = "监测目标与采集引擎",
                icon = Icons.Outlined.SportsEsports,
                trailing = if (displayPackage != null) {
                    {
                        FilledTonalButton(
                            onClick = {
                                val launch = context.packageManager.getLaunchIntentForPackage(displayPackage)
                                if (launch != null) {
                                    context.startActivity(launch)
                                } else {
                                    monitor.reportError("此应用没有可启动入口")
                                }
                            },
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("启动应用")
                        }
                    }
                } else null,
            ) {
                // 当前目标应用预览行
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KiyoriUiShapes.control)
                        .clickable(enabled = privileged && !state.recording) { showAppPicker = true },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (appIcon != null) {
                                Image(
                                    bitmap = appIcon!!,
                                    contentDescription = null,
                                    modifier = Modifier.size(34.dp).clip(KiyoriUiShapes.small),
                                )
                            } else {
                                Icon(
                                    Icons.Outlined.Apps,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = appDisplayLabel ?: displayPackage ?: "点击选择目标应用或游戏",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = displayPackage ?: "支持读取目标主进程 CPU、RSS、线程数及真实渲染帧率",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = if (displayPackage != null) FontFamily.Monospace else FontFamily.Default,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (privileged && !state.recording) {
                            Text(
                                text = if (displayPackage == null) "选择" else "更换",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // 自动跟随前台开关
                if (privileged) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Text("自动跟随前台应用", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            }
                            Text(
                                text = "切换应用或游戏时自动识别当前前台包名（搭配悬浮窗体验最佳）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        KiyoriSwitch(
                            checked = state.config.autoDetectForeground,
                            enabled = !state.recording,
                            onCheckedChange = { enabled ->
                                monitor.configure(state.config.copy(autoDetectForeground = enabled))
                            },
                        )
                    }

                    // 帧率引擎选择（Auto / SurfaceFlinger 图层 / GfxInfo 帧统计）
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "帧时间采集方式",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                FrameCaptureSource.AUTO to "智能（图层优先 / GfxInfo）",
                                FrameCaptureSource.SURFACE_FLINGER_LATENCY to "SurfaceFlinger 图层",
                                FrameCaptureSource.GFXINFO_FRAMESTATS to "GfxInfo 帧统计",
                            ).forEach { (source, label) ->
                                KiyoriCapsuleChip(
                                    label = label,
                                    selected = state.config.frameSource == source,
                                    enabled = !state.recording,
                                    onClick = { monitor.configure(state.config.copy(frameSource = source)) },
                                    compact = true,
                                )
                            }
                        }
                    }

                    // 图层扫描器（仅在已选定包名时提供）
                    if (state.config.packageName != null && state.config.frameSource != FrameCaptureSource.GFXINFO_FRAMESTATS) {
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Outlined.Layers, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                        Text(
                                            text = state.config.layer?.let(::shortenLayerName) ?: "未绑定 SurfaceFlinger 图层",
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (state.config.layer != null && !state.recording) {
                                        TextButton(onClick = { monitor.configure(state.config.copy(layer = null)) }) {
                                            Text("解除绑定")
                                        }
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            val target = state.config.packageName
                                            loadingLayers = true
                                            scope.launch {
                                                try {
                                                    val found = PerformanceProbe.layers(target)
                                                    if (monitor.state.value.config.packageName == target && !monitor.state.value.recording) {
                                                        candidateLayers = found
                                                    }
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    KiyoriLogger.e("PerformanceMonitor", "图层查询失败", error)
                                                    monitor.reportError(error.message ?: "无法查询图层")
                                                } finally {
                                                    loadingLayers = false
                                                }
                                            }
                                        },
                                        enabled = !state.recording && !loadingLayers,
                                        shape = KiyoriUiShapes.control,
                                    ) {
                                        if (loadingLayers) {
                                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text(if (loadingLayers) "扫描中…" else "扫描游戏 / 应用图层")
                                    }
                                }
                                Text(
                                    text = "Unity / Unreal / SurfaceView 游戏建议先启动游戏再扫描绑定呈现图层；普通 Android 应用可直接用 GfxInfo 帧统计。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // 2. 电竞级 FPS 与流畅度评分卡
            val fpsTone = fpsToneForValue(fpsReading?.value, refreshHz)
            ToolboxSection(
                title = "实时帧率与流畅度",
                icon = Icons.Outlined.Speed,
                trailing = {
                    KiyoriStatusBadge(
                        label = smoothnessLabel(fpsReading?.value, rollingFrameStats.stabilityScore),
                        containerColor = fpsTone.container,
                        contentColor = fpsTone.icon,
                    )
                },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadialTelemetryGauge(
                        progress = fpsReading?.value?.div(refreshHz.coerceAtLeast(60f).toDouble())?.toFloat(),
                        valueText = monitorNumber(fpsReading?.value, 1),
                        unitText = "FPS",
                        accentColor = fpsTone.icon,
                        size = 86.dp,
                        strokeWidth = 7.dp,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactKpiTile(
                                label = "1% Low",
                                value = "${monitorNumber(lowReading?.value ?: rollingFrameStats.onePercentLow)} FPS",
                                accent = fpsToneForValue(lowReading?.value ?: rollingFrameStats.onePercentLow, refreshHz).icon,
                                modifier = Modifier.weight(1f),
                            )
                            CompactKpiTile(
                                label = "帧时间 P95",
                                value = "${monitorNumber(p95Reading?.value ?: rollingFrameStats.p95Ms)} ms",
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactKpiTile(
                                label = "稳帧指数",
                                value = rollingFrameStats.stabilityScore?.let { "${monitorNumber(it, 0)} / 100" } ?: "—",
                                modifier = Modifier.weight(1f),
                            )
                            CompactKpiTile(
                                label = "窗口卡顿",
                                value = if (state.sessionStats.totalFrames > 0) {
                                    "${rollingFrameStats.jankCount} 帧"
                                } else "—",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (fpsReading?.value == null) {
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = fpsReading?.reason ?: "尚未选择目标应用或图层。绝不用屏幕刷新率冒充实际 FPS。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                        )
                    }
                }
            }

            // 3. 帧率与进程实时曲线
            ToolboxSection(
                title = "帧率与进程趋势",
                icon = Icons.AutoMirrored.Outlined.ShowChart,
            ) {
                val keys = listOf("fps", "frame_p95", "frame_low", "app_cpu", "app_rss")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    keys.forEach { key ->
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
                    minimumPeak = if (selectedChartKey == "fps" || selectedChartKey == "frame_low") refreshHz.toDouble() else spec.defaultPeak,
                    referenceLine = if (selectedChartKey == "fps") refreshHz.toDouble() else spec.referenceLine,
                )
            }

            // 4. 帧时间分布直方图（窗口累计真实帧）
            ToolboxSection(
                title = "帧时间分布直方图",
                icon = Icons.Outlined.BarChart,
                trailing = {
                    Text(
                        text = "${state.sessionStats.totalFrames} 帧样本",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                FrameTimeHistogramView(rollingFrameStats.histogram)
                if (rollingFrameStats.longestMs != null) {
                    Text(
                        text = "窗口 P50 ${monitorNumber(rollingFrameStats.p50Ms)} ms · P99 ${monitorNumber(rollingFrameStats.p99Ms)} ms · 最长帧 ${monitorNumber(rollingFrameStats.longestMs)} ms · 严重卡顿(>50ms) ${rollingFrameStats.bigJankCount} 次",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 5. 目标主进程资源遥测
            ToolboxSection(
                title = "目标主进程资源",
                icon = Icons.Outlined.Memory,
                trailing = sample?.processPid?.let { pid ->
                    {
                        KiyoriStatusBadge(
                            label = "PID $pid",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactKpiTile(
                        label = "主进程 CPU",
                        value = appCpuReading?.value?.let { "${monitorNumber(it)}%" } ?: "—",
                        supporting = "100% = 单逻辑核",
                        accent = performanceToneColors(KiyoriSemanticTone.BLUE).icon,
                        modifier = Modifier.weight(1f),
                    )
                    CompactKpiTile(
                        label = "主进程 RSS",
                        value = formatMemorySize(appRssReading?.value),
                        supporting = "物理常驻内存",
                        accent = performanceToneColors(KiyoriSemanticTone.CYAN).icon,
                        modifier = Modifier.weight(1f),
                    )
                    CompactKpiTile(
                        label = "线程数",
                        value = sample?.processThreads?.toString() ?: "—",
                        supporting = "Threads",
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = "进程数据读取自目标同名主进程 /proc/<pid>/stat 与 status，不含 :remote 等子进程；VmRSS 含共享页，不同于 PSS。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showAppPicker) {
        MonitorAppPickerDialog(
            onDismiss = { showAppPicker = false },
            onSelect = { selectedPkg ->
                showAppPicker = false
                monitor.configure(state.config.copy(packageName = selectedPkg, layer = null))
            },
        )
    }

    candidateLayers?.let { choices ->
        KiyoriAlertDialog(
            onDismissRequest = { candidateLayers = null },
            title = { Text("选择 SurfaceFlinger 呈现图层", fontWeight = FontWeight.SemiBold) },
            text = {
                if (choices.isEmpty()) {
                    Text(
                        text = "未找到包含该包名的活跃图层。请先将目标游戏或应用切换至前台渲染，再返回此处扫描；部分系统或游戏引擎也可直接使用 GfxInfo 帧统计模式。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(choices) { layer ->
                            val isSelected = layer == state.config.layer
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    KiyoriSurfaceTokens.outlineWidth,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(KiyoriUiShapes.control)
                                    .clickable {
                                        candidateLayers = null
                                        monitor.configure(state.config.copy(layer = layer))
                                    },
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = shortenLayerName(layer),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = layer,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { KiyoriDialogConfirmButton("关闭", onClick = { candidateLayers = null }) },
        )
    }
}

@Composable
private fun MonitorAppPickerDialog(
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledAppItem>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var includeSystem by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            apps = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                pm.getInstalledApplications(0)
                    .filter { it.packageName.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")) }
                    .map { info ->
                        val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                            (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                        InstalledAppItem(
                            label = pm.getApplicationLabel(info).toString(),
                            packageName = info.packageName,
                            isSystem = isSystem,
                            icon = runCatching { drawableToBitmapSafe(pm.getApplicationIcon(info)) }.getOrNull(),
                        )
                    }
                    .sortedWith(compareBy<InstalledAppItem> { it.isSystem }.thenBy { it.label.lowercase(Locale.ROOT) })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            KiyoriLogger.e("PerformanceMonitor", "应用列表读取失败", error)
            failure = "无法读取已安装应用列表"
        }
    }

    val filtered = remember(apps, query, includeSystem) {
        apps.orEmpty().filter { app ->
            (includeSystem || !app.isSystem) &&
                (query.isBlank() || app.label.contains(query, ignoreCase = true) || app.packageName.contains(query, ignoreCase = true))
        }
    }

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择监测应用", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                KiyoriSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索应用名称或包名",
                    leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, "清空", Modifier.size(18.dp))
                            }
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KiyoriCapsuleChip(
                        label = "用户应用",
                        selected = !includeSystem,
                        onClick = { includeSystem = false },
                        compact = true,
                    )
                    KiyoriCapsuleChip(
                        label = "全部（含系统）",
                        selected = includeSystem,
                        onClick = { includeSystem = true },
                        compact = true,
                    )
                }
                when {
                    failure != null -> Text(failure!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    apps == null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    filtered.isEmpty() -> Text("没有匹配的应用", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyColumn(
                        modifier = Modifier.heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(filtered, key = { it.packageName }) { item ->
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(KiyoriUiShapes.control)
                                    .clickable { onSelect(item.packageName) },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (item.icon != null) {
                                        Image(
                                            bitmap = item.icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(32.dp).clip(KiyoriUiShapes.small),
                                        )
                                    } else {
                                        Icon(Icons.Outlined.Apps, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = item.packageName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { KiyoriDialogDismissButton("取消", onClick = onDismiss) },
    )
}

internal fun drawableToBitmapSafe(drawable: Drawable, sizePx: Int = 72): ImageBitmap? =
    runCatching {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap.asImageBitmap()
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        bitmap.asImageBitmap()
    }.getOrNull()
