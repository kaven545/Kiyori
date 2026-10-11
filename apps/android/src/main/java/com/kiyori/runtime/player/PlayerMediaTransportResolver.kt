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
        val route =
            KiyoriNetworkProxyManager
                .getInstance(appContext)
                .resolveTransportRouteBlocking(KiyoriNetworkModule.PLAYER)
        if (route.route == KiyoriNetworkRoute.Direct && !route.usesSystemProxy && !filterHlsAds) {
            return PlayerMediaTransport(
                target = uriText,
                transport = PlayerRuntimeMediaTransport.DIRECT,
                runtimeGeneration = null,
                externalAudioTarget = externalAudioUri,
            )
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
            )
        streamBridge = bridge
        val audioTarget = externalAudioUri?.let { audio ->
            PlayerMediaStreamBridge(targetUrl = audio, requestHeaders = headers, proxySelector = route.proxySelector)
                .also { audioBridge = it }.start()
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
