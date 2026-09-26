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
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.PowerManager
import android.graphics.drawable.Icon
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
    private lateinit var wakeLock: PowerManager.WakeLock
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isMusic()) player.setPaused(true)
        }
    }

    override fun onCreate() {
        super.onCreate()
        player = PlayerSession.getInstance(this)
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
                    if (player.state.value.presentation == PlayerPresentation.AUDIO_ONLY) player.setPaused(true)
                }
            }.build()
        mediaSession = MediaSession(this, "Kiyori Music").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if (isMusic()) player.resumeMusic() }
                override fun onPause() { if (isMusic()) player.setPaused(true) }
                override fun onStop() { if (isMusic()) player.stopMusic() }
                override fun onSkipToNext() { if (isMusic()) player.playNext() }
                override fun onSkipToPrevious() { if (isMusic()) player.playPrevious() }
                override fun onSeekTo(pos: Long) { if (isMusic() && pos >= 0) player.seekTo(pos / 1000.0) }
            })
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "音乐播放", NotificationManager.IMPORTANCE_LOW))
        ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(NOTIFICATION_ID, notification(player.state.value))
        } catch (error: RuntimeException) {
            player.onMusicServiceFailure("系统不允许启动音乐前台服务，请在前台重试")
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!isMusic()) { stopSelf(); return START_NOT_STICKY }
        mediaSession.isActive = true
        when (intent?.action) {
            "pause" -> player.setPaused(true)
            "stop" -> player.stopMusic()
            "next" -> player.playNext()
            "previous" -> player.playPrevious()
            else -> {
                if (intent?.hasExtra("request") != true) player.resumeMusic()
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
                player.state.collect { state ->
                    if (!isMusic()) {
                        mediaSession.isActive = false
                        if (wakeLock.isHeld) wakeLock.release()
                        stopSelf()
                        return@collect
                    }
                    if (!state.paused && state.error == null) {
                        if (!wakeLock.isHeld) wakeLock.acquire()
                    } else {
                        if (wakeLock.isHeld) wakeLock.release()
                        if (hasFocus) { audio.abandonAudioFocusRequest(focus); hasFocus = false }
                    }
                    val playback = when {
                        state.error != null -> PlaybackState.STATE_ERROR
                        state.paused -> PlaybackState.STATE_PAUSED
                        state.loading || state.buffering -> PlaybackState.STATE_BUFFERING
                        else -> PlaybackState.STATE_PLAYING
                    }
                    mediaSession.setPlaybackState(PlaybackState.Builder().setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP or
                            PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    ).setState(playback, (state.positionSeconds * 1000).toLong(), if (state.paused) 0f else 1f).build())
                    mediaSession.setMetadata(MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, state.request?.title)
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, state.request?.artist)
                        .putLong(MediaMetadata.METADATA_KEY_DURATION, (state.durationSeconds * 1000).toLong()).build())
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(state))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun isMusic() = player.state.value.presentation == PlayerPresentation.AUDIO_ONLY

    private fun notification(state: PlayerSessionState): Notification {
        fun action(id: String) = PendingIntent.getService(this, id.hashCode(), Intent(this, MusicPlaybackService::class.java).setAction(id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        fun icon(resource: Int) = Icon.createWithResource(this, resource)
        return Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(state.request?.title ?: "Kiyori 音乐")
            .setContentText(state.error ?: state.request?.artist ?: "音乐播放")
            .setContentIntent(launch?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) })
            .setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(icon(android.R.drawable.ic_media_previous), "上一首", action("previous")).build())
            .addAction(Notification.Action.Builder(icon(if (state.paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause),
                if (state.paused) "播放" else "暂停", action(if (state.paused) "play" else "pause")).build())
            .addAction(Notification.Action.Builder(icon(android.R.drawable.ic_media_next), "下一首", action("next")).build())
            .addAction(Notification.Action.Builder(icon(android.R.drawable.ic_menu_close_clear_cancel), "停止", action("stop")).build())
            .setStyle(Notification.MediaStyle().setMediaSession(mediaSession.sessionToken).setShowActionsInCompactView(0, 1, 2)).build()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        if (isMusic()) player.setPaused(true)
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
