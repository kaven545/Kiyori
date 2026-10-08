package com.ai.assistance.operit.core.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.kiyori.runtime.player.MusicDesktopLyrics
import com.kiyori.runtime.player.MusicNotificationContent
import com.kiyori.runtime.player.MusicSystemMetadata
import com.kiyori.runtime.player.MusicSystemStatus
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.canNext
import com.kiyori.runtime.player.canPrevious
import com.kiyori.runtime.player.projectMusicSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** 系统媒体控制只投影 PlayerSession，不持有播放器或第二份队列。 */
internal class MusicPlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: PlayerSession
    private lateinit var mediaSession: MediaSession
    private lateinit var audio: AudioManager
    private lateinit var focus: AudioFocusRequest
    private var hasFocus = false
    private var started = false
    private var desktopLyrics: MusicDesktopLyrics? = null
    private var lastNotification: MusicNotificationContent? = null
    private var lastMetadata: MusicSystemMetadata? = null
    private lateinit var wakeLock: PowerManager.WakeLock
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isMusic()) player.pauseMusic()
        }
    }

    override fun onCreate() {
        super.onCreate()
        player = PlayerSession.getInstance(this)
        desktopLyrics = MusicDesktopLyrics(this, player, scope).also { it.start() }
        audio = getSystemService(AudioManager::class.java)
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Kiyori:MusicPlayback").apply { setReferenceCounted(false) }
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setWillPauseWhenDucked(true)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener { change ->
                if (change != AudioManager.AUDIOFOCUS_GAIN) {
                    // 包括 duck 都暂停，恢复须显式操作，避免焦点恢复覆盖用户暂停。
                    hasFocus = false
                    audio.abandonAudioFocusRequest(focus)
                    if (isMusic()) player.pauseMusic()
                }
            }.build()
        mediaSession = MediaSession(this, "Kiyori Music").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if (projection().controls.canPlay) player.resumeMusic() }
                override fun onPause() { if (projection().controls.canPause) player.pauseMusic() }
                override fun onStop() { if (isMusic()) player.stopMusic() }
                override fun onSkipToNext() { if (projection().controls.canNext) player.playNext() }
                override fun onSkipToPrevious() { if (projection().controls.canPrevious) player.playPrevious() }
                override fun onSeekTo(pos: Long) { if (projection().controls.canSeek && pos >= 0) player.seekTo(pos / 1000.0) }
            })
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "音乐播放", NotificationManager.IMPORTANCE_LOW))
        ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initial = projection()
        try {
            startForeground(NOTIFICATION_ID, notification(initial.notification))
            lastNotification = initial.notification
        } catch (error: RuntimeException) {
            // 迟到的服务启动失败不能撤销用户之后发起的另一首播放。
            if (intent?.hasExtra("request") != true || player.acceptsMusicPlayRequest(intent.getLongExtra("request", -1))) {
                player.onMusicServiceFailure("系统不允许启动音乐前台服务，请在前台重试")
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!isMusic()) { stopSelf(); return START_NOT_STICKY }
        mediaSession.isActive = true
        when (intent?.action) {
            "pause" -> if (projection().controls.canPause) player.pauseMusic()
            "stop" -> player.stopMusic()
            "next" -> if (projection().controls.canNext) player.playNext()
            "previous" -> if (projection().controls.canPrevious) player.playPrevious()
            else -> {
                if (intent?.hasExtra("request") != true) { if (projection().controls.canPlay) player.resumeMusic() }
                else {
                    val request = intent.getLongExtra("request", -1)
                    if (player.acceptsMusicPlayRequest(request)) {
                        hasFocus = hasFocus || audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                        if (hasFocus) player.onMusicServiceReady(request)
                        else player.onMusicServiceFailure("未获得音频焦点，请稍后点击播放")
                    }
                }
            }
        }
        if (!started) {
            started = true
            scope.launch {
                combine(player.state, player.music, ::projectMusicSystem).distinctUntilChanged().collect { projected ->
                    if (!projected.active) {
                        mediaSession.isActive = false
                        if (wakeLock.isHeld) wakeLock.release()
                        stopSelf()
                        return@collect
                    }
                    if (projected.needsWakeLock) {
                        if (!wakeLock.isHeld) wakeLock.acquire()
                    } else {
                        if (wakeLock.isHeld) wakeLock.release()
                        if (hasFocus) { audio.abandonAudioFocusRequest(focus); hasFocus = false }
                    }
                    val playback = when (projected.status) {
                        MusicSystemStatus.INACTIVE -> PlaybackState.STATE_NONE
                        MusicSystemStatus.CONNECTING -> PlaybackState.STATE_CONNECTING
                        MusicSystemStatus.BUFFERING -> PlaybackState.STATE_BUFFERING
                        MusicSystemStatus.PLAYING -> PlaybackState.STATE_PLAYING
                        MusicSystemStatus.PAUSED -> PlaybackState.STATE_PAUSED
                        MusicSystemStatus.ERROR -> PlaybackState.STATE_ERROR
                    }
                    val controls = projected.controls
                    var actions = PlaybackState.ACTION_STOP or PlaybackState.ACTION_PLAY_PAUSE
                    if (controls.canPlay) actions = actions or PlaybackState.ACTION_PLAY
                    if (controls.canPause) actions = actions or PlaybackState.ACTION_PAUSE
                    if (controls.canSeek) actions = actions or PlaybackState.ACTION_SEEK_TO
                    if (controls.canNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
                    if (controls.canPrevious) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    mediaSession.setPlaybackState(PlaybackState.Builder().setActions(actions)
                        .setState(playback, projected.positionMillis, projected.speed)
                        .setErrorMessage(projected.error).build())
                    if (lastMetadata != projected.metadata) {
                        lastMetadata = projected.metadata
                        mediaSession.setMetadata(MediaMetadata.Builder()
                            .putString(MediaMetadata.METADATA_KEY_TITLE, projected.metadata.title)
                            .putString(MediaMetadata.METADATA_KEY_ARTIST, projected.metadata.artist)
                            .putLong(MediaMetadata.METADATA_KEY_DURATION, projected.metadata.durationMillis).build())
                    }
                    if (lastNotification != projected.notification) {
                        lastNotification = projected.notification
                        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(projected.notification))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun projection() = projectMusicSystem(player.state.value, player.music.value)
    private fun isMusic() = projection().active

    private fun notification(content: MusicNotificationContent): Notification {
        fun action(id: String) = PendingIntent.getService(this, id.hashCode(), Intent(this, MusicPlaybackService::class.java).setAction(id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val launch = Intent(this, com.ai.assistance.operit.ui.main.MainActivity::class.java)
            .setAction(com.ai.assistance.operit.ui.main.MainActivity.ACTION_OPEN_KIYORI_MUSIC)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val builder = Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(content.title).setContentText(content.subtitle)
            .setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
        var count = 0
        fun add(icon: Int, title: String, id: String) {
            builder.addAction(Notification.Action.Builder(Icon.createWithResource(this, icon), title, action(id)).build())
            count++
        }
        val controls = content.controls
        if (controls.canPrevious) add(android.R.drawable.ic_media_previous, "上一首", "previous")
        if (controls.canPause) add(android.R.drawable.ic_media_pause, "暂停", "pause")
        else if (controls.canPlay) add(android.R.drawable.ic_media_play, "播放", "play")
        if (controls.canNext) add(android.R.drawable.ic_media_next, "下一首", "next")
        add(android.R.drawable.ic_menu_close_clear_cancel, "停止", "stop")
        return builder.setStyle(Notification.MediaStyle().setMediaSession(mediaSession.sessionToken)
            .setShowActionsInCompactView(*(0 until minOf(3, count)).toList().toIntArray())).build()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        desktopLyrics?.close()
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        if (isMusic()) player.pauseMusic()
        unregisterReceiver(noisy)
        audio.abandonAudioFocusRequest(focus)
        mediaSession.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "kiyori_music"
        private const val NOTIFICATION_ID = 7301
        fun requestPlayback(context: Context, request: Long) {
            ContextCompat.startForegroundService(context, Intent(context, MusicPlaybackService::class.java).setAction("play").putExtra("request", request))
        }
    }
}
