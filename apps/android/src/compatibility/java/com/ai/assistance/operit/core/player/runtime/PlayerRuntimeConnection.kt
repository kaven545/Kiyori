package com.ai.assistance.operit.core.player.runtime

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.Surface
import com.kiyori.runtime.player.PlayerDebugLogLevel

internal interface PlayerRuntimeConnectionListener {
    fun onRuntimeReady(runtimeGeneration: Long, processId: Int)

    fun onCommandCompleted(
        runtimeGeneration: Long,
        commandId: Long,
        commandType: PlayerRuntimeCommandType,
    )

    fun onCommandFailed(
        runtimeGeneration: Long,
        commandId: Long,
        commandType: PlayerRuntimeCommandType?,
        operation: String,
        message: String,
    )

    fun onSurfaceAttached(
        runtimeGeneration: Long,
        commandId: Long,
        surfaceGeneration: Long,
    )

    fun onSurfaceDetached(
        runtimeGeneration: Long,
        commandId: Long,
        surfaceGeneration: Long,
    )

    fun onPlaybackSnapshot(
        runtimeGeneration: Long,
        snapshot: PlayerRuntimePlaybackSnapshot,
    )

    fun onFileLoaded(
        runtimeGeneration: Long,
        loadCommandId: Long,
        tracks: PlayerRuntimeTrackSnapshot,
    )

    fun onMediaIdentityChanged(
        runtimeGeneration: Long,
        loadCommandId: Long,
        identity: PlayerRuntimeMediaIdentitySnapshot,
    )

    fun onSeek(runtimeGeneration: Long, loadCommandId: Long)

    fun onPlaybackRestart(runtimeGeneration: Long, loadCommandId: Long)

    fun onNaturalEnd(runtimeGeneration: Long, loadCommandId: Long)

    fun onRuntimeError(runtimeGeneration: Long, message: String)

    fun onDiagnosticLog(
        runtimeGeneration: Long,
        level: PlayerDebugLogLevel,
        tag: String,
        message: String,
    )

    fun onThumbnailReady(
        runtimeGeneration: Long,
        commandId: Long,
        positionSeconds: Double,
        bitmap: Bitmap?,
    )

    fun onScreenshotCompleted(
        runtimeGeneration: Long,
        commandId: Long,
        path: String,
    )

    fun onRuntimeDisconnected(runtimeGeneration: Long, expected: Boolean)

    fun onRuntimeConnectionError(runtimeGeneration: Long, message: String)
}

