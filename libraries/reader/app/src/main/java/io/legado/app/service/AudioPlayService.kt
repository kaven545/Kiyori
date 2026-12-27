package io.legado.app.service

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.lifecycle.lifecycleScope
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.legado.app.R
import io.legado.app.base.BaseService
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.EventBus
import io.legado.app.constant.IntentAction
import io.legado.app.constant.NotificationId
import io.legado.app.constant.Status
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.domain.gateway.ReadAloudSettingsGateway
import io.legado.app.domain.gateway.PlaybackCapsuleGateway
import io.legado.app.domain.model.PlaybackCapsuleSource
import io.legado.app.service.readaloud.ReadAloudOverlayWindow
import io.legado.app.domain.model.PlaybackTimer
import io.legado.app.help.MediaHelp
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.exoplayer.ExoPlayerHelper
import io.legado.app.help.glide.ImageLoader
import io.legado.app.model.AudioPlay
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.model.analyzeRule.AnalyzeUrl.Companion.getMediaItem
import io.legado.app.receiver.MediaButtonReceiver
import io.legado.app.ui.main.MainActivity
import io.legado.app.utils.activityPendingIntent
import io.legado.app.utils.postEvent
import io.legado.app.utils.servicePendingIntent
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import io.legado.app.embedded.appCtx
import splitties.systemservices.audioManager
import splitties.systemservices.notificationManager
import splitties.systemservices.powerManager
import splitties.systemservices.wifiManager
import kotlin.time.Duration.Companion.milliseconds

/** 同一本书重复点播也必须生成独立身份，避免旧请求的 GAIN 恢复后一次暂停。 */
internal class AudioPlayAttempt(val book: String, val chapter: Int, val source: String) {
    fun matches(book: String?, chapter: Int, source: String): Boolean =
        this.book == book && this.chapter == chapter && this.source == source
}

/** 仅在服务主线程使用。临时失焦只释放播放锁，保留原焦点请求等待一次恢复。 */
internal class AudioPlayFocusPolicy<R : Any>(
    private val request: (AudioPlayAttempt) -> R?,
    private val abandon: (R) -> Unit,
    private val acquireLocks: () -> Unit,
    private val releaseLocks: () -> Unit,
) {
    var current: AudioPlayAttempt? = null
        private set
    private var granted: R? = null
    private var playing = false

    fun start(attempt: AudioPlayAttempt, ignoreFocus: Boolean): Boolean {
        stop()
        if (!ignoreFocus) granted = request(attempt) ?: return false
        current = attempt
        acquire()
        return true
    }

    fun canPlay(attempt: AudioPlayAttempt) = current === attempt && playing

    fun interrupt(attempt: AudioPlayAttempt): Boolean {
        if (!canPlay(attempt) || granted == null) return false
        playing = false
        releaseLocks()
        return true
    }

    fun regain(attempt: AudioPlayAttempt, book: String?, chapter: Int, source: String): Boolean {
        if (current !== attempt || playing || granted == null) return false
        if (!attempt.matches(book, chapter, source)) {
            stop()
            return false
        }
        acquire()
        return true
    }

    private fun acquire() {
        playing = true
        try {
            acquireLocks()
        } catch (error: Exception) {
            stop()
            throw error
        }
    }

    fun stop() {
        val previous = granted
        current = null
        granted = null
        val release = playing
        playing = false
        try {
            if (release) releaseLocks()
        } finally {
            if (previous != null) abandon(previous)
        }
    }
}

/**
 * 音频播放服务
 */
class AudioPlayService : BaseService(), Player.Listener {

    companion object {
        @JvmStatic
        var isRun = false
            private set

        @JvmStatic
        var pause = true
            private set

        @JvmStatic
        var timeMinute: Int = 0
            set(value) {
                field = PlaybackTimer.normalize(value)
            }

        var url: String = ""
            private set

        private const val MEDIA_SESSION_ACTIONS = (PlaybackStateCompat.ACTION_PLAY
                or PlaybackStateCompat.ACTION_PAUSE
                or PlaybackStateCompat.ACTION_PLAY_PAUSE
                or PlaybackStateCompat.ACTION_SEEK_TO
                or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                or PlaybackStateCompat.ACTION_SKIP_TO_NEXT)

        private const val APP_ACTION_STOP = "Stop"
        private const val APP_ACTION_TIMER = "Timer"
    }

