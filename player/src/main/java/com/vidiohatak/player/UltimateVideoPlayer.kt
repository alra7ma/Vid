package com.vidiohatak.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.MediaBookmark
import com.vidiohatak.domain.PlayerAspectMode
import com.vidiohatak.domain.PlayerSpeedPresets
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun UltimateVideoPlayer(
    playlist: List<PlaylistTrackItem>,
    initialIndex: Int = 0,
    initialSeekMs: Long? = null,
    savedPositionForUri: (String) -> Long = { 0L },
    bookmarksForUri: (String) -> List<MediaBookmark> = { emptyList() },
    onSavePlaybackPosition: (uri: String, positionMs: Long, durationMs: Long) -> Unit = { _, _, _ -> },
    onAddBookmark: (uri: String, label: String, positionMs: Long) -> Unit = { _, _, _ -> },
    onDeleteBookmark: (bookmarkId: String) -> Unit = {},
    onAddToLocalPlaylist: (uri: String) -> Unit = {},
    onCurrentTrackChanged: (PlaylistTrackItem) -> Unit = {},
    onMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var currentIndex by remember(playlist, initialIndex) {
        mutableIntStateOf(initialIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0)))
    }
    val currentTrack = playlist.getOrNull(currentIndex) ?: PlaylistTrackItem(uri = "", title = "فيديو")

    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var isMuted by remember { mutableStateOf(false) }
    var volumeLevel by remember { mutableFloatStateOf(1.0f) }
    var brightnessLevel by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it in 0.05f..1f } ?: 0.7f
        )
    }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var aspectMode by remember { mutableStateOf(PlayerAspectMode.FIT) }
    var isFullscreen by remember { mutableStateOf(false) }
    var externalSubtitleUri by remember(currentTrack.uri) { mutableStateOf(currentTrack.subtitleUri) }
    var subtitlesEnabled by remember { mutableStateOf(true) }
    var abLoop by remember(currentTrack.uri) { mutableStateOf(AbLoopState()) }
    var detectedFps by remember { mutableFloatStateOf(30f) }
    var audioTracks by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var selectedAudioTrackIndex by remember { mutableIntStateOf(0) }
    var textTracks by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var selectedTextTrackIndex by remember { mutableIntStateOf(0) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }

    var showJumpDialog by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var showTracksDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }
    var initialSeekAppliedForUri by remember { mutableStateOf<String?>(null) }

    val subtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            externalSubtitleUri = uri.toString()
            subtitlesEnabled = true
            onMessage("تم تحميل ملف الترجمة الخارجي")
        }
    }

    val exoPlayer = remember(context) {
        runCatching {
            ExoPlayer.Builder(context).build().apply {
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
            }
        }.onFailure { err ->
            playerError = "تعذر تهيئة مشغل الفيديو على هذا الجهاز: ${err.localizedMessage ?: err.javaClass.simpleName}"
        }.getOrNull()
    }

    // Load active track cleanly with optional external SRT/VTT & resume position
    LaunchedEffect(exoPlayer, currentTrack.uri, externalSubtitleUri) {
        val player = exoPlayer ?: return@LaunchedEffect
        if (currentTrack.uri.isBlank()) return@LaunchedEffect
        playerError = null
        initialSeekAppliedForUri = null
        onCurrentTrackChanged(currentTrack)

        runCatching {
            val builder = MediaItem.Builder()
                .setUri(Uri.parse(currentTrack.uri))
                .setMediaId(currentTrack.uri)

            externalSubtitleUri?.let { subUriStr ->
                val subMime = if (subUriStr.lowercase().contains("vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
                val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUriStr))
                    .setMimeType(subMime)
                    .setLanguage("ar")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
                builder.setSubtitleConfigurations(listOf(subConfig))
            }

            val resumePos = initialSeekMs?.takeIf { it > 0L } ?: savedPositionForUri(currentTrack.uri)
            player.setMediaItem(builder.build())
            if (resumePos > 0L) {
                player.seekTo(resumePos)
                positionMs = resumePos
            }
            player.prepare()
            player.playWhenReady = true
        }.onFailure { err ->
            val msg = "تعذر تحميل الفيديو: ${err.localizedMessage ?: err.javaClass.simpleName}"
            playerError = msg
            onMessage(msg)
        }
    }

    // Fullscreen system bars handling
    DisposableEffect(isFullscreen, activity) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (isFullscreen) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            activity?.window?.let { w ->
                WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Restore orientation and release ExoPlayer on exit
    DisposableEffect(exoPlayer) {
        val player = exoPlayer
        if (player == null) {
            onDispose {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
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

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        durationMs = player.duration.coerceAtLeast(0L)
                        if (initialSeekAppliedForUri != currentTrack.uri) {
                            initialSeekAppliedForUri = currentTrack.uri
                            val resumePos = initialSeekMs?.takeIf { it > 0L } ?: savedPositionForUri(currentTrack.uri)
                            if (resumePos > 0L && player.currentPosition < 1_000L && (durationMs <= 0L || resumePos < durationMs - 1_000L)) {
                                player.seekTo(resumePos)
                            }
                        }
                    } else if (playbackState == Player.STATE_ENDED && currentIndex < playlist.lastIndex) {
                        onSavePlaybackPosition(currentTrack.uri, 0L, durationMs)
                        currentIndex++
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    val aud = mutableListOf<Pair<Int, String>>()
                    val txt = mutableListOf<Pair<Int, String>>()
                    for (group in tracks.groups) {
                        for (i in 0 until group.length) {
                            val fmt = group.getTrackFormat(i)
                            if (group.type == C.TRACK_TYPE_VIDEO && fmt.frameRate > 0f) {
                                detectedFps = fmt.frameRate
                            } else if (group.type == C.TRACK_TYPE_AUDIO) {
                                val label = fmt.label ?: fmt.language ?: "مسار صوتي ${aud.size + 1}"
                                aud.add(aud.size to label)
                            } else if (group.type == C.TRACK_TYPE_TEXT) {
                                val label = fmt.label ?: fmt.language ?: "ترجمة ${txt.size + 1}"
                                txt.add(txt.size to label)
                            }
                        }
                    }
                    audioTracks = aud
                    textTracks = txt
                }

                override fun onPlayerError(error: PlaybackException) {
                    val msg = "تعذر تشغيل الفيديو: ${error.localizedMessage ?: error.errorCodeName}"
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
                runCatching { player.release() }
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    // Position ticker, periodic persistence & A-B loop check
    LaunchedEffect(exoPlayer, currentTrack.uri, abLoop) {
        val player = exoPlayer ?: return@LaunchedEffect
        var tick = 0
        while (true) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            positionMs = pos
            if (durationMs <= 0L) durationMs = player.duration.coerceAtLeast(0L)
            abLoop.shouldLoopBack(pos)?.let { loopTarget ->
                player.seekTo(loopTarget)
            }
            tick++
            if (tick % 6 == 0 && isPlaying && currentTrack.uri.isNotBlank()) {
                onSavePlaybackPosition(currentTrack.uri, pos, durationMs)
            }
            delay(250L)
        }
    }

    LaunchedEffect(gestureHudText) {
        if (gestureHudText != null) {
            delay(1300L)
            gestureHudText = null
        }
    }

    val resizeMode = when (aspectMode) {
        PlayerAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        PlayerAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        PlayerAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        PlayerAspectMode.FIXED_WIDTH -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
        PlayerAspectMode.RATIO_16_9, PlayerAspectMode.RATIO_4_3, PlayerAspectMode.RATIO_1_1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }
    val boxAspectRatio = when (aspectMode) {
        PlayerAspectMode.RATIO_16_9 -> 16f / 9f
        PlayerAspectMode.RATIO_4_3 -> 4f / 3f
        PlayerAspectMode.RATIO_1_1 -> 1f
        else -> 16f / 9f
    }

    // Dialogs
    if (showJumpDialog) {
        TimestampJumpDialog(
            currentPosMs = positionMs,
            durationMs = durationMs,
            onDismiss = { showJumpDialog = false },
            onJump = { target ->
                exoPlayer?.seekTo(target)
                positionMs = target
                showJumpDialog = false
            }
        )
    }

    if (showBookmarksDialog) {
        val currentBookmarks = bookmarksForUri(currentTrack.uri)
        BookmarksDialog(
            bookmarks = currentBookmarks,
            currentPositionMs = positionMs,
            onAdd = { label ->
                onAddBookmark(currentTrack.uri, label.ifBlank { "علامة ${Formatters.formatDurationMs(positionMs)}" }, positionMs)
            },
            onJump = { bm ->
                exoPlayer?.seekTo(bm.positionMs)
                positionMs = bm.positionMs
                showBookmarksDialog = false
            },
            onDelete = onDeleteBookmark,
            onDismiss = { showBookmarksDialog = false }
        )
    }

    if (showTracksDialog) {
        AlertDialog(
            onDismissRequest = { showTracksDialog = false },
            title = { Text("مسارات الصوت والترجمة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("المسارات الصوتية:", fontWeight = FontWeight.Bold)
                    if (audioTracks.isEmpty()) {
                        Text("المسار الصوتي الافتراضي فقط", style = MaterialTheme.typography.bodySmall)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            audioTracks.forEach { (idx, label) ->
                                FilterChip(
                                    selected = selectedAudioTrackIndex == idx,
                                    onClick = {
                                        selectedAudioTrackIndex = idx
                                        exoPlayer?.let { selectTrackByGroupOrder(it, C.TRACK_TYPE_AUDIO, idx) }
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                    Text("الترجمة:", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !subtitlesEnabled,
                            onClick = {
                                subtitlesEnabled = false
                                exoPlayer?.let { player ->
                                    player.trackSelectionParameters = player.trackSelectionParameters
                                        .buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                        .build()
                                }
                            },
                            label = { Text("إيقاف الترجمة") }
                        )
                        FilledTonalButton(onClick = { subtitlePicker.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*")) }) {
                            Text("تحميل SRT / VTT")
                        }
                    }
                    if (textTracks.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            textTracks.forEach { (idx, label) ->
                                FilterChip(
                                    selected = subtitlesEnabled && selectedTextTrackIndex == idx,
                                    onClick = {
                                        subtitlesEnabled = true
                                        selectedTextTrackIndex = idx
                                        exoPlayer?.let { player ->
                                            player.trackSelectionParameters = player.trackSelectionParameters
                                                .buildUpon()
                                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                                .build()
                                            selectTrackByGroupOrder(player, C.TRACK_TYPE_TEXT, idx)
                                        }
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTracksDialog = false }) { Text("إغلاق") } }
        )
    }

    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("سرعة التشغيل") },
            text = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerSpeedPresets.ALL.forEach { rate ->
                        FilterChip(
                            selected = playbackSpeed == rate,
                            onClick = {
                                playbackSpeed = rate
                                exoPlayer?.setPlaybackSpeed(rate)
                                showSpeedDialog = false
                            },
                            label = { Text(Formatters.wrapLtr("${rate}x")) }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("إغلاق") } }
        )
    }

    if (showQueueDialog) {
        AlertDialog(
            onDismissRequest = { showQueueDialog = false },
            title = { Text("قائمة التشغيل الحالية (${playlist.size})") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    playlist.forEachIndexed { idx, item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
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
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Video Viewport with brightness/volume vertical drag gestures
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isFullscreen || isLandscape) Modifier.height(300.dp) else Modifier.aspectRatio(boxAspectRatio))
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .pointerInput(activity) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val delta = -dragAmount / 450f
                        if (change.position.x < size.width / 2f) {
                            brightnessLevel = (brightnessLevel + delta).coerceIn(0.05f, 1.0f)
                            activity?.window?.let { w ->
                                val lp = w.attributes
                                lp.screenBrightness = brightnessLevel
                                w.attributes = lp
                            }
                            gestureHudText = "السطوع: ${(brightnessLevel * 100).toInt()}%"
                        } else {
                            volumeLevel = (volumeLevel + delta).coerceIn(0f, 1f)
                            isMuted = volumeLevel <= 0.01f
                            exoPlayer?.volume = volumeLevel
                            gestureHudText = "الصوت: ${(volumeLevel * 100).toInt()}%"
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (exoPlayer != null) {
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
                    update = { view ->
                        view.player = exoPlayer
                        view.resizeMode = resizeMode
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = playerError ?: "المشغل غير متاح حالياً",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
                )
            }

            gestureHudText?.let { hud ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.72f)
                ) {
                    Text(
                        text = hud,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        playerError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        // Timeline Slider & Exact Time Jump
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(Formatters.formatDurationMs(positionMs), style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = { showJumpDialog = true }, modifier = Modifier.testTag("player_jump_time_button")) {
                Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("تحديد التوقيت")
            }
            Text(Formatters.formatDurationMs(durationMs), style = MaterialTheme.typography.labelMedium)
        }

        // Primary Playback Bar (Previous, -10s, Play/Pause, +10s, Next)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { if (currentIndex > 0) currentIndex-- },
                enabled = currentIndex > 0,
                modifier = Modifier.testTag("player_previous")
            ) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "الفيديو السابق")
            }
            IconButton(
                onClick = { exoPlayer?.let { it.seekTo((it.currentPosition - 10_000L).coerceAtLeast(0L)) } },
                modifier = Modifier.testTag("player_rewind_10")
            ) {
                Icon(Icons.Default.Replay10, contentDescription = "ترجيع 10 ثوان")
            }
            FilledTonalIconButton(
                onClick = { exoPlayer?.let { if (it.isPlaying) it.pause() else it.play() } },
                modifier = Modifier.size(54.dp).testTag("player_play_pause")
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
                onClick = { if (currentIndex < playlist.lastIndex) currentIndex++ },
                enabled = currentIndex < playlist.lastIndex,
                modifier = Modifier.testTag("player_next")
            ) {
                Icon(Icons.Default.SkipNext, contentDescription = "الفيديو التالي")
            }
        }

        // Advanced Toolbar (Speed, Aspect, Audio/Subtitles, Landscape, Fullscreen, PiP, Bookmarks, Queue)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AssistChip(
                onClick = { showSpeedDialog = true },
                leadingIcon = { Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(Formatters.wrapLtr("${playbackSpeed}x")) },
                modifier = Modifier.testTag("player_speed_chip")
            )
            AssistChip(
                onClick = {
                    val modes = PlayerAspectMode.entries
                    aspectMode = modes[(modes.indexOf(aspectMode) + 1) % modes.size]
                },
                leadingIcon = { Icon(Icons.Default.AspectRatio, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(aspectMode.labelAr) },
                modifier = Modifier.testTag("player_aspect_chip")
            )
            AssistChip(
                onClick = { showTracksDialog = true },
                leadingIcon = { Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("الصوت والترجمة") },
                modifier = Modifier.testTag("player_tracks_chip")
            )
            AssistChip(
                onClick = {
                    activity?.requestedOrientation = if (isLandscape) {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                },
                leadingIcon = { Icon(Icons.Default.ScreenRotation, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(if (isLandscape) "عمودي" else "أفقي") }
            )
            AssistChip(
                onClick = { isFullscreen = !isFullscreen },
                leadingIcon = {
                    Icon(
                        if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text(if (isFullscreen) "إنهاء ملء الشاشة" else "ملء الشاشة") }
            )
            AssistChip(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                        runCatching {
                            val params = PictureInPictureParams.Builder()
                                .setAspectRatio(Rational(16, 9))
                                .build()
                            activity.enterPictureInPictureMode(params)
                        }.onFailure {
                            onMessage("وضع صورة داخل صورة غير متاح حالياً على هذا الجهاز.")
                        }
                    } else {
                        onMessage("يتطلب وضع PiP نظام Android 8.0 فأحدث.")
                    }
                },
                leadingIcon = { Icon(Icons.Default.PictureInPictureAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("PiP") },
                modifier = Modifier.testTag("player_pip_chip")
            )
            AssistChip(
                onClick = { showBookmarksDialog = true },
                leadingIcon = { Icon(Icons.Default.Bookmarks, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("علامات (${bookmarksForUri(currentTrack.uri).size})") },
                modifier = Modifier.testTag("player_bookmarks_chip")
            )
            AssistChip(
                onClick = { showQueueDialog = true },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("القائمة (${playlist.size})") }
            )
        }

        // Frame-by-Frame Stepping & A-B Loop Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val frameStepMs = remember(detectedFps) {
                    (1000f / detectedFps.coerceIn(15f, 120f)).toLong().coerceIn(8L, 67L)
                }
                Text("التحكم الدقيق بالإطارات وحلقة A-B", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        exoPlayer?.let { player ->
                            player.pause()
                            player.setSeekParameters(SeekParameters.EXACT)
                            val target = (player.currentPosition - frameStepMs).coerceAtLeast(0L)
                            player.seekTo(target)
                            positionMs = target
                        }
                    }) { Text("إطار -1") }
                    OutlinedButton(onClick = {
                        exoPlayer?.let { player ->
                            player.pause()
                            player.setSeekParameters(SeekParameters.EXACT)
                            val target = player.currentPosition + frameStepMs
                            player.seekTo(target)
                            positionMs = target
                        }
                    }) { Text("إطار +1") }
                    FilledTonalButton(onClick = {
                        abLoop = abLoop.copy(pointAMs = positionMs)
                    }) {
                        Text(abLoop.pointAMs?.let { "A: ${Formatters.formatDurationMs(it)}" } ?: "تحديد A")
                    }
                    FilledTonalButton(onClick = {
                        val a = abLoop.pointAMs ?: 0L
                        val b = positionMs.coerceAtLeast(a + 500L)
                        abLoop = abLoop.copy(pointAMs = a, pointBMs = b, enabled = true)
                    }) {
                        Text(abLoop.pointBMs?.let { "B: ${Formatters.formatDurationMs(it)}" } ?: "تحديد B")
                    }
                    FilterChip(
                        selected = abLoop.enabled,
                        onClick = {
                            if (abLoop.pointAMs != null && abLoop.pointBMs != null) {
                                abLoop = abLoop.copy(enabled = !abLoop.enabled)
                            } else {
                                onMessage("حدد النقطة A والنقطة B أولاً.")
                            }
                        },
                        leadingIcon = { Icon(Icons.Default.Loop, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(if (abLoop.enabled) "تكرار A-B نشط" else "تفعيل A-B") }
                    )
                    if (abLoop.pointAMs != null || abLoop.pointBMs != null) {
                        TextButton(onClick = { abLoop = AbLoopState() }) { Text("مسح A-B") }
                    }
                }

                // Volume & Brightness Sliders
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
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.Default.BrightnessHigh, contentDescription = "السطوع", modifier = Modifier.size(20.dp))
                    Slider(
                        value = brightnessLevel.takeIf { it.isFinite() }?.coerceIn(0.05f, 1f) ?: 0.7f,
                        onValueChange = {
                            brightnessLevel = it.coerceIn(0.05f, 1f)
                            activity?.window?.let { w ->
                                val lp = w.attributes
                                lp.screenBrightness = brightnessLevel
                                w.attributes = lp
                            }
                        },
                        valueRange = 0.05f..1f,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun selectTrackByGroupOrder(exoPlayer: ExoPlayer, trackType: Int, targetIdx: Int) {
    var count = 0
    for (group in exoPlayer.currentTracks.groups) {
        if (group.type == trackType) {
            for (i in 0 until group.length) {
                if (count == targetIdx) {
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, i))
                        .build()
                    return
                }
                count++
            }
        }
    }
}

@Composable
private fun TimestampJumpDialog(
    currentPosMs: Long,
    durationMs: Long,
    onDismiss: () -> Unit,
    onJump: (Long) -> Unit
) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الانتقال إلى توقيت محدد") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الوقت الحالي: ${Formatters.formatDurationMs(currentPosMs)} من ${Formatters.formatDurationMs(durationMs)}")
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; error = null },
                    label = { Text("مثال: 02:30 أو 01:15:00 أو 90") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val parsed = PlayerTimestampParser.parseToMs(input)
                if (parsed == null) {
                    error = "صيغة غير صالحة. أدخل mm:ss أو عدد الثواني."
                } else {
                    val clamped = if (durationMs > 0L) parsed.coerceIn(0L, durationMs) else parsed
                    onJump(clamped)
                }
            }) { Text("انتقال") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun BookmarksDialog(
    bookmarks: List<MediaBookmark>,
    currentPositionMs: Long,
    onAdd: (String) -> Unit,
    onJump: (MediaBookmark) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الإشارات المرجعية (Bookmarks)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("عنوان العلامة عند ${Formatters.formatDurationMs(currentPositionMs)}") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalIconButton(onClick = {
                        onAdd(label)
                        label = ""
                    }) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = "إضافة علامة")
                    }
                }
                HorizontalDivider()
                if (bookmarks.isEmpty()) {
                    Text("لا توجد علامات محفوظة لهذا الفيديو.", style = MaterialTheme.typography.bodySmall)
                } else {
                    bookmarks.forEach { bm ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            onClick = { onJump(bm) }
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(Formatters.formatDurationMs(bm.positionMs), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text(bm.label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                IconButton(onClick = { onDelete(bm.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "حذف العلامة")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}
