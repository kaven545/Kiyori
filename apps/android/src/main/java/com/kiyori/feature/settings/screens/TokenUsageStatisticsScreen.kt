package com.kiyori.feature.settings.screens

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.CurrencyExchange
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.dao.AiMessageUsageRecord
import com.ai.assistance.operit.data.dao.TopChatTokenUsageRow
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.BillingMode
import com.ai.assistance.operit.data.model.saturatedProviderUsageIntSum
import com.ai.assistance.operit.data.model.saturatedProviderUsageLongSum
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.collects.DefaultModelPricingCollect
import com.kiyori.data.collects.PricingCurrency
import com.kiyori.data.repository.UsageAmounts
import com.kiyori.data.repository.UsageHistory
import com.kiyori.data.repository.UsageWindow
import com.kiyori.data.repository.readUsageHistory
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.settings.workspace.AssistantHeading
import com.kiyori.ui.components.settings.workspace.AssistantNoMatches
import com.kiyori.ui.components.settings.workspace.AssistantSearch
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriTopBarActionPill
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ModelUsageRowData(
    val providerModel: String,
    val provider: String,
    val modelName: String,
    val inputTokens: Long,
    val outputTokens: Long,
    val cachedInputTokens: Long,
    val requestCount: Int,
    val cacheHitRate: Double?,
    val estimated: Boolean,
    val incomplete: Boolean,
    val tokensKnown: Boolean,
    val costCny: Double,
    val cacheSavingsCny: Double,
    val inputPriceCny: Double,
    val outputPriceCny: Double,
    val billingMode: BillingMode,
    val pricePerRequestCny: Double,
) {
    val totalTokens: Long get() = saturatedProviderUsageLongSum(inputTokens, outputTokens)
    val costKnown: Boolean get() = if (billingMode == BillingMode.COUNT) !estimated || requestCount > 0 else tokensKnown
}

private enum class UsageTimeRange(val label: Int, val days: Int?) {
    TODAY(R.string.assistant_ws_today, 1),
    LAST_7D(R.string.assistant_ws_week, 7),
    LAST_30D(R.string.assistant_ws_month, 30),
    ALL(R.string.assistant_ws_ledger, null),
}

private enum class ModelSortKey(val label: Int) {
    TOKENS(R.string.assistant_ws_tokens),
    COST(R.string.assistant_ws_cost),
    REQUESTS(R.string.assistant_ws_requests),
}

