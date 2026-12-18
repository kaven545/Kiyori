package com.ai.assistance.showerclient.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.util.AttributeSet
import android.view.Surface
import android.view.TextureView
import com.ai.assistance.showerclient.ShowerController
import com.ai.assistance.showerclient.ShowerLog
import com.ai.assistance.showerclient.ShowerSessionClient
import com.ai.assistance.showerclient.ShowerVideoRenderer
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 基于 TextureView 的虚拟屏视频流渲染视图：
 * - 支持 Compose 圆角裁切、流畅拖拽与缩放，不产生 SurfaceView 穿透黑框；
 * - 即使小窗收起到侧边气泡，只要 SurfaceTexture 存活即可持续解码并截图；
 * - 截图优先走 PixelCopy 后台编码，不可用时自动退回 TextureView.getBitmap 后台编码。
 */
open class ShowerTextureView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : TextureView(context, attrs), TextureView.SurfaceTextureListener {

    companion object {
        private const val TAG = "ShowerTextureView"
    }

    private var attachJob: Job? = null
    private val renderer = ShowerVideoRenderer()
    private var controller: ShowerController? = null
    private var sessionClient: ShowerSessionClient? = null
    private var previewEpoch: Long = 0L
    @Volatile
    private var attachedSurface: Surface? = null
    @Volatile
    private var videoSize: Pair<Int, Int>? = null

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun bindController(controller: ShowerController) {
        val changed = this.controller !== controller || this.sessionClient != null
        this.sessionClient = null
        this.controller = controller
        if (changed && isAvailable) {
            surfaceTexture?.let { startAttach(it) }
        }
    }

    /**
     * 绑定 Shower 按需 H.264 预览会话：挂载时通知服务端启动编码，销毁时仅 detachPreview 停编而不销毁虚拟屏。
     */
    fun bindSession(client: ShowerSessionClient, epoch: Long) {
        val changed = this.sessionClient !== client || this.previewEpoch != epoch
        this.controller = null
        this.sessionClient = client
        this.previewEpoch = epoch
        if (changed && isAvailable) {
            surfaceTexture?.let { startAttachSession(it, client, epoch) }
        }
    }

    fun hasRenderedFrame(): Boolean = renderer.hasRenderedFrame

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        ShowerLog.d(TAG, "onSurfaceTextureAvailable: ${width}x${height}")
        val session = sessionClient
        if (session != null) {
            startAttachSession(surface, session, previewEpoch)
        } else {
            startAttach(surface)
        }
    }

    private fun startAttachSession(texture: SurfaceTexture, client: ShowerSessionClient, epoch: Long) {
        attachJob?.cancel()
        attachJob = CoroutineScope(Dispatchers.Main).launch {
            var size: Pair<Int, Int>? = null
            for (i in 0 until 40) {
                size = client.displaySize
                if (size != null) break
                delay(100)
            }
            if (size == null) {
                ShowerLog.e(TAG, "Session failed to obtain display size after retries")
                return@launch
            }
            val (w, h) = size
            videoSize = size
            try {
                texture.setDefaultBufferSize(w, h)
            } catch (_: Exception) {
            }
            attachedSurface?.release()
            val surface = Surface(texture)
            attachedSurface = surface
            renderer.attach(surface, w, h)
            client.setBinaryHandler(this@ShowerTextureView) { data -> renderer.onFrame(data) }
            client.attachH264Preview(epoch)
        }
    }

    private fun startAttach(texture: SurfaceTexture) {
        val ctrl = controller ?: run {
            ShowerLog.w(TAG, "startAttach: no ShowerController bound")
            return
        }
        attachJob?.cancel()
        attachJob = CoroutineScope(Dispatchers.Main).launch {
            var size: Pair<Int, Int>? = null
            for (i in 0 until 50) {
                size = ctrl.getVideoSize()
                if (size != null) break
                delay(100)
            }
            if (size == null) {
                ShowerLog.e(TAG, "Failed to get video size after retries")
                return@launch
            }
            val (w, h) = size
            videoSize = size
            try {
                texture.setDefaultBufferSize(w, h)
            } catch (_: Exception) {
            }
            attachedSurface?.release()
            val surface = Surface(texture)
            attachedSurface = surface
            renderer.attach(surface, w, h)
            ctrl.setBinaryHandler { data -> renderer.onFrame(data) }
            // 立即请求一帧 I 帧，避免静态页面首次挂载时等待编码周期。
            ctrl.requestSyncFrame()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        // Keep buffer size tied to remote video dimensions so aspect & capture remain native.
        videoSize?.let { (w, h) ->
            try {
                surface.setDefaultBufferSize(w, h)
            } catch (_: Exception) {
            }
        }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        ShowerLog.d(TAG, "onSurfaceTextureDestroyed")
        detachPreview()
        return true
    }

    fun detachPreview() {
        attachJob?.cancel()
        attachJob = null
        controller?.setBinaryHandler(null)
        val session = sessionClient
        val epoch = previewEpoch
        if (session != null) {
            // 仅解绑属于当前视图实例的帧回调，防止旧视图卸载时清空新挂载预览的回调
            session.setBinaryHandler(this, null)
            CoroutineScope(Dispatchers.IO).launch {
                session.detachPreview(epoch)
            }
        }
        renderer.detach()
        attachedSurface?.release()
        attachedSurface = null
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    suspend fun captureCurrentFramePng(): ByteArray? {
        val viaPixelCopy = try {
            renderer.captureCurrentFramePng()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShowerLog.w(TAG, "PixelCopy capture failed, falling back to TextureView.getBitmap: ${e.message}")
            null
        }
        if (viaPixelCopy != null && viaPixelCopy.isNotEmpty()) {
            return viaPixelCopy
        }
        val (w, h) = videoSize ?: return null
        if (w <= 0 || h <= 0) return null
        val bitmap: Bitmap = withContext(Dispatchers.Main.immediate) {
            if (!isAvailable) return@withContext null
            try {
                getBitmap(w, h)
            } catch (e: Exception) {
                ShowerLog.w(TAG, "TextureView.getBitmap failed: ${e.message}")
                null
            }
        } ?: return null
        return try {
            withContext(Dispatchers.Default) {
                val out = ByteArrayOutputStream()
                if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            bitmap.recycle()
        }
    }
}
