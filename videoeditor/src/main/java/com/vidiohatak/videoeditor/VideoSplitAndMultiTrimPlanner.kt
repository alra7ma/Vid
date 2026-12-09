package com.vidiohatak.videoeditor

import com.vidiohatak.domain.MultiTrimRange
import com.vidiohatak.domain.SplitMode

object VideoSplitAndMultiTrimPlanner {

    fun planSplit(
        totalDurationMs: Long,
        mode: SplitMode,
        splitPointMs: Long = totalDurationMs / 2L,
        segmentDurationMs: Long = 15_000L,
        partCount: Int = 2,
        customTimestampsRaw: String = ""
    ): List<MultiTrimRange> {
        if (totalDurationMs < 500L) return emptyList()
        return when (mode) {
            SplitMode.TWO_PARTS -> {
                val cut = splitPointMs.coerceIn(250L, totalDurationMs - 250L)
                listOf(
                    MultiTrimRange("split_1", "الجزء 1", 0L, cut),
                    MultiTrimRange("split_2", "الجزء 2", cut, totalDurationMs)
                )
            }

            SplitMode.EQUAL_PARTS -> {
                val step = segmentDurationMs.coerceAtLeast(1_000L)
                val ranges = mutableListOf<MultiTrimRange>()
                var cursor = 0L
                var index = 1
                while (cursor < totalDurationMs && index <= 40) {
                    val end = (cursor + step).coerceAtMost(totalDurationMs)
                    if (end - cursor >= 250L) {
                        ranges.add(MultiTrimRange("eq_$index", "مقطع $index", cursor, end))
                    }
                    cursor = end
                    index++
                }
                ranges
            }

            SplitMode.USER_COUNT -> {
                val n = partCount.coerceIn(2, 24)
                val step = totalDurationMs / n
                if (step < 250L) return emptyList()
                (0 until n).map { idx ->
                    val start = idx * step
                    val end = if (idx == n - 1) totalDurationMs else (idx + 1) * step
                    MultiTrimRange("cnt_${idx + 1}", "الجزء ${idx + 1}", start, end)
                }
            }

            SplitMode.EXACT_TIMESTAMPS -> {
                val cuts = parseTimestampList(customTimestampsRaw, totalDurationMs)
                if (cuts.isEmpty()) return emptyList()
                val boundaries = (listOf(0L) + cuts + listOf(totalDurationMs)).distinct().sorted()
                boundaries.zipWithNext().mapIndexedNotNull { idx, (start, end) ->
                    if (end - start >= 250L) {
                        MultiTrimRange("ts_${idx + 1}", "مقطع ${idx + 1}", start, end)
                    } else null
                }
            }
        }
    }

    fun parseTimestampList(raw: String, maxDurationMs: Long): List<Long> {
        return raw
            .split(',', '،', '\n', ';')
            .mapNotNull { token -> parseSingleTimestampMs(token.trim()) }
            .filter { it in 250L until (maxDurationMs - 250L).coerceAtLeast(251L) }
            .distinct()
            .sorted()
    }

    fun parseSingleTimestampMs(token: String): Long? {
        if (token.isBlank()) return null
        val parts = token.split(':')
        return when (parts.size) {
            1 -> parts[0].toLongOrNull()?.takeIf { it >= 0L }?.times(1000L)
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val s = parts[1].toLongOrNull() ?: return null
                if (m < 0L || s < 0L || s >= 60L) return null
                (m * 60L + s) * 1000L
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val s = parts[2].toLongOrNull() ?: return null
                if (h < 0L || m < 0L || m >= 60L || s < 0L || s >= 60L) return null
                (h * 3600L + m * 60L + s) * 1000L
            }
            else -> null
        }
    }
}
