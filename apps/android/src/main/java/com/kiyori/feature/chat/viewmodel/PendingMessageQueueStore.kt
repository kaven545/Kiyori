package com.kiyori.feature.chat.viewmodel

import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus
import com.kiyori.feature.chat.components.style.input.common.PendingQueueMessageItem
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class PendingMessageQueueState(
    val messages: List<PendingQueueMessageItem> = emptyList(),
    val isExpanded: Boolean = true,
    val wasBlocked: Boolean = false,
    val suppressNextAutoDequeue: Boolean = false,
    val autoDequeueEligible: Boolean = false,
)

/**
 * 按 chatId 持有待发送队列（CHAT-05 / 06 / 07 / 08）：
 * - 队列项冻结完整输入（正文、附件列表与回复目标）；
 * - 支持原位编辑、状态标记（QUEUED / SUBMITTING / REJECTED / UNCONFIRMED）；
 * - 去抖等待期间保留自动出队资格，真正领取时由 [claimHeadForAutoDequeue] 原子核对并移出。
 */
internal class PendingMessageQueueStore {
    private val lock = Any()
    private val nextMessageId = AtomicLong(1L)
    private val _states = MutableStateFlow<Map<String, PendingMessageQueueState>>(emptyMap())

    val states: StateFlow<Map<String, PendingMessageQueueState>> = _states.asStateFlow()

    fun enqueue(
        chatId: String,
        text: String,
        isQueueBlocked: Boolean,
        attachments: List<AttachmentInfo> = emptyList(),
        replyToMessage: ChatMessage? = null,
        selectionStamp: com.kiyori.capability.engines.SelectionStamp? = null,
    ): PendingQueueMessageItem {
        synchronized(lock) {
            val manualOnly = selectionStamp != null &&
                selectionStamp.engineId != com.kiyori.capability.engines.EngineId.KIYORI
            val item = PendingQueueMessageItem(
                id = nextMessageId.getAndIncrement(),
                text = text,
                attachments = attachments.toList(),
                replyToMessage = replyToMessage,
                status = PendingQueueItemStatus.QUEUED,
                statusMessage = null,
                selectionStamp = selectionStamp,
                requiresManualConfirm = manualOnly,
            )
            updateState(chatId) { state ->
                state.copy(
                    messages = state.messages + item,
                    isExpanded = true,
                    wasBlocked = isQueueBlocked,
                    autoDequeueEligible = if (isQueueBlocked) false else state.autoDequeueEligible,
                )
            }
            return item
        }
    }

    fun remove(chatId: String, messageId: Long): PendingQueueMessageItem? =
        synchronized(lock) {
            val state = _states.value[chatId] ?: return@synchronized null
            val messageIndex = state.messages.indexOfFirst { item -> item.id == messageId }
            if (messageIndex < 0) return@synchronized null

            val message = state.messages[messageIndex]
            updateState(chatId) {
                it.copy(messages = it.messages.filterNot { item -> item.id == messageId })
            }
            message
        }

    fun updateText(chatId: String, messageId: Long, newText: String): Boolean =
        synchronized(lock) {
            val state = _states.value[chatId] ?: return@synchronized false
            if (state.messages.none { it.id == messageId }) return@synchronized false
            updateState(chatId) { current ->
                current.copy(
                    messages = current.messages.map { item ->
                        if (item.id == messageId) {
                            item.copy(
                                text = newText,
                                status = if (item.status == PendingQueueItemStatus.REJECTED) {
                                    PendingQueueItemStatus.QUEUED
                                } else {
                                    item.status
                                },
                                statusMessage = if (item.status == PendingQueueItemStatus.REJECTED) null else item.statusMessage,
                            )
                        } else item
                    }
                )
            }
            true
        }

    fun restore(
        chatId: String,
        message: PendingQueueMessageItem,
        status: PendingQueueItemStatus = PendingQueueItemStatus.QUEUED,
        statusMessage: String? = null,
    ) {
        synchronized(lock) {
            // 删除聊天会撤销整个队列；旧提交的取消回调不能重新创建它。
            if (chatId !in _states.value) return
            val normalized = message.copy(status = status, statusMessage = statusMessage)
            updateState(chatId) { state ->
                val filtered = state.messages.filterNot { item -> item.id == normalized.id }
                state.copy(messages = (filtered + normalized).sortedBy { it.id })
            }
        }
    }

