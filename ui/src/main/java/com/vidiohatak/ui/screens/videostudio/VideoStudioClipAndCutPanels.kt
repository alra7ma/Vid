package com.vidiohatak.ui.screens.videostudio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.MultiTrimRange
import com.vidiohatak.domain.SplitMode
import com.vidiohatak.domain.StudioTimelineClip
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.videoeditor.VideoSplitAndMultiTrimPlanner
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipBasicsAndMergePanel(
    clip: StudioTimelineClip?,
    totalClipCount: Int,
    onUpdateTrim: (String, Long, Long) -> Unit,
    onSplitClipAt: (Long) -> Unit,
    onMoveClip: (String, Int) -> Unit,
    onDuplicateClip: (String) -> Unit,
    onDeleteClip: (String) -> Unit,
    onOpenIntroOutroDialog: (Boolean) -> Unit,
    onMergeAllClips: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (clip == null) {
            Text(
                text = "أضف فيديو أو صورة من الشريط العلوي للبدء في التحرير.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return
        }

        val boundsRange = SliderSafety.safeSliderRange(0f, clip.sourceDurationMs.coerceAtLeast(1000L).toFloat())
        var range by remember(clip.id, clip.trimStartMs, clip.trimEndMs, boundsRange) {
            mutableStateOf(
                SliderSafety.safeClosedRange(
                    clip.trimStartMs.toFloat(),
                    clip.trimEndMs.toFloat(),
                    boundsRange
                )
            )
        }
        val splitRange = SliderSafety.safeSliderRange(
            250f,
            (clip.trimmedSourceDurationMs - 250L).toFloat().coerceAtLeast(300f)
        )
        var splitLocalMs by remember(clip.id, clip.trimmedSourceDurationMs) {
            mutableFloatStateOf(SliderSafety.safeSliderValue(clip.trimmedSourceDurationMs / 2f, splitRange))
        }

        ElevatedCard(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (clip.isImage) "مدة الصورة: ${Formatters.wrapLtr(Formatters.formatDuration(clip.outputDurationMs))}"
                    else "قص المقطع: ${Formatters.wrapLtr(Formatters.formatDuration(range.start.roundToLong()))} ← ${Formatters.wrapLtr(Formatters.formatDuration(range.endInclusive.roundToLong()))}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (clip.isImage) {
                    var imageSec by remember(clip.id, clip.outputDurationMs) {
                        mutableFloatStateOf(SliderSafety.safeSliderValue(clip.outputDurationMs / 1000f, 1f..20f))
                    }
                    Slider(
                        value = SliderSafety.safeSliderValue(imageSec, 1f..20f),
                        onValueChange = { imageSec = it },
                        valueRange = 1f..20f,
                        onValueChangeFinished = {
                            onUpdateTrim(clip.id, 0L, (imageSec * 1000f).roundToLong())
                        }
                    )
                } else {
                    RangeSlider(
                        value = SliderSafety.safeClosedRange(range.start, range.endInclusive, boundsRange),
                        onValueChange = { next ->
                            if (next.endInclusive - next.start >= 300f) range = next
                        },
                        valueRange = boundsRange,
                        onValueChangeFinished = {
                            onUpdateTrim(clip.id, range.start.roundToLong(), range.endInclusive.roundToLong())
                        },
                        modifier = Modifier.testTag("studio_trim_slider")
                    )
                }

                if (!clip.isImage && clip.trimmedSourceDurationMs > 600L) {
                    Text(
                        text = "تقسيم المقطع المحدد عند: ${Formatters.wrapLtr(Formatters.formatDuration(splitLocalMs.roundToLong()))}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Slider(
                            value = SliderSafety.safeSliderValue(splitLocalMs, splitRange),
                            onValueChange = { splitLocalMs = it },
                            valueRange = splitRange,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = { onSplitClipAt(splitLocalMs.roundToLong()) },
                            modifier = Modifier.testTag("studio_split_clip_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("تقسيم")
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = { onMoveClip(clip.id, -1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("تقديم")
                    }
                    OutlinedButton(onClick = { onMoveClip(clip.id, 1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("تأخير")
                    }
                    FilledTonalButton(
                        onClick = { onDuplicateClip(clip.id) },
                        modifier = Modifier.testTag("studio_duplicate_clip_btn")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تكرار")
                    }
                    OutlinedButton(
                        onClick = { onDeleteClip(clip.id) },
                        modifier = Modifier.testTag("studio_delete_clip_btn")
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("حذف")
                    }
                }
            }
        }

        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("المقدمة والخاتمة والدمج", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { onOpenIntroOutroDialog(true) },
                        modifier = Modifier.testTag("studio_add_intro_btn")
                    ) {
                        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إضافة مقدمة")
                    }
                    FilledTonalButton(
                        onClick = { onOpenIntroOutroDialog(false) },
                        modifier = Modifier.testTag("studio_add_outro_btn")
                    ) {
                        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إضافة خاتمة")
                    }
                    Button(
                        onClick = onMergeAllClips,
                        enabled = totalClipCount >= 2,
                        modifier = Modifier.testTag("studio_merge_clips_btn")
                    ) {
                        Icon(Icons.Default.Merge, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("دمج المقاطع (${Formatters.wrapLtr(totalClipCount.toString())})")
                    }
                }
                Text(
                    text = "يعالج محرك الدمج اختلاف الأبعاد ومعدل الإطارات والصوت تلقائياً لإخراج MP4 متوافق.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiTrimAndSplitterPanel(
    clip: StudioTimelineClip?,
    multiTrimRanges: List<MultiTrimRange>,
    onAddRange: (Long, Long) -> Unit,
    onRemoveRange: (String) -> Unit,
    onExportMultiTrim: () -> Unit,
    onExportSplit: (SplitMode, Long, Long, Int, String) -> Unit
) {
    if (clip == null || clip.isImage) {
        Text(
            text = "اختر مقطع فيديو في الخط الزمني لاستخدام القص المتعدد أو التقسيم.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    val maxDur = clip.sourceDurationMs.coerceAtLeast(1000L).toFloat()
    val multiBounds = SliderSafety.safeSliderRange(0f, maxDur)
    var newRange by remember(clip.id, multiBounds) {
        mutableStateOf(SliderSafety.safeClosedRange(0f, (maxDur * 0.4f).coerceAtLeast(500f), multiBounds))
    }

    var splitMode by remember { mutableStateOf(SplitMode.TWO_PARTS) }
    var splitPointMs by remember(clip.id) { mutableFloatStateOf(maxDur / 2f) }
    var equalSec by remember { mutableIntStateOf(15) }
    var partCount by remember { mutableIntStateOf(3) }
    var timestampsText by remember { mutableStateOf("00:10, 00:25, 00:45") }

    val plannedPreview = remember(clip.sourceDurationMs, splitMode, splitPointMs, equalSec, partCount, timestampsText) {
        VideoSplitAndMultiTrimPlanner.planSplit(
            totalDurationMs = clip.sourceDurationMs,
            mode = splitMode,
            splitPointMs = splitPointMs.roundToLong(),
            segmentDurationMs = equalSec * 1000L,
            partCount = partCount,
            customTimestampsRaw = timestampsText
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Multi-Trim section
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("القص المتعدد (Multi-Trim)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = "حدد عدة أجزاء من الفيديو وصدّرها دفعة واحدة: ${Formatters.wrapLtr(Formatters.formatDuration(newRange.start.roundToLong()))} ← ${Formatters.wrapLtr(Formatters.formatDuration(newRange.endInclusive.roundToLong()))}",
                    style = MaterialTheme.typography.bodySmall
                )
                RangeSlider(
                    value = SliderSafety.safeClosedRange(newRange.start, newRange.endInclusive, multiBounds),
                    onValueChange = { if (it.endInclusive - it.start >= 300f) newRange = it },
                    valueRange = multiBounds
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { onAddRange(newRange.start.roundToLong(), newRange.endInclusive.roundToLong()) },
                        modifier = Modifier.testTag("studio_add_multitrim_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إضافة جزء للقائمة")
                    }
                    Button(
                        onClick = onExportMultiTrim,
                        enabled = multiTrimRanges.isNotEmpty(),
                        modifier = Modifier.testTag("studio_export_multitrim_btn")
                    ) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تصدير الكل (${Formatters.wrapLtr(multiTrimRanges.size.toString())})")
                    }
                }
                multiTrimRanges.forEach { range ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${range.label}: ${Formatters.wrapLtr("${Formatters.formatDuration(range.startMs)} - ${Formatters.formatDuration(range.endMs)}")}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        IconButton(onClick = { onRemoveRange(range.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "حذف النطاق")
                        }
                    }
                }
            }
        }

        // Video Splitter section
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("مقسم الفيديو الاحترافي (Video Splitter)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SplitMode.entries.forEach { mode ->
                        FilterChip(
                            selected = splitMode == mode,
                            onClick = { splitMode = mode },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }

                when (splitMode) {
                    SplitMode.TWO_PARTS -> {
                        val splitRange = SliderSafety.safeSliderRange(300f, (maxDur - 300f).coerceAtLeast(350f))
                        Text("نقطة التقسيم: ${Formatters.wrapLtr(Formatters.formatDuration(splitPointMs.roundToLong()))}", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = SliderSafety.safeSliderValue(splitPointMs, splitRange),
                            onValueChange = { splitPointMs = it },
                            valueRange = splitRange
                        )
                    }
                    SplitMode.EQUAL_PARTS -> {
                        Text("مدة كل جزء: ${Formatters.wrapLtr("$equalSec ثانية")}", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = equalSec.toFloat(),
                            onValueChange = { equalSec = it.toInt().coerceIn(2, 120) },
                            valueRange = 2f..120f
                        )
                    }
                    SplitMode.USER_COUNT -> {
                        Text("عدد المقاطع المطلوب: ${Formatters.wrapLtr(partCount.toString())}", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = partCount.toFloat(),
                            onValueChange = { partCount = it.toInt().coerceIn(2, 16) },
                            valueRange = 2f..16f
                        )
                    }
                    SplitMode.EXACT_TIMESTAMPS -> {
                        OutlinedTextField(
                            value = timestampsText,
                            onValueChange = { timestampsText = it },
                            label = { Text("توقيتات الفصل (مثال: 00:10, 00:25, 01:00)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                HorizontalDivider()
                Text(
                    text = "المقاطع الناتجة: ${Formatters.wrapLtr("${plannedPreview.size} مقاطع")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Button(
                    onClick = {
                        onExportSplit(
                            splitMode,
                            splitPointMs.roundToLong(),
                            equalSec * 1000L,
                            partCount,
                            timestampsText
                        )
                    },
                    enabled = plannedPreview.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().testTag("studio_export_split_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تقسيم وتصدير جميع المقاطع")
                }
            }
        }
    }
}
