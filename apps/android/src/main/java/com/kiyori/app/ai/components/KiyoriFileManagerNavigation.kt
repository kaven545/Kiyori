package com.kiyori.app.ai.components

import androidx.compose.runtime.staticCompositionLocalOf

/** AI 顶栏只提交导航意图，由当前 Shell 持有文件管理器会话。 */
val LocalKiyoriOpenFileManager = staticCompositionLocalOf<(() -> Unit)?> { null }

/** 浏览器工具箱请求来源保持的密码管理设置页。 */
val LocalKiyoriOpenBrowserPasswords = staticCompositionLocalOf<(() -> Unit)?> { null }

/** 嵌入的浏览器向Shell提交设置导航，原功能页和浏览器会话继续由各自owner保留。 */
internal val LocalKiyoriOpenSettingsHome = staticCompositionLocalOf<(() -> Unit)?> { null }
internal val LocalKiyoriOpenDownloadSettings = staticCompositionLocalOf<(() -> Unit)?> { null }
