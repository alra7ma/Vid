package com.vidiohatak.downloader

import com.vidiohatak.domain.MediaAudioOption
import com.vidiohatak.domain.MediaQualityOption
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class HlsMasterParseResult(
    val isMasterPlaylist: Boolean,
    val isDrmProtected: Boolean = false,
    val drmReason: String? = null,
    val qualityOptions: List<MediaQualityOption> = emptyList(),
    val audioOptions: List<MediaAudioOption> = emptyList(),
    val mediaSegmentUrls: List<String> = emptyList(),
    val initSegmentUrl: String? = null,
    val totalDurationSeconds: Double? = null
)

object HlsPlaylistParser {

    fun parse(playlistContent: String, baseUrl: String): HlsMasterParseResult {
        val lines = playlistContent.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.none { it.startsWith("#EXTM3U") }) {
            return HlsMasterParseResult(isMasterPlaylist = false)
        }

        val baseHttpUrl = baseUrl.toHttpUrlOrNull()

        // Detect DRM keys (FairPlay skd://, Widevine urn:uuid, SAMPLE-AES, etc.)
        val keyLine = lines.firstOrNull {
            it.startsWith("#EXT-X-KEY:") || it.startsWith("#EXT-X-SESSION-KEY:")
        }
        if (keyLine != null) {
            val attrs = parseAttributes(keyLine.substringAfter(':'))
            val method = attrs["METHOD"]?.uppercase()
            val keyFormat = attrs["KEYFORMAT"]?.lowercase().orEmpty()
            val uri = attrs["URI"]?.lowercase().orEmpty()
            if (method != null && method != "NONE") {
                val isDrm = method.contains("SAMPLE-AES") ||
                    keyFormat.contains("widevine") ||
                    keyFormat.contains("fairplay") ||
                    keyFormat.contains("playready") ||
                    uri.startsWith("skd://") ||
                    method == "AES-128"
                if (isDrm) {
                    return HlsMasterParseResult(
                        isMasterPlaylist = lines.any { it.startsWith("#EXT-X-STREAM-INF:") },
                        isDrmProtected = true,
                        drmReason = "البث محمي بتشفير HLS ($method) ولا يدعم التنزيل المباشر."
                    )
                }
            }
        }

        val audioOptions = mutableListOf<MediaAudioOption>()
        val audioGroupMap = mutableMapOf<String, MutableList<MediaAudioOption>>()

        for (line in lines) {
            if (line.startsWith("#EXT-X-MEDIA:")) {
                val attrs = parseAttributes(line.substringAfter(':'))
                if (attrs["TYPE"].equals("AUDIO", ignoreCase = true)) {
                    val groupId = attrs["GROUP-ID"].orEmpty()
                    val name = attrs["NAME"] ?: attrs["LANGUAGE"] ?: "مسار صوتي"
                    val lang = attrs["LANGUAGE"]
                    val uri = attrs["URI"]?.let { resolveUri(baseHttpUrl, it) }
                    val isDefault = attrs["DEFAULT"].equals("YES", ignoreCase = true)
                    val option = MediaAudioOption(
                        id = "aud_${groupId}_${audioOptions.size}",
                        label = if (lang != null) "$name ($lang)" else name,
                        language = lang,
                        codec = null,
                        bitrateBps = null,
                        url = uri,
                        isDefault = isDefault
                    )
                    audioOptions.add(option)
                    if (groupId.isNotBlank()) {
                        audioGroupMap.getOrPut(groupId) { mutableListOf() }.add(option)
                    }
                }
            }
        }