    private val otherSettingsGateway get() = GlobalContext.get().get<OtherSettingsGateway>()
    private val aloudSettingsGateway get() = GlobalContext.get().get<ReadAloudSettingsGateway>()
    private val useWakeLock = otherSettingsGateway.currentSettings.audioPlayUseWakeLock
    private val wakeLock by lazy {
        powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "legado:AudioPlayService")
            .apply {
                this.setReferenceCounted(false)
            }
    }
    private val wifiLock by lazy {
        @Suppress("DEPRECATION")
        wifiManager?.createWifiLock(WIFI_MODE_FULL_HIGH_PERF, "legado:AudioPlayService")?.apply {
            setReferenceCounted(false)
        }
    }
    private val focus: AudioPlayFocusPolicy<AudioFocusRequestCompat> = AudioPlayFocusPolicy(
        request = { attempt ->
            MediaHelp.buildAudioFocusRequestCompat { change -> onAudioFocusChange(attempt, change) }
                .takeIf(MediaHelp::requestFocus)
        },
        abandon = { request ->
            runCatching { AudioManagerCompat.abandonAudioFocusRequest(audioManager, request) }
                .onFailure { AppLog.put("释放有声书音频焦点失败", it) }
        },
        acquireLocks = ::acquirePlaybackLocks,
        releaseLocks = ::releasePlaybackLocks,
    )
    private val exoPlayer: ExoPlayer by lazy {
        ExoPlayerHelper.createHttpExoPlayer(this)
    }
    private var mediaSessionCompat: MediaSessionCompat? = null
    private var broadcastReceiver: BroadcastReceiver? = null
    private var prepared: AudioPlayAttempt? = null
    private var prepareJob: Job? = null
    private var position = AudioPlay.book?.durChapterPos ?: 0
    private var dsJob: Job? = null
    private var upNotificationJob: Coroutine<*>? = null
    private var upPlayProgressJob: Job? = null
    private var playSpeed: Float = 1f
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var cover: Bitmap =
        BitmapFactory.decodeResource(appCtx.resources, R.drawable.ic_launcher)!!

    private var capsuleOverlayWindow: ReadAloudOverlayWindow? = null

    override fun onCreate() {
        super.onCreate()
        isRun = true
        GlobalContext.get().get<PlaybackCapsuleGateway>()
            .setSessionAvailable(PlaybackCapsuleSource.AudioBook, true)
        capsuleOverlayWindow = ReadAloudOverlayWindow(this, PlaybackCapsuleSource.AudioBook)
        exoPlayer.addListener(this)
        AudioPlay.registerService(this)
        initMediaSession()
        initBroadcastReceiver()
        upMediaSessionPlaybackState(PlaybackStateCompat.STATE_STOPPED)
        doDs()
        execute {
            ImageLoader
                .loadBitmap(this@AudioPlayService, AudioPlay.book?.getDisplayCover())
                .submit()
                .get()
        }.onSuccess {
            if (it.width > 16 && it.height > 16) {
                cover = it
                upMediaMetadata()
                upAudioPlayNotification()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { action ->
            when (action) {
                IntentAction.play -> startOrResume(startPosition = AudioPlay.book?.durChapterPos ?: 0)
                IntentAction.playNew -> startOrResume(startPosition = 0)
                IntentAction.stopPlay -> stopPlayback()

                IntentAction.pause -> pause()
                IntentAction.resume -> startOrResume()
                IntentAction.prev -> changeChapter(previous = true)
                IntentAction.next -> changeChapter(previous = false)
                IntentAction.adjustSpeed -> upSpeed(intent.getFloatExtra("adjust", 1f))
                IntentAction.adjustGain -> applyGain(intent.getIntExtra("gain", 0))
                IntentAction.addTimer -> addTimer()
                IntentAction.setTimer -> setTimer(intent.getIntExtra("minute", 0))
                IntentAction.adjustProgress -> {
                    adjustProgress(intent.getIntExtra("position", position))
                }

                IntentAction.stop -> stopServicePlayback()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        capsuleOverlayWindow?.onConfigurationChanged()
    }

    override fun onDestroy() {
        isRun = false
        stopPlayback()
        GlobalContext.get().get<PlaybackCapsuleGateway>()
            .setSessionAvailable(PlaybackCapsuleSource.AudioBook, false)
        capsuleOverlayWindow?.close()
        capsuleOverlayWindow = null
        super.onDestroy()
        exoPlayer.release()
        loudnessEnhancer?.release()
        loudnessEnhancer = null
        mediaSessionCompat?.release()
        unregisterReceiver(broadcastReceiver)
        AudioPlay.unregisterService()
        upNotificationJob?.invokeOnCompletion {
            notificationManager.cancel(NotificationId.AudioPlayService)
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquirePlaybackLocks() {
        if (useWakeLock) {
            if (!wakeLock.isHeld) wakeLock.acquire()
            wifiLock?.let { if (!it.isHeld) it.acquire() }
        }
    }

    private fun releasePlaybackLocks() {
        if (!useWakeLock) return
        runCatching { wifiLock?.let { if (it.isHeld) it.release() } }
            .onFailure { AppLog.put("释放有声书 Wi-Fi 锁失败", it) }
        runCatching { if (wakeLock.isHeld) wakeLock.release() }
            .onFailure { AppLog.put("释放有声书播放锁失败", it) }
    }

    private fun AudioPlayAttempt.matchesSelection() =
        matches(AudioPlay.book?.bookUrl, AudioPlay.durChapterIndex, AudioPlay.durPlayUrl)

    private fun mayPlay(attempt: AudioPlayAttempt): Boolean {
        if (!focus.canPlay(attempt)) return false
        if (attempt.matchesSelection()) return true
        stopPlayback()
        return false
    }

    private fun startOrResume(startPosition: Int? = null, gain: AudioPlayAttempt? = null) {
        if (!isRun || (gain != null && focus.current !== gain)) return
        val book = AudioPlay.book
        val source = AudioPlay.durPlayUrl
        if (book == null || source.isBlank()) {
            stopPlayback()
            // 仅显式续播可以让原 owner 解析地址，旧焦点回调不得触发加载。
            if (book != null && startPosition == null && gain == null) AudioPlay.loadOrUpPlayUrl()
            return
        }
        val attempt = gain ?: AudioPlayAttempt(book.bookUrl, AudioPlay.durChapterIndex, source)
        val resumePrepared = startPosition == null && prepared?.matchesSelection() == true &&
            (exoPlayer.playbackState == Player.STATE_READY || exoPlayer.playbackState == Player.STATE_BUFFERING)
        try {
            if (gain != null) {
                if (!focus.regain(gain, book.bookUrl, AudioPlay.durChapterIndex, source)) return
            } else {
                // 先撤旧请求和缓冲中的播放意图，再为本次显式操作重新申请焦点。
                if (resumePrepared) {
                    exoPlayer.pause()
                    upPlayProgressJob?.cancel()
                } else {
                    stopPlayback(replacing = true)
                    position = startPosition ?: book.durChapterPos
                }
                if (!focus.start(attempt, aloudSettingsGateway.currentSettings.ignoreAudioFocus)) {
                    pause()
                    toastOnUi("未获取到音频焦点")
                    return
                }
            }
            if (!mayPlay(attempt)) return
            pause = false
            url = source
            // 页面按 PLAY 切换到暂停操作，缓冲时也要允许用户撤销播放。
            AudioPlay.status = Status.PLAY
            postEvent(EventBus.AUDIO_STATE, Status.PLAY)
            upMediaSessionPlaybackState(PlaybackStateCompat.STATE_BUFFERING)
            if (resumePrepared) {
                prepared = attempt
                exoPlayer.play()
                if (!mayPlay(attempt)) return
                // 暂停期间缓冲可能已完成，续播时不一定再收到 READY 回调。
                if (exoPlayer.playbackState == Player.STATE_READY) publishReady(attempt)
            } else {
                prepareJob = lifecycleScope.launch(Main) {
                    try {
                        if (!mayPlay(attempt)) return@launch
                        val item = AnalyzeUrl(
                            source,
                            source = AudioPlay.bookSource,
                            ruleData = book,
                            chapter = AudioPlay.durChapter,
                            coroutineContext = coroutineContext,
                        ).getMediaItem()
                        if (!mayPlay(attempt)) return@launch
                        exoPlayer.setMediaItem(item)
                        // 片头跳过仅用于从头播放。
                        val start = if (position == 0) book.getOpenCredits() * 1000L else position.toLong()
                        exoPlayer.seekTo(start)
                        if (!mayPlay(attempt)) return@launch
                        prepared = attempt
                        exoPlayer.playWhenReady = true
                        exoPlayer.prepare()
                    } catch (cancelled: CancellationException) {
                        if (focus.canPlay(attempt)) stopPlayback()
                        throw cancelled
                    } catch (error: Exception) {
                        if (focus.canPlay(attempt)) failPlayback(error)
                    }
                }
            }
            upAudioPlayNotification()
        } catch (error: Exception) {
            failPlayback(error)
        }
    }

    private fun failPlayback(error: Exception) {
        stopServicePlayback()
        AudioPlay.upLoading(false)
        AppLog.put("播放出错", error)
        toastOnUi("音频播放出错")
    }

    private fun pause(transient: AudioPlayAttempt? = null) {
        if (transient == null) focus.stop() else if (!focus.interrupt(transient)) return
        pause = true
        prepareJob?.cancel()
        upPlayProgressJob?.cancel()
        if (prepared != null) position = exoPlayer.currentPosition.toInt()
        // isPlaying 在缓冲中为 false，但 playWhenReady 仍可能为 true。
        exoPlayer.pause()
        AudioPlay.upLoading(false)
        upMediaSessionPlaybackState(PlaybackStateCompat.STATE_PAUSED)
        AudioPlay.status = Status.PAUSE
        postEvent(EventBus.AUDIO_STATE, Status.PAUSE)
        upAudioPlayNotification()
    }

    private fun stopPlayback(replacing: Boolean = false) {
        val stopped = focus.current
        focus.stop()
        prepareJob?.cancel()
        upPlayProgressJob?.cancel()
        pause = true
        prepared = null
        url = ""
        exoPlayer.pause()
        exoPlayer.stop()
        // 切换内容时页面可能已经开始加载下一章，旧请求不得清掉它的进度。
        if (!replacing && stopped?.matchesSelection() == true) AudioPlay.upLoading(false)
        upMediaSessionPlaybackState(PlaybackStateCompat.STATE_STOPPED)
        AudioPlay.status = Status.STOP
        postEvent(EventBus.AUDIO_STATE, Status.STOP)
    }

    private fun stopServicePlayback() {
        stopPlayback()
        stopSelf()
    }

    private fun changeChapter(previous: Boolean) {
        stopPlayback()
        if (previous) AudioPlay.prev() else AudioPlay.next()
    }

    /**
     * 调节进度
     */
    private fun adjustProgress(position: Int) {
        this.position = position
        exoPlayer.seekTo(position.toLong())
    }

    /**
     * 调节速度
     */
    @SuppressLint(value = ["ObsoleteSdkInt"])
    private fun upSpeed(speed: Float) {
        kotlin.runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                playSpeed = speed
                exoPlayer.setPlaybackSpeed(playSpeed)
                postEvent(EventBus.AUDIO_SPEED, playSpeed)
            }
        }
    }

    /**
     * 播放状态监控
     */
    override fun onPlaybackStateChanged(playbackState: Int) {
        super.onPlaybackStateChanged(playbackState)
        when (playbackState) {
            Player.STATE_IDLE -> {
                // 空闲
            }

            Player.STATE_BUFFERING -> {
                // 缓冲中
            }

            Player.STATE_READY -> {
                val attempt = prepared ?: return
                if (!mayPlay(attempt)) return
                publishReady(attempt)
            }

            Player.STATE_ENDED -> {
                // 结束
                if (!mayPlay(prepared ?: return)) return
                AudioPlay.playPositionChanged(exoPlayer.duration.toInt())
                changeChapter(previous = false)
            }
        }
        upAudioPlayNotification()
    }

    private fun publishReady(attempt: AudioPlayAttempt) {
        if (!exoPlayer.playWhenReady) return pause()
        AudioPlay.upLoading(false)
        applyGain(AudioPlay.book?.getAudioGain() ?: 0)
        upPlayProgress(attempt)
        postEvent(EventBus.AUDIO_SIZE, exoPlayer.duration.toInt())
        upMediaMetadata()
        AudioPlay.saveDurChapter(exoPlayer.duration)
    }

    private fun upMediaMetadata() {
        val metadata = MediaMetadataCompat.Builder()
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ART, cover)
            .putText(MediaMetadataCompat.METADATA_KEY_TITLE, AudioPlay.durChapter?.title ?: "null")
            .putText(MediaMetadataCompat.METADATA_KEY_ARTIST, AudioPlay.book?.name ?: "null")
            .putText(MediaMetadataCompat.METADATA_KEY_ALBUM, AudioPlay.book?.author ?: "null")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, exoPlayer.duration)
            .build()
        mediaSessionCompat?.setMetadata(metadata)
    }

    /**
     * 播放错误事件
     */
    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)
        stopPlayback()
        AudioPlay.upLoading(false)
        val errorMsg = "音频播放出错\n${error.errorCodeName} ${error.errorCode}"
        AppLog.put(errorMsg, error)
        toastOnUi(errorMsg)
    }

    private fun setTimer(minute: Int) {
        timeMinute = minute
        doDs()
    }

    private fun addTimer() {
        timeMinute = PlaybackTimer.addIncrement(timeMinute)
        doDs()
    }

    /**
     * 定时
     */
    private fun doDs() {
        postEvent(EventBus.AUDIO_DS, timeMinute)
        upAudioPlayNotification()
        dsJob?.cancel()
        dsJob = null
        if (timeMinute == PlaybackTimer.MIN_MINUTES) return
        dsJob = lifecycleScope.launch {
            while (isActive) {
                delay(60000)
                if (timeMinute == PlaybackTimer.MIN_MINUTES) break
                if (!pause) {
                    timeMinute--
                    if (timeMinute == PlaybackTimer.MIN_MINUTES) {
                        AudioPlay.stop()
                        postEvent(EventBus.AUDIO_DS, timeMinute)
                        break
                    }
                }
                postEvent(EventBus.AUDIO_DS, timeMinute)
                upAudioPlayNotification()
            }
        }
    }

    /**
     * 每隔1秒发送播放进度
     */
    private fun upPlayProgress(attempt: AudioPlayAttempt) {
        upPlayProgressJob?.cancel()
        val skipEnds = AudioPlay.book?.getCloseCredits() ?: 0
        upPlayProgressJob = lifecycleScope.launch(Main) {
            while (isActive && mayPlay(attempt)) {
                val durP = exoPlayer.currentPosition
                //更新buffer位置
                AudioPlay.playPositionChanged(durP.toInt())
                postEvent(EventBus.AUDIO_BUFFER_PROGRESS, exoPlayer.bufferedPosition.toInt())
                postEvent(EventBus.AUDIO_PROGRESS, AudioPlay.durChapterPos)
                postEvent(EventBus.AUDIO_SIZE, exoPlayer.duration.toInt())
                upMediaSessionPlaybackState(PlaybackStateCompat.STATE_PLAYING)
                // 片尾跳过检查
                if (skipEnds > 0) {
                    val duration = exoPlayer.duration
                    if (duration > 0 && durP >= duration - (skipEnds * 1000L)) {
                        AudioPlay.playPositionChanged(duration.toInt())
                        changeChapter(previous = false)
                        break
                    }
                }
                delay(1000.milliseconds)
            }
        }
    }

    /**
     * 应用音频增益（LoudnessEnhancer，单位 mB，范围 -6000..6000）
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    private fun applyGain(gain: Int) {
        try {
            if (gain == 0) {
                loudnessEnhancer?.release()
                loudnessEnhancer = null
                return
            }
            if (loudnessEnhancer == null) {
                loudnessEnhancer = LoudnessEnhancer(exoPlayer.audioSessionId).apply {
                    setEnabled(true)
                }
            }
            loudnessEnhancer?.setTargetGain(gain.coerceIn(-6000, 6000))
        } catch (e: Exception) {
            AppLog.put("设置音频增益失败: ${e.localizedMessage}", e)
        }
    }

    /**
     * 更新媒体状态
     */
    private fun upMediaSessionPlaybackState(state: Int) {
        mediaSessionCompat?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(MEDIA_SESSION_ACTIONS)
                .setState(state, exoPlayer.currentPosition, 1f)
                .setBufferedPosition(exoPlayer.bufferedPosition)
//                .addCustomAction(
//                    APP_ACTION_STOP,
//                    getString(R.string.stop),
//                    R.drawable.ic_stop_black_24dp
//                )
//                .addCustomAction(
//                    APP_ACTION_TIMER,
//                    getString(R.string.set_timer),
//                    R.drawable.ic_time_add_24dp
//                )
                .build()
        )
    }

    /**
     * 初始化MediaSession, 注册多媒体按钮
     */
    @SuppressLint("UnspecifiedImmutableFlag")
    private fun initMediaSession() {
        mediaSessionCompat = MediaSessionCompat(this, "readAloud")
        if (aloudSettingsGateway.currentSettings.systemMediaControlCompatibilityChange) {
            mediaSessionCompat?.setCallback(object : MediaSessionCompat.Callback() {
                override fun onSeekTo(pos: Long) {
                    position = pos.toInt()
                    exoPlayer.seekTo(pos)
                }

                override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
                    return MediaButtonReceiver.handleIntent(this@AudioPlayService, mediaButtonEvent)
                }

                override fun onPlay() = startOrResume()

                override fun onPause() = pause()

                override fun onCustomAction(action: String?, extras: Bundle?) {
                    action ?: return

                    when (action) {
                        APP_ACTION_STOP -> stopServicePlayback()
                        APP_ACTION_TIMER -> addTimer()
                    }
                }

                override fun onSkipToPrevious() {
                    super.onSkipToPrevious()
                    changeChapter(previous = true)
                }

                override fun onSkipToNext() {
                    super.onSkipToNext()
                    changeChapter(previous = false)
                }

            })
        } else {
            mediaSessionCompat?.setCallback(object : MediaSessionCompat.Callback() {
                override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
                    return MediaButtonReceiver.handleIntent(
                        this@AudioPlayService, mediaButtonEvent
                    )
                }
            })
        }
    }

    /**
     * 断开耳机监听
     */
    private fun initBroadcastReceiver() {
        broadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (AudioManager.ACTION_AUDIO_BECOMING_NOISY == intent.action) {
                    pause()
                }
            }
        }
        val intentFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        registerReceiver(broadcastReceiver, intentFilter)
    }

    /**
     * 音频焦点变化
     */
    private fun onAudioFocusChange(attempt: AudioPlayAttempt, focusChange: Int) {
        if (focus.current !== attempt) return
        if (!attempt.matchesSelection()) return stopPlayback()
        if (aloudSettingsGateway.currentSettings.ignoreAudioFocus) {
            AppLog.put("忽略音频焦点处理(有声)")
            return
        }
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> startOrResume(gain = attempt)

            AudioManager.AUDIOFOCUS_LOSS -> {
                AppLog.put("音频焦点丢失,暂停播放")
                pause()
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                AppLog.put("音频焦点暂时丢失并会很快再次获得,暂停播放")
                pause(transient = attempt)
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // 短暂丢失焦点，这种情况是被其他应用申请了短暂的焦点希望其他声音能压低音量（或者关闭声音）凸显这个声音（比如短信提示音），
                AppLog.put("音频焦点短暂丢失,不做处理")
            }
        }
    }

    private fun createNotification(): NotificationCompat.Builder {
        val nTitle: String = when {
            pause -> getString(R.string.audio_pause)
            timeMinute > PlaybackTimer.MIN_MINUTES ->
                getString(R.string.playing_timer, timeMinute)
            else -> getString(R.string.audio_play_t)
        } + ": ${AudioPlay.book?.name}"

        val nSubtitle = AudioPlay.durChapter?.title ?: getString(R.string.audio_play_s)

        val builder = NotificationCompat
            .Builder(this@AudioPlayService, AppConst.channelIdReadAloud)
            .setSmallIcon(R.drawable.ic_volume_up)
            .setSubText(getString(R.string.audio))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(nTitle)
            .setContentText(nSubtitle)
            .setContentIntent(
                activityPendingIntent(
                    MainActivity.createAudioPlayIntent(this@AudioPlayService),
                    "activity",
                )
            )
        builder.setLargeIcon(cover)
        builder.addAction(
            R.drawable.ic_skip_previous,
            getString(R.string.prev_page),
            servicePendingIntent<AudioPlayService>(IntentAction.prev)
        )
        if (pause) {
            builder.addAction(
                R.drawable.ic_play,
                getString(R.string.resume),
                servicePendingIntent<AudioPlayService>(IntentAction.resume)
            )
        } else {
            builder.addAction(
                R.drawable.ic_pause,
                getString(R.string.legado_md3_pause),
                servicePendingIntent<AudioPlayService>(IntentAction.pause)
            )
        }
        builder.addAction(
            R.drawable.ic_skip_next,
            getString(R.string.next_page),
            servicePendingIntent<AudioPlayService>(IntentAction.next)
        )
        builder.addAction(
            R.drawable.ic_stop_black_24dp,
            getString(R.string.stop),
            servicePendingIntent<AudioPlayService>(IntentAction.stop)
        )
        builder.addAction(
            R.drawable.ic_time_add_24dp,
            getString(R.string.set_timer),
            servicePendingIntent<AudioPlayService>(IntentAction.addTimer)
        )
        builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        builder.setStyle(choiceMediaStyle())
        return builder
    }

    private fun choiceMediaStyle(): androidx.media.app.NotificationCompat.MediaStyle {
        val mediaStyle = androidx.media.app.NotificationCompat.MediaStyle()
        mediaStyle.setShowActionsInCompactView(1,2,4)
        if (aloudSettingsGateway.currentSettings.systemMediaControlCompatibilityChange) {
            //fix #4090 android 14 can not show play control in lock screen
            mediaStyle.setMediaSession(mediaSessionCompat?.sessionToken)
        }
        return mediaStyle
    }

    private fun upAudioPlayNotification() {
        upNotificationJob = execute {
            try {
                val notification = createNotification()
                notificationManager.notify(NotificationId.AudioPlayService, notification.build())
            } catch (e: Exception) {
                AppLog.put("创建音频播放通知出错,${e.localizedMessage}", e, true)
            }
        }
    }

    /**
     * 更新通知
     */
    override fun startForegroundNotification() {
        try {
            val notification = createNotification()
            startForeground(NotificationId.AudioPlayService, notification.build())
        } catch (e: Exception) {
            AppLog.put("创建音频播放通知出错,${e.localizedMessage}", e, true)
            //创建通知出错不结束服务就会崩溃,服务必须绑定通知
            stopSelf()
        }
    }

}
