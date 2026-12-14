package com.kiyori.app.ai.weather

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Dehaze
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
internal fun KiyoriWeatherDetailSheet(
    repository: KiyoriWeatherRepository,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onWeatherSearch: (String) -> Unit,
) {
    val state by repository.state.collectAsState()
    val config by repository.config.collectAsState()
    val diagnostics by repository.diagnostics.collectAsState()
    val available = state as? KiyoriWeatherState.Available

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = available?.city ?: "实时天气",
            onClose = dismissDrawer,
            compact = true,
            headerAction = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { repository.refresh(force = true) }) {
                        Icon(Icons.Outlined.Refresh, "刷新天气", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = {
                        onDismiss()
                        onOpenSettings()
                    }) {
                        Icon(Icons.Outlined.Settings, "天气位置与设置", modifier = Modifier.size(20.dp))
                    }
                }
            },
        ) {
            if (available == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "当前暂无天气数据，可立即刷新或手动指定所在城市。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { repository.refresh(force = true) }) {
                            Text("重试获取")
                        }
                        FilledTonalButton(onClick = {
                            onDismiss()
                            onOpenSettings()
                        }) {
                            Text("手动选择城市")
                        }
                    }
                }
                return@KiyoriDrawerScaffold
            }

            val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
            val observedLabel = remember(available.observedAtEpochMillis) {
                timeFormatter.format(Date(available.observedAtEpochMillis))
            }
            val details = available.details

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Hero 概览卡
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(
                            imageVector = weatherSheetIcon(available.visual),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = formatKiyoriTemperature(available.temperatureCelsius, config.useFahrenheit),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = kiyoriWeatherVisualLabel(available.visual),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 3.dp),
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = if (available.isManualLocation) Icons.Outlined.LocationOn else Icons.Outlined.MyLocation,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = buildString {
                                        append(if (available.isManualLocation) "手动城市" else "自动定位")
                                        append(" · 更新于 ")
                                        append(observedLabel)
                                        if (available.isStale) append("（缓存）")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (available.isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    }
                }

                // 关键气象指标行
                if (details != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        details.feelsLikeCelsius?.let { feels ->
                            WeatherMetricTile(
                                label = "体感",
                                value = formatKiyoriTemperature(feels, config.useFahrenheit),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (details.todayLowCelsius != null && details.todayHighCelsius != null) {
                            WeatherMetricTile(
                                label = "今日温差",
                                value = "${formatKiyoriTemperature(details.todayLowCelsius, config.useFahrenheit, false)}/${formatKiyoriTemperature(details.todayHighCelsius, config.useFahrenheit, false)}",
                                modifier = Modifier.weight(1f),
                            )
                        }
                        details.humidityPercent?.let { hum ->
                            WeatherMetricTile(
                                label = "湿度",
                                value = "$hum%",
                                modifier = Modifier.weight(1f),
                            )
                        }
                        details.windSpeedKmh?.let { wind ->
                            WeatherMetricTile(
                                label = "风速",
                                value = "${wind.toInt()} km/h",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // 未来多日预报
                    if (details.daily.isNotEmpty()) {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "近期预报",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                details.daily.forEachIndexed { idx, day ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = when (idx) {
                                                0 -> "今天"
                                                1 -> "明天"
                                                else -> day.date.takeLast(5)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.width(52.dp),
                                        )
                                        Icon(
                                            imageVector = weatherSheetIcon(day.visual),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = kiyoriWeatherVisualLabel(day.visual),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "${formatKiyoriTemperature(day.tempMinCelsius, config.useFahrenheit, false)} ~ ${formatKiyoriTemperature(day.tempMaxCelsius, config.useFahrenheit)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 底部来源与更多预报入口
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = buildString {
                            append("数据源：")
                            append(details?.sourceName ?: diagnostics.weatherSource.ifBlank { "Open-Meteo" })
                            val locSrc = details?.locationSource?.takeIf { it.isNotBlank() } ?: diagnostics.locationSource
                            if (locSrc.isNotBlank()) {
                                append(" · ")
                                append(locSrc)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            onDismiss()
                            onWeatherSearch(available.city)
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("浏览器查更多")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriWeatherSettingsSheet(
    repository: KiyoriWeatherRepository,
    onDismiss: () -> Unit,
    onRequestLocationPermission: () -> Unit,
) {
    val config by repository.config.collectAsState()
    val diagnostics by repository.diagnostics.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<KiyoriWeatherCityPreset>>(emptyList()) }
    var showDiagnostics by remember { mutableStateOf(false) }

    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            searchResults = emptyList()
            searching = false
            return@LaunchedEffect
        }
        // 先即时展示离线常用城市匹配，再异步合并在线全球城市搜索
        searchResults = searchOfflineCities(q)
        delay(260L)
        searching = true
        searchResults = repository.searchCities(q)
        searching = false
    }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "天气位置与设置",
            onClose = dismissDrawer,
            compact = true,
            showScrollHandle = true,
            headerAction = {
                IconButton(onClick = { repository.refresh(force = true) }) {
                    Icon(Icons.Outlined.Refresh, "立即刷新天气", modifier = Modifier.size(20.dp))
                }
            },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("mode") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("定位方式", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WeatherModeButton(
                                title = "自动定位",
                                subtitle = "多源定位 + IP 兜底",
                                selected = config.mode == KiyoriWeatherLocationMode.AUTO,
                                icon = Icons.Outlined.MyLocation,
                                onClick = {
                                    repository.setAutoLocation()
                                    if (!repository.hasLocationPermission()) {
                                        onRequestLocationPermission()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            WeatherModeButton(
                                title = "手动城市",
                                subtitle = config.manualCity?.name ?: "在下方搜索或选择",
                                selected = config.mode == KiyoriWeatherLocationMode.MANUAL,
                                icon = Icons.Outlined.LocationOn,
                                onClick = {
                                    config.manualCity?.let { repository.selectManualCity(it) }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                item("search") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("搜索并指定城市（免定位权限）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        KiyoriOutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text("输入城市名（如 杭州、深圳、Tokyo）") },
                            leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (searching) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Outlined.Close, "清空", modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                        )
                    }
                }

                if (searchQuery.isNotBlank()) {
                    if (searchResults.isEmpty() && !searching) {
                        item("no_results") {
                            Text(
                                text = "未找到匹配城市，请尝试更短的城市名或拼音。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(searchResults, key = { "${it.name}_${it.latitude}_${it.longitude}" }) { city ->
                            Surface(
                                onClick = {
                                    repository.selectManualCity(city)
                                    onDismiss()
                                },
                                shape = KiyoriUiShapes.control,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Outlined.LocationOn, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(city.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        if (city.displaySubtitle.isNotBlank()) {
                                            Text(
                                                city.displaySubtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Text("选择", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                } else {
                    if (config.savedCities.isNotEmpty()) {
                        item("saved_cities") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("常用城市", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    config.savedCities.forEach { city ->
                                        val isCurrent = config.mode == KiyoriWeatherLocationMode.MANUAL && config.manualCity?.name == city.name
                                        Surface(
                                            onClick = {
                                                repository.selectManualCity(city)
                                                onDismiss()
                                            },
                                            shape = KiyoriUiShapes.control,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                            border = BorderStroke(
                                                width = if (isCurrent) 1.dp else 0.5.dp,
                                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            ),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(
                                                    text = city.name,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                )
                                                Icon(
                                                    Icons.Outlined.Close,
                                                    contentDescription = "移除${city.name}",
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .clickable { repository.removeSavedCity(city) },
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item("hot_cities") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("热门城市直选（离线可用）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KIYORI_OFFLINE_CITIES.take(12).forEach { city ->
                                    val isCurrent = config.mode == KiyoriWeatherLocationMode.MANUAL && config.manualCity?.name == city.name
                                    Surface(
                                        onClick = {
                                            repository.selectManualCity(city)
                                            onDismiss()
                                        },
                                        shape = KiyoriUiShapes.control,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(
                                            width = if (isCurrent) 1.dp else 0.5.dp,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                        ),
                                    ) {
                                        Text(
                                            text = city.name.removeSuffix("市"),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item("unit_and_diag") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("温度单位", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WeatherUnitPill("°C 摄氏", !config.useFahrenheit) { repository.setUseFahrenheit(false) }
                                WeatherUnitPill("°F 华氏", config.useFahrenheit) { repository.setUseFahrenheit(true) }
                            }
                        }
                        Surface(
                            onClick = { showDiagnostics = !showDiagnostics },
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (showDiagnostics) "收起获取诊断" else "查看天气获取诊断",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (showDiagnostics) {
                                    Text(
                                        text = "定位来源：${diagnostics.locationSource.ifBlank { "尚未定位" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "天气源：${diagnostics.weatherSource.ifBlank { "尚未拉取" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    diagnostics.lastErrorDetail?.takeIf { it.isNotBlank() }?.let { err ->
                                        Text(
                                            text = "最近异常：$err",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun WeatherModeButton(
    title: String,
    subtitle: String,
    selected: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.control,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.6.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WeatherUnitPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.small,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.5.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

private fun weatherSheetIcon(visual: KiyoriWeatherVisual): ImageVector =
    when (visual) {
        KiyoriWeatherVisual.CLEAR -> Icons.Default.WbSunny
        KiyoriWeatherVisual.PARTLY_CLOUDY -> Icons.Default.CloudQueue
        KiyoriWeatherVisual.OVERCAST -> Icons.Default.Cloud
        KiyoriWeatherVisual.FOG -> Icons.Default.Dehaze
        KiyoriWeatherVisual.DRIZZLE -> Icons.Default.Grain
        KiyoriWeatherVisual.RAIN -> Icons.Default.WaterDrop
        KiyoriWeatherVisual.SNOW -> Icons.Default.AcUnit
        KiyoriWeatherVisual.THUNDERSTORM -> Icons.Default.FlashOn
    }
