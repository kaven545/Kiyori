package com.kiyori.platform.services.core

import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.GenerationSpeed
import com.ai.assistance.operit.data.model.ProviderUsageAggregate
import com.ai.assistance.operit.data.model.toProviderUsageAggregate
import com.kiyori.platform.util.AppLogger
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** 委托类，负责管理token统计相关功能 */
class TokenStatisticsDelegate(
    private val coroutineScope: CoroutineScope,
    private val getEnhancedAiService: () -> EnhancedAIService?
) {
    companion object {
        private const val TAG = "TokenStatisticsDelegate"
    }

    // --- UI State Flows ---
    private val _cumulativeInputTokens = MutableStateFlow(0L)
    val cumulativeInputTokensFlow: StateFlow<Long> = _cumulativeInputTokens.asStateFlow()

    private val _cumulativeOutputTokens = MutableStateFlow(0L)
    val cumulativeOutputTokensFlow: StateFlow<Long> = _cumulativeOutputTokens.asStateFlow()

    private val _currentWindowSize = MutableStateFlow(0L)
    val currentWindowSizeFlow: StateFlow<Long> = _currentWindowSize.asStateFlow()

    private val _perRequestTokenCount = MutableStateFlow<Pair<Int, Int>?>(null)
    val perRequestTokenCountFlow: StateFlow<Pair<Int, Int>?> = _perRequestTokenCount.asStateFlow()

    private val _cumulativeProviderUsage = MutableStateFlow(ProviderUsageAggregate())
    val cumulativeProviderUsageFlow: StateFlow<ProviderUsageAggregate> =
        _cumulativeProviderUsage.asStateFlow()

    private val _generationSpeed = MutableStateFlow<GenerationSpeed?>(null)
    val generationSpeedFlow: StateFlow<GenerationSpeed?> = _generationSpeed.asStateFlow()

    // --- Internal State ---
    private var lastCurrentWindowSize = 0L
    private var tokenCollectorJob: Job? = null

    private val tokenCollectorJobsByChatKey = ConcurrentHashMap<String, Job>()
    private val boundServicesByChatKey = ConcurrentHashMap<String, EnhancedAIService>()

    private val cumulativeInputTokensByChatKey = ConcurrentHashMap<String, Long>()
    private val cumulativeOutputTokensByChatKey = ConcurrentHashMap<String, Long>()
    private val lastWindowSizeByChatKey = ConcurrentHashMap<String, Long>()
    private val perRequestTokenCountByChatKey =
        ConcurrentHashMap<String, Pair<Int, Int>?>()
    private val cumulativeProviderUsageByChatKey =
        ConcurrentHashMap<String, ProviderUsageAggregate>()
    private val generationSpeedByChatKey = ConcurrentHashMap<String, GenerationSpeed>()

    @Volatile private var activeChatId: String? = null

    private fun chatKey(chatId: String?): String = chatId ?: "__DEFAULT_CHAT__"

    private fun isActiveKey(key: String): Boolean = key == chatKey(activeChatId)

    private fun refreshActiveFromCache() {
        val key = chatKey(activeChatId)
        val input = cumulativeInputTokensByChatKey[key] ?: 0L
        val output = cumulativeOutputTokensByChatKey[key] ?: 0L
        val window = lastWindowSizeByChatKey[key] ?: 0L
        val perRequest = perRequestTokenCountByChatKey[key]
        val providerUsage = cumulativeProviderUsageByChatKey[key] ?: ProviderUsageAggregate()

        _cumulativeInputTokens.value = input
        _cumulativeOutputTokens.value = output
        _currentWindowSize.value = window
        _perRequestTokenCount.value = perRequest
        _cumulativeProviderUsage.value = providerUsage
        _generationSpeed.value = generationSpeedByChatKey[key]
        lastCurrentWindowSize = window
    }

    @Synchronized
    private fun handlePerRequestCounts(
        key: String,
        counts: Pair<Int, Int>?,
        expectedService: EnhancedAIService? = null,
    ) {
        if (expectedService != null && boundServicesByChatKey[key] !== expectedService) return
        if (counts == null) {
            perRequestTokenCountByChatKey.remove(key)
        } else {
            perRequestTokenCountByChatKey[key] = counts
        }

        if (isActiveKey(key)) {
            _perRequestTokenCount.value = counts
        }
    }

    @Synchronized
    private fun handleRequestWindowEstimate(
        key: String,
        windowSize: Int?,
        expectedService: EnhancedAIService? = null,
    ) {
        if (expectedService != null && boundServicesByChatKey[key] !== expectedService) return
        if (windowSize == null) {
            return
        }
        val safeWindowSize = windowSize.toLong().coerceAtLeast(0L)

        lastWindowSizeByChatKey[key] = safeWindowSize

        if (isActiveKey(key)) {
            _currentWindowSize.value = safeWindowSize
            lastCurrentWindowSize = safeWindowSize
        }
    }

    fun setupCollectors() {
        tokenCollectorJob?.cancel() // Cancel previous collector if any
        val service = getEnhancedAiService() ?: return // Service not ready
        tokenCollectorJob = coroutineScope.launch(Dispatchers.IO) {
            launch {
                service.generationSpeedFlow.collect { speed -> setGenerationSpeed(null, speed) }
            }
            launch {
                service.perRequestTokenCounts.collect { counts ->
                    handlePerRequestCounts(
                        key = chatKey(null),
                        counts = counts
                    )
                }
            }
            launch {
                service.requestWindowEstimateFlow.collect { windowSize ->
                    handleRequestWindowEstimate(
                        key = chatKey(null),
                        windowSize = windowSize
                    )
                }
            }
        }
    }

    @Synchronized
    fun setActiveChatId(chatId: String?) {
        activeChatId = chatId
        refreshActiveFromCache()
    }

    @Synchronized
    fun bindChatService(chatId: String?, service: EnhancedAIService) {
        val key = chatKey(chatId)
        // 一个 UI 委托只绑定当前会话：切换会话时必须停止旧会话的 3 条常驻 Flow collector，
        // 否则每打开一个会话都会在其服务实例上永久保留订阅，累积泄漏。
        val staleKeys =
            (tokenCollectorJobsByChatKey.keys + boundServicesByChatKey.keys).filter { it != key }
        staleKeys.forEach { staleKey ->
            tokenCollectorJobsByChatKey.remove(staleKey)?.cancel()
            boundServicesByChatKey.remove(staleKey)
        }
        boundServicesByChatKey[key] = service

        tokenCollectorJobsByChatKey[key]?.cancel()
        tokenCollectorJobsByChatKey[key] =
            coroutineScope.launch(Dispatchers.IO) {
                launch {
                    service.generationSpeedFlow.collect { speed ->
                        setGenerationSpeed(chatId, speed, service)
                    }
                }
                launch {
                    service.perRequestTokenCounts.collect { counts ->
                        handlePerRequestCounts(
                            key = key,
                            counts = counts,
                            expectedService = service,
                        )
                    }
                }
                launch {
                    service.requestWindowEstimateFlow.collect { windowSize ->
                        handleRequestWindowEstimate(
                            key = key,
                            windowSize = windowSize,
                            expectedService = service,
                        )
                    }
                }
            }

        if (isActiveKey(key)) {
            refreshActiveFromCache()
        }
    }

    /** 解除一个会话的服务订阅；切换会话、删除/清空会话或服务释放时调用。 */
    @Synchronized
    fun unbindChatService(chatId: String?) {
        val key = chatKey(chatId)
        tokenCollectorJobsByChatKey.remove(key)?.cancel()
        boundServicesByChatKey.remove(key)
    }

    /** 只重置指定会话（默认当前会话）的 token 统计，绝不误清其他会话与全局计数器。 */
    @Synchronized
    fun resetTokenStatistics(chatId: String? = activeChatId) {
        val key = chatKey(chatId)
        cumulativeInputTokensByChatKey.remove(key)
        cumulativeOutputTokensByChatKey.remove(key)
        lastWindowSizeByChatKey.remove(key)
        perRequestTokenCountByChatKey.remove(key)
        cumulativeProviderUsageByChatKey.remove(key)
        generationSpeedByChatKey.remove(key)
        if (isActiveKey(key)) {
            _cumulativeInputTokens.value = 0L
            _cumulativeOutputTokens.value = 0L
            _currentWindowSize.value = 0L
            _perRequestTokenCount.value = null
            _cumulativeProviderUsage.value = ProviderUsageAggregate()
            _generationSpeed.value = null
            lastCurrentWindowSize = 0L
        }
        // 仅重置该会话绑定服务自身持有的模型计数，不能调用会遍历全局实例的重置入口。
        boundServicesByChatKey[key]?.resetOwnedTokenCounters()
        AppLogger.d(TAG, "token统计已重置: chatId=$chatId")
    }

    /** 更新累计的token统计信息 */
    @Synchronized
    fun updateCumulativeStatistics(chatId: String? = activeChatId, serviceOverride: EnhancedAIService? = null) {
        val key = chatKey(chatId)
        val service = serviceOverride ?: boundServicesByChatKey[key] ?: getEnhancedAiService()
        service?.let {
            try {
                // 从AI服务获取最新的token统计
                val currentInputTokens = it.getCurrentInputTokenCount().toLong().coerceAtLeast(0L)
                val currentOutputTokens = it.getCurrentOutputTokenCount().toLong().coerceAtLeast(0L)
                val currentProviderUsage = it.getCurrentProviderUsageAggregate()

                // 更新累计token数
                val newInput = (cumulativeInputTokensByChatKey[key] ?: 0L) + currentInputTokens
                val newOutput = (cumulativeOutputTokensByChatKey[key] ?: 0L) + currentOutputTokens
                cumulativeInputTokensByChatKey[key] = newInput
                cumulativeOutputTokensByChatKey[key] = newOutput
                val newProviderUsage =
                    (cumulativeProviderUsageByChatKey[key] ?: ProviderUsageAggregate()) +
                        currentProviderUsage
                cumulativeProviderUsageByChatKey[key] = newProviderUsage

                if (isActiveKey(key)) {
                    _cumulativeInputTokens.value = newInput
                    _cumulativeOutputTokens.value = newOutput
                    _cumulativeProviderUsage.value = newProviderUsage
                }

                AppLogger.d(
                        TAG,
                    "Cumulative token stats updated - " +
                            "Input: $newInput, Output: $newOutput, " +
                            "ProviderRequests: ${newProviderUsage.requestCount}, " +
                            "ProviderUsageCoverage: ${newProviderUsage.providerUsageRequestCount}"
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "获取累计token计数时出错: ${e.message}", e)
            }
        }
    }

    /** 后台续发没有前台选中事件。仅首次补入已落库基数，迟到快照不能冲掉本进程刚累计的用量。 */
    @Synchronized
    internal fun restoreBackgroundStatisticsIfAbsent(chat: ChatHistory) {
        val key = chatKey(chat.id)
        if (cumulativeInputTokensByChatKey.containsKey(key)) return
        setTokenCounts(
            chat.id, chat.inputTokens.toLong(), chat.outputTokens.toLong(),
            chat.currentWindowSize.toLong(), chat.toProviderUsageAggregate(),
        )
    }

    /** 设置累计token计数 */
    @Synchronized
    fun setTokenCounts(
        chatId: String?,
        inputTokens: Long,
        outputTokens: Long,
        windowSize: Long,
        providerUsage: ProviderUsageAggregate? = null,
    ) {
        val key = chatKey(chatId)
        val safeInputTokens = inputTokens.coerceAtLeast(0L)
        val safeOutputTokens = outputTokens.coerceAtLeast(0L)
        val safeWindowSize = windowSize.coerceAtLeast(0L)
        cumulativeInputTokensByChatKey[key] = safeInputTokens
        cumulativeOutputTokensByChatKey[key] = safeOutputTokens
        lastWindowSizeByChatKey[key] = safeWindowSize

        if (isActiveKey(key)) {
            _cumulativeInputTokens.value = safeInputTokens
            _cumulativeOutputTokens.value = safeOutputTokens
            _currentWindowSize.value = safeWindowSize
            lastCurrentWindowSize = safeWindowSize
        }
        providerUsage?.let { setProviderUsageAggregate(chatId, it) }
    }

    fun setTokenCounts(chatId: String?, inputTokens: Int, outputTokens: Int, windowSize: Int) {
        setTokenCounts(chatId, inputTokens.toLong(), outputTokens.toLong(), windowSize.toLong())
    }

    fun setTokenCounts(inputTokens: Long, outputTokens: Long, windowSize: Long) {
        setTokenCounts(activeChatId, inputTokens, outputTokens, windowSize)
    }

    @Synchronized
    fun setProviderUsageAggregate(
        chatId: String?,
        providerUsage: ProviderUsageAggregate,
    ) {
        val key = chatKey(chatId)
        cumulativeProviderUsageByChatKey[key] = providerUsage
        if (isActiveKey(key)) {
            _cumulativeProviderUsage.value = providerUsage
        }
    }

    @Synchronized
    internal fun setGenerationSpeed(chatId: String?, speed: GenerationSpeed?, expectedService: EnhancedAIService? = null) {
        val key = chatKey(chatId)
        // 校验与发布必须在同一临界区；取消旧 collector 本身不能阻止其迟到回调。
        if (expectedService != null && boundServicesByChatKey[key] !== expectedService) return
        if (speed == null) generationSpeedByChatKey.remove(key)
        else generationSpeedByChatKey[key] = speed
        if (isActiveKey(key)) _generationSpeed.value = speed
    }

    /** 获取当前累计token计数 */
    fun getCumulativeTokenCounts(chatId: String? = activeChatId): Pair<Long, Long> {
        val key = chatKey(chatId)
        return Pair(
            cumulativeInputTokensByChatKey[key] ?: 0L,
            cumulativeOutputTokensByChatKey[key] ?: 0L
        )
    }

    fun getCumulativeProviderUsage(
        chatId: String? = activeChatId,
    ): ProviderUsageAggregate {
        val key = chatKey(chatId)
        return cumulativeProviderUsageByChatKey[key] ?: ProviderUsageAggregate()
    }

    /** 获取最近一次的实际上下文窗口大小 */
    fun getLastCurrentWindowSize(chatId: String? = activeChatId): Long {
        val key = chatKey(chatId)
        return lastWindowSizeByChatKey[key] ?: 0L
    }
}