    fun setExpanded(chatId: String, expanded: Boolean) {
        synchronized(lock) {
            updateState(chatId) { state -> state.copy(isExpanded = expanded) }
        }
    }

    fun suppressNextAutoDequeue(chatId: String) {
        synchronized(lock) {
            updateState(chatId) { state ->
                state.copy(suppressNextAutoDequeue = true, autoDequeueEligible = false)
            }
        }
    }

    /**
     * CHAT-07：同步阻塞状态并保持自动出队资格（不提前消费边沿信号），
     * 确保 250ms 去抖等待期间切页、删首项或编辑不会导致后续队列项永久停滞。
     */
    fun syncAutoDequeueEligibility(chatId: String, isQueueBlocked: Boolean): Boolean =
        synchronized(lock) {
            val state = _states.value[chatId] ?: return@synchronized false
            val hasQueuedItem = state.messages.any { it.status == PendingQueueItemStatus.QUEUED }
            if (isQueueBlocked) {
                updateState(chatId) {
                    it.copy(wasBlocked = true, autoDequeueEligible = false)
                }
                return@synchronized false
            }
            val becameUnblocked = state.wasBlocked
            val eligible = when {
                !hasQueuedItem -> false
                becameUnblocked && state.suppressNextAutoDequeue -> false
                becameUnblocked -> true
                else -> state.autoDequeueEligible && !state.suppressNextAutoDequeue
            }
            updateState(chatId) {
                it.copy(
                    wasBlocked = false,
                    suppressNextAutoDequeue = false,
                    autoDequeueEligible = eligible,
                )
            }
            eligible
        }

    /**
     * CHAT-07：去抖结束后原子核对条件并领取队头 `QUEUED` 项，同时清除本次自动出队资格，
     * 防止因插件拒绝或 Busy 形成自动重试死循环。
     */
    fun claimHeadForAutoDequeue(chatId: String, isQueueBlocked: Boolean): PendingQueueMessageItem? =
        synchronized(lock) {
            if (isQueueBlocked) return@synchronized null
            val state = _states.value[chatId] ?: return@synchronized null
            if (!state.autoDequeueEligible || state.suppressNextAutoDequeue) return@synchronized null
            val head = state.messages.firstOrNull { it.status == PendingQueueItemStatus.QUEUED }
                ?: run {
                    updateState(chatId) { it.copy(autoDequeueEligible = false) }
                    return@synchronized null
                }
            if (head.requiresManualConfirm) {
                updateState(chatId) { it.copy(autoDequeueEligible = false) }
                return@synchronized null
            }
            updateState(chatId) { current ->
                current.copy(
                    messages = current.messages.filterNot { it.id == head.id },
                    autoDequeueEligible = false,
                )
            }
            head
        }

    /** 保留既有单元测试入口的兼容语义。 */
    fun consumeAutoDequeueSignal(chatId: String, isQueueBlocked: Boolean): Boolean =
        synchronized(lock) {
            val state = _states.value[chatId] ?: return@synchronized false
            val shouldAutoDequeue =
                state.wasBlocked &&
                    !isQueueBlocked &&
                    !state.suppressNextAutoDequeue &&
                    state.messages.any { it.status == PendingQueueItemStatus.QUEUED }
            updateState(chatId) {
                it.copy(
                    wasBlocked = isQueueBlocked,
                    suppressNextAutoDequeue =
                        if (isQueueBlocked) it.suppressNextAutoDequeue else false,
                    autoDequeueEligible = false,
                )
            }
            shouldAutoDequeue
        }

    fun removeChat(chatId: String) {
        synchronized(lock) {
            if (chatId in _states.value) {
                _states.value = _states.value - chatId
            }
        }
    }

    private fun updateState(
        chatId: String,
        transform: (PendingMessageQueueState) -> PendingMessageQueueState
    ) {
        val updatedStates = _states.value.toMutableMap()
        updatedStates[chatId] = transform(updatedStates[chatId] ?: PendingMessageQueueState())
        _states.value = updatedStates
    }
}
