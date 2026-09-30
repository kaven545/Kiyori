package com.ai.assistance.operit.core.player

internal data class PlayerOnlineSubtitle(val title: String, val language: String, val loadSrt: suspend () -> String)