private const val DEFAULT_USD_TO_CNY_RATE = 7.2
private const val TOKEN_USAGE_LOG_TAG = "TokenUsageStatistics"
private val SHARE_TONE_PALETTE = listOf(
    KiyoriSemanticTone.BLUE,
    KiyoriSemanticTone.PURPLE,
    KiyoriSemanticTone.GREEN,
    KiyoriSemanticTone.ORANGE,
    KiyoriSemanticTone.CYAN,
    KiyoriSemanticTone.PINK,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokenUsageStatisticsScreen(
    onBackPressed: () -> Unit
) {
    val context = LocalContext.current
    val settingsColors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val apiPreferences = remember { ApiPreferences.getInstance(context) }
    val database = remember { AppDatabase.getDatabase(context.applicationContext) }
    val usageHistoryLoadFailedMessage = stringResource(R.string.settings_usage_history_load_failed)

    var selectedRange by rememberSaveable { mutableStateOf(UsageTimeRange.ALL) }
    var displayCurrency by rememberSaveable { mutableStateOf(PricingCurrency.CNY) }
    var trendMetric by rememberSaveable { mutableStateOf(UsageTrendMetric.TOKENS) }
    var shareDimension by rememberSaveable { mutableStateOf(UsageShareDimension.MODEL) }
    var modelSortKey by rememberSaveable { mutableStateOf(ModelSortKey.TOKENS) }

    val window = remember { UsageWindow(System.currentTimeMillis(), ZoneId.systemDefault()) }
    var history by remember { mutableStateOf<UsageHistory?>(null) }
    val recentMessageRecords = history?.records.orEmpty()

    val providerModelTokenUsage = remember { mutableStateMapOf<String, Triple<Long, Long, Long>>() }
    val providerModelRequestCounts = remember { mutableStateMapOf<String, Int>() }
    val modelPricing = remember { mutableStateMapOf<String, Triple<Double, Double, Double>>() }
    val modelBillingMode = remember { mutableStateMapOf<String, BillingMode>() }
    val modelPricePerRequest = remember { mutableStateMapOf<String, Double>() }
    val modelCurrencies = remember { mutableStateMapOf<String, PricingCurrency>() }
    // 当前界面会话内显式保存过的定价（含显式 0）：持久层 getter 以 0.0 表示未设置，
    // 这里防止显式 0 被“未配置”兜底覆盖；跨进程的精确区分需 ApiPreferences 提供 nullable getter。
    val explicitTokenPricing = remember { mutableStateMapOf<String, Boolean>() }
    val explicitCountPricing = remember { mutableStateMapOf<String, Boolean>() }

    var showPricingDialog by remember { mutableStateOf(false) }
    var selectedModel by remember { mutableStateOf("") }
    var showResetDialog by remember { mutableStateOf(false) }
    var showResetModelDialog by remember { mutableStateOf(false) }
    var resetModel by remember { mutableStateOf("") }
    var showExchangeRateDialog by remember { mutableStateOf(false) }

    var usdToCnyRate by remember { mutableDoubleStateOf(DEFAULT_USD_TO_CNY_RATE) }
    var usdToCnyRateInput by remember { mutableStateOf(DEFAULT_USD_TO_CNY_RATE.toString()) }

    // 1. 订阅持久化账本（全量累计）
    LaunchedEffect(Unit) {
        apiPreferences.allProviderModelTokensFlow.collect { tokensMap ->
            providerModelTokenUsage.clear()
            providerModelTokenUsage.putAll(tokensMap)
            tokensMap.keys.forEach { providerModel ->
                val defaults = DefaultModelPricingCollect.getDefaultPricing(providerModel)
                modelCurrencies[providerModel] = defaults.currency
                if (!modelPricing.containsKey(providerModel)) {
                    modelPricing[providerModel] = Triple(
                        defaults.inputPricePerMillion,
                        defaults.outputPricePerMillion,
                        defaults.cachedInputPricePerMillion
                    )
                }
                if (!modelBillingMode.containsKey(providerModel)) {
                    modelBillingMode[providerModel] = defaults.billingMode
                }
                if (!modelPricePerRequest.containsKey(providerModel)) {
                    modelPricePerRequest[providerModel] = defaults.pricePerRequest
                }
            }
        }
    }

    // 2. 加载自定义单价与计费方式
    val allKnownModels = remember(providerModelTokenUsage.keys.toSet(), recentMessageRecords) {
        buildSet {
            addAll(providerModelTokenUsage.keys)
            recentMessageRecords.forEach { rec ->
                val key = formatProviderModelKey(rec.provider, rec.modelName)
                if (key.isNotBlank()) add(key)
            }
        }
    }

    LaunchedEffect(allKnownModels) {
        if (allKnownModels.isEmpty()) return@LaunchedEffect
        val explicitTokensSnapshot = explicitTokenPricing.toMap()
        val explicitCountsSnapshot = explicitCountPricing.toMap()
        val loaded = withContext(Dispatchers.IO) {
            val currencies = LinkedHashMap<String, PricingCurrency>(allKnownModels.size)
            val pricing = LinkedHashMap<String, Triple<Double, Double, Double>>(allKnownModels.size)
            val modes = LinkedHashMap<String, BillingMode>(allKnownModels.size)
            val perReq = LinkedHashMap<String, Double>(allKnownModels.size)
            allKnownModels.forEach { providerModel ->
                val defaults = DefaultModelPricingCollect.getDefaultPricing(providerModel)
                currencies[providerModel] = defaults.currency
                if (explicitTokensSnapshot[providerModel] != true) {
                    val inputPrice = apiPreferences.getModelInputPrice(providerModel)
                    val outputPrice = apiPreferences.getModelOutputPrice(providerModel)
                    val cachedInputPrice = apiPreferences.getModelCachedInputPrice(providerModel)
                    pricing[providerModel] = if (inputPrice > 0.0 || outputPrice > 0.0 || cachedInputPrice > 0.0) {
                        Triple(inputPrice, outputPrice, cachedInputPrice)
                    } else {
                        Triple(
                            defaults.inputPricePerMillion,
                            defaults.outputPricePerMillion,
                            defaults.cachedInputPricePerMillion
                        )
                    }
                }
                modes[providerModel] = apiPreferences.getBillingModeForProviderModel(providerModel)
                if (explicitCountsSnapshot[providerModel] != true) {
                    val savedPricePerRequest = apiPreferences.getPricePerRequestForProviderModel(providerModel)
                    perReq[providerModel] = if (savedPricePerRequest > 0.0) savedPricePerRequest else defaults.pricePerRequest
                }
            }
            Quadruple(currencies, pricing, modes, perReq)
        }
        modelCurrencies.putAll(loaded.a)
        modelPricing.putAll(loaded.b)
        modelBillingMode.putAll(loaded.c)
        modelPricePerRequest.putAll(loaded.d)
    }

    // 3. 拉取请求数、汇率、Room 30天消息明细与最耗对话 Top 8
    LaunchedEffect(Unit) {
        val requestCounts = withContext(Dispatchers.IO) { apiPreferences.getAllProviderModelRequestCounts() }
        providerModelRequestCounts.clear()
        providerModelRequestCounts.putAll(requestCounts)
    }

    LaunchedEffect(Unit) {
        val rate = apiPreferences.getUsdToCnyExchangeRate()
        if (rate > 0.0) {
            usdToCnyRate = rate
            usdToCnyRateInput = rate.toString()
        }
    }

    LaunchedEffect(database, window) {
        try {
            history = withContext(Dispatchers.IO) { readUsageHistory(database, window) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppLogger.e(TOKEN_USAGE_LOG_TAG, "Failed to load chat usage analytics", error)
            snackbarHostState.showSnackbar(usageHistoryLoadFailedMessage)
        }
    }

    // 费用计算助手（统一返回 CNY 基准，展示时再按 displayCurrency 转换）
    fun computeCostAndSavingsCny(
        providerModel: String,
        usage: UsageAmounts,
    ): Pair<Double, Double> {
        val defaults = DefaultModelPricingCollect.getDefaultPricing(providerModel)
        val currency = modelCurrencies[providerModel] ?: defaults.currency
        val billingMode = modelBillingMode[providerModel] ?: defaults.billingMode
        return when (billingMode) {
            BillingMode.TOKEN -> {
                val pricing = modelPricing[providerModel] ?: Triple(
                    defaults.inputPricePerMillion,
                    defaults.outputPricePerMillion,
                    defaults.cachedInputPricePerMillion
                )
                val (costNative, savingsNative) = usage.tokenCostAndSavings(pricing)
                convertToCny(costNative, currency, usdToCnyRate) to convertToCny(savingsNative, currency, usdToCnyRate)
            }
            BillingMode.COUNT -> {
                val pricePerReq = modelPricePerRequest[providerModel] ?: defaults.pricePerRequest
                convertToCny((usage.requests ?: 0) * pricePerReq, currency, usdToCnyRate) to 0.0
            }
        }
    }

    fun toDisplayAmount(cnyAmount: Double): Double = when (displayCurrency) {
        PricingCurrency.CNY -> cnyAmount
        PricingCurrency.USD -> if (usdToCnyRate > 0.0) cnyAmount / usdToCnyRate else cnyAmount
    }

    // 按当前时间窗过滤消息记录
    val filteredRecords = remember(recentMessageRecords, selectedRange, window) {
        val days = selectedRange.days ?: return@remember recentMessageRecords
        val startMillis = window.start(days)
        recentMessageRecords.filter { it.timestamp >= startMillis }
    }

    // 汇总当前时间窗的各模型明细
    val modelRows: List<ModelUsageRowData> = remember(
        selectedRange,
        providerModelTokenUsage.toMap(),
        providerModelRequestCounts.toMap(),
        filteredRecords,
        modelPricing.toMap(),
        modelBillingMode.toMap(),
        modelPricePerRequest.toMap(),
        modelCurrencies.toMap(),
        usdToCnyRate,
    ) {
        val rawMap: Map<String, UsageAmounts> = if (selectedRange == UsageTimeRange.ALL) {
            providerModelTokenUsage.mapValues { (key, triple) ->
                UsageAmounts(
                    input = triple.first,
                    output = triple.second,
                    cached = triple.third,
                    cachePrompt = triple.first.takeIf { it > 0L && triple.third > 0L },
                    requests = providerModelRequestCounts[key] ?: 0,
                    estimated = false,
                    incomplete = false,
                )
            }
        } else {
            val acc = linkedMapOf<String, UsageAmounts>()
            filteredRecords.forEach { rec ->
                val key = formatProviderModelKey(rec.provider, rec.modelName)
                acc[key] = acc[key]?.plus(rec.amounts) ?: rec.amounts
            }
            acc
        }

        rawMap.entries.map { (providerModel, stats) ->
            val defaults = DefaultModelPricingCollect.getDefaultPricing(providerModel)
            val currency = modelCurrencies[providerModel] ?: defaults.currency
            val pricing = modelPricing[providerModel] ?: Triple(
                defaults.inputPricePerMillion,
                defaults.outputPricePerMillion,
                defaults.cachedInputPricePerMillion
            )
            val billingMode = modelBillingMode[providerModel] ?: defaults.billingMode
            val pricePerReq = modelPricePerRequest[providerModel] ?: defaults.pricePerRequest
            val (costCny, savingsCny) = computeCostAndSavingsCny(providerModel, stats)
            val split = providerModel.split(":", limit = 2)
            ModelUsageRowData(
                providerModel = providerModel,
                provider = split.firstOrNull().orEmpty().ifBlank { "OTHER" },
                modelName = split.getOrNull(1)?.ifBlank { providerModel } ?: providerModel,
                inputTokens = stats.input ?: 0L,
                outputTokens = stats.output ?: 0L,
                cachedInputTokens = stats.cached ?: 0L,
                requestCount = stats.requests ?: 0,
                cacheHitRate = stats.cacheHitRate?.coerceIn(0.0, 1.0),
                estimated = stats.estimated,
                incomplete = stats.incomplete,
                tokensKnown = stats.input != null,
                costCny = costCny,
                cacheSavingsCny = savingsCny,
                inputPriceCny = convertToCny(pricing.first, currency, usdToCnyRate),
                outputPriceCny = convertToCny(pricing.second, currency, usdToCnyRate),
                billingMode = billingMode,
                pricePerRequestCny = convertToCny(pricePerReq, currency, usdToCnyRate),
            )
        }
    }

    val sortedModels = remember(modelRows, modelSortKey) {
        when (modelSortKey) {
            ModelSortKey.TOKENS -> modelRows.sortedByDescending { it.totalTokens }
            ModelSortKey.COST -> modelRows.sortedByDescending { it.costCny }
            ModelSortKey.REQUESTS -> modelRows.sortedByDescending { it.requestCount }
        }
    }

    val totalInputTokens = modelRows.fold(0L) { sum, row -> saturatedProviderUsageLongSum(sum, row.inputTokens) }
    val totalOutputTokens = modelRows.fold(0L) { sum, row -> saturatedProviderUsageLongSum(sum, row.outputTokens) }
    val totalCachedInputTokens = modelRows.fold(0L) { sum, row -> saturatedProviderUsageLongSum(sum, row.cachedInputTokens) }
    val totalTokens = saturatedProviderUsageLongSum(totalInputTokens, totalOutputTokens)
    val totalRequests = modelRows.fold(0) { sum, row -> saturatedProviderUsageIntSum(sum, row.requestCount) }
    val totalCostCny = modelRows.sumOf { it.costCny }
    val totalCacheSavingsCny = modelRows.sumOf { it.cacheSavingsCny }
    val activeChatCount = if (selectedRange == UsageTimeRange.ALL) {
        history?.totalChats ?: 0
    } else {
        filteredRecords.map { it.chatId }.distinct().size
    }
    val activeMessageCount = if (selectedRange == UsageTimeRange.ALL) history?.totalMessages ?: 0 else filteredRecords.size
    val windowUsage = remember(selectedRange, filteredRecords) {
        if (selectedRange == UsageTimeRange.ALL) null
        else filteredRecords.asSequence().map { it.amounts }.reduceOrNull(UsageAmounts::plus)
    }
    val hasCoverageGaps = remember(filteredRecords) {
        filteredRecords.any {
            it.amounts.estimated || it.amounts.incomplete || it.amounts.cachePrompt != it.amounts.input
        }
    }

    // 每日趋势点严格跟随当前时间窗；Room 明细仅加载近 30 天，因此“全部累计”最多展示近 30 天。
    val dailyPoints = remember(
        filteredRecords,
        selectedRange,
        displayCurrency,
        usdToCnyRate,
        modelPricing.toMap(),
        modelBillingMode.toMap(),
        modelPricePerRequest.toMap(),
        modelCurrencies.toMap(),
    ) {
        val zone = window.zone
        val today = window.today
        val dayCount = when (selectedRange) {
            UsageTimeRange.TODAY -> 1
            UsageTimeRange.LAST_7D -> 7
            UsageTimeRange.LAST_30D, UsageTimeRange.ALL -> 30
        }
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
        val shortFmt = DateTimeFormatter.ofPattern("MM/dd", Locale.US)
        val byDate = filteredRecords.groupBy {
            Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate()
        }
        (0 until dayCount).map { offset ->
            val day = today.minusDays((dayCount - 1 - offset).toLong())
            val recs = byDate[day].orEmpty()
            var amounts: UsageAmounts? = null
            var costCny: Double? = null
            recs.forEach { r ->
                amounts = amounts?.plus(r.amounts) ?: r.amounts
                val key = formatProviderModelKey(r.provider, r.modelName)
                val mode = modelBillingMode[key] ?: DefaultModelPricingCollect.getDefaultPricing(key).billingMode
                val known = if (mode == BillingMode.COUNT) r.amounts.requests != null else r.amounts.input != null
                if (known) costCny = (costCny ?: 0.0) + computeCostAndSavingsCny(key, r.amounts).first
            }
            UsageDailyPoint(
                dateKey = day.format(dateFmt),
                shortLabel = day.format(shortFmt),
                amounts = amounts,
                costDisplayAmount = costCny?.let { toDisplayAmount(it) },
            )
        }
    }

    // Top 对话同样受时间窗约束；非“全部累计”时按当前窗口消息聚合，标题来自聊天表。
    val windowTopChats = remember(filteredRecords, history, selectedRange) {
        if (selectedRange == UsageTimeRange.ALL) {
            history?.topChats.orEmpty()
        } else {
            aggregateWindowTopChats(
                records = filteredRecords.map { it.forRanking() },
                chatTitles = history?.titles.orEmpty(),
            )
        }
    }

    // 多维消耗占比横向百分比条数据
    val shareItems = remember(shareDimension, modelRows, windowTopChats, displayCurrency, usdToCnyRate) {
        when (shareDimension) {
            UsageShareDimension.MODEL -> {
                val active = modelRows.filter { it.totalTokens > 0L }.sortedByDescending { it.totalTokens }.take(10)
                val sum = active.sumOf { it.totalTokens.toDouble() }.coerceAtLeast(1.0).toFloat()
                active.mapIndexed { idx, row ->
                    UsageShareBarItem(
                        id = "m_${row.providerModel}",
                        label = row.modelName,
                        subtitle = if (row.costKnown) {
                            "${row.provider} · ${formatCurrencyAmount(toDisplayAmount(row.costCny), displayCurrency)}"
                        } else row.provider,
                        valueText = formatCompactTokenCount(row.totalTokens),
                        tokens = row.totalTokens,
                        fraction = (row.totalTokens / sum).coerceIn(0f, 1f),
                        tone = SHARE_TONE_PALETTE[idx % SHARE_TONE_PALETTE.size],
                        monoLabel = true,
                    )
                }
            }
            UsageShareDimension.PROVIDER -> {
                val grouped = modelRows
                    .groupBy { it.provider }
                    .map { (provider, list) ->
                        val tokens = list.fold(0L) { sum, row -> saturatedProviderUsageLongSum(sum, row.totalTokens) }
                        Triple(provider, tokens, list.sumOf { it.costCny }.takeIf { list.any { row -> row.costKnown } })
                    }
                    .filter { it.second > 0L }
                    .sortedByDescending { it.second }
                val sum = grouped.sumOf { it.second.toDouble() }.coerceAtLeast(1.0).toFloat()
                grouped.mapIndexed { idx, (provider, tok, cost) ->
                    UsageShareBarItem(
                        id = "p_$provider",
                        label = provider,
                        subtitle = cost?.let { formatCurrencyAmount(toDisplayAmount(it), displayCurrency) },
                        valueText = formatCompactTokenCount(tok),
                        tokens = tok,
                        fraction = (tok / sum).coerceIn(0f, 1f),
                        tone = SHARE_TONE_PALETTE[idx % SHARE_TONE_PALETTE.size],
                    )
                }
            }
            UsageShareDimension.CHAT -> {
                val active = windowTopChats.take(6)
                val sum = active.sumOf { it.inputTokens.toDouble() + it.outputTokens }.coerceAtLeast(1.0).toFloat()
                active.mapIndexed { idx, row ->
                    val tot = saturatedProviderUsageLongSum(row.inputTokens, row.outputTokens)
                    UsageShareBarItem(
                        id = "c_${row.chatId}",
                        label = row.title.ifBlank { row.chatId.take(8) },
                        subtitle = "入 ${formatCompactTokenCount(row.inputTokens)} · 出 ${formatCompactTokenCount(row.outputTokens)}",
                        valueText = formatCompactTokenCount(tot),
                        tokens = tot,
                        fraction = (tot / sum).coerceIn(0f, 1f),
                        tone = SHARE_TONE_PALETTE[idx % SHARE_TONE_PALETTE.size],
                    )
                }
            }
        }
    }

    var section by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var showHeaderMenu by remember { mutableStateOf(false) }
    // Search only changes the detail list. All totals and chart denominators stay in range.
    val matches = remember(sortedModels, query) {
        val term = query.trim()
        sortedModels.filter {
            it.provider.contains(term, ignoreCase = true) || it.modelName.contains(term, ignoreCase = true)
        }
    }
    val listState = rememberLazyListState()
    val maxModelTokens = sortedModels.maxOfOrNull { it.totalTokens }?.coerceAtLeast(1L) ?: 1L

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_usage_cost),
        onBack = onBackPressed,
        snackbarHostState = snackbarHostState,
        headerActionWidth = 128.dp,
        headerAction = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                KiyoriTopBarActionPill(
                    label = "${displayCurrency.symbol} ${displayCurrency.code}",
                    tone = KiyoriSemanticTone.BLUE,
                    onClick = {
                        displayCurrency = if (displayCurrency == PricingCurrency.CNY) PricingCurrency.USD else PricingCurrency.CNY
                    },
                )
                Box {
                    KiyoriTopBarIconButton(onClick = { showHeaderMenu = true }) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = stringResource(R.string.more),
                        )
                    }
                    KiyoriPopupMenu(
                        expanded = showHeaderMenu,
                        onDismissRequest = { showHeaderMenu = false },
                    ) {
                        KiyoriMenuItem(
                            text = {
                                Column {
                                    Text(stringResource(id = R.string.settings_exchange_rate_title))
                                    Text(
                                        text = "1 USD ≈ ${String.format(Locale.US, "%.2f", usdToCnyRate)} CNY",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = settingsColors.secondaryText,
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.CurrencyExchange,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                showHeaderMenu = false
                                showExchangeRateDialog = true
                            },
                        )
                        val canResetAll = selectedRange == UsageTimeRange.ALL
                        KiyoriMenuItem(
                            text = {
                                Text(
                                    text = stringResource(id = R.string.settings_reset_all_counts),
                                    color = if (canResetAll) MaterialTheme.colorScheme.error else settingsColors.secondaryText,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.RestartAlt,
                                    contentDescription = null,
                                    tint = if (canResetAll) MaterialTheme.colorScheme.error else settingsColors.secondaryText,
                                )
                            },
                            enabled = canResetAll,
                            onClick = {
                                showHeaderMenu = false
                                showResetDialog = true
                            },
                        )
                    }
                }
            }
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "usage_sections") {
                    AssistantSections(
                        titles = listOf(
                            stringResource(R.string.assistant_ws_overview),
                            stringResource(R.string.assistant_ws_breakdown),
                            stringResource(R.string.assistant_ws_models),
                        ),
                        selected = section,
                    ) { section = it }
                }
                item(key = "time_range") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UsageTimeRange.entries.forEach { range ->
                            val isSelected = selectedRange == range
                            com.kiyori.ui.components.KiyoriCapsuleChip(
                                label = stringResource(range.label),
                                selected = isSelected,
                                onClick = { selectedRange = range },
                            )
                        }
                    }
                }

                if (hasCoverageGaps && (selectedRange != UsageTimeRange.ALL || section == 0)) {
                    item(key = "usage_coverage") {
                        Text(
                            text = if (selectedRange == UsageTimeRange.ALL) {
                                "近 30 天趋势含统计不完整的消息。旧消息仅估算用量，请求数只计已记录的次数。"
                            } else {
                                "部分记录缺少统计。旧消息仅估算用量，请求数只计已记录的次数。命中率只统计已报告缓存指标的输入。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = settingsColors.secondaryText,
                        )
                    }
                }
                if (section == 0) item(key = "hero_dashboard") {
                    UsageHeroDashboardCard(
                        scopeLabel = stringResource(selectedRange.label),
                        scopeHint = stringResource(if (selectedRange == UsageTimeRange.ALL) R.string.assistant_ws_ledger else R.string.assistant_ws_records),
                        totalCostText = if (modelRows.isNotEmpty() && modelRows.none { it.costKnown }) {
                            stringResource(R.string.chat_stats_unavailable)
                        } else formatCurrencyAmount(toDisplayAmount(totalCostCny), displayCurrency),
                        cacheSavingsText = totalCacheSavingsCny.takeIf { it > 0.004 }?.let {
                            formatCurrencyAmount(toDisplayAmount(it), displayCurrency)
                        },
                        totalTokens = totalTokens,
                        totalInputTokens = totalInputTokens,
                        totalOutputTokens = totalOutputTokens,
                        totalCachedInputTokens = totalCachedInputTokens,
                        totalRequests = totalRequests,
                        windowUsage = windowUsage,
                        activeChats = activeChatCount,
                        totalMessages = activeMessageCount,
                        exchangeRateText = "1 USD ≈ ${String.format(Locale.US, "%.2f", usdToCnyRate)} CNY",
                        onClickExchangeRate = { showExchangeRateDialog = true },
                    )
                }

                // 3. 每日趋势交互柱状图
                if (section == 0) item(key = "daily_trend") {
                    UsageDailyTrendChartCard(
                        points = dailyPoints,
                        metric = trendMetric,
                        onMetricChange = { trendMetric = it },
                        formatCost = { amt -> formatCurrencyAmount(amt, displayCurrency) },
                    )
                }

                // 4. 多维消耗占比横向百分比条（按模型 / 按服务商 / 最耗对话）
                if (section == 1) item(key = "share_breakdown") {
                    UsageShareBreakdownCard(
                        dimension = shareDimension,
                        onDimensionChange = { shareDimension = it },
                        items = shareItems,
                    )
                }

                if (section == 2) {
                    item(key = "model_list_header") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistantHeading(
                                stringResource(R.string.settings_model_details),
                                stringResource(R.string.settings_click_to_edit_pricing),
                            )
                            AssistantSearch(query, stringResource(R.string.assistant_ws_cost_query)) {
                                query = it
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ModelSortKey.entries.forEach { key ->
                                        val isSelected = modelSortKey == key
                                        com.kiyori.ui.components.KiyoriCapsuleChip(
                                            label = stringResource(key.label),
                                            selected = isSelected,
                                            onClick = { modelSortKey = key },
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.assistant_ws_matches, matches.size, sortedModels.size),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = settingsColors.secondaryText,
                                )
                            }
                        }
                    }
                    if (sortedModels.isEmpty()) {
                        item(key = "empty_models") {
                            KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Analytics,
                                        contentDescription = null,
                                        modifier = Modifier.size(40.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = stringResource(id = R.string.settings_no_token_records),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else if (matches.isEmpty()) {
                        item { AssistantNoMatches { query = "" } }
                    } else {
                        items(matches, key = { "model:" + it.providerModel }) { row ->
                            TokenUsageModelCard(
                                row = row,
                                shareOfMax = (row.totalTokens.toFloat() / maxModelTokens.toFloat()).coerceIn(0.02f, 1f),
                                displayCurrency = displayCurrency,
                                toDisplayAmount = ::toDisplayAmount,
                                canReset = selectedRange == UsageTimeRange.ALL,
                                onClick = {
                                    selectedModel = row.providerModel
                                    showPricingDialog = true
                                },
                                onResetClick = {
                                    resetModel = row.providerModel
                                    showResetModelDialog = true
                                },
                            )
                        }
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
            KiyoriLazyListScrollHandle(
                listState = listState,
                modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
            )
        }
    }

    // 汇率快捷设置弹窗
    if (showExchangeRateDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showExchangeRateDialog = false },
            title = { Text(stringResource(id = R.string.settings_exchange_rate_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(id = R.string.settings_exchange_rate_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    KiyoriOutlinedTextField(
                        value = usdToCnyRateInput,
                        onValueChange = { usdToCnyRateInput = it },
                        label = { Text(stringResource(id = R.string.settings_usd_to_cny_rate_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                }
            },
            confirmButton = {
                val parsed = usdToCnyRateInput.toDoubleOrNull()
                TextButton(
                    enabled = parsed != null && parsed > 0.0,
                    onClick = {
                        if (parsed != null && parsed > 0.0) {
                            usdToCnyRate = parsed
                            scope.launch { apiPreferences.setUsdToCnyExchangeRate(parsed) }
                            showExchangeRateDialog = false
                        }
                    },
                ) {
                    Text(stringResource(id = R.string.settings_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExchangeRateDialog = false }) {
                    Text(stringResource(id = R.string.settings_cancel))
                }
            },
        )
    }

    // 模型定价编辑弹窗
    if (showPricingDialog && selectedModel.isNotEmpty()) {
        val defaults = DefaultModelPricingCollect.getDefaultPricing(selectedModel)
        val currentPricing = modelPricing[selectedModel] ?: Triple(
            defaults.inputPricePerMillion,
            defaults.outputPricePerMillion,
            defaults.cachedInputPricePerMillion
        )
        val currentBillingMode = modelBillingMode[selectedModel] ?: defaults.billingMode
        val currentPricePerRequest = modelPricePerRequest[selectedModel] ?: defaults.pricePerRequest
        val currency = modelCurrencies[selectedModel] ?: defaults.currency
        val editCurrency = PricingCurrency.CNY
        val currentPricingCny = Triple(
            convertToCny(currentPricing.first, currency, usdToCnyRate),
            convertToCny(currentPricing.second, currency, usdToCnyRate),
            convertToCny(currentPricing.third, currency, usdToCnyRate)
        )
        val currentPricePerRequestCny = convertToCny(currentPricePerRequest, currency, usdToCnyRate)

        var billingMode by remember(selectedModel) { mutableStateOf(currentBillingMode) }
        var inputPrice by remember(selectedModel) { mutableStateOf(formatEditablePrice(currentPricingCny.first)) }
        var outputPrice by remember(selectedModel) { mutableStateOf(formatEditablePrice(currentPricingCny.second)) }
        var cachedInputPrice by remember(selectedModel) { mutableStateOf(formatEditablePrice(currentPricingCny.third)) }
        var pricePerRequest by remember(selectedModel) { mutableStateOf(formatEditablePrice(currentPricePerRequestCny)) }
        val inputPriceValue = parseUsagePriceInput(inputPrice)
        val outputPriceValue = parseUsagePriceInput(outputPrice)
        val cachedInputPriceValue = parseUsagePriceInput(cachedInputPrice)
        val pricePerRequestValue = parseUsagePriceInput(pricePerRequest)
        val pricingInputIsValid = when (billingMode) {
            BillingMode.TOKEN -> inputPriceValue != null &&
                outputPriceValue != null &&
                cachedInputPriceValue != null
            BillingMode.COUNT -> pricePerRequestValue != null
        }

        KiyoriAlertDialog(
            onDismissRequest = { showPricingDialog = false },
            title = { Text(text = stringResource(id = R.string.settings_edit_model_pricing, selectedModel)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(id = R.string.settings_pricing_currency_hint, editCurrency.code),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = stringResource(id = R.string.settings_billing_mode_token),
                            selected = billingMode == BillingMode.TOKEN,
                            onClick = { billingMode = BillingMode.TOKEN },
                            modifier = Modifier.weight(1f),
                        )
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = stringResource(id = R.string.settings_billing_mode_count),
                            selected = billingMode == BillingMode.COUNT,
                            onClick = { billingMode = BillingMode.COUNT },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HorizontalDivider(thickness = 0.6.dp, color = settingsColors.divider)
                    if (billingMode == BillingMode.TOKEN) {
                        KiyoriOutlinedTextField(
                            value = inputPrice,
                            onValueChange = { inputPrice = it },
                            label = { Text("${stringResource(id = R.string.settings_input_price_per_million)} (${editCurrency.code})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            isError = inputPriceValue == null,
                            supportingText = if (inputPriceValue == null) {
                                { Text(stringResource(id = R.string.settings_price_invalid)) }
                            } else null,
                            modifier = Modifier.fillMaxWidth(),
                            colors = kiyoriSettingsOutlinedTextFieldColors(),
                        )
                        KiyoriOutlinedTextField(
                            value = cachedInputPrice,
                            onValueChange = { cachedInputPrice = it },
                            label = { Text("${stringResource(id = R.string.settings_cached_input_price_per_million)} (${editCurrency.code})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            isError = cachedInputPriceValue == null,
                            supportingText = if (cachedInputPriceValue == null) {
                                { Text(stringResource(id = R.string.settings_price_invalid)) }
                            } else null,
                            modifier = Modifier.fillMaxWidth(),
                            colors = kiyoriSettingsOutlinedTextFieldColors(),
                        )
                        KiyoriOutlinedTextField(
                            value = outputPrice,
                            onValueChange = { outputPrice = it },
                            label = { Text("${stringResource(id = R.string.settings_output_price_per_million)} (${editCurrency.code})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            isError = outputPriceValue == null,
                            supportingText = if (outputPriceValue == null) {
                                { Text(stringResource(id = R.string.settings_price_invalid)) }
                            } else null,
                            modifier = Modifier.fillMaxWidth(),
                            colors = kiyoriSettingsOutlinedTextFieldColors(),
                        )
                    } else {
                        KiyoriOutlinedTextField(
                            value = pricePerRequest,
                            onValueChange = { pricePerRequest = it },
                            label = { Text(stringResource(id = R.string.settings_price_per_request_with_currency, editCurrency.code)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            isError = pricePerRequestValue == null,
                            supportingText = if (pricePerRequestValue == null) {
                                { Text(stringResource(id = R.string.settings_price_invalid)) }
                            } else null,
                            modifier = Modifier.fillMaxWidth(),
                            colors = kiyoriSettingsOutlinedTextFieldColors(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pricingInputIsValid,
                    onClick = {
                        scope.launch {
                            modelBillingMode[selectedModel] = billingMode
                            apiPreferences.setBillingModeForProviderModel(selectedModel, billingMode)
                            if (billingMode == BillingMode.TOKEN) {
                                val inCny = inputPriceValue
                                val outCny = outputPriceValue
                                val cacheCny = cachedInputPriceValue
                                if (inCny != null && outCny != null && cacheCny != null) {
                                    val inVal = convertCnyToPricingCurrency(inCny, currency, usdToCnyRate)
                                    val outVal = convertCnyToPricingCurrency(outCny, currency, usdToCnyRate)
                                    val cacheVal = convertCnyToPricingCurrency(cacheCny, currency, usdToCnyRate)
                                    explicitTokenPricing[selectedModel] = true
                                    modelPricing[selectedModel] = Triple(inVal, outVal, cacheVal)
                                    apiPreferences.setModelInputPrice(selectedModel, inVal)
                                    apiPreferences.setModelOutputPrice(selectedModel, outVal)
                                    apiPreferences.setModelCachedInputPrice(selectedModel, cacheVal)
                                }
                            } else {
                                val reqCny = pricePerRequestValue
                                if (reqCny != null) {
                                    val reqVal = convertCnyToPricingCurrency(reqCny, currency, usdToCnyRate)
                                    explicitCountPricing[selectedModel] = true
                                    modelPricePerRequest[selectedModel] = reqVal
                                    apiPreferences.setPricePerRequestForProviderModel(selectedModel, reqVal)
                                }
                            }
                        }
                        showPricingDialog = false
                    },
                ) {
                    Text(stringResource(id = R.string.settings_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPricingDialog = false }) {
                    Text(stringResource(id = R.string.settings_cancel))
                }
            },
        )
    }

    if (showResetModelDialog && resetModel.isNotEmpty()) {
        KiyoriAlertDialog(
            onDismissRequest = { showResetModelDialog = false },
            title = { Text(text = stringResource(id = R.string.settings_reset_model_confirmation)) },
            text = { Text(text = stringResource(id = R.string.settings_reset_model_warning, resetModel)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            apiPreferences.resetProviderModelTokenCounts(resetModel)
                            providerModelRequestCounts.remove(resetModel)
                        }
                        showResetModelDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(id = R.string.settings_reset))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetModelDialog = false }) {
                    Text(stringResource(id = R.string.settings_cancel))
                }
            },
        )
    }

    if (showResetDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(text = stringResource(id = R.string.settings_reset_confirmation)) },
            text = { Text(text = stringResource(id = R.string.settings_reset_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            apiPreferences.resetAllProviderModelTokenCounts()
                            providerModelRequestCounts.clear()
                        }
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(id = R.string.settings_reset))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(id = R.string.settings_cancel))
                }
            },
        )
    }
}

@Composable
private fun TokenUsageModelCard(
    row: ModelUsageRowData,
    shareOfMax: Float,
    displayCurrency: PricingCurrency,
    toDisplayAmount: (Double) -> Double,
    canReset: Boolean,
    onClick: () -> Unit,
    onResetClick: () -> Unit,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    val green = KiyoriSemanticTone.GREEN.resolveColors()
    val unavailable = stringResource(R.string.chat_stats_unavailable)

    val mistColors = kiyoriMistBackdropColors()
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().kiyoriGlassCardEdge(cornerRadius = 20.dp, colors = mistColors),
        shape = KiyoriUiShapes.groupCard,
        color = mistColors.cardFill,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = row.modelName,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = KiyoriUiShapes.extraSmall,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = row.provider,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        Surface(
                            shape = KiyoriUiShapes.extraSmall,
                            color = if (row.billingMode == BillingMode.TOKEN) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            },
                        ) {
                            Text(
                                text = if (row.billingMode == BillingMode.TOKEN) {
                                    stringResource(id = R.string.settings_billing_mode_token)
                                } else {
                                    stringResource(id = R.string.settings_billing_mode_count)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        row.cacheHitRate?.let { hit ->
                            Surface(
                                shape = KiyoriUiShapes.extraSmall,
                                color = green.container,
                            ) {
                                Text(
                                    text = "缓存 ${String.format(Locale.US, "%.0f%%", hit * 100.0)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = green.icon,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (row.costKnown) formatCurrencyAmount(toDisplayAmount(row.costCny), displayCurrency) else unavailable,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = when {
                            row.estimated && row.requestCount == 0 -> "本地估算 · 次数未知"
                            row.estimated -> "含估算 · 已知 ${row.requestCount} 次"
                            row.incomplete -> "${row.requestCount} 次 · 用量不全"
                            else -> "${row.requestCount} 次请求"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 相对最大模型的消耗微条
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(shareOfMax)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.78f))
                )
            }

            // 紧凑三列数据 + 编辑/重置图标
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ModelMetricMini(
                    label = stringResource(id = R.string.settings_input_tokens),
                    value = if (row.tokensKnown) formatCompactTokenCount(row.inputTokens) else unavailable,
                    sub = if (row.billingMode == BillingMode.TOKEN) {
                        formatPricePerMillion(toDisplayAmount(row.inputPriceCny), displayCurrency)
                    } else null,
                    modifier = Modifier.weight(1f),
                )
                ModelMetricMini(
                    label = stringResource(id = R.string.settings_output_tokens),
                    value = if (row.tokensKnown) formatCompactTokenCount(row.outputTokens) else unavailable,
                    sub = if (row.billingMode == BillingMode.TOKEN) {
                        formatPricePerMillion(toDisplayAmount(row.outputPriceCny), displayCurrency)
                    } else {
                        "${displayCurrency.symbol}${String.format(Locale.US, "%.3f", toDisplayAmount(row.pricePerRequestCny))}/次"
                    },
                    modifier = Modifier.weight(1f),
                )
                ModelMetricMini(
                    label = "总计",
                    value = if (row.tokensKnown) formatCompactTokenCount(row.totalTokens) else unavailable,
                    sub = if (row.cachedInputTokens > 0L) "缓存 ${formatCompactTokenCount(row.cachedInputTokens)}" else null,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (canReset) {
                        IconButton(onClick = onResetClick, modifier = Modifier.size(44.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.RestartAlt,
                                contentDescription = stringResource(id = R.string.settings_reset_model_counts),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(id = R.string.settings_edit_pricing),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelMetricMini(
    label: String,
    value: String,
    sub: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        if (!sub.isNullOrBlank()) {
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class Quadruple<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

/** 窗口明细与日期趋势使用同一价格口径。缓存写入已经包含在输入中，按普通输入估价。 */
internal fun UsageAmounts.tokenCostAndSavings(pricing: Triple<Double, Double, Double>): Pair<Double, Double> {
    val totalInput = input ?: 0L
    val read = (cached ?: 0L).coerceIn(0L, totalInput)
    val cost = ((totalInput - read) / 1_000_000.0 * pricing.first) +
        ((output ?: 0L) / 1_000_000.0 * pricing.second) +
        (read / 1_000_000.0 * pricing.third)
    val savings = read / 1_000_000.0 * (pricing.first - pricing.third).coerceAtLeast(0.0)
    return cost to savings
}

private fun formatProviderModelKey(provider: String, modelName: String): String {
    val p = provider.trim()
    val m = modelName.trim()
    return when {
        p.isNotEmpty() && m.isNotEmpty() -> "$p:$m"
        m.isNotEmpty() -> m
        p.isNotEmpty() -> p
        else -> "UNKNOWN"
    }
}

private fun convertToCny(amount: Double, currency: PricingCurrency, usdToCnyRate: Double): Double = when (currency) {
    PricingCurrency.CNY -> amount
    PricingCurrency.USD -> amount * usdToCnyRate
}

private fun convertCnyToPricingCurrency(amount: Double, currency: PricingCurrency, usdToCnyRate: Double): Double = when (currency) {
    PricingCurrency.CNY -> amount
    PricingCurrency.USD -> if (usdToCnyRate > 0.0) amount / usdToCnyRate else amount
}

private fun formatCurrencyAmount(amount: Double, currency: PricingCurrency): String =
    "${currency.symbol}${String.format(Locale.US, "%.2f", amount)}"

private fun formatPricePerMillion(price: Double, currency: PricingCurrency): String =
    "${currency.symbol}${String.format(Locale.US, "%.2f", price)}/1M"

private fun formatEditablePrice(price: Double): String =
    String.format(Locale.US, "%.6f", price).trimEnd('0').trimEnd('.')

/** 允许显式 0 定价，但拒绝负数、NaN、Infinity 与不可解析文本。 */
internal fun parseUsagePriceInput(raw: String): Double? =
    raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }

/** 非“全部累计”时间窗的 Top 对话聚合，避免沿用全量账本的排行。 */
internal fun aggregateWindowTopChats(
    records: List<AiMessageUsageRecord>,
    chatTitles: Map<String, String>,
    fallbackTitles: Map<String, String> = emptyMap(),
    limit: Int = 8,
): List<TopChatTokenUsageRow> =
    records
        .groupBy { it.chatId }
        .map { (chatId, rows) ->
            TopChatTokenUsageRow(
                chatId = chatId,
                title = chatTitles[chatId] ?: fallbackTitles[chatId].orEmpty(),
                inputTokens = rows.fold(0L) { sum, row -> saturatedProviderUsageLongSum(sum, row.inputTokens) },
                outputTokens = rows.fold(0L) { sum, row -> saturatedProviderUsageLongSum(sum, row.outputTokens) },
                cachedReadTokens = rows.fold(0L) { sum, row -> saturatedProviderUsageLongSum(sum, row.cachedInputTokens) },
                requestCount = rows.fold(0) { sum, row -> saturatedProviderUsageIntSum(sum, row.requestCount) },
                updatedAt = rows.maxOf { it.timestamp },
            )
        }
        .filter { it.inputTokens > 0L || it.outputTokens > 0L }
        .sortedByDescending { saturatedProviderUsageLongSum(it.inputTokens, it.outputTokens) }
        .take(limit)
