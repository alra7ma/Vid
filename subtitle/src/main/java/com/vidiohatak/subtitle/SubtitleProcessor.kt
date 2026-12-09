package com.vidiohatak.subtitle

import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.SubtitleCue
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class SubtitleProcessor(
    private val storageManager: StorageWorkspaceManager
) {
    private val timeLineRegex = Regex(
        """(\d{1,2}:)?(\d{2}):(\d{2})[.,](\d{3})\s*-->\s*(\d{1,2}:)?(\d{2}):(\d{2})[.,](\d{3})"""
    )

    fun parse(rawContent: String): List<SubtitleCue> {
        val blocks = rawContent
            .replace("\r\n", "\n")
            .replace("WEBVTT", "")
            .trim()
            .split(Regex("\n\\s*\n"))

        val cues = mutableListOf<SubtitleCue>()
        var autoIdx = 1
        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue

            val timeLineIndex = lines.indexOfFirst { timeLineRegex.containsMatchIn(it) }
            if (timeLineIndex == -1) continue

            val match = timeLineRegex.find(lines[timeLineIndex]) ?: continue
            val startMs = parseTimestampMs(
                match.groupValues[1],
                match.groupValues[2],
                match.groupValues[3],
                match.groupValues[4]
            )
            val endMs = parseTimestampMs(
                match.groupValues[5],
                match.groupValues[6],
                match.groupValues[7],
                match.groupValues[8]
            )
            val text = lines.drop(timeLineIndex + 1).joinToString("\n").trim()
            if (text.isNotBlank()) {
                cues.add(SubtitleCue(index = autoIdx++, startMs = startMs, endMs = endMs, text = text))
            }
        }
        return cues
    }

    fun shiftTiming(cues: List<SubtitleCue>, offsetMs: Long): List<SubtitleCue> {
        return cues.mapIndexed { idx, cue ->
            val newStart = (cue.startMs + offsetMs).coerceAtLeast(0L)
            val newEnd = (cue.endMs + offsetMs).coerceAtLeast(newStart + 200L)
            cue.copy(index = idx + 1, startMs = newStart, endMs = newEnd)
        }
    }

    fun toSrtString(cues: List<SubtitleCue>): String = buildString {
        cues.forEachIndexed { idx, cue ->
            append(idx + 1).append('\n')
            append(formatSrtTime(cue.startMs)).append(" --> ").append(formatSrtTime(cue.endMs)).append('\n')
            append(cue.text).append("\n\n")
        }
    }

    fun toVttString(cues: List<SubtitleCue>): String = buildString {
        append("WEBVTT\n\n")
        cues.forEachIndexed { idx, cue ->
            append(idx + 1).append('\n')
            append(formatVttTime(cue.startMs)).append(" --> ").append(formatVttTime(cue.endMs)).append('\n')
            append(cue.text).append("\n\n")
        }
    }

    suspend fun exportSubtitleFile(
        cues: List<SubtitleCue>,
        asVtt: Boolean = false,
        prefix: String = "subtitle"
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (cues.isEmpty()) {
            return@withContext AppResult.Error("لا توجد سطور ترجمة لحفظها")
        }
        try {
            val ext = if (asVtt) "vtt" else "srt"
            val file = File(storageManager.subtitlesDir, "${prefix}_${System.currentTimeMillis()}.$ext")
            val content = if (asVtt) toVttString(cues) else toSrtString(cues)
            file.writeText(content, Charsets.UTF_8)
            AppResult.Success(file)
        } catch (e: Exception) {
            AppResult.Error("تعذر تصدير ملف الترجمة: ${e.localizedMessage}", e)
        }
    }

    private fun parseTimestampMs(hGroup: String, m: String, s: String, ms: String): Long {
        val hours = hGroup.trimEnd(':').toLongOrNull() ?: 0L
        val mins = m.toLongOrNull() ?: 0L
        val secs = s.toLongOrNull() ?: 0L
        val millis = ms.toLongOrNull() ?: 0L
        return (hours * 3600L + mins * 60L + secs) * 1000L + millis
    }

    private fun formatSrtTime(totalMs: Long): String {
        val h = totalMs / 3_600_000L
        val m = (totalMs % 3_600_000L) / 60_000L
        val s = (totalMs % 60_000L) / 1000L
        val ms = totalMs % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, ms)
    }

    private fun formatVttTime(totalMs: Long): String {
        val h = totalMs / 3_600_000L
        val m = (totalMs % 3_600_000L) / 60_000L
        val s = (totalMs % 60_000L) / 1000L
        val ms = totalMs % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", h, m, s, ms)
    }
}
