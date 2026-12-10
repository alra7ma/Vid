package com.vidiohatak.ui.screens.multitrack

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.TimelineTrack
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiTrackTimelinePanel(
    project: MultiTrackProjectState,
    selectedTrackId: String?,
    selectedClipId: String?,
    playheadMs: Long,
    pxPerSec: Float,
    onZoomChange: (Float) -> Unit,
    onSelectTrack: (String) -> Unit,
    onSelectClip: (String?) -> Unit,
    onMoveClip: (clipId: String, newStartMs: Long) -> Unit,
    onSplitSelectedClip: () -> Unit,
    onTrimSelectedClip: (startDeltaMs: Long, newDurationMs: Long) -> Unit,
    onDeleteSelectedClip: () -> Unit,
    onUpdateSelectedClip: ((MultiTrackClip) -> MultiTrackClip) -> Unit,
    onReorderTrack: (trackId: String, moveUp: Boolean) -> Unit,
    onToggleLock: (String) -> Unit,
    onToggleVisible: (String) -> Unit,
    onToggleMute: (String) -> Unit,
    onSetTrackVolume: (String, Float) -> Unit,
    onAddClipForTrack: (TimelineTrackKind) -> Unit
) {
    val orderedTracks = remember(project.tracks) { project.tracks.sortedBy { it.orderIndex } }
    val selectedClip = remember(project, selectedClipId) {
        orderedTracks.flatMap { it.clips }.firstOrNull { it.id == selectedClipId }
    }
    val totalSec = (project.totalDurationMs / 1000f).coerceAtLeast(8f)
    val timelineWidthDp = (totalSec * pxPerSec).dp.coerceAtLeast(420.dp)
    val horizontalScroll = rememberScrollState()
    val density = LocalDensity.current

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Timeline Zoom & Quick Editing Toolbar
        SectionCard(title = "شريط أدوات الخط الزمني (9 مسارات)", icon = Icons.Default.ContentCut) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = { onZoomChange(pxPerSec - 14f) },
                    modifier = Modifier.testTag("timeline_zoom_out")
                ) {
                    Icon(Icons.Default.ZoomOut, contentDescription = "تصغير الخط الزمني")
                }
                Slider(
                    value = SliderSafety.safeSliderValue(pxPerSec, 18f..220f),
                    onValueChange = onZoomChange,
                    valueRange = 18f..220f,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onZoomChange(pxPerSec + 14f) },
                    modifier = Modifier.testTag("timeline_zoom_in")
                ) {
                    Icon(Icons.Default.ZoomIn, contentDescription = "تكبير الخط الزمني")
                }
                Text(
                    text = Formatters.wrapLtr("${pxPerSec.roundToInt()}px/s"),
                    style = MaterialTheme.typography.labelSmall
                )
            }

            // Selected Clip Actions
            if (selectedClip != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "المقطع المحدد: ${selectedClip.title} (${Formatters.wrapLtr(Formatters.formatDuration(selectedClip.startTimeMs))} → ${Formatters.wrapLtr(Formatters.formatDuration(selectedClip.endTimeMs))})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalButton(
                        onClick = onSplitSelectedClip,
                        modifier = Modifier.testTag("timeline_split_button")
                    ) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تقسيم عند المؤشر")
                    }
                    OutlinedButton(onClick = { onMoveClip(selectedClip.id, (selectedClip.startTimeMs - 500L).coerceAtLeast(0L)) }) {
                        Text(Formatters.wrapLtr("-0.5s إزاحة"))
                    }
                    OutlinedButton(onClick = { onMoveClip(selectedClip.id, selectedClip.startTimeMs + 500L) }) {
                        Text(Formatters.wrapLtr("+0.5s إزاحة"))
                    }
                    OutlinedButton(onClick = {
                        onTrimSelectedClip(0L, (selectedClip.durationMs - 500L).coerceAtLeast(300L))
                    }) {
                        Text("تقليص النهاية")
                    }
                    OutlinedButton(onClick = {
                        onTrimSelectedClip(0L, selectedClip.durationMs + 500L)
                    }) {
                        Text("تمديد النهاية")
                    }
                    TransitionPickerChip(
                        label = "دخول: ${selectedClip.transitionIn.labelAr.substringBefore(' ')}",
                        current = selectedClip.transitionIn,
                        onPick = { trans -> onUpdateSelectedClip { it.copy(transitionIn = trans) } }
                    )
                    TransitionPickerChip(
                        label = "خروج: ${selectedClip.transitionOut.labelAr.substringBefore(' ')}",
                        current = selectedClip.transitionOut,
                        onPick = { trans -> onUpdateSelectedClip { it.copy(transitionOut = trans) } }
                    )
                    OutlinedButton(onClick = onDeleteSelectedClip) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("حذف")
                    }
                }
                if (selectedClip.hasAudio) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "صوت المقطع: ${Formatters.wrapLtr("${(selectedClip.volume * 100).roundToInt()}%")}",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Slider(
                        value = SliderSafety.safeSliderValue(selectedClip.volume, 0f..2f),
                        onValueChange = { v -> onUpdateSelectedClip { it.copy(volume = v) } },
                        valueRange = 0f..2f
                    )
                }
            }
        }

        // 9-Track Timeline Grid: Sticky Left Headers + LTR Time Lanes
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                // Sticky Track Headers Column
                Column(
                    modifier = Modifier
                        .width(148.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text("المسارات (9)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider()
                    orderedTracks.forEachIndexed { idx, track ->
                        TrackHeaderRow(
                            track = track,
                            isSelected = track.id == selectedTrackId,
                            canMoveUp = idx > 0,
                            canMoveDown = idx < orderedTracks.lastIndex,
                            onSelect = { onSelectTrack(track.id) },
                            onMoveUp = { onReorderTrack(track.id, true) },
                            onMoveDown = { onReorderTrack(track.id, false) },
                            onToggleLock = { onToggleLock(track.id) },
                            onToggleVisible = { onToggleVisible(track.id) },
                            onToggleMute = { onToggleMute(track.id) },
                            onVolumeChange = { onSetTrackVolume(track.id, it) },
                            onAddClip = { onAddClipForTrack(track.kind) }
                        )
                        HorizontalDivider()
                    }
                }

                // Scrollable Time Lanes (kept strictly LTR left-to-right for accurate time scrubbing)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(horizontalScroll)
                    ) {
                        Column(modifier = Modifier.width(timelineWidthDp)) {
                            // Time Ruler
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(28.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                val secCount = totalSec.toInt() + 1
                                for (s in 0..secCount) {
                                    val x = s * pxPerSec * density.density
                                    if (x <= size.width) {
                                        drawLine(
                                            color = Color.Gray.copy(alpha = 0.6f),
                                            start = Offset(x, size.height * 0.45f),
                                            end = Offset(x, size.height),
                                            strokeWidth = 2f
                                        )
                                    }
                                }
                            }
                            HorizontalDivider()

                            // Track Lanes
                            orderedTracks.forEach { track ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(68.dp)
                                        .background(
                                            if (track.id == selectedTrackId) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
                                            } else {
                                                Color.Transparent
                                            }
                                        )
                                        .clickable { onSelectTrack(track.id) }
                                ) {
                                    track.clips.forEach { clip ->
                                        TimelineClipBlock(
                                            clip = clip,
                                            trackLocked = track.isLocked,
                                            trackKind = track.kind,
                                            isSelected = clip.id == selectedClipId,
                                            pxPerSec = pxPerSec,
                                            onSelect = { onSelectClip(clip.id) },
                                            onMoveEnd = { deltaPx ->
                                                val deltaMs = ((deltaPx / (pxPerSec * density.density)) * 1000f).roundToInt()
                                                onMoveClip(clip.id, (clip.startTimeMs + deltaMs).coerceAtLeast(0L))
                                            }
                                        )
                                    }
                                }
                                HorizontalDivider()
                            }
                        }

                        // Vertical Playhead Indicator
                        val playheadXPx = ((playheadMs / 1000f) * pxPerSec * density.density).roundToInt()
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(playheadXPx, 0) }
                                .width(2.dp)
                                .height((28 + orderedTracks.size * 69).dp)
                                .background(Color(0xFFFF5252))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackHeaderRow(
    track: TimelineTrack,
    isSelected: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelect: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleVisible: () -> Unit,
    onToggleMute: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onAddClip: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .background(
                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else Color.Transparent
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = track.kind.labelAr,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onAddClip, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Add, contentDescription = "إضافة إلى ${track.kind.labelAr}", modifier = Modifier.size(16.dp))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(22.dp)) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "أعلى", modifier = Modifier.size(15.dp))
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(22.dp)) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "أسفل", modifier = Modifier.size(15.dp))
            }
            IconButton(onClick = onToggleLock, modifier = Modifier.size(22.dp)) {
                Icon(
                    imageVector = if (track.isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = "قفل المسار",
                    tint = if (track.isLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
            if (track.kind.isVisualCapable) {
                IconButton(onClick = onToggleVisible, modifier = Modifier.size(22.dp)) {
                    Icon(
                        imageVector = if (track.isVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = "إظهار/إخفاء",
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            if (track.kind.isAudioCapable) {
                IconButton(onClick = onToggleMute, modifier = Modifier.size(22.dp)) {
                    Icon(
                        imageVector = if (track.isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "كتم الصوت",
                        tint = if (track.isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            if (track.kind.isAudioCapable) {
                Text(
                    text = Formatters.wrapLtr("${(track.volume * 100).roundToInt()}%"),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.clickable {
                        val next = if (track.volume > 1.2f) 0.5f else if (track.volume < 0.8f) 1.0f else 1.5f
                        onVolumeChange(next)
                    }
                )
            }
        }
    }
}

@Composable
private fun TimelineClipBlock(
    clip: MultiTrackClip,
    trackLocked: Boolean,
    trackKind: TimelineTrackKind,
    isSelected: Boolean,
    pxPerSec: Float,
    onSelect: () -> Unit,
    onMoveEnd: (Float) -> Unit
) {
    val density = LocalDensity.current
    var dragOffsetPx by remember(clip.id, clip.startTimeMs) { mutableFloatStateOf(0f) }
    val xPx = ((clip.startTimeMs / 1000f) * pxPerSec * density.density + dragOffsetPx).roundToInt().coerceAtLeast(0)
    val wDp = ((clip.durationMs / 1000f) * pxPerSec).dp.coerceAtLeast(46.dp)

    val tintColor = when (trackKind) {
        TimelineTrackKind.MAIN_VIDEO -> Color(0xFF0284C7)
        TimelineTrackKind.OVERLAY_VIDEO -> Color(0xFF0D9488)
        TimelineTrackKind.IMAGES -> Color(0xFF2563EB)
        TimelineTrackKind.ORIGINAL_AUDIO -> Color(0xFF059669)
        TimelineTrackKind.MUSIC -> Color(0xFF7C3AED)
        TimelineTrackKind.VOICEOVER -> Color(0xFFD97706)
        TimelineTrackKind.TEXTS -> Color(0xFFDB2777)
        TimelineTrackKind.SUBTITLES -> Color(0xFF4F46E5)
        TimelineTrackKind.LOGOS_AND_EFFECTS -> Color(0xFFEA580C)
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(xPx, 6) }
            .width(wDp)
            .height(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(tintColor.copy(alpha = if (isSelected) 0.92f else 0.72f))
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onSelect)
            .pointerInput(clip.id, trackLocked) {
                if (!trackLocked) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { _, dragAmount -> dragOffsetPx += dragAmount },
                        onDragEnd = {
                            val total = dragOffsetPx
                            dragOffsetPx = 0f
                            onMoveEnd(total)
                        },
                        onDragCancel = { dragOffsetPx = 0f }
                    )
                }
            }
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        // Real Waveform Visualization when audio peaks exist
        if (clip.waveformPeaks.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val peaks = clip.waveformPeaks
                val barW = size.width / peaks.size.coerceAtLeast(1)
                val midY = size.height * 0.65f
                peaks.forEachIndexed { idx, amp ->
                    val bh = amp.coerceIn(0.08f, 1f) * (size.height * 0.45f)
                    val bx = idx * barW + barW * 0.2f
                    drawLine(
                        color = Color.White.copy(alpha = 0.55f),
                        start = Offset(bx, midY - bh),
                        end = Offset(bx, midY + bh),
                        strokeWidth = (barW * 0.6f).coerceIn(1.5f, 4f)
                    )
                }
            }
        }
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = clip.title,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = Formatters.wrapLtr("${(clip.durationMs / 1000f).let { String.format(java.util.Locale.US, "%.1fs", it) }}"),
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.labelSmall
                )
                if (clip.keyframes.isNotEmpty()) {
                    Text("◆${clip.keyframes.size}", color = Color(0xFFFFF59D), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun TransitionPickerChip(
    label: String,
    current: VideoTransitionType,
    onPick: (VideoTransitionType) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = current != VideoTransitionType.NONE,
            onClick = { expanded = true },
            label = { Text(label) }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            VideoTransitionType.entries.forEach { t ->
                DropdownMenuItem(
                    text = { Text(t.labelAr) },
                    onClick = {
                        onPick(t)
                        expanded = false
                    }
                )
            }
        }
    }
}