        val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF:") }
        if (isMaster) {
            val qualities = mutableListOf<MediaQualityOption>()
            var idx = 0
            while (idx < lines.size) {
                val line = lines[idx]
                if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    val attrs = parseAttributes(line.substringAfter(':'))
                    var targetUriLine: String? = null
                    var j = idx + 1
                    while (j < lines.size) {
                        val candidate = lines[j]
                        if (!candidate.startsWith("#")) {
                            targetUriLine = candidate
                            break
                        }
                        j++
                    }
                    if (targetUriLine != null) {
                        val resolvedVariant = resolveUri(baseHttpUrl, targetUriLine)
                        val resStr = attrs["RESOLUTION"]
                        val (w, h) = parseResolution(resStr)
                        val fps = attrs["FRAME-RATE"]?.toFloatOrNull()
                        val bandwidth = attrs["AVERAGE-BANDWIDTH"]?.toLongOrNull()
                            ?: attrs["BANDWIDTH"]?.toLongOrNull()
                        val codecs = attrs["CODECS"]
                        val audioGroupId = attrs["AUDIO"]
                        val matchedAudio = audioGroupId?.let { gid ->
                            audioGroupMap[gid]?.firstOrNull { it.isDefault }
                                ?: audioGroupMap[gid]?.firstOrNull()
                        }
                        val label = when {
                            h != null && h > 0 -> "${h}p"
                            bandwidth != null -> "${(bandwidth / 1000L).coerceAtLeast(1)} kbps"
                            else -> "جودة ${qualities.size + 1}"
                        }
                        val hasAudioInCodec = codecs == null ||
                            codecs.contains("mp4a", ignoreCase = true) ||
                            codecs.contains("aac", ignoreCase = true) ||
                            codecs.contains("opus", ignoreCase = true) ||
                            codecs.contains("ac-3", ignoreCase = true)
                        val audioUrl = matchedAudio?.url
                        val audioDesc = when {
                            matchedAudio != null && audioUrl != null -> "صوت منفصل: ${matchedAudio.label}"
                            hasAudioInCodec -> "مدمج مع الفيديو"
                            else -> "فيديو فقط"
                        }
                        qualities.add(
                            MediaQualityOption(
                                id = "hls_${qualities.size}_$label",
                                label = label,
                                width = w,
                                height = h,
                                fps = fps,
                                expectedSizeBytes = null,
                                formatExt = "mp4",
                                mimeType = "application/vnd.apple.mpegurl",
                                videoUrl = resolvedVariant,
                                audioUrl = audioUrl,
                                audioInfo = audioDesc,
                                hasVideo = true,
                                hasAudio = hasAudioInCodec || matchedAudio != null,
                                requiresMuxing = audioUrl != null && audioUrl != resolvedVariant,
                                bitrateBps = bandwidth,
                                isHlsVariant = true
                            )
                        )
                    }
                    idx = j + 1
                    continue
                }
                idx++
            }

            return HlsMasterParseResult(
                isMasterPlaylist = true,
                qualityOptions = qualities.sortedWith(
                    compareByDescending<MediaQualityOption> { it.height ?: 0 }
                        .thenByDescending { it.bitrateBps ?: 0L }
                ),
                audioOptions = audioOptions
            )
        }

        // Media playlist (segments)
        val segments = mutableListOf<String>()
        var initUri: String? = null
        var durationSum = 0.0
        for (line in lines) {
            if (line.startsWith("#EXT-X-MAP:")) {
                val attrs = parseAttributes(line.substringAfter(':'))
                initUri = attrs["URI"]?.let { resolveUri(baseHttpUrl, it) }
            } else if (line.startsWith("#EXTINF:")) {
                val dur = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull()
                if (dur != null && dur > 0) durationSum += dur
            } else if (!line.startsWith("#")) {
                segments.add(resolveUri(baseHttpUrl, line))
            }
        }
        return HlsMasterParseResult(
            isMasterPlaylist = false,
            audioOptions = audioOptions,
            mediaSegmentUrls = segments,
            initSegmentUrl = initUri,
            totalDurationSeconds = durationSum.takeIf { it > 0.0 }
        )
    }

    private fun resolveUri(base: okhttp3.HttpUrl?, raw: String): String {
        val cleaned = raw.trim().trim('"')
        if (cleaned.startsWith("http://", ignoreCase = true) || cleaned.startsWith("https://", ignoreCase = true)) {
            return cleaned
        }
        return base?.resolve(cleaned)?.toString() ?: cleaned
    }

    private fun parseResolution(raw: String?): Pair<Int?, Int?> {
        if (raw.isNullOrBlank()) return null to null
        val parts = raw.lowercase().split('x')
        if (parts.size != 2) return null to null
        val w = parts[0].trim().toIntOrNull()
        val h = parts[1].trim().toIntOrNull()
        return w to h
    }

    private fun parseAttributes(input: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val regex = Regex("""([A-Z0-9-]+)=("([^"]*)"|([^,]*))""")
        regex.findAll(input).forEach { m ->
            val key = m.groupValues[1].uppercase()
            val value = m.groupValues[3].ifEmpty { m.groupValues[4] }.trim()
            result[key] = value
        }
        return result
    }
}
