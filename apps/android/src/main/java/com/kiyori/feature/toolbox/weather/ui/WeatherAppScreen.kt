package com.kiyori.feature.toolbox.weather.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.toolbox.weather.domain.CityWeatherSlotState
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherSourceMode
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspacePort
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspaceState
import com.kiyori.integration.ai.weather.weatherWorkspace
import com.kiyori.platform.window.KiyoriStatusBarAppearanceOverride
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private enum class WeatherSubpage {
    MAIN,
    CITY_MANAGE,
    SETTINGS,
}

/**
 * Kiyori 内置原生全屏天气应用：
 * - 多城市 HorizontalPager 丝滑横滑 + 天空渐变随城市天气实时过渡；
 * - 首屏沉浸式大气 Hero + 预警横幅 + 2h 分钟降水 + 24h 多维交互曲线 + 7–10 日温差条 + AQI 全景 + 2 列 Bento 详情 + 生活指数；
 * - 完整承接软件首页天气胶囊入口与工具箱入口，共享唯一 `WeatherRepository` 状态所有者。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherAppScreen(
    onBack: () -> Unit,
    initialOpenCityManager: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository: WeatherWorkspacePort = remember(context) { weatherWorkspace(context.applicationContext) }
    val workspaceState by repository.workspaceState.collectAsState()
    val scope = rememberCoroutineScope()
    val isDarkTheme = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val reducedMotion = rememberKiyoriReducedMotion()

    var subpage by rememberSaveable(initialOpenCityManager) {
        mutableStateOf(if (initialOpenCityManager) WeatherSubpage.CITY_MANAGE else WeatherSubpage.MAIN)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        repository.recordPermissionResult(granted)
    }
    val requestLocationPermission: () -> Unit = {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
        )
    }

    LaunchedEffect(repository) {
        repository.ensureHydrated()
        repository.refreshPrimary(force = false)
    }

    // 拦截返回键：先退出内部子页，再由宿主退出全屏天气应用
    BackHandler(enabled = subpage == WeatherSubpage.MAIN, onBack = onBack)

    when (subpage) {
        WeatherSubpage.CITY_MANAGE -> {
            Box(modifier = modifier.fillMaxSize().zIndex(15f)) {
                WeatherCityManageScreen(
                    repository = repository,
                    workspaceState = workspaceState,
                    onSelectSlot = { slotId -> repository.selectActiveSlot(slotId) },
                    onRequestLocationPermission = requestLocationPermission,
                    onBack = { subpage = WeatherSubpage.MAIN },
                )
            }
            return
        }

        WeatherSubpage.SETTINGS -> {
            Box(modifier = modifier.fillMaxSize().zIndex(15f)) {
                WeatherSettingsScreen(
                    repository = repository,
                    workspaceState = workspaceState,
                    onBack = { subpage = WeatherSubpage.MAIN },
                )
            }
            return
        }

        WeatherSubpage.MAIN -> Unit
    }

    val slots = workspaceState.slots
    val slotIds = slots.map { it.slotId }
    val activeId = workspaceState.activeSlotId
    val pagerState = rememberPagerState(
        initialPage = slotIds.indexOf(activeId).coerceAtLeast(0),
        pageCount = { slots.size.coerceAtLeast(1) },
    )

    // 只响应城市身份或顺序变化。天气加载/失败不重启收集器，避免每次失败都触发下一次请求。
    // 先完成外部选中项同步，再接收已停止滚动的页面，避免经过中间页时写回错误城市。
    LaunchedEffect(pagerState, slotIds, activeId) {
        val target = slotIds.indexOf(activeId)
        if (target !in slotIds.indices) return@LaunchedEffect
        if (pagerState.settledPage != target) pagerState.scrollToPage(target)
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val id = slotIds.getOrNull(page) ?: return@collect
                if (id != activeId && repository.workspaceState.value.activeSlotId == activeId) {
                    repository.selectActiveSlot(id)
                }
            }
    }

    val currentSlot = slots.getOrNull(pagerState.currentPage) ?: workspaceState.activeSlot
    val activeCondition = currentSlot?.bundle?.current?.condition ?: WeatherCondition.PARTLY_CLOUDY
    val activeIsDay = currentSlot?.bundle?.current?.isDay ?: true
    val targetSky = WeatherPalette.skyPalette(activeCondition, activeIsDay, isDarkTheme)

    val animDuration = if (reducedMotion) 0 else 420
    val skyTop by animateColorAsState(targetSky.topColor, tween(animDuration), label = "sky_top")
    val skyMid by animateColorAsState(targetSky.middleColor, tween(animDuration), label = "sky_mid")
    val skyBottom by animateColorAsState(targetSky.bottomColor, tween(animDuration), label = "sky_bottom")

    // 根据昼夜天空顶部亮度同步系统状态栏图标极性，确保状态栏图标清晰可读。
    if (LocalKiyoriResolvedAppearance.current != null) {
        KiyoriStatusBarAppearanceOverride(darkIcons = targetSky.topColor.luminance() > 0.5f)
    }

    Surface(
        modifier = modifier.fillMaxSize().zIndex(15f),
        color = skyBottom,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 全屏自适应天空梯度背景：按视口比例柔和过渡，高屏/平板/大字号均无硬切缝隙。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to skyTop,
                                0.36f to skyMid,
                                0.72f to skyBottom,
                                1.0f to skyBottom,
                            ),
                        ),
                    ),
            ) {
                WeatherHeroAtmosphereCanvas(
                    condition = activeCondition,
                    isDay = activeIsDay,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.58f),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            ) {
                // 浮动透明顶栏
                WeatherTopBar(
                    slot = currentSlot,
                    pageCount = slots.size,
                    currentPage = pagerState.currentPage,
                    onSkyColor = targetSky.onSkyPrimary,
                    isRefreshing = currentSlot?.isLoading == true,
                    onBack = onBack,
                    onOpenCities = { subpage = WeatherSubpage.CITY_MANAGE },
                    onRefresh = {
                        currentSlot?.let { repository.refreshSlot(it.slotId, force = true) }
                            ?: repository.refreshPrimary(force = true)
                    },
                    onOpenSettings = { subpage = WeatherSubpage.SETTINGS },
                )

                // 多城市 HorizontalPager
                if (slots.isEmpty()) {
                    WeatherOnboardingContent(
                        offlineCities = repository.offlineCities,
                        hasLocationPermission = workspaceState.hasLocationPermission,
                        onRequestPermission = requestLocationPermission,
                        onOpenCityManager = { subpage = WeatherSubpage.CITY_MANAGE },
                        onQuickAddCity = { preset ->
                            scope.launch {
                                val id = repository.addAndSelectCity(preset)
                                repository.selectActiveSlot(id)
                            }
                        },
                        onSkyPrimary = targetSky.onSkyPrimary,
                        onSkySecondary = targetSky.onSkySecondary,
                    )
                } else {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.weight(1f),
                        key = { idx -> slots.getOrNull(idx)?.slotId ?: idx },
                    ) { page ->
                        val slot = slots.getOrNull(page) ?: return@HorizontalPager
                        WeatherCityPage(
                            slot = slot,
                            workspaceState = workspaceState,
                            offlineCities = repository.offlineCities,
                            skyPalette = targetSky,
                            onRefresh = { repository.refreshSlot(slot.slotId, force = true) },
                            onRequestPermission = requestLocationPermission,
                            onOpenCityManager = { subpage = WeatherSubpage.CITY_MANAGE },
                            onOpenSettings = { subpage = WeatherSubpage.SETTINGS },
                            onSwitchToFreeSource = { repository.setSourceMode(WeatherSourceMode.FREE_ONLY) },
                            onQuickAddCity = { preset ->
                                val id = repository.addAndSelectCity(preset)
                                repository.selectActiveSlot(id)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherTopBar(
    slot: CityWeatherSlotState?,
    pageCount: Int,
    currentPage: Int,
    onSkyColor: Color,
    isRefreshing: Boolean,
    onBack: () -> Unit,
    onOpenCities: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "返回",
                tint = onSkyColor,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(KiyoriUiShapes.control)
                .clickable(role = Role.Button, onClickLabel = "切换或管理城市", onClick = onOpenCities)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (slot?.slotId == WEATHER_AUTO_LOCATION_ID) {
                    Icon(
                        imageVector = Icons.Outlined.MyLocation,
                        contentDescription = "当前定位",
                        tint = onSkyColor.copy(alpha = 0.9f),
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = slot?.bundle?.location?.name
                        ?: slot?.location?.name
                        ?: if (slot?.slotId == WEATHER_AUTO_LOCATION_ID) "当前位置" else "天气",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = onSkyColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null,
                    tint = onSkyColor.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp),
                )
            }
            if (pageCount > 1) {
                Row(
                    modifier = Modifier.padding(top = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(pageCount.coerceAtMost(12)) { idx ->
                        val active = idx == currentPage
                        Box(
                            modifier = Modifier
                                .size(width = if (active) 14.dp else 5.dp, height = 5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) onSkyColor else onSkyColor.copy(alpha = 0.42f),
                                ),
                        )
                    }
                }
            }
        }

        IconButton(onClick = onOpenCities, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.LocationCity, contentDescription = "城市管理", tint = onSkyColor)
        }
        IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = onSkyColor,
                )
            } else {
                Icon(Icons.Outlined.Refresh, contentDescription = "刷新天气", tint = onSkyColor)
            }
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Settings, contentDescription = "天气设置", tint = onSkyColor)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeatherCityPage(
    slot: CityWeatherSlotState,
    workspaceState: WeatherWorkspaceState,
    offlineCities: List<com.kiyori.feature.toolbox.weather.domain.WeatherLocation>,
    skyPalette: WeatherSkyPalette,
    onRefresh: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenCityManager: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchToFreeSource: () -> Unit,
    onQuickAddCity: (com.kiyori.feature.toolbox.weather.domain.WeatherLocation) -> Unit,
) {
    val bundle = slot.bundle
    val config = workspaceState.config

    PullToRefreshBox(
        isRefreshing = slot.isLoading && bundle != null,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (bundle == null) {
            if (slot.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(color = skyPalette.onSkyPrimary)
                        Text(
                            text = "正在获取最新气象数据…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = skyPalette.onSkyPrimary,
                        )
                    }
                }
            } else if (slot.errorReason != null) {
                WeatherErrorStateContent(
                    reason = slot.errorReason,
                    message = slot.errorMessage.orEmpty(),
                    onRetry = onRefresh,
                    onRequestPermission = onRequestPermission,
                    onOpenCityManager = onOpenCityManager,
                    onOpenSettings = onOpenSettings,
                    onSwitchToFreeSource = onSwitchToFreeSource,
                    onSkyPrimary = skyPalette.onSkyPrimary,
                )
            } else {
                WeatherOnboardingContent(
                    offlineCities = offlineCities,
                    hasLocationPermission = workspaceState.hasLocationPermission,
                    onRequestPermission = onRequestPermission,
                    onOpenCityManager = onOpenCityManager,
                    onQuickAddCity = onQuickAddCity,
                    onSkyPrimary = skyPalette.onSkyPrimary,
                    onSkySecondary = skyPalette.onSkySecondary,
                )
            }
            return@PullToRefreshBox
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 6.dp,
                bottom = 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. 沉浸式 Hero 实况区
            item("hero") {
                WeatherHeroSection(
                    bundle = bundle,
                    skyPalette = skyPalette,
                    temperatureUnit = config.temperatureUnit,
                    isStale = slot.isStale,
                    inlineError = slot.errorMessage,
                    errorReason = slot.errorReason,
                    onRetry = onRefresh,
                    onSwitchToFreeSource = onSwitchToFreeSource,
                )
            }

            // 2. 气象灾害预警横幅（有预警时置顶展示）
            if (bundle.alerts.isNotEmpty()) {
                item("alerts") {
                    WeatherAlertsBannerCard(alerts = bundle.alerts)
                }
            }

            // 3. 未来 2 小时分钟级降水卡（有降水或和风提供摘要时展示）
            bundle.minutely?.let { minutely ->
                item("minutely") {
                    MinutelyPrecipitationCard(minutely = minutely)
                }
            }

            // 4. 24 小时逐小时多维曲线预报卡
            if (bundle.hourly.isNotEmpty()) {
                item("hourly") {
                    HourlyForecastChartCard(
                        hourly = bundle.hourly,
                        observedTimeIso = bundle.current.observedTimeIso,
                        temperatureUnit = config.temperatureUnit,
                        windSpeedUnit = config.windSpeedUnit,
                    )
                }
            }

            // 5. 未来 7–10 日相对温差条预报卡
            if (bundle.daily.isNotEmpty()) {
                item("daily") {
                    DailyForecastCard(
                        daily = bundle.daily,
                        observedTimeIso = bundle.current.observedTimeIso,
                        currentTempC = bundle.current.temperatureC,
                        temperatureUnit = config.temperatureUnit,
                        windSpeedUnit = config.windSpeedUnit,
                    )
                }
            }

            // 6. 空气质量全景卡
            bundle.airQuality?.let { aqi ->
                item("air_quality") {
                    AirQualityCard(airQuality = aqi)
                }
            }

            // 7. 2 列气象细节 Bento 网格
            item("bento_metrics") {
                WeatherMetricsBentoGrid(
                    bundle = bundle,
                    temperatureUnit = config.temperatureUnit,
                    windSpeedUnit = config.windSpeedUnit,
                    pressureUnit = config.pressureUnit,
                )
            }

            // 8. 生活指数交互卡（和风提供）
            if (bundle.lifeIndices.isNotEmpty()) {
                item("life_indices") {
                    LifeIndicesCard(indices = bundle.lifeIndices)
                }
            }

            // 9. 底部数据归属与透明诊断栏
            item("attribution") {
                WeatherAttributionFooter(
                    bundle = bundle,
                    onOpenSettings = onOpenSettings,
                )
            }

            item("bottom_nav_inset") {
                Spacer(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeatherHeroSection(
    bundle: WeatherBundle,
    skyPalette: WeatherSkyPalette,
    temperatureUnit: com.kiyori.feature.toolbox.weather.domain.TemperatureUnit,
    isStale: Boolean,
    inlineError: String?,
    errorReason: WeatherFailureReason?,
    onRetry: () -> Unit,
    onSwitchToFreeSource: () -> Unit,
) {
    val current = bundle.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (bundle.location.displaySubtitle.isNotBlank()) {
            Text(
                text = bundle.location.displaySubtitle,
                style = MaterialTheme.typography.labelMedium,
                color = skyPalette.onSkySecondary.copy(alpha = 0.88f),
            )
        }

        // 主温度 + 精细矢量天气插画
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            WeatherConditionIcon(
                condition = current.condition,
                isDay = current.isDay,
                modifier = Modifier.size(72.dp),
            )
            Text(
                text = WeatherUnits.formatTemperature(current.temperatureC, temperatureUnit, withUnit = false),
                fontSize = 72.sp,
                lineHeight = 76.sp,
                fontWeight = FontWeight.Light,
                color = skyPalette.onSkyPrimary,
            )
        }

        // 天气文案 + 体感 + 今日高低温
        Text(
            text = buildString {
                append(current.conditionText)
                current.feelsLikeC?.let {
                    append("  ·  体感 ${WeatherUnits.formatTemperature(it, temperatureUnit)}")
                }
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = skyPalette.onSkyPrimary,
        )

        // Hero 快速摘要胶囊组（今日温差 / AQI / 数据源或缓存提示）
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val high = bundle.todayHighC
            val low = bundle.todayLowC
            if (high != null && low != null) {
                HeroGlassPill(
                    text = "最高 ${WeatherUnits.formatTemperature(high, temperatureUnit, false)}  最低 ${WeatherUnits.formatTemperature(low, temperatureUnit, false)}",
                    containerColor = skyPalette.heroPillContainer,
                    contentColor = skyPalette.onSkyPrimary,
                )
            }
            bundle.airQuality?.let { aqi ->
                HeroGlassPill(
                    text = "空气${aqi.category} · ${aqi.aqi}",
                    containerColor = skyPalette.heroPillContainer,
                    contentColor = skyPalette.onSkyPrimary,
                    dotColor = WeatherPalette.aqiColor(aqi.aqi),
                )
            }
            if (isStale) {
                HeroGlassPill(
                    text = "显示缓存 · ${WeatherUnits.formatUpdatedLabel(bundle.fetchedAtEpochMillis)}",
                    containerColor = skyPalette.heroPillContainer,
                    contentColor = skyPalette.onSkySecondary,
                )
            }
        }

        // 有缓存但本次刷新失败时：非侵入式显式错误条（绝不静默掩盖）
        if (!inlineError.isNullOrBlank()) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = inlineError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    if (errorReason == WeatherFailureReason.QWEATHER_AUTH_FAILED ||
                        errorReason == WeatherFailureReason.QWEATHER_NOT_CONFIGURED
                    ) {
                        TextButton(onClick = onSwitchToFreeSource, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("切免费源", color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    } else {
                        TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("重试", color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroGlassPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    dotColor: Color? = null,
) {
    Surface(
        shape = KiyoriUiShapes.pill,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeatherOnboardingContent(
    offlineCities: List<com.kiyori.feature.toolbox.weather.domain.WeatherLocation>,
    hasLocationPermission: Boolean,
    onRequestPermission: () -> Unit,
    onOpenCityManager: () -> Unit,
    onQuickAddCity: (com.kiyori.feature.toolbox.weather.domain.WeatherLocation) -> Unit,
    onSkyPrimary: Color,
    onSkySecondary: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WeatherConditionIcon(
            condition = WeatherCondition.PARTLY_CLOUDY,
            isDay = true,
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = "开启实时天气",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = onSkyPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "授予位置权限自动获取本地天气，或免定位直接添加关注城市",
            style = MaterialTheme.typography.bodyMedium,
            color = onSkySecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!hasLocationPermission) {
                Button(onClick = onRequestPermission) {
                    Icon(Icons.Outlined.MyLocation, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("开启定位")
                }
            }
            FilledTonalButton(onClick = onOpenCityManager) {
                Icon(Icons.Outlined.LocationCity, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("搜索城市")
            }
        }
        Spacer(Modifier.height(22.dp))
        Surface(
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "热门城市一键直达",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    offlineCities.take(8).forEach { preset ->
                        Surface(
                            onClick = { onQuickAddCity(preset) },
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherErrorStateContent(
    reason: WeatherFailureReason,
    message: String,
    onRetry: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenCityManager: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchToFreeSource: () -> Unit,
    onSkyPrimary: Color,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    text = when (reason) {
                        WeatherFailureReason.PERMISSION_REQUIRED,
                        WeatherFailureReason.PERMISSION_DENIED -> "需要定位权限或手动城市"
                        WeatherFailureReason.QWEATHER_NOT_CONFIGURED -> "和风天气尚未配置"
                        WeatherFailureReason.QWEATHER_AUTH_FAILED -> "和风天气认证或配额异常"
                        else -> "天气数据获取失败"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = message.ifBlank { "请检查网络连接、代理设置或数据源配置后重试。" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(onClick = onRetry) {
                        Text("重试")
                    }
                    when (reason) {
                        WeatherFailureReason.PERMISSION_REQUIRED,
                        WeatherFailureReason.PERMISSION_DENIED,
                        WeatherFailureReason.LOCATION_DISABLED,
                        WeatherFailureReason.LOCATION_UNAVAILABLE -> {
                            FilledTonalButton(onClick = onOpenCityManager) {
                                Text("添加城市")
                            }
                            if (reason == WeatherFailureReason.PERMISSION_REQUIRED || reason == WeatherFailureReason.PERMISSION_DENIED) {
                                TextButton(onClick = onRequestPermission) { Text("授权定位") }
                            }
                        }

                        WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                        WeatherFailureReason.QWEATHER_AUTH_FAILED -> {
                            FilledTonalButton(onClick = onOpenSettings) {
                                Text("检查和风配置")
                            }
                            TextButton(onClick = onSwitchToFreeSource) {
                                Text("切回免费源")
                            }
                        }

                        else -> {
                            FilledTonalButton(onClick = onOpenSettings) {
                                Text("数据源设置")
                            }
                        }
                    }
                }
            }
        }
    }
    @Suppress("UNUSED_EXPRESSION")
    onSkyPrimary
}
