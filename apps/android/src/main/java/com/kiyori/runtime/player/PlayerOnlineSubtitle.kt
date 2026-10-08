package com.kiyori.runtime.player



internal data class PlayerOnlineSubtitle(val title: String, val language: String, val loadSrt: suspend () -> String)
