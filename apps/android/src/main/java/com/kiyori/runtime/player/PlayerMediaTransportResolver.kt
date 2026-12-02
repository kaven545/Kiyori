package com.kiyori.runtime.player

import android.content.Context
import com.ai.assistance.operit.core.player.runtime.PlayerMediaStreamBridge
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeMediaTransport
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriNetworkRoute
import java.util.Locale

internal data class PlayerMediaTransport(
    val target: String,
    val transport: PlayerRuntimeMediaTransport,
    val runtimeGeneration: Long?,
    val externalAudioTarget: String? = null,
)

/** Resolves only network transport in the main process; local descriptors remain :player-owned. */
internal class PlayerMediaTransportResolver(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private var streamBridge: PlayerMediaStreamBridge? = null
    private var audioBridge: PlayerMediaStreamBridge? = null

    fun resolveNetworkTransport(
        requestId: String,
        uriText: String,
        headers: Map<String, String>,
        externalAudioUri: String? = null,
        filterHlsAds: Boolean = false,
    ): PlayerMediaTransport {
        close()
        val scheme = uriText.substringBefore(':', missingDelimiterValue = "").lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") {
            "Player network transport requires an HTTP(S) URI"
        }
        require(externalAudioUri == null || isPlayerNetworkMediaUri(externalAudioUri)) {
            "External audio requires an HTTP(S) URI"
        }
        val proxyManager = KiyoriNetworkProxyManager.getInstance(appContext)
        val route = proxyManager.resolveTransportRouteBlocking(KiyoriNetworkModule.PLAYER)
        if (route.route == KiyoriNetworkRoute.Direct && !route.usesSystemProxy && !filterHlsAds) {
            return PlayerMediaTransport(
                target = uriText,
                transport = PlayerRuntimeMediaTransport.DIRECT,
                runtimeGeneration = null,
                externalAudioTarget = externalAudioUri,
            )
        }
        // 桥接客户端挂载动态 PLAYER 路由与连接退役守卫，确保规则模式、自定义规则变更、
        // 浏览器站点直连以及 Mihomo 重启对后续 HLS 清单、重定向和分片实时生效。
        val configureDynamicClient: (okhttp3.OkHttpClient.Builder) -> Unit = { builder ->
            proxyManager.applyDynamicRoute(builder, KiyoriNetworkModule.PLAYER)
        }
        val bridge =
            PlayerMediaStreamBridge(
                targetUrl = uriText,
                requestHeaders = headers,
                proxySelector = route.proxySelector,
                hlsManifestTransform = if(filterHlsAds) ({ content ->
                    if(content.lineSequence().any { it.trim().startsWith("#EXT-X-STREAM-INF:") }) content
                    else com.kiyori.runtime.browser.browser.filterBrowserM3u8Ads(content)
                }) else null,
                diagnostic = { level, message ->
                    PlayerDebugLogBuffer.append(
                        level,
                        "PlayerMediaBridge",
                        "request=${shortPlayerDiagnosticId(requestId)} $message",
                    )
                },
                configureClient = configureDynamicClient,
            )
        streamBridge = bridge
        val audioTarget = externalAudioUri?.let { audio ->
            PlayerMediaStreamBridge(
                targetUrl = audio,
                requestHeaders = headers,
                proxySelector = route.proxySelector,
                configureClient = configureDynamicClient,
            ).also { audioBridge = it }.start()
        }
        return PlayerMediaTransport(
            target = bridge.start(),
            transport = PlayerRuntimeMediaTransport.MAIN_PROCESS_PROXY_BRIDGE,
            runtimeGeneration = route.runtimeGeneration,
            externalAudioTarget = audioTarget,
        )
    }

    override fun close() {
        streamBridge?.close()
        streamBridge = null
        audioBridge?.close()
        audioBridge = null
    }
}