internal class PlayerRuntimeConnection(
    context: Context,
    private val listener: PlayerRuntimeConnectionListener,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var current: Attempt? = null

    // 系统断开、Binder 死亡与业务回调可能乱序到达。所有回调只认本次绑定的对象身份。
    private inner class Attempt(
        val generation: Long,
        private val config: PlayerRuntimeConfig,
    ) : ServiceConnection {
        var registered = false
        var remote: IPlayerRuntime? = null
        private var binder: IBinder? = null
        private var nextCommandId = 0L
        private var eventCursor = PlayerRuntimeEventCursor(generation)
        private val pendingCommands = LinkedHashMap<Long, PlayerRuntimeCommandType>()
        private val deathRecipient = IBinder.DeathRecipient {
            mainHandler.post { finish(this@Attempt) }
        }

        private val callback = object : IPlayerRuntimeCallback.Stub() {
            override fun onRuntimeReady(
                runtimeGeneration: Long,
                eventSequence: Long,
                commandId: Long,
                processId: Int,
            ) {
                postEvent(runtimeGeneration, eventSequence) {
                    if (takeCommand(commandId, PlayerRuntimeCommandType.INITIALIZE) != null) {
                        listener.onRuntimeReady(runtimeGeneration, processId)
                    }
                }
            }

            override fun onCommandCompleted(
                runtimeGeneration: Long,
                eventSequence: Long,
                commandId: Long,
            ) {
                postEvent(runtimeGeneration, eventSequence) {
                    val commandType = pendingCommands.remove(commandId) ?: return@postEvent
                    listener.onCommandCompleted(runtimeGeneration, commandId, commandType)
                }
            }

            override fun onCommandFailed(
                runtimeGeneration: Long,
                eventSequence: Long,
                commandId: Long,
                operation: String?,
                message: String?,
            ) {
                postEvent(runtimeGeneration, eventSequence) {
                    listener.onCommandFailed(
                        runtimeGeneration = runtimeGeneration,
                        commandId = commandId,
                        commandType = pendingCommands.remove(commandId),
                        operation = operation.orEmpty(),
                        message = message.orEmpty(),
                    )
                }
            }

            override fun onSurfaceAttached(
                runtimeGeneration: Long,
                eventSequence: Long,
                commandId: Long,
                surfaceGeneration: Long,
            ) {
                postEvent(runtimeGeneration, eventSequence) {
                    if (takeCommand(commandId, PlayerRuntimeCommandType.ATTACH_SURFACE) != null) {
                        listener.onSurfaceAttached(
                            runtimeGeneration,
                            commandId,
                            surfaceGeneration,
                        )
                    }
                }
            }

            override fun onSurfaceDetached(
                runtimeGeneration: Long,
                eventSequence: Long,
                commandId: Long,
                surfaceGeneration: Long,
            ) {
                postEvent(runtimeGeneration, eventSequence) {
                    if (takeCommand(commandId, PlayerRuntimeCommandType.DETACH_SURFACE) != null) {
                        listener.onSurfaceDetached(
                            runtimeGeneration,
                            commandId,
                            surfaceGeneration,
                        )
                    }
                }
            }

            override fun onPlaybackSnapshot(
                runtimeGeneration: Long,
                eventSequence: Long,
                snapshot: PlayerRuntimePlaybackSnapshot?,
            ) {
                if (snapshot == null) return
                postEvent(runtimeGeneration, eventSequence) {
                    listener.onPlaybackSnapshot(runtimeGeneration, snapshot)
                }
            }

            override fun onFileLoaded(
                runtimeGeneration: Long,
                eventSequence: Long,
                loadCommandId: Long,
                tracks: PlayerRuntimeTrackSnapshot?,
            ) {
                if (tracks == null) return
                postEvent(runtimeGeneration, eventSequence) {
                    listener.onFileLoaded(runtimeGeneration, loadCommandId, tracks)
                }
            }

            override fun onMediaIdentityChanged(
                runtimeGeneration: Long,
                eventSequence: Long,
                loadCommandId: Long,
                identity: PlayerRuntimeMediaIdentitySnapshot?,
            ) {
                if (identity == null) return
                postEvent(runtimeGeneration, eventSequence) {
                    listener.onMediaIdentityChanged(
                        runtimeGeneration,
                        loadCommandId,
                        identity,
                    )
                }
            }

            override fun onSeek(
                runtimeGeneration: Long,
                eventSequence: Long,
                loadCommandId: Long,
            ) {
                postEvent(runtimeGeneration, eventSequence) {
                    listener.onSeek(runtimeGeneration, loadCommandId)
                }
            }

            override fun onPlaybackRestart(
                runtimeGeneration: Long,
                eventSequence: Long,
                loadCommandId: Long,
            ) {
                postEvent(runtimeGeneration, eventSequence) {
                    listener.onPlaybackRestart(runtimeGeneration, loadCommandId)
                }
            }

            override fun onNaturalEnd(runtimeGeneration: Long, eventSequence: Long, loadCommandId: Long) {
                postEvent(runtimeGeneration, eventSequence) {
                    listener.onNaturalEnd(runtimeGeneration, loadCommandId)
                }
            }

            override fun onRuntimeError(
                runtimeGeneration: Long,
                eventSequence: Long,
                message: String?,
            ) {
                postEvent(runtimeGeneration, eventSequence) {
                    listener.onRuntimeError(runtimeGeneration, message.orEmpty())
                }
            }

            override fun onDiagnosticLog(
                runtimeGeneration: Long,
                eventSequence: Long,
                level: Int,
                tag: String?,
                message: String?,
            ) {
                val resolvedLevel = PlayerDebugLogLevel.fromWireValue(level) ?: return
                postEvent(runtimeGeneration, eventSequence) {
                    listener.onDiagnosticLog(
                        runtimeGeneration = runtimeGeneration,
                        level = resolvedLevel,
                        tag = tag.orEmpty(),
                        message = message.orEmpty(),
                    )
                }
            }

            override fun onScreenshotCompleted(
                runtimeGeneration: Long,
                eventSequence: Long,
                commandId: Long,
                path: String?,
            ) {
                if (path == null) return
                postEvent(runtimeGeneration, eventSequence) {
                    if (takeCommand(commandId, PlayerRuntimeCommandType.SCREENSHOT) != null) {
                        listener.onScreenshotCompleted(runtimeGeneration, commandId, path)
                    }
                }
            }

            override fun onThumbnailReady(
                runtimeGeneration: Long,
                eventSequence: Long,
                commandId: Long,
                positionSeconds: Double,
                bitmap: Bitmap?,
            ) {
                postEvent(runtimeGeneration, eventSequence) {
                    if (takeCommand(commandId, PlayerRuntimeCommandType.THUMBNAIL) != null) {
                        listener.onThumbnailReady(
                            runtimeGeneration = runtimeGeneration,
                            commandId = commandId,
                            positionSeconds = positionSeconds,
                            bitmap = bitmap,
                        )
                    }
                }
            }
        }

        private fun postEvent(runtimeGeneration: Long, eventSequence: Long, block: () -> Unit) {
            mainHandler.post {
                if (current !== this@Attempt) return@post
                val acceptance = acceptPlayerRuntimeEvent(eventCursor, runtimeGeneration, eventSequence)
                if (!acceptance.accepted) return@post
                eventCursor = acceptance.cursor
                block()
            }
        }

        fun registerCommand(type: PlayerRuntimeCommandType): Long {
            val id = ++nextCommandId
            pendingCommands[id] = type
            return id
        }

        private fun takeCommand(commandId: Long, expectedType: PlayerRuntimeCommandType): PlayerRuntimeCommandType? {
            if (pendingCommands[commandId] != expectedType) return null
            return pendingCommands.remove(commandId)
        }

        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (current !== this) return
            if (!registered) {
                // 允许同步回调，但 bindService 尚未返回前不能启动远端。
                mainHandler.post { onServiceConnected(name, service) }
                return
            }
            if (service == null) return finish(this, error = "播放器运行时返回空 Binder")
            if (binder === service) return
            if (binder != null) return finish(this)
            try {
                service.linkToDeath(deathRecipient, 0)
                binder = service
                if (current !== this) return release()
                val runtime = IPlayerRuntime.Stub.asInterface(service)
                // 本地 Binder 的 queryLocalInterface 可能同步触发断开或换代。
                if (current !== this) return
                remote = runtime
                val commandId = registerCommand(PlayerRuntimeCommandType.INITIALIZE)
                runtime.registerCallback(generation, callback)
                if (current === this) runtime.initialize(generation, commandId, config)
            } catch (error: Exception) {
                Log.e(TAG, "Unable to initialize player runtime", error)
                finish(this, error = "无法初始化播放器运行时：${error.message ?: error.javaClass.simpleName}")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) = finish(this)

        override fun onBindingDied(name: ComponentName?) = finish(this)

        override fun onNullBinding(name: ComponentName?) = finish(this, error = "播放器运行时不支持绑定")

        fun release() {
            remote = null
            pendingCommands.clear()
            val linked = binder
            binder = null
            if (linked != null) {
                runCatching { linked.unlinkToDeath(deathRecipient, 0) }
                    .onFailure { Log.d(TAG, "Player runtime death recipient was already unlinked", it) }
            }
            if (!registered) return
            registered = false
            runCatching { appContext.unbindService(this) }
                .onFailure { Log.e(TAG, "Unable to unbind player runtime", it) }
        }
    }

    fun connect(runtimeGeneration: Long, config: PlayerRuntimeConfig) {
        requireMainThread()
        require(runtimeGeneration > 0L) { "Player runtime generation must be positive" }
        check(current == null) { "Player runtime is already bound" }
        val attempt = Attempt(runtimeGeneration, config)
        current = attempt
        val bound = try {
            appContext.bindService(
                Intent(appContext, PlayerRuntimeService::class.java),
                attempt,
                Context.BIND_AUTO_CREATE,
            )
        } catch (error: Exception) {
            Log.e(TAG, "Unable to bind player runtime", error)
            // 权限拒绝也可能已在 Context 登记连接，沿用失败返回的归还路径。
            if (error !is SecurityException) return finish(attempt, error = "无法绑定播放器运行时")
            false
        }
        // bindService 即使返回 false 也要求释放连接。重入断开时只归还迟到的本次注册。
        attempt.registered = true
        if (current !== attempt) return attempt.release()
        if (!bound) finish(attempt, error = "无法绑定播放器运行时")
    }

    fun disconnect() {
        requireMainThread()
        current?.let { finish(it, expected = true) }
    }

    private fun finish(attempt: Attempt, expected: Boolean = false, error: String? = null) {
        requireMainThread()
        if (current !== attempt) return
        current = null
        attempt.release()
        if (error != null) {
            listener.onRuntimeConnectionError(attempt.generation, error)
        } else if (!expected) {
            listener.onRuntimeDisconnected(attempt.generation, false)
        }
    }

    fun load(request: PlayerRuntimeLoadRequest): Long? =
        sendCommand(PlayerRuntimeCommandType.LOAD) { activeRemote, generation, commandId ->
            activeRemote.load(generation, commandId, request)
        }

    fun attachSurface(
        surfaceGeneration: Long,
        surface: Surface,
        width: Int,
        height: Int,
    ): Long? =
        sendCommand(PlayerRuntimeCommandType.ATTACH_SURFACE) {
                activeRemote,
                generation,
                commandId,
            ->
            activeRemote.attachSurface(
                generation,
                commandId,
                surfaceGeneration,
                surface,
                width,
                height,
            )
        }

    fun updateSurface(
        surfaceGeneration: Long,
        width: Int,
        height: Int,
    ): Long? =
        sendCommand(PlayerRuntimeCommandType.UPDATE_SURFACE) {
                activeRemote,
                generation,
                commandId,
            ->
            activeRemote.updateSurface(
                generation,
                commandId,
                surfaceGeneration,
                width,
                height,
            )
        }

    fun detachSurface(surfaceGeneration: Long): Long? =
        sendCommand(PlayerRuntimeCommandType.DETACH_SURFACE) {
                activeRemote,
                generation,
                commandId,
            ->
            activeRemote.detachSurface(generation, commandId, surfaceGeneration)
        }

    fun setPaused(paused: Boolean): Long? =
        sendCommand(PlayerRuntimeCommandType.SET_PAUSED) { activeRemote, generation, commandId ->
            activeRemote.setPaused(generation, commandId, paused)
        }

    fun seekTo(positionSeconds: Double, precise: Boolean): Long? =
        sendCommand(PlayerRuntimeCommandType.SEEK) { activeRemote, generation, commandId ->
            activeRemote.seekTo(generation, commandId, positionSeconds, precise)
        }

    fun setVolume(volume: Double): Long? =
        sendCommand(PlayerRuntimeCommandType.SET_VOLUME) { activeRemote, generation, commandId ->
            activeRemote.setVolume(generation, commandId, volume)
        }

    fun setListeningToVideo(loadId: Long, enabled: Boolean): Long? =
        sendCommand(PlayerRuntimeCommandType.SET_LISTENING_TO_VIDEO) { remote, generation, command ->
            remote.setListeningToVideo(generation, command, loadId, enabled)
        }

    fun setSpeed(speed: Double): Long? =
        sendCommand(PlayerRuntimeCommandType.SET_SPEED) { activeRemote, generation, commandId ->
            activeRemote.setSpeed(generation, commandId, speed)
        }

    fun setAudioTrack(trackId: Int): Long? =
        sendCommand(PlayerRuntimeCommandType.SET_AUDIO_TRACK) {
                activeRemote,
                generation,
                commandId,
            ->
            activeRemote.setAudioTrack(generation, commandId, trackId)
        }

    fun setSubtitleTrack(trackId: Int?): Long? =
        sendCommand(PlayerRuntimeCommandType.SET_SUBTITLE_TRACK) {
                activeRemote,
                generation,
                commandId,
            ->
            activeRemote.setSubtitleTrack(
                generation,
                commandId,
                trackId ?: 0,
                trackId == null,
            )
        }

    fun applySettings(config: PlayerRuntimeConfig): Long? =
        sendCommand(PlayerRuntimeCommandType.APPLY_SETTINGS) {
                activeRemote,
                generation,
                commandId,
            ->
            activeRemote.applySettings(generation, commandId, config)
        }

    fun addExternalTrack(loadId: Long, uri: String, title: String, subtitle: Boolean): Long? =
        sendCommand(PlayerRuntimeCommandType.ADD_EXTERNAL_TRACK) { remote, generation, command ->
            remote.addExternalTrack(generation, command, loadId, uri, title, subtitle)
        }

    fun removeExternalTrack(loadId: Long, trackId: Int, subtitle: Boolean): Long? =
        sendCommand(PlayerRuntimeCommandType.REMOVE_EXTERNAL_TRACK) { remote, generation, command ->
            remote.removeExternalTrack(generation, command, loadId, trackId, subtitle)
        }

    fun setTrackDelays(loadId: Long, subtitle: Double, audio: Double): Long? =
        sendCommand(PlayerRuntimeCommandType.SET_TRACK_DELAYS) { remote, generation, command ->
            remote.setTrackDelays(generation, command, loadId, subtitle, audio)
        }

    fun applyVideoFitMode(mode: String): Long? =
        sendCommand(PlayerRuntimeCommandType.APPLY_VIDEO_FIT) {
                activeRemote,
                generation,
                commandId,
            ->
            activeRemote.applyVideoFitMode(generation, commandId, mode)
        }

    fun requestThumbnail(
        loadCommandId: Long,
        positionSeconds: Double,
        maxSize: Int,
    ): Long? =
        sendCommand(PlayerRuntimeCommandType.THUMBNAIL) {
                activeRemote,
                generation,
                commandId,
            ->
            activeRemote.requestThumbnail(
                generation,
                commandId,
                loadCommandId,
                positionSeconds,
                maxSize,
            )
        }

    fun captureScreenshot(path: String): Long? =
        sendCommand(PlayerRuntimeCommandType.SCREENSHOT) { activeRemote, generation, commandId ->
            activeRemote.captureScreenshot(generation, commandId, path)
        }

    fun stepFrame(forward: Boolean): Long? =
        sendCommand(PlayerRuntimeCommandType.STEP_FRAME) { activeRemote, generation, commandId ->
            activeRemote.stepFrame(generation, commandId, forward)
        }

    fun setAbLoop(startSeconds: Double?, endSeconds: Double?): Long? =
        sendCommand(PlayerRuntimeCommandType.SET_AB_LOOP) { activeRemote, generation, commandId ->
            activeRemote.setAbLoop(
                generation,
                commandId,
                startSeconds ?: -1.0,
                endSeconds ?: -1.0,
            )
        }

    fun close(): Long? =
        sendCommand(PlayerRuntimeCommandType.CLOSE) { activeRemote, generation, commandId ->
            activeRemote.close(generation, commandId)
        }

    private inline fun sendCommand(
        commandType: PlayerRuntimeCommandType,
        dispatch: (IPlayerRuntime, Long, Long) -> Unit,
    ): Long? {
        requireMainThread()
        val attempt = current ?: return null
        val activeRemote = attempt.remote ?: return null
        val commandId = attempt.registerCommand(commandType)
        return try {
            dispatch(activeRemote, attempt.generation, commandId)
            // 发送期间连接已被替换时，调用方不能再记录旧代命令。
            commandId.takeIf { current === attempt && attempt.remote === activeRemote }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to send player runtime command $commandType", error)
            finish(attempt, error = "播放器运行时命令发送失败：${error.message ?: error.javaClass.simpleName}")
            null
        }
    }

    private fun requireMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "PlayerRuntimeConnection must be called on the main thread"
        }
    }

    private companion object {
        const val TAG = "PlayerRuntimeConnection"
    }
}
