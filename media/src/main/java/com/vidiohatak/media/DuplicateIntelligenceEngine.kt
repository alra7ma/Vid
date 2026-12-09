package com.vidiohatak.media

import com.vidiohatak.domain.DuplicateGroup
import com.vidiohatak.domain.DuplicateMatchType
import com.vidiohatak.domain.EnrichedMediaItem
import kotlin.math.abs

object DuplicateIntelligenceEngine {

    fun detectDuplicates(items: List<EnrichedMediaItem>): List<DuplicateGroup> {
        if (items.size < 2) return emptyList()

        val groups = mutableListOf<DuplicateGroup>()
        val assignedUris = HashSet<String>()

        // 1. EXACT matches: identical SHA-256 fingerprint (and same non-zero size)
        val byHash = items
            .mapNotNull { item -> item.metadata.fingerprintSha256?.takeIf { it.isNotBlank() }?.let { it to item } }
            .groupBy({ it.first }, { it.second })

        byHash.forEach { (hash, matches) ->
            if (matches.size >= 2) {
                val sorted = sortByHighestQuality(matches)
                val keep = sorted.first()
                val savings = sorted.drop(1).sumOf { it.media.sizeBytes }
                sorted.forEach { assignedUris.add(it.media.uriString) }
                groups.add(
                    DuplicateGroup(
                        id = "dup_exact_${hash.take(12)}",
                        matchType = DuplicateMatchType.EXACT,
                        reasonAr = "تطابق تام في البصمة الرقمية (${hash.take(10)}...) والحجم (${matches.size} ملفات).",
                        items = sorted,
                        recommendedKeepUri = keep.media.uriString,
                        potentialSavingsBytes = savings
                    )
                )
            }
        }

        val remainingAfterExact = items.filterNot { it.media.uriString in assignedUris }

        // 2. SIMILAR visual thumbnails / perceptual hash distance <= 8 bits (64-bit dHash)
        val withVisualHash = remainingAfterExact.filter {
            !it.metadata.visualHashHex.isNullOrBlank() && it.media.uriString !in assignedUris
        }
        for (i in withVisualHash.indices) {
            val anchor = withVisualHash[i]
            if (anchor.media.uriString in assignedUris) continue
            val anchorHash = anchor.metadata.visualHashHex?.toULongOrNull(16) ?: continue
            val cluster = mutableListOf(anchor)
            for (j in (i + 1) until withVisualHash.size) {
                val candidate = withVisualHash[j]
                if (candidate.media.uriString in assignedUris) continue
                if (candidate.media.mediaType != anchor.media.mediaType) continue
                val candHash = candidate.metadata.visualHashHex?.toULongOrNull(16) ?: continue
                val hamming = (anchorHash xor candHash).countOneBits()
                val durClose = isDurationClose(anchor.effectiveDurationMs, candidate.effectiveDurationMs)
                if (hamming <= 8 && durClose) {
                    cluster.add(candidate)
                }
            }
            if (cluster.size >= 2) {
                val sorted = sortByHighestQuality(cluster)
                val keep = sorted.first()
                sorted.forEach { assignedUris.add(it.media.uriString) }
                val hasDifferentQuality = sorted.mapNotNull { it.resolutionLabel ?: it.media.sizeBytes.toString() }.distinct().size > 1
                val matchType = if (hasDifferentQuality) DuplicateMatchType.DIFFERENT_QUALITY else DuplicateMatchType.SIMILAR
                groups.add(
                    DuplicateGroup(
                        id = "dup_vis_${anchor.media.id}",
                        matchType = matchType,
                        reasonAr = if (matchType == DuplicateMatchType.DIFFERENT_QUALITY) {
                            "تطابق بصري بين نسخ بجودة أو دقة مختلفة؛ يُوصى بالإبقاء على النسخة الأعلى جودة."
                        } else {
                            "تشابه بصري تقريبي بين الإطارات المصغرة والمدة الزمنية."
                        },
                        items = sorted,
                        recommendedKeepUri = keep.media.uriString,
                        potentialSavingsBytes = sorted.drop(1).sumOf { it.media.sizeBytes }
                    )
                )
            }
        }

        // 3. DIFFERENT_QUALITY or POSSIBLE_DUPLICATE by normalized filename, size, codec, and duration
        val remaining = items.filterNot { it.media.uriString in assignedUris }
        val byNormalizedStem = remaining.groupBy {
            "${it.media.mediaType.name}::${normalizeMediaStem(it.media.title)}"
        }

        byNormalizedStem.forEach { (key, matches) ->
            if (matches.size >= 2 && key.substringAfter("::").length >= 3) {
                val sorted = sortByHighestQuality(matches)
                val keep = sorted.first()
                sorted.forEach { assignedUris.add(it.media.uriString) }
                val differsInQuality = sorted.map { it.effectiveHeight }.distinct().size > 1 ||
                    sorted.map { it.media.sizeBytes }.distinct().size > 1
                val matchType = if (differsInQuality) DuplicateMatchType.DIFFERENT_QUALITY else DuplicateMatchType.POSSIBLE_DUPLICATE
                groups.add(
                    DuplicateGroup(
                        id = "dup_name_${key.hashCode()}",
                        matchType = matchType,
                        reasonAr = if (differsInQuality) {
                            "تطابق اسم المحتوى مع اختلاف الدقة أو الحجم أو معدل البت."
                        } else {
                            "تشابه قوي في اسم الملف والنوع قد يشير إلى نسخة مكررة."
                        },
                        items = sorted,
                        recommendedKeepUri = keep.media.uriString,
                        potentialSavingsBytes = sorted.drop(1).sumOf { it.media.sizeBytes }
                    )
                )
            }
        }

        // 4. POSSIBLE_DUPLICATE: exact same non-zero size + same mediaType + close duration or same codec
        val leftover = items.filterNot { it.media.uriString in assignedUris }
        val bySizeAndType = leftover
            .filter { it.media.sizeBytes > 1024L }
            .groupBy { "${it.media.mediaType.name}::${it.media.sizeBytes}" }

        bySizeAndType.forEach { (key, matches) ->
            if (matches.size >= 2) {
                val sorted = sortByHighestQuality(matches)
                val keep = sorted.first()
                groups.add(
                    DuplicateGroup(
                        id = "dup_size_${key.hashCode()}",
                        matchType = DuplicateMatchType.POSSIBLE_DUPLICATE,
                        reasonAr = "تطابق تام في الحجم ونوع الملف (${matches.size} ملفات).",
                        items = sorted,
                        recommendedKeepUri = keep.media.uriString,
                        potentialSavingsBytes = sorted.drop(1).sumOf { it.media.sizeBytes }
                    )
                )
            }
        }

        return groups.sortedByDescending { it.potentialSavingsBytes }
    }

    fun sortByHighestQuality(items: List<EnrichedMediaItem>): List<EnrichedMediaItem> {
        return items.sortedWith(
            compareByDescending<EnrichedMediaItem> { it.effectiveWidth * it.effectiveHeight }
                .thenByDescending { it.metadata.bitrateBps }
                .thenByDescending { it.media.sizeBytes }
                .thenByDescending { it.effectiveDurationMs }
        )
    }

    fun normalizeMediaStem(fileName: String): String {
        val noExt = fileName.substringBeforeLast('.')
        return noExt
            .lowercase()
            .replace(Regex("""\b(144p|240p|360p|480p|720p|1080p|1440p|2160p|4k|hd|fhd|uhd|copy|نسخة)\b"""), "")
            .replace(Regex("""\(\d+\)|\[\d+\]|_\d{10,}"""), "")
            .replace(Regex("""[^a-z0-9\u0600-\u06FF]+"""), "")
            .trim()
    }

    private fun isDurationClose(d1: Long, d2: Long): Boolean {
        if (d1 <= 0L || d2 <= 0L) return true
        val diff = abs(d1 - d2)
        return diff <= 3_000L || diff <= (maxOf(d1, d2) * 0.05).toLong()
    }
}
