package com.kiyori.integration.ai.navigation

/** 用户点击项目绑定路径中的本地 Android 目录后，仍由 Shell 持有文件管理器打开。 */
internal val LocalOpenProjectDirectory = androidx.compose.runtime.staticCompositionLocalOf<((String) -> Unit)?> { null }
