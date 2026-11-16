package com.kiyori.integration.ai.navigation

import androidx.compose.runtime.compositionLocalOf

/** 请求由 Activity 的 pending owner 持有，聊天页仅在切换完成后按身份消费。 */
data class ChatOpenRequest(val requestId: Long, val chatId: String)

internal val LocalChatOpenRequest = compositionLocalOf<ChatOpenRequest?> { null }
internal val LocalConsumeChatOpenRequest = compositionLocalOf<(Long) -> Unit> { {} }
