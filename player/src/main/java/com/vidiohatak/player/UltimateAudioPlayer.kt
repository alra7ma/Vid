package com.vidiohatak.player

import android.graphics.BitmapFactory
import android.media.audiofx.Equalizer
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AudioEqPreset
import com.vidiohatak.domain.RepeatModeOption
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun UltimateAudioPlayer(
    playlist: List<PlaylistTrackItem>,
    initialIndex: Int = 0,
    savedPositionForUri: (String) -> Long = { 0L },
    onSavePlaybackPosition: (uri: String, positionMs: Long, durationMs: Long) -> Unit = { _, _, _ -> },
    onAddToLocalPlaylist: (uri: String) -> Unit = {},
    onCurrentTrackChanged: (PlaylistTrackItem) -> Unit = {},
    onMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var currentIndex by remember(playlist, initialIndex) {
        mutableIntStateOf(initialIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0)))
    }
    val currentTrack = playlist.getOrNull(currentIndex) ?: PlaylistTrackItem(uri = "", title = "ملف صوتي")

    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var volumeLevel by remember { mutableFloatStateOf(1f) }
    var isMuted by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf(RepeatModeOption.OFF) }
    var shuffleEnabled by remember { mutableStateOf(false) }
    var sleepTimerRemainingSec by remember { mutableLongStateOf(0L) }
    var metadata by remember { mutableStateOf(AudioTrackMetadata(title = currentTrack.title)) }
    var playerError by remember { mutableStateOf<String?>(null) }

    var showEqDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }
    var selectedEqPreset by remember { mutableStateOf(AudioEqPreset.FLAT) }
    val bandRatios = remember { mutableStateListOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f) }
    var hardwareEq by remember { mutableStateOf<Equalizer?>(null) }
    var eqBandFreqs by remember { mutableStateOf(listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")) }

    val exoPlayer = remember(context) {
        runCatching { ExoPlayer.Builder(context).build() }
            .onFailure { err ->
                playerError = "تعذر تهيئة مشغل الصوت: ${err.localizedMessage ?: err.javaClass.simpleName}"
            }
            .getOrNull()
    }

    val coverBitmap = remember(metadata.embeddedArt) {
        metadata.embeddedArt?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    LaunchedEffect(exoPlayer, currentTrack.uri) {
        val player = exoPlayer ?: return@LaunchedEffect
        if (currentTrack.uri.isBlank()) return@LaunchedEffect
        playerError = null
        onCurrentTrackChanged(currentTrack)
        runCatching {
            metadata = extractAudioMetadata(context, currentTrack.uri, currentTrack.title)
            val resumePos = savedPositionForUri(currentTrack.uri)
            player.setMediaItem(MediaItem.fromUri(Uri.parse(currentTrack.uri)))
            if (resumePos > 2_000L) {
                player.seekTo(resumePos)
                positionMs = resumePos
            }
            player.prepare()
            player.playWhenReady = true
        }.onFailure { err ->
            val msg = "تعذر تحميل الملف الصوتي: ${err.localizedMessage ?: err.javaClass.simpleName}"
            playerError = msg
            onMessage(msg)
        }
    }

    fun applyEqualizerToAudioSession(sessionId: Int) {
        if (sessionId == 0) return
        runCatching {
            if (hardwareEq == null) {
                val eq = Equalizer(0, sessionId).apply { enabled = true }
                hardwareEq = eq
                val n = eq.numberOfBands.toInt().coerceAtMost(5)
                eqBandFreqs = (0 until n).map { b ->
                    val hz = eq.getCenterFreq(b.toShort()) / 1000
                    if (hz >= 1000) "${hz / 1000}kHz" else "${hz}Hz"
                }
            }
            hardwareEq?.let { eq ->
                val range = eq.bandLevelRange
                val min = range[0].toInt()
                val max = range[1].toInt()
                val n = eq.numberOfBands.toInt().coerceAtMost(bandRatios.size)
                for (b in 0 until n) {
                    val ratio = bandRatios[b].coerceIn(0f, 1f)
                    val level = (min + ratio * (max - min)).toInt().toShort()
                    eq.setBandLevel(b.toShort(), level)
                }
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val player = exoPlayer
        if (player == null) {
            onDispose {
                runCatching { hardwareEq?.release() }
                hardwareEq = null
            }
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                    if (!playing && currentTrack.uri.isNotBlank()) {
                        onSavePlaybackPosition(
                            currentTrack.uri,
                            player.currentPosition.coerceAtLeast(0L),
                            player.duration.coerceAtLeast(0L)
                        )
                    }
                }

                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    applyEqualizerToAudioSession(audioSessionId)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        durationMs = player.duration.coerceAtLeast(0L)
                        applyEqualizerToAudioSession(player.audioSessionId)
                    } else if (playbackState == Player.STATE_ENDED) {
                        onSavePlaybackPosition(currentTrack.uri, 0L, durationMs)
                        when (repeatMode) {
                            RepeatModeOption.ONE -> {
                                player.seekTo(0L)
                                player.play()
                            }
                            RepeatModeOption.ALL -> {
                                currentIndex = if (shuffleEnabled && playlist.size > 1) {
                                    (playlist.indices - currentIndex).random()
                                } else {
                                    (currentIndex + 1) % playlist.size.coerceAtLeast(1)
                                }
                            }
                            RepeatModeOption.OFF -> {
                                if (shuffleEnabled && playlist.size > 1) {
                                    currentIndex = (playlist.indices - currentIndex).random()
                                } else if (currentIndex < playlist.lastIndex) {
                                    currentIndex++
                                }
                            }
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    val msg = "تعذر تشغيل الملف الصوتي: ${error.localizedMessage ?: error.errorCodeName}"
                    playerError = msg
                    onMessage(msg)
                }
            }
            player.addListener(listener)
            onDispose {
                if (currentTrack.uri.isNotBlank()) {
                    runCatching {
                        onSavePlaybackPosition(
                            currentTrack.uri,
                            player.currentPosition.coerceAtLeast(0L),
                            player.duration.coerceAtLeast(0L)
                        )
                    }
                }
                runCatching { player.removeListener(listener) }
                runCatching { hardwareEq?.release() }
                hardwareEq = null
                runCatching { player.release() }
            }
        }
    }

    // Position ticker & Sleep Timer countdown
    LaunchedEffect(exoPlayer, currentTrack.uri, isPlaying) {
        val player = exoPlayer ?: return@LaunchedEffect
        var tick = 0
        while (true) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            positionMs = pos
            if (durationMs <= 0L) durationMs = player.duration.coerceAtLeast(0L)
            tick++
            if (tick % 4 == 0 && isPlaying && currentTrack.uri.isNotBlank()) {
                onSavePlaybackPosition(currentTrack.uri, pos, durationMs)
            }
            if (tick % 2 == 0 && sleepTimerRemainingSec > 0L) {
                sleepTimerRemainingSec--
                if (sleepTimerRemainingSec == 0L) {
                    player.pause()
                    onMessage("انتهى مؤقت الإيقاف؛ تم إيقاف التشغيل الصوتي.")
                }
            }
            delay(500L)
        }
    }

    if (showEqDialog) {
        AlertDialog(
            onDismissRequest = { showEqDialog = false },
            title = { Text("معادل الصوت (Equalizer)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AudioEqPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = selectedEqPreset == preset,
                                onClick = {
                                    selectedEqPreset = preset
                                    preset.gainsDbRatio.forEachIndexed { i, v ->
                                        if (i < bandRatios.size) bandRatios[i] = v
                                    }
                                    exoPlayer?.let { applyEqualizerToAudioSession(it.audioSessionId) }
                                },
                                label = { Text(preset.labelAr) }
                            )
                        }
                    }
                    bandRatios.forEachIndexed { idx, value ->
                        Column {
                            Text(
                                text = "${eqBandFreqs.getOrElse(idx) { "نطاق ${idx + 1}" }} • ${((value - 0.5f) * 24).toInt()} dB",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = value.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f,
                                onValueChange = { next ->
                                    selectedEqPreset = AudioEqPreset.CUSTOM
                                    bandRatios[idx] = next
                                    exoPlayer?.let { applyEqualizerToAudioSession(it.audioSessionId) }
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showEqDialog = false }) { Text("تطبيق") } }
        )
    }

    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("مؤقت الإيقاف التلقائي") },
            text = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "إيقاف المؤقت", 5 to "5 دقائق", 15 to "15 دقيقة", 30 to "30 دقيقة", 60 to "60 دقيقة").forEach { (mins, label) ->
                        FilterChip(
                            selected = (mins == 0 && sleepTimerRemainingSec == 0L) || (mins > 0 && sleepTimerRemainingSec in 1..(mins * 60L)),
                            onClick = {
                                sleepTimerRemainingSec = mins * 60L
                                showSleepDialog = false
                                onMessage(if (mins == 0) "تم إلغاء مؤقت الإيقاف." else "سيتم إيقاف الصوت بعد $label.")
                            },
                            label = { Text(label) }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepDialog = false }) { Text("إغلاق") } }
        )
    }

    if (showQueueDialog) {
        AlertDialog(
            onDismissRequest = { showQueueDialog = false },
            title = { Text("قائمة الصوتيات (${playlist.size})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    playlist.forEachIndexed { idx, item ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (idx == currentIndex) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            onClick = {
                                currentIndex = idx
                                showQueueDialog = false
                            }
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(Formatters.wrapLtr("${idx + 1}. "), fontWeight = FontWeight.Bold)
                                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { onAddToLocalPlaylist(currentTrack.uri) }) { Text("حفظ في قائمة") }
                    TextButton(onClick = { showQueueDialog = false }) { Text("إغلاق") }
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Album Cover Art + Metadata Card
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(160.dp)
                ) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = "غلاف الألبوم",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp))
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.MusicNote,
                                contentDescription = "أيقونة صوتية",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(64.dp)
                            )
                        }
                    }
                }

                Text(
                    text = metadata.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val artistAlbum = listOfNotNull(metadata.artist, metadata.album).joinToString(" • ")
                if (artistAlbum.isNotBlank()) {
                    Text(
                        text = artistAlbum,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val techInfo = buildList {
                    metadata.mimeType?.let { add(Formatters.wrapLtr(it.substringAfter('/').uppercase())) }
                    metadata.bitrateBps?.takeIf { it > 0 }?.let { add(Formatters.wrapLtr("${it / 1000} kbps")) }
                    metadata.sampleRateHz?.takeIf { it > 0 }?.let { add(Formatters.wrapLtr("$it Hz")) }
                }.joinToString(" • ")
                if (techInfo.isNotBlank()) {
                    Text(techInfo, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        playerError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Slider(
            value = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f else 0f,
            onValueChange = { fraction ->
                if (durationMs > 0L) {
                    val target = (fraction * durationMs).toLong()
                    positionMs = target
                    exoPlayer?.seekTo(target)
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("player_seek_slider")
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(Formatters.formatDurationMs(positionMs), style = MaterialTheme.typography.labelMedium)
            if (sleepTimerRemainingSec > 0L) {
                Text(
                    "مؤقت الإيقاف: ${Formatters.formatDurationMs(sleepTimerRemainingSec * 1000L)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(Formatters.formatDurationMs(durationMs), style = MaterialTheme.typography.labelMedium)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { shuffleEnabled = !shuffleEnabled },
                modifier = Modifier.testTag("audio_shuffle_button")
            ) {
                Icon(
                    Icons.Default.Shuffle,
                    contentDescription = "ترتيب عشوائي",
                    tint = if (shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    if (currentIndex > 0) currentIndex-- else exoPlayer?.seekTo(0L)
                },
                modifier = Modifier.testTag("player_previous")
            ) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "المقطع السابق")
            }
            IconButton(
                onClick = { exoPlayer?.let { it.seekTo((it.currentPosition - 10_000L).coerceAtLeast(0L)) } },
                modifier = Modifier.testTag("player_rewind_10")
            ) {
                Icon(Icons.Default.Replay10, contentDescription = "ترجيع 10 ثوان")
            }
            FilledTonalIconButton(
                onClick = { exoPlayer?.let { if (it.isPlaying) it.pause() else it.play() } },
                modifier = Modifier.size(56.dp).testTag("player_play_pause")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل"
                )
            }
            IconButton(
                onClick = { exoPlayer?.let { it.seekTo(it.currentPosition + 10_000L) } },
                modifier = Modifier.testTag("player_forward_10")
            ) {
                Icon(Icons.Default.Forward10, contentDescription = "تقديم 10 ثوان")
            }
            IconButton(
                onClick = {
                    if (currentIndex < playlist.lastIndex) currentIndex++ else if (playlist.isNotEmpty()) currentIndex = 0
                },
                enabled = playlist.isNotEmpty(),
                modifier = Modifier.testTag("player_next")
            ) {
                Icon(Icons.Default.SkipNext, contentDescription = "المقطع التالي")
            }
            IconButton(
                onClick = {
                    val modes = RepeatModeOption.entries
                    repeatMode = modes[(modes.indexOf(repeatMode) + 1) % modes.size]
                },
                modifier = Modifier.testTag("audio_repeat_button")
            ) {
                Icon(
                    imageVector = if (repeatMode == RepeatModeOption.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    contentDescription = repeatMode.labelAr,
                    tint = if (repeatMode != RepeatModeOption.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(
                onClick = { showEqDialog = true },
                leadingIcon = { Icon(Icons.Default.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Equalizer (${selectedEqPreset.labelAr})") },
                modifier = Modifier.testTag("audio_equalizer_chip")
            )
            AssistChip(
                onClick = { showSleepDialog = true },
                leadingIcon = { Icon(Icons.Default.Bedtime, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(if (sleepTimerRemainingSec > 0) "مؤقت نشط" else "مؤقت الإيقاف") },
                modifier = Modifier.testTag("audio_sleep_timer_chip")
            )
            AssistChip(
                onClick = { showQueueDialog = true },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("قائمة الصوت (${playlist.size})") }
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = {
                isMuted = !isMuted
                exoPlayer?.volume = if (isMuted) 0f else volumeLevel
            }) {
                Icon(
                    if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = "الصوت"
                )
            }
            Slider(
                value = (if (isMuted) 0f else volumeLevel).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f,
                onValueChange = {
                    volumeLevel = it
                    isMuted = it <= 0.01f
                    exoPlayer?.volume = it
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}
