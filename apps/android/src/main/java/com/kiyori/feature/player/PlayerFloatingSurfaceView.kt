package com.kiyori.feature.player

import android.content.Context
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSurfaceRole
import java.util.UUID

internal const val PLAYER_FLOATING_CORNER_DP = 16f

/** 窗口与视频使用同一轮廓；尺寸变化时由 View 重新生成，不能缓存首次宽高。 */
internal fun View.clipPlayerFloatingOutline() {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height,
                PLAYER_FLOATING_CORNER_DP * view.resources.displayMetrics.density)
        }
    }
    clipToOutline = true
}

/**
 * SurfaceView 的独立合成层不能靠 Compose 圆角裁剪。小窗固定使用可裁剪 TextureView，
 * 输出仍交给原 mpv 和 Surface lease；不另开媒体、不改变全屏显示路径。
 */
internal fun createPlayerFloatingSurfaceView(context: Context, session: PlayerSession): TextureView =
    TextureView(context).apply {
        isOpaque = false
        clipPlayerFloatingOutline()
        surfaceTextureListener = PlayerFloatingTextureOwner(session)
    }

private class PlayerFloatingTextureOwner(private val session: PlayerSession) : TextureView.SurfaceTextureListener {
    private val token = "player-floating-texture:${UUID.randomUUID()}"
    private var generation: Long? = null
    private var surface: Surface? = null

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val registered = session.registerSurfaceOwner(PlayerSurfaceRole.FLOATING, token) ?: return
        generation = registered
        val output = Surface(texture)
        surface = output
        session.attachSurface(PlayerSurfaceRole.FLOATING, token, registered, output, width, height)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        val registered = generation ?: return
        val output = surface ?: return
        session.updateSurface(PlayerSurfaceRole.FLOATING, token, registered, output, width, height)
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        val output = surface
        val registered = generation
        surface = null
        generation = null
        try {
            if (registered != null) session.detachSurface(PlayerSurfaceRole.FLOATING, token, registered, output)
        } finally {
            // 运行时持有自己的远端 Surface wrapper；先撤销租约，再释放 UI wrapper。
            output?.release()
        }
        return true // TextureView 释放 SurfaceTexture，UI 不持有第二份纹理生命周期。
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
