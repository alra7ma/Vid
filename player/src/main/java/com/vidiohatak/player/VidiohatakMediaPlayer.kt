package com.vidiohatak.player

import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.vidiohatak.core.Formatters
import kotlinx.coroutines.delay

@kotlin.OptIn(ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@Composable
fun VidiohatakMediaPlayer(
    mediaUri: String,
    title: String,
    isAudioOnly: Boolean,
    modifier: Modifier = Modifier,
    initialPositionMs: Long = 0L,
    seekRequest: Pair<Int, Long>? = null,
    loopEnabled: Boolean = false,
    loopStartMs: Long? = null,
    loopEndMs: Long? = null,
    onPositionChanged: (Long) -> Unit = {},
    onError: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    var isMuted by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var playerError by remember { mutableStateOf<String?>(null) }

    val exoPlayer: ExoPlayer? = remember(context) {
        runCatching { ExoPlayer.Builder(context).build() }
            .onFailure {
                val msg = "تعذر تهيئة المشغل على هذا الجهاز"
                playerError = msg
                onError(msg)
            }
            .getOrNull()
    }

    LaunchedEffect(mediaUri, exoPlayer) {
        val player = exoPlayer ?: return@LaunchedEffect
        playerError = null
        runCatching {
            val item = MediaItem.fromUri(Uri.parse(mediaUri))
            player.setMediaItem(item)
            if (initialPositionMs > 0L) {
                player.seekTo(initialPositionMs)
            }
            player.prepare()
            player.playWhenReady = true
        }.onFailure { err ->
            val msg = "تعذر تحميل الملف: ${err.localizedMessage ?: "غير مدعوم"}"
            playerError = msg
            onError(msg)
        }
    }

    LaunchedEffect(seekRequest, exoPlayer) {
        val req = seekRequest ?: return@LaunchedEffect
        val player = exoPlayer ?: return@LaunchedEffect
        runCatching {
            player.seekTo(req.second.coerceAtLeast(0L))
            positionMs = req.second.coerceAtLeast(0L)
        }
    }

    DisposableEffect(exoPlayer) {
        val player = exoPlayer
        if (player == null) {
            return@DisposableEffect onDispose {}
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    durationMs = player.duration.coerceAtLeast(0L)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val msg = "تعذر التشغيل: ${error.localizedMessage ?: error.errorCodeName}"
                playerError = msg
                onError(msg)
            }
        }
        player.addListener(listener)
        onDispose {
            runCatching { player.removeListener(listener) }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(isPlaying, exoPlayer, loopEnabled, loopStartMs, loopEndMs) {
        val player = exoPlayer ?: return@LaunchedEffect
        while (true) {
            val currentPos = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(positionMs)
            positionMs = currentPos
            onPositionChanged(currentPos)
            if (loopEnabled && loopStartMs != null && loopEndMs != null && loopEndMs > loopStartMs + 250L && currentPos >= loopEndMs) {
                runCatching { player.seekTo(loopStartMs) }
                positionMs = loopStartMs
            }
            if (durationMs <= 0L) {
                durationMs = runCatching { player.duration.coerceAtLeast(0L) }.getOrDefault(0L)
            }
            delay(250L)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (!isAudioOnly && exoPlayer != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { ctx: Context ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { view -> view.player = exoPlayer },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (isPlaying) "قيد التشغيل الصوتي" else "متوقف مؤقتاً",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        playerError?.let { err ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = err,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(Modifier.height(12.dp))

        val sliderProgress = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        } else 0f

        Slider(
            value = sliderProgress,
            onValueChange = { fraction ->
                if (durationMs > 0L) {
                    val target = (fraction.coerceIn(0f, 1f) * durationMs).toLong()
                    positionMs = target
                    runCatching { exoPlayer?.seekTo(target) }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_seek_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = Formatters.formatDurationMs(positionMs),
                style = MaterialTheme.typography.labelMedium
            )
            Text(
                text = Formatters.formatDurationMs(durationMs),
                style = MaterialTheme.typography.labelMedium
            )
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    exoPlayer?.let { p ->
                        runCatching { p.seekTo((p.currentPosition - 10_000L).coerceAtLeast(0L)) }
                    }
                },
                modifier = Modifier.testTag("player_rewind_10")
            ) {
                Icon(Icons.Default.Replay10, contentDescription = "ترجيع 10 ثوان")
            }

            FilledTonalIconButton(
                onClick = {
                    exoPlayer?.let { p ->
                        runCatching { if (p.isPlaying) p.pause() else p.play() }
                    }
                },
                modifier = Modifier.testTag("player_play_pause")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل"
                )
            }

            IconButton(
                onClick = {
                    exoPlayer?.let { p ->
                        runCatching { p.seekTo(p.currentPosition + 10_000L) }
                    }
                },
                modifier = Modifier.testTag("player_forward_10")
            ) {
                Icon(Icons.Default.Forward10, contentDescription = "تقديم 10 ثوان")
            }

            IconButton(
                onClick = {
                    isMuted = !isMuted
                    runCatching { exoPlayer?.volume = if (isMuted) 0f else 1f }
                },
                modifier = Modifier.testTag("player_mute")
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = if (isMuted) "إلغاء كتم الصوت" else "كتم الصوت"
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Default.Speed, contentDescription = "سرعة التشغيل", tint = MaterialTheme.colorScheme.primary)
            listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { rate ->
                FilterChip(
                    selected = speed == rate,
                    onClick = {
                        speed = rate
                        runCatching { exoPlayer?.setPlaybackSpeed(rate) }
                    },
                    label = { Text(Formatters.wrapLtr("${rate}x")) }
                )
            }
        }
    }
}
