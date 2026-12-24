package com.kiyori.ui.speech

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriSlider
import com.kiyori.ui.components.LocalIsCurrentScreen
import kotlinx.coroutines.delay

/** 仅试听已完成的本地文件；离页、进入后台和文件替换立即释放播放归属。 */
@Composable
internal fun TtsAudioPreview(artifact: TtsArtifact, enabled: Boolean, onExport: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current = LocalIsCurrentScreen.current
    val player = remember(artifact.file, lifecycle) {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).setUsage(C.USAGE_MEDIA).build(), true)
            setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(artifact.file))); prepare()
        }
    }
    var playing by remember(artifact.file) { mutableStateOf(false) }
    var position by remember(artifact.file) { mutableLongStateOf(0) }
    var duration by remember(artifact.file) { mutableLongStateOf(0) }
    var error by remember(artifact.file) { mutableStateOf(false) }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) {
                duration = player.duration.coerceAtLeast(0)
                position = player.currentPosition.coerceAtLeast(0)
            }
            override fun onPlayerError(failure: androidx.media3.common.PlaybackException) { error = true }
        }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.pause() }
        player.addListener(listener); lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); player.removeListener(listener); player.release() }
    }
    LaunchedEffect(current, enabled) { if (!current || !enabled) player.pause() }
    LaunchedEffect(player, playing) {
        position = player.currentPosition.coerceAtLeast(0)
        duration = player.duration.coerceAtLeast(0)
        while (playing) {
            delay(250)
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
        }
    }
    val size by produceState(0L, artifact.file) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { artifact.file.length() / 1024 }
    }
    Text(stringResource(R.string.ki_voice_info, artifact.profileName, artifact.characters, artifact.file.extension.uppercase(), size),
        style = MaterialTheme.typography.bodySmall)
    if (error) Text(stringResource(R.string.ki_voice_preview_failed), color = MaterialTheme.colorScheme.error)
    KiyoriSlider(
        value = position.toFloat().coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
        onValueChange = { val target = it.toLong(); position = target; player.seekTo(target) },
        valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
        enabled = enabled && duration > 0,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        "${position / 1000 / 60}:${(position / 1000 % 60).toString().padStart(2, '0')} / ${duration / 1000 / 60}:${(duration / 1000 % 60).toString().padStart(2, '0')}",
        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall).copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = {
            if (playing) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() }
        }, enabled = enabled && !error, shape = KiyoriUiShapes.control) { Text(stringResource(if (playing) R.string.ki_voice_pause else R.string.ki_voice_listen)) }
        Button(onClick = onExport, enabled = enabled, shape = KiyoriUiShapes.control) { Text(stringResource(R.string.ki_voice_export)) }
    }
}
