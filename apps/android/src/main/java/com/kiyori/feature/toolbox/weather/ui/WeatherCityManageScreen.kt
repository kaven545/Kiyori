package com.kiyori.feature.toolbox.weather.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.toolbox.weather.data.WeatherLocationResolver
import com.kiyori.feature.toolbox.weather.data.WeatherRepository
import com.kiyori.feature.toolbox.weather.domain.CityWeatherSlotState
import com.kiyori.feature.toolbox.weather.domain.TemperatureUnit
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspaceState
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriStatusBarSurface
import com.kiyori.feature.toolbox.weather.domain.WeatherCityPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * 城市管理子页：
 * - 支持即时离线 + 在线（和风 Geo / Open-Meteo Geocoding）搜索并添加城市；
 * - 展示所有已管理城市的实时温度卡片、上下排序、删除与定位开关。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeatherCityManageScreen(
    repository: WeatherRepository,
    workspaceState: WeatherWorkspaceState,
    onSelectSlot: (String) -> Unit,
    onRequestLocationPermission: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var searchQuery by rememberSaveable { mutableStateOf("") }
    val query = searchQuery.trim()
    var searchAttempt by remember { mutableIntStateOf(0) }
    var searching by remember(query) { mutableStateOf(query.isNotEmpty()) }
    var failed by remember(query) { mutableStateOf(false) }
    var searchResults by remember(query) {
        mutableStateOf(if (query.isBlank()) emptyList() else WeatherLocationResolver.searchOfflineCities(query))
    }
    val atCapacity = workspaceState.config.savedCities.size >= WeatherCityPolicy.MAX_SAVED_CITIES
    var addError by remember(query, atCapacity) { mutableStateOf<String?>(null) }
    fun choose(city: WeatherLocation) {
        val id = try {
            repository.addAndSelectCity(city)
        } catch (error: IllegalArgumentException) {
            addError = error.message
            return
        }
        onSelectSlot(id)
        onBack()
    }

    LaunchedEffect(query, searchAttempt, workspaceState.config.sourceMode, workspaceState.qweatherStatus) {
        if (query.isEmpty()) return@LaunchedEffect
        failed = false
        searching = true
        try {
            delay(260L)
            searchResults = repository.searchCities(query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            searching = false
        }
    }

    val tempUnit = workspaceState.config.temperatureUnit
    val autoSlot = workspaceState.slots.firstOrNull { it.slotId == WEATHER_AUTO_LOCATION_ID }
    val manualSlots = workspaceState.slots.filter { it.slotId != WEATHER_AUTO_LOCATION_ID }

    KiyoriSettingsTheme {
        val mist = kiyoriMistBackdropColors()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .kiyoriMistBackdrop(mist),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    )
                    .imePadding(),
            ) {
                KiyoriStatusBarSurface()
                // 顶栏
                Surface(color = mist.chromeFill) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回天气")
                            }
                            Text(
                                text = "城市管理",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f).padding(start = 4.dp),
                            )
                        }
                        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
                    }
                }

                // 搜索框
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    KiyoriOutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("搜索国内外城市（如 杭州、东京、London）") },
                        leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(20.dp)) },
                        trailingIcon = {
                            if (searching) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, "清空搜索", modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (atCapacity || addError != null) {
                        item("city_limit") {
                            Text(
                                text = addError ?: WeatherCityPolicy.LIMIT_MESSAGE,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (failed) {
                        item("search_error") {
                            Surface(
                                shape = KiyoriUiShapes.card,
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "在线搜索失败，请检查网络或天气数据源",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { searchAttempt++ }) {
                                        Text("重试", color = MaterialTheme.colorScheme.onErrorContainer)
                                    }
                                }
                            }
                        }
                    }
                    if (searchQuery.isNotBlank()) {
                        if (searchResults.isEmpty() && !searching && !failed) {
                            item("empty_search") {
                                Surface(
                                    shape = KiyoriUiShapes.card,
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "未找到匹配城市，请尝试更短的城市名、区县名或拼音。",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(searchResults, key = { idx, c -> "${c.id}_$idx" }) { _, city ->
                                val alreadySaved = workspaceState.config.savedCities.any { it.isSamePlaceAs(city) }
                                Surface(
                                    enabled = alreadySaved || !atCapacity,
                                    onClick = { choose(city) },
                                    shape = KiyoriUiShapes.card,
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        val itemEnabled = alreadySaved || !atCapacity
                                        Icon(
                                            imageVector = Icons.Outlined.LocationOn,
                                            contentDescription = null,
                                            tint = if (itemEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = city.name,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            if (city.displaySubtitle.isNotBlank()) {
                                                Text(
                                                    text = city.displaySubtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (alreadySaved) "已添加 · 查看" else if (atCapacity) "已满" else "添加",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (itemEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // 自动定位卡片
                        item("auto_location_card") {
                            Surface(
                                onClick = {
                                    if (workspaceState.config.useAutoLocation) {
                                        onSelectSlot(WEATHER_AUTO_LOCATION_ID)
                                        onBack()
                                    } else {
                                        repository.setUseAutoLocation(true)
                                        if (!workspaceState.hasLocationPermission) {
                                            onRequestLocationPermission()
                                        }
                                    }
                                },
                                shape = KiyoriUiShapes.card,
                                color = MaterialTheme.colorScheme.surface,
                                border = if (workspaceState.activeSlotId == WEATHER_AUTO_LOCATION_ID) {
                                    BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                                } else null,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.MyLocation,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = autoSlot?.bundle?.location?.name?.let { "当前位置 · $it" } ?: "自动定位当前位置",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        val sub = when {
                                            autoSlot?.bundle != null -> {
                                                val b = autoSlot.bundle
                                                "${b.current.conditionText} · ${WeatherUnits.formatTemperature(b.current.temperatureC, tempUnit)}"
                                            }
                                            !workspaceState.hasLocationPermission -> "未授予定位权限（仍可通过 IP 粗定位）"
                                            else -> "多源抗脆弱定位 + 自动跟随所在城市"
                                        }
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (!workspaceState.hasLocationPermission && workspaceState.config.useAutoLocation) {
                                        TextButton(onClick = onRequestLocationPermission) {
                                            Text("授权")
                                        }
                                    }
                                    com.kiyori.ui.components.KiyoriSwitch(
                                        checked = workspaceState.config.useAutoLocation,
                                        enabled = workspaceState.config.savedCities.isNotEmpty() || !workspaceState.config.useAutoLocation,
                                        onCheckedChange = { enabled ->
                                            repository.setUseAutoLocation(enabled)
                                            if (enabled && !workspaceState.hasLocationPermission) {
                                                onRequestLocationPermission()
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        // 已保存城市列表
                        if (manualSlots.isNotEmpty()) {
                            item("saved_header") {
                                Text(
                                    text = "已添加城市（${manualSlots.size}/${WeatherCityPolicy.MAX_SAVED_CITIES}）",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                                )
                            }
                            itemsIndexed(manualSlots, key = { _, slot -> slot.slotId }) { index, slot ->
                                SavedCityPreviewCard(
                                    slot = slot,
                                    isActive = slot.slotId == workspaceState.activeSlotId,
                                    canMoveUp = index > 0,
                                    canMoveDown = index < manualSlots.lastIndex,
                                    tempUnit = tempUnit,
                                    onSelect = {
                                        onSelectSlot(slot.slotId)
                                        onBack()
                                    },
                                    onMoveUp = { repository.moveSavedCity(index, index - 1) },
                                    onMoveDown = { repository.moveSavedCity(index, index + 1) },
                                    onDelete = { repository.removeCity(slot.slotId) },
                                )
                            }
                        }

                        // 热门城市快速添加
                        item("popular_cities") {
                            Column(
                                modifier = Modifier.padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "热门城市快速添加",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    WeatherLocationResolver.OFFLINE_CITIES.take(18).forEach { preset ->
                                        val exists = workspaceState.config.savedCities.any { it.isSamePlaceAs(preset) }
                                        Surface(
                                            enabled = exists || !atCapacity,
                                            onClick = { choose(preset) },
                                            shape = KiyoriUiShapes.control,
                                            color = if (exists) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(
                                                0.6.dp,
                                                if (exists) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            ),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                if (!exists && !atCapacity) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Add,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(14.dp),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                Text(
                                                    text = preset.name,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (exists) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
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
    }
}

@Composable
private fun SavedCityPreviewCard(
    slot: CityWeatherSlotState,
    isActive: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    tempUnit: TemperatureUnit,
    onSelect: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val bundle = slot.bundle
    val cityName = bundle?.location?.name ?: slot.location?.name ?: "未知城市"
    val subtitle = bundle?.location?.displaySubtitle ?: slot.location?.displaySubtitle.orEmpty()

    Surface(
        onClick = onSelect,
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = if (isActive) BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (bundle != null) {
                WeatherConditionIcon(
                    condition = bundle.current.condition,
                    isDay = bundle.current.isDay,
                    modifier = Modifier.size(34.dp),
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = cityName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val info = if (bundle != null) {
                    buildString {
                        append(bundle.current.conditionText)
                        val low = bundle.todayLowC
                        val high = bundle.todayHighC
                        if (low != null && high != null) {
                            append(" · ${WeatherUnits.formatTemperature(low, tempUnit, false)}/${WeatherUnits.formatTemperature(high, tempUnit, false)}")
                        }
                    }
                } else subtitle.ifBlank { "点击查看天气" }
                Text(
                    text = info,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (bundle != null) {
                Text(
                    text = WeatherUnits.formatTemperature(bundle.current.temperatureC, tempUnit, false),
                    style = com.kiyori.design.theme.KiyoriTextStyles.tabular(MaterialTheme.typography.headlineSmall),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (canMoveUp) {
                    IconButton(onClick = onMoveUp, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.ArrowUpward, "上移", modifier = Modifier.size(18.dp))
                    }
                }
                if (canMoveDown) {
                    IconButton(onClick = onMoveDown, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.ArrowDownward, "下移", modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "删除$cityName",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
