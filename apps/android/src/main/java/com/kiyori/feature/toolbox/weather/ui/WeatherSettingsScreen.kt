package com.kiyori.feature.toolbox.weather.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.toolbox.weather.data.WeatherRepository
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherHostPolicy
import com.kiyori.feature.toolbox.weather.domain.PressureUnit
import com.kiyori.feature.toolbox.weather.domain.QWeatherConnectivityResult
import com.kiyori.feature.toolbox.weather.domain.TemperatureUnit
import com.kiyori.feature.toolbox.weather.domain.WeatherSourceMode
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspaceState
import com.kiyori.feature.toolbox.weather.domain.WindSpeedUnit
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriStatusBarSurface
import kotlinx.coroutines.launch

/**
 * 天气设置子页：
 * - 数据源策略切换（智能优先 / 纯免费源 / 仅和风天气）；
 * - 和风天气官方 API 配置（与 AI `qweather` 扩展共享唯一 `EnvPreferences` 凭据 + 一键连通性测试）；
 * - 单位制（温度/风速/气压）与开源数据归属、实时诊断。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeatherSettingsScreen(
    repository: WeatherRepository,
    workspaceState: WeatherWorkspaceState,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val scope = rememberCoroutineScope()
    val config = workspaceState.config
    val qwStatus = workspaceState.qweatherStatus
    val diagnostics = workspaceState.diagnostics

    var hostInput by remember(qwStatus.apiHost) { mutableStateOf(qwStatus.apiHost) }
    var keyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var defaultCityInput by remember(qwStatus.defaultCity) { mutableStateOf(qwStatus.defaultCity) }
    var saveFeedback by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<QWeatherConnectivityResult?>(null) }
    var showClearDialog by remember { mutableStateOf(false) }

    val normalizedHost = QWeatherHostPolicy.normalizeAndValidateHost(hostInput)
    val hostError = hostInput.isNotBlank() && normalizedHost == null

    KiyoriSettingsTheme {
        val mist = kiyoriMistBackdropColors()
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        ) {
        androidx.compose.foundation.layout.Box(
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
                        text = "天气设置与数据源",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 1. 数据源路由策略
                    item("source_mode") {
                        SettingsSectionCard(title = "数据源策略") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                WeatherSourceMode.entries.forEach { mode ->
                                    val selected = config.sourceMode == mode
                                    Surface(
                                        onClick = { repository.setSourceMode(mode) },
                                        shape = KiyoriUiShapes.control,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerLow
                                        },
                                        border = BorderStroke(
                                            width = if (selected) 1.2.dp else 0.5.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = mode.titleZh,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = mode.subtitleZh,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. 和风天气官方配置（与 AI 共享 EnvPreferences）
                    item("qweather_config") {
                        SettingsSectionCard(
                            title = "和风天气官方 API（与 AI 工具共用）",
                            badge = if (qwStatus.isReady) "已就绪" else "未配置",
                            badgePositive = qwStatus.isReady,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = "配置专属 API Host 与 Key 后，本页与 AI 助手将同步升级为和风高精度实况、站点级 AQI、官方灾害预警、中国 2 小时分钟降水与 16 类生活指数。Key 仅经 X-QW-Api-Key 请求头发送给官方专属 HTTPS 主机。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                KiyoriOutlinedTextField(
                                    value = hostInput,
                                    onValueChange = {
                                        hostInput = it
                                        saveFeedback = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("专属 API Host") },
                                    placeholder = { Text("例如 abc.re.qweatherapi.com") },
                                    leadingIcon = { Icon(Icons.Outlined.Language, null, modifier = Modifier.size(18.dp)) },
                                    isError = hostError,
                                    supportingText = {
                                        Text(
                                            text = if (hostError) {
                                                "仅接受和风天气官方专属 HTTPS 主机（*.qweatherapi.com）"
                                            } else {
                                                "控制台 -> 设置 -> API Host 获取，无需手动加 https://"
                                            },
                                        )
                                    },
                                )

                                KiyoriOutlinedTextField(
                                    value = keyInput,
                                    onValueChange = {
                                        keyInput = it
                                        saveFeedback = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("API Key") },
                                    placeholder = {
                                        Text(
                                            if (qwStatus.hasApiKey) {
                                                "已保存（${qwStatus.maskedKeyPreview}），留空保留原 Key"
                                            } else {
                                                "请输入和风天气项目 API Key"
                                            },
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.Key, null, modifier = Modifier.size(18.dp)) },
                                    trailingIcon = {
                                        IconButton(onClick = { showKey = !showKey }) {
                                            Icon(
                                                imageVector = if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                contentDescription = if (showKey) "隐藏密钥" else "显示密钥",
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    },
                                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                )

                                KiyoriOutlinedTextField(
                                    value = defaultCityInput,
                                    onValueChange = {
                                        defaultCityInput = it
                                        saveFeedback = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("AI 默认城市（可选）") },
                                    placeholder = { Text("如 北京、上海；留空则跟随当前城市") },
                                    leadingIcon = { Icon(Icons.Outlined.LocationCity, null, modifier = Modifier.size(18.dp)) },
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Button(
                                        onClick = {
                                            if (hostError) {
                                                saveFeedback = "请先填写合法的 *.qweatherapi.com 官方主机"
                                                return@Button
                                            }
                                            repository.saveQWeatherConfig(
                                                apiHost = hostInput.trim(),
                                                apiKey = keyInput.takeIf { it.isNotBlank() },
                                                defaultCity = defaultCityInput.trim(),
                                            )
                                            keyInput = ""
                                            saveFeedback = "已原子保存至应用环境变量并与 AI 同步"
                                        },
                                        enabled = !hostError && (hostInput.isNotBlank() || keyInput.isNotBlank() || defaultCityInput.isNotBlank()),
                                    ) {
                                        Text("保存配置")
                                    }

                                    FilledTonalButton(
                                        onClick = {
                                            scope.launch {
                                                testing = true
                                                testResult = null
                                                testResult = repository.testQWeatherConnection(
                                                    overrideHost = hostInput.takeIf { it.isNotBlank() },
                                                    overrideKey = keyInput.takeIf { it.isNotBlank() },
                                                )
                                                testing = false
                                            }
                                        },
                                        enabled = !testing && !hostError,
                                    ) {
                                        if (testing) {
                                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text("测试连通")
                                    }

                                    if (qwStatus.hasApiKey || qwStatus.apiHost.isNotBlank()) {
                                        Spacer(Modifier.weight(1f))
                                        TextButton(onClick = { showClearDialog = true }) {
                                            Text("清除", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }

                                saveFeedback?.let { msg ->
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }

                                testResult?.let { res ->
                                    val tint = if (res.success) Color(0xFF16A34A) else MaterialTheme.colorScheme.error
                                    Surface(
                                        shape = KiyoriUiShapes.control,
                                        color = tint.copy(alpha = 0.12f),
                                        border = BorderStroke(0.6.dp, tint.copy(alpha = 0.4f)),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (res.success) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                                                contentDescription = null,
                                                tint = tint,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = res.message,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = tint,
                                                )
                                                if (res.apiHost.isNotBlank()) {
                                                    Text(
                                                        text = "主机：${res.apiHost} · 耗时 ${res.latencyMs}ms",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. 单位设置
                    item("units") {
                        SettingsSectionCard(title = "显示单位") {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                UnitSelectorRow(
                                    label = "温度单位",
                                    options = TemperatureUnit.entries.map { it.labelZh to (it == config.temperatureUnit) },
                                    onSelect = { idx -> repository.setTemperatureUnit(TemperatureUnit.entries[idx]) },
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                UnitSelectorRow(
                                    label = "风速单位",
                                    options = WindSpeedUnit.entries.map { it.labelZh to (it == config.windSpeedUnit) },
                                    onSelect = { idx -> repository.setWindSpeedUnit(WindSpeedUnit.entries[idx]) },
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                UnitSelectorRow(
                                    label = "气压单位",
                                    options = PressureUnit.entries.map { it.labelZh to (it == config.pressureUnit) },
                                    onSelect = { idx -> repository.setPressureUnit(PressureUnit.entries[idx]) },
                                )
                            }
                        }
                    }

                    // 4. 运行诊断与数据归属
                    item("diagnostics_attribution") {
                        SettingsSectionCard(title = "诊断与数据归属") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "定位来源：${diagnostics.locationSource.ifBlank { "尚未定位" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "当前天气源：${diagnostics.activeProviderName.ifBlank { "尚未拉取" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "最近成功：${WeatherUnits.formatUpdatedLabel(diagnostics.lastSuccessAtMillis)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                diagnostics.lastErrorDetail?.takeIf { it.isNotBlank() }?.let { err ->
                                    Text(
                                        text = "最近异常：$err",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 6.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                )
                                Text(
                                    text = "免费天气数据由 Open-Meteo & CAMS（CC BY 4.0，限非商业用途）与 MET Norway Locationforecast 2.0（NLOD 2.0 / CC BY 4.0）提供；本土增强数据由用户自持的和风天气（QWeather）专属 API 提供。定位坐标仅用于查询所选气象服务。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showClearDialog) {
        KiyoriConfirmDialog(
            title = "清除和风天气凭据",
            message = "将从应用环境变量中移除 QWEATHER_API_HOST、QWEATHER_API_KEY 与默认城市，并切回免费气象源。AI 工具与天气应用将同步生效。",
            confirmText = "清除",
            destructive = true,
            onConfirm = {
                repository.clearQWeatherConfig()
                hostInput = ""
                keyInput = ""
                defaultCityInput = ""
                testResult = null
                saveFeedback = "已清除和风天气凭据"
                showClearDialog = false
            },
            onDismiss = { showClearDialog = false },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    badge: String? = null,
    badgePositive: Boolean = false,
    content: @Composable () -> Unit,
) {
    // 委托共享 KiyoriSettingsGroupCard（20dp Mist Glass 分组卡），与全应用设置体系保持材质和圆角一致。
    KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (!badge.isNullOrBlank()) {
                    val tint = if (badgePositive) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = tint.copy(alpha = 0.14f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (badgePositive) {
                                Icon(Icons.Outlined.CloudDone, null, modifier = Modifier.size(13.dp), tint = tint)
                            }
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = tint,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnitSelectorRow(
    label: String,
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEachIndexed { index, (text, selected) ->
                Surface(
                    onClick = { onSelect(index) },
                    shape = KiyoriUiShapes.control,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        width = if (selected) 1.dp else 0.5.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}
