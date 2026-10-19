package com.kiyori.app.ai.navigation

import androidx.compose.runtime.Composable

// 旧宿主入口保留源码兼容；与领域页面共享 ui 层的同一 registry 和 CompositionLocal。
typealias RouteBackGuardRegistry = com.kiyori.ui.components.RouteBackGuardRegistry
val LocalRouteBackGuardRegistry = com.kiyori.ui.components.LocalRouteBackGuardRegistry
val LocalRouteInstanceId = com.kiyori.ui.components.LocalRouteInstanceId

@Composable
fun RegisterRouteBackGuard(handler: suspend () -> Boolean) {
    com.kiyori.ui.components.RegisterRouteBackGuard(handler)
}
