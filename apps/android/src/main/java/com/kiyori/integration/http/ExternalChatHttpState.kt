package com.kiyori.integration.http

data class ExternalChatHttpState(
    val isRunning: Boolean = false,
    val port: Int? = null,
    val allowLanAccess: Boolean = false,
    val lastError: String? = null
)
