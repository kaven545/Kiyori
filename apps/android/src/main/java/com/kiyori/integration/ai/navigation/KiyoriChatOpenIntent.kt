package com.kiyori.integration.ai.navigation

/** 通知发布方与 Activity 解码器共享契约，避免运行时依赖应用装配层。 */
object KiyoriChatOpenIntent {
    const val ACTION = "com.kiyori.action.OPEN_CHAT"
    const val EXTRA_CHAT_ID = "open_chat_id"
}
