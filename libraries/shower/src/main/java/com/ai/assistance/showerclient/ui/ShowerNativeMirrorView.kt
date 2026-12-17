package com.ai.assistance.showerclient.ui

import android.content.Context
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.ai.assistance.showerclient.ShowerLog
import com.ai.assistance.showerclient.ShowerSessionV2Client
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * M5 实验预览宿主：基于 SurfaceView 的零拷贝 GPU 镜像视图（API 31+ VirtualDisplayConfig.setDisplayIdToMirror）。
 * 严格按 previewEpoch 绑定/卸载，surfaceDestroyed 仅调用 detachPreview，绝不销毁虚拟屏会话。
 */
open class ShowerNativeMirrorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    companion object {
        private const val TAG = "ShowerNativeMirrorView"
    }

    private var client: ShowerSessionV2Client? = null
    private var previewEpoch: Long = 0L
    private var onMirrorFallback: (() -> Unit)? = null
    private var attachJob: Job? = null

    init {
        holder.addCallback(this)
    }

    fun bindSession(
        sessionClient: ShowerSessionV2Client,
        epoch: Long,
        onFallbackToH264: () -> Unit = {},
    ) {
        val changed = this.client !== sessionClient || this.previewEpoch != epoch
        this.client = sessionClient
        this.previewEpoch = epoch
        this.onMirrorFallback = onFallbackToH264
        if (changed && holder.surface?.isValid == true) {
            attachCurrentSurface()
        }
    }

    private fun attachCurrentSurface() {
        val c = client ?: return
        val epoch = previewEpoch
        val surface = holder.surface ?: return
        if (!surface.isValid) return
        attachJob?.cancel()
        attachJob = CoroutineScope(Dispatchers.Main).launch {
            val ok = c.attachNativeMirrorPreview(epoch, surface)
            if (!ok) {
                ShowerLog.w(TAG, "Native surface mirror attach rejected for epoch=$epoch, falling back to H.264")
                onMirrorFallback?.invoke()
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        attachCurrentSurface()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // VirtualDisplayConfig mirror scales automatically to Surface dimensions.
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        detachPreview()
    }

    fun detachPreview() {
        attachJob?.cancel()
        attachJob = null
        val c = client ?: return
        val epoch = previewEpoch
        CoroutineScope(Dispatchers.IO).launch {
            c.detachPreview(epoch)
        }
    }
}
