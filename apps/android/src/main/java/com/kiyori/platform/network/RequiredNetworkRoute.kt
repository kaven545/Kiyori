package com.kiyori.platform.network

import android.content.Context
import com.kiyori.platform.android.ApplicationContextAccess
import okhttp3.OkHttpClient

/** JVM 回环夹具显式提供自己的路由，生产构造器始终使用进程内的路由管理器。 */
internal fun interface RequiredNetworkRoute {
    fun apply(module: KiyoriNetworkModule, builder: OkHttpClient.Builder): OkHttpClient.Builder
}

internal val installedNetworkRoute = RequiredNetworkRoute { module, builder ->
    val context = if (ApplicationContextAccess.isInstalled()) ApplicationContextAccess.current else null
    requiredRoutedBuilder(context, module, builder)
}

internal fun requiredRoutedBuilder(
    context: Context?,
    module: KiyoriNetworkModule,
    builder: OkHttpClient.Builder,
): OkHttpClient.Builder {
    // 缺少上下文不代表用户选择了 DIRECT。初始化与取消异常均须保留给调用方。
    val installed = checkNotNull(context) { "应用尚未初始化，无法确定网络路由" }
    return KiyoriNetworkProxyManager.getInstance(installed).applyDynamicRoute(builder, module)
}
