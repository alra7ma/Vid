package com.vidiohatak.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

object Formatters {
    private const val LRI = "\u2066"
    private const val PDI = "\u2069"
    private val URL_REGEX = Regex("""https?://[^\s<>"'\)\]]+""", RegexOption.IGNORE_CASE)

    fun wrapLtr(text: String): String = "$LRI$text$PDI"

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return wrapLtr("0 B")
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        val formatted = String.format(Locale.US, if (digitGroups == 0) "%.0f %s" else "%.1f %s", value, units[digitGroups])
        return wrapLtr(formatted)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return wrapLtr("0 KB/s")
        return wrapLtr("${formatBytesRaw(bytesPerSec)}/s")
    }

    private fun formatBytesRaw(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return String.format(Locale.US, if (digitGroups == 0) "%.0f %s" else "%.1f %s", value, units[digitGroups])
    }

   fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
    fun formatDurationMs(ms: Long): String {
        if (ms <= 0L) return wrapLtr("00:00")
        val totalSeconds = ms / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        val raw = if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
        return wrapLtr(raw)
    }

    fun formatEtaArabic(etaSeconds: Long?): String {
        if (etaSeconds == null || etaSeconds <= 0L) return "غير محدد"
        val h = etaSeconds / 3600L
        val m = (etaSeconds % 3600L) / 60L
        val s = etaSeconds % 60L
        return when {
            h > 0 -> "متبقي ${wrapLtr("${h}h ${m}m")}"
            m > 0 -> "متبقي ${wrapLtr("${m}m ${s}s")}"
            else -> "متبقي ${wrapLtr("${s}s")}"
        }
    }

    fun formatRelativeArabic(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diff = (nowMs - timestampMs).coerceAtLeast(0L)
        val minutes = diff / 60_000L
        val hours = diff / 3_600_000L
        val days = diff / 86_400_000L
        return when {
            diff < 60_000L -> "الآن"
            minutes < 60L -> "منذ ${wrapLtr(minutes.toString())} د"
            hours < 24L -> "منذ ${wrapLtr(hours.toString())} س"
            days < 7L -> "منذ ${wrapLtr(days.toString())} ي"
            else -> wrapLtr(SimpleDateFormat("yyyy/MM/dd", Locale.US).format(Date(timestampMs)))
        }
    }

    fun extractFirstUrl(input: String?): String? {
        if (input.isNullOrBlank()) return null
        return URL_REGEX.find(input.trim())?.value?.let(::cleanUrl)
    }

    fun extractAllUrls(input: String?): List<String> {
        if (input.isNullOrBlank()) return emptyList()
        return URL_REGEX.findAll(input)
            .map { cleanUrl(it.value) }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
    }

    fun cleanUrl(raw: String): String {
        return raw.trim()
            .trimStart('(', '[', '<', '"', '\'')
            .trimEnd('.', ',', ';', ':', '!', '،', '؛', '؟', ')', ']', '>', '"', '\'')
    }

    fun parseIso8601DurationSeconds(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        val match = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""", RegexOption.IGNORE_CASE).find(iso.trim())
            ?: return null
        val h = match.groupValues[1].toLongOrNull() ?: 0L
        val m = match.groupValues[2].toLongOrNull() ?: 0L
        val s = match.groupValues[3].toLongOrNull() ?: 0L
        val total = h * 3600L + m * 60L + s
        return total.takeIf { it > 0L }
    }
}
