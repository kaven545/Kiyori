package com.kiyori.runtime.player.runtime

import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeMediaTransport
import com.ai.assistance.operit.core.player.runtime.validatePlayerExternalAudioTarget
import org.junit.Assert.assertThrows
import org.junit.Test

class PlayerExternalAudioTest {
    private val bridge = "http://127.0.0.1:39123/_kiyori_player/01234567890123456789012345678901"
    private val media = "https://a.bilivideo.com/audio.m4s?x=one,two"
    @Test fun directAndProxyTracksCannotCrossRoutes() {
        validatePlayerExternalAudioTarget(media, PlayerRuntimeMediaTransport.DIRECT)
        validatePlayerExternalAudioTarget(bridge, PlayerRuntimeMediaTransport.MAIN_PROCESS_PROXY_BRIDGE)
        assertThrows(IllegalArgumentException::class.java) { validatePlayerExternalAudioTarget(media, PlayerRuntimeMediaTransport.MAIN_PROCESS_PROXY_BRIDGE) }
        assertThrows(IllegalArgumentException::class.java) { validatePlayerExternalAudioTarget(bridge, PlayerRuntimeMediaTransport.DIRECT) }
        assertThrows(IllegalStateException::class.java) { validatePlayerExternalAudioTarget(media, PlayerRuntimeMediaTransport.LOCAL_DESCRIPTOR) }
    }
    @Test fun existingLoadsAllowNoExternalAudioAndLocalPathsCannotBeInjected() {
        PlayerRuntimeMediaTransport.entries.forEach { validatePlayerExternalAudioTarget(null, it) }
        assertThrows(IllegalArgumentException::class.java) { validatePlayerExternalAudioTarget("file:///private", PlayerRuntimeMediaTransport.DIRECT) }
        assertThrows(IllegalArgumentException::class.java) { validatePlayerExternalAudioTarget("edl://a", PlayerRuntimeMediaTransport.DIRECT) }
    }
}
